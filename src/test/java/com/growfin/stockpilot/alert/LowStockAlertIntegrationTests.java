package com.growfin.stockpilot.alert;

import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.item.ItemRequest;
import com.growfin.stockpilot.item.ItemService;
import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobType;
import com.growfin.stockpilot.job.MovementJobQueue;
import com.growfin.stockpilot.job.MovementWorker;
import com.growfin.stockpilot.movement.AdjustmentDirection;
import com.growfin.stockpilot.movement.MovementProcessor;
import com.growfin.stockpilot.movement.MovementRequest;
import com.growfin.stockpilot.movement.MovementService;
import com.growfin.stockpilot.movement.MovementStatus;
import com.growfin.stockpilot.movement.MovementType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "stockpilot.worker.initial-retry-delay-ms=10000")
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@WithMockUser(roles = "ADMIN")
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LowStockAlertIntegrationTests {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ItemRepository items;
    @Autowired private ItemService itemService;
    @Autowired private LowStockAlertRepository alerts;
    @Autowired private BackgroundJobRepository jobs;
    @Autowired private MovementJobQueue queue;
    @Autowired private MovementProcessor processor;
    @Autowired private MovementService movements;
    @Autowired private MovementWorker worker;
    @Autowired private AlertDeliveryService delivery;
    @Autowired private AlertDeliveryTransactions deliveryTransactions;
    @Autowired private MockMvc mvc;
    @MockitoBean private AlertNotifier notifier;

    @BeforeEach
    void cleanInventory() {
        jdbc.update("delete from background_jobs");
        jdbc.update("delete from low_stock_alerts");
        jdbc.update("delete from stock_movements");
        jdbc.update("delete from items");
    }

    @Test
    void itemCreationFailureEqualityAndAboveThresholdDoNotRaiseAlerts() {
        Long id = itemService.create(new ItemRequest("LAP-01", "Laptop", "each", 10L, 30L)).id();
        assertThat(alerts.count()).isZero();
        assertThat(readItem(id).isLowStockActive()).isFalse();

        Long failed = apply(id, MovementType.OUT, 1, null);
        assertThat(movements.get(failed).status()).isEqualTo(MovementStatus.FAILED);
        assertThat(alerts.count()).isZero();
        apply(id, MovementType.IN, 10, null);
        assertThat(readItem(id).getOnHand()).isEqualTo(10);
        assertThat(alerts.count()).isZero();
        apply(id, MovementType.IN, 5, null);
        assertThat(readItem(id).getOnHand()).isEqualTo(15);
        assertThat(alerts.count()).isZero();
        assertThat(notificationJobs()).isZero();
        verifyNoInteractions(notifier);
    }

    @Test
    void enqueuesOneAlertPerEpisodeAndKeepsEachSnapshot() {
        Long id = item("LAP-01", 20);
        apply(id, MovementType.OUT, 15, null);
        LowStockAlert first = alerts.findAll().getFirst();
        assertThat(first.getStatus()).isEqualTo(AlertStatus.QUEUED);
        assertThat(first.getOnHand()).isEqualTo(5);
        assertThat(first.getReorderLevel()).isEqualTo(10);
        assertThat(first.getReorderQty()).isEqualTo(30);
        assertThat(jobStatus(jobFor(first.getId()))).isEqualTo("PENDING");
        assertThat(readItem(id).isLowStockActive()).isTrue();

        apply(id, MovementType.OUT, 2, null);
        assertThat(alerts.count()).isEqualTo(1);
        apply(id, MovementType.ADJUSTMENT, 7, AdjustmentDirection.INCREASE);
        assertThat(readItem(id).getOnHand()).isEqualTo(10);
        assertThat(readItem(id).isLowStockActive()).isFalse();
        apply(id, MovementType.ADJUSTMENT, 2, AdjustmentDirection.DECREASE);

        assertThat(alerts.findAll()).extracting(LowStockAlert::getOnHand).containsExactlyInAnyOrder(5L, 8L);
        assertThat(notificationJobs()).isEqualTo(2);
        assertThat(readItem(id).isLowStockActive()).isTrue();
        verifyNoInteractions(notifier);
    }

    @Test
    void changingReorderLevelRegistersAThresholdCrossingAndResetsAtEquality() throws Exception {
        Long id = item("LAP-01", 15);
        updateThreshold(id, 20);
        assertThat(alerts.count()).isEqualTo(1);
        assertThat(alerts.findAll().getFirst().getReorderLevel()).isEqualTo(20);
        assertThat(readItem(id).isLowStockActive()).isTrue();
        updateThreshold(id, 21);
        assertThat(alerts.count()).isEqualTo(1);
        updateThreshold(id, 15);
        assertThat(readItem(id).isLowStockActive()).isFalse();
        updateThreshold(id, 16);

        assertThat(alerts.findAll()).extracting(LowStockAlert::getReorderLevel).containsExactlyInAnyOrder(20L, 16L);
        assertThat(notificationJobs()).isEqualTo(2);
        assertThat(readItem(id).getOnHand()).isEqualTo(15);
    }

    @Test
    void configurationEditWhileAlreadyLowDoesNotInventAnEpisodeAndAlertHistoryBlocksDeletion() throws Exception {
        Long id = item("LAP-01", 0);
        updateThreshold(id, 20);
        assertThat(alerts.count()).isZero();
        updateThreshold(id, 0);
        updateThreshold(id, 1);

        mvc.perform(delete("/api/items/{id}", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_HAS_ALERTS"));
        assertThat(alerts.count()).isEqualTo(1);
    }

    @Test
    void alertAndNotificationJobRollbackWithStockAndConfigurationChanges() {
        Long id = item("LAP-01", 15);
        Long movement = submit(id, MovementType.OUT, 10, null);
        var claim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        jdbc.execute("alter table background_jobs add constraint reject_test_alert_job check (type <> 'SEND_ALERT')");
        try {
            assertThatThrownBy(() -> processor.process(claim)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(readItem(id).getOnHand()).isEqualTo(15);
            assertThat(readItem(id).isLowStockActive()).isFalse();
            assertThat(movements.get(movement).status()).isEqualTo(MovementStatus.PROCESSING);
            assertThat(movements.get(movement).balanceAfter()).isNull();
            assertThat(alerts.count()).isZero();
            assertThat(notificationJobs()).isZero();

            assertThatThrownBy(() -> itemService.update(id, new ItemRequest("LAP-01", "Laptop", "each", 20L, 30L)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(readItem(id).getReorderLevel()).isEqualTo(10);
            assertThat(readItem(id).isLowStockActive()).isFalse();
            assertThat(alerts.count()).isZero();
        } finally {
            jdbc.execute("alter table background_jobs drop constraint reject_test_alert_job");
        }
    }

    @Test
    void concurrentStockUpdatesRegisterOnlyOneEpisode() throws Exception {
        Long id = item("LAP-01", 9);
        submit(id, MovementType.OUT, 1, null);
        submit(id, MovementType.OUT, 1, null);
        var first = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        var second = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); processor.process(first); return null; });
            var two = executor.submit(() -> { gate.await(10, TimeUnit.SECONDS); processor.process(second); return null; });
            one.get(15, TimeUnit.SECONDS);
            two.get(15, TimeUnit.SECONDS);
        }
        assertThat(readItem(id).getOnHand()).isEqualTo(7);
        assertThat(alerts.count()).isEqualTo(1);
        assertThat(alerts.findAll().getFirst().getOnHand()).isEqualTo(8);
        assertThat(notificationJobs()).isEqualTo(1);
    }

    @Test
    void sendsTheSnapshotOutsideATransactionAndDoesNotResendAnAlreadySentAlert() {
        Long id = item("LAP-01", 15);
        apply(id, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        Long job = jobFor(alert);
        itemService.update(id, new ItemRequest("LAP-02", "Renamed", "each", 11L, 31L));
        LocalDateTime beforeSend = LocalDateTime.now();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.QUEUED);
            assertThat(alerts.findById(alert).orElseThrow().getSentAt()).isNull();
            AlertNotifier.Notification snapshot = call.getArgument(0);
            assertThat(snapshot.sku()).isEqualTo("LAP-01");
            assertThat(snapshot.itemName()).isEqualTo("Laptop");
            assertThat(snapshot.onHand()).isEqualTo(5);
            assertThat(snapshot.reorderLevel()).isEqualTo(10);
            assertThat(snapshot.reorderQty()).isEqualTo(30);
            return null;
        }).when(notifier).send(any());

        worker.runCycle();
        LowStockAlert sent = alerts.findById(alert).orElseThrow();
        assertThat(sent.getStatus()).isEqualTo(AlertStatus.SENT);
        assertThat(sent.getSentAt()).isAfterOrEqualTo(beforeSend.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        assertThat(sent.getLastError()).isNull();
        assertThat(jobStatus(job)).isEqualTo("COMPLETED");

        jobs.saveAndFlush(new BackgroundJob(JobType.SEND_ALERT, alert));
        worker.runCycle();
        verify(notifier, times(1)).send(any());
        assertThat(alerts.findById(alert).orElseThrow().getSentAt()).isEqualTo(sent.getSentAt());
        assertThat(jdbc.queryForObject("select count(*) from background_jobs where type = 'SEND_ALERT' and status = 'COMPLETED'",
                Long.class)).isEqualTo(2);
    }

    @Test
    void smtpFailureBacksOffAndStopsAtTheLimitWithoutReprocessingStock() throws Exception {
        Long id = item("LAP-01", 15);
        Long movement = apply(id, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        Long job = jobFor(alert);
        doThrow(new MailSendException("private-provider-error@example.test")).when(notifier).send(any());
        LocalDateTime firstFailure = LocalDateTime.now();

        worker.runCycle();
        assertThat(jobStatus(job)).isEqualTo("PENDING");
        // Allow for PostgreSQL's microsecond precision at the window boundaries.
        assertThat(availableAt(job)).isBetween(firstFailure.plusSeconds(10).minusNanos(999),
                LocalDateTime.now().plusSeconds(10).plusNanos(999));
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.QUEUED);
        worker.runCycle();
        verify(notifier, times(1)).send(any());

        makeDue(job);
        LocalDateTime secondFailure = LocalDateTime.now();
        worker.runCycle();
        assertThat(availableAt(job)).isBetween(secondFailure.plusSeconds(20).minusNanos(999),
                LocalDateTime.now().plusSeconds(20).plusNanos(999));
        makeDue(job);
        worker.runCycle();

        LowStockAlert failed = alerts.findById(alert).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(AlertStatus.FAILED);
        assertThat(failed.getSentAt()).isNull();
        assertThat(failed.getLastError()).isEqualTo("Email delivery could not be completed");
        assertThat(jobStatus(job)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select attempts from background_jobs where id = ?", Integer.class, job)).isEqualTo(3);
        assertThat(readItem(id).getOnHand()).isEqualTo(5);
        assertThat(movements.get(movement).status()).isEqualTo(MovementStatus.COMPLETED);
        apply(id, MovementType.OUT, 1, null);
        assertThat(alerts.count()).isEqualTo(1);
        assertThat(notificationJobs()).isEqualTo(1);
        mvc.perform(get("/api/alerts").param("status", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lastError").value("Email delivery could not be completed"));
    }

    @Test
    void permanentRejectionFailsWithoutRetry() {
        Long id = item("LAP-01", 15);
        apply(id, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        Long job = jobFor(alert);
        doThrow(new AlertNotifier.PermanentFailure(new IllegalArgumentException("sensitive"))).when(notifier).send(any());

        worker.runCycle();
        worker.runCycle();

        assertThat(jobStatus(job)).isEqualTo("FAILED");
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.FAILED);
        verify(notifier).send(any());
    }

    @Test
    void manualRetryKeepsStockAndHistoryAndOnlyOneConcurrentRequestWins() throws Exception {
        Long item = item("LAP-01", 15);
        apply(item, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        String path = "/api/alerts/" + alert + "/retry";
        mvc.perform(post(path).with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(user("23").roles("STAFF"))).andExpect(status().isForbidden());
        mvc.perform(post(path)).andExpect(status().isConflict());
        mvc.perform(post("/api/alerts/9223372036854775807/retry")).andExpect(status().isNotFound());

        var claim = queue.claimNext(JobType.SEND_ALERT).orElseThrow();
        mvc.perform(post(path)).andExpect(status().isConflict());
        queue.recordPermanentAlertFailure(claim);

        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var admin = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(path).with(user("27").roles("ADMIN"))).andReturn().getResponse().getStatus();
            });
            var manager = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(path).with(user("28").roles("MANAGER"))).andReturn().getResponse().getStatus();
            });
            int adminStatus = admin.get(10, TimeUnit.SECONDS);
            int managerStatus = manager.get(10, TimeUnit.SECONDS);
            assertThat(java.util.List.of(adminStatus, managerStatus)).containsExactlyInAnyOrder(202, 409);
            assertThat(jdbc.queryForObject("select requested_by from background_jobs where type = 'SEND_ALERT' and status = 'PENDING'", String.class))
                    .isEqualTo(adminStatus == 202 ? "27" : "28");
        }
        assertThat(notificationJobs()).isEqualTo(2);
        assertThat(jobStatus(claim.jobId())).isEqualTo("FAILED");
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.QUEUED);

        worker.runCycle();
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.SENT);
        mvc.perform(post(path)).andExpect(status().isConflict());
        verify(notifier).send(any());
        assertThat(readItem(item).getOnHand()).isEqualTo(5);
        assertThat(alerts.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from stock_movements", Long.class)).isEqualTo(1);
    }

    @Test
    void retryRejectsAnActiveJobAndUsesNormalBackoffWhenSmtpFailsAgain() throws Exception {
        Long item = item("LAP-01", 15);
        apply(item, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        String path = "/api/alerts/" + alert + "/retry";
        var claim = queue.claimNext(JobType.SEND_ALERT).orElseThrow();
        jdbc.update("update low_stock_alerts set status = 'FAILED' where id = ?", alert);
        mvc.perform(post(path)).andExpect(status().isConflict());
        // Restore a consistent failed alert/job pair before exercising the retry.
        jdbc.update("update background_jobs set status = 'FAILED', lease_until = null where id = ?", claim.jobId());
        mvc.perform(post(path).with(user("28").roles("MANAGER"))).andExpect(status().isAccepted());
        doThrow(new MailSendException("test outage")).when(notifier).send(any());
        worker.runCycle();
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.QUEUED);
        assertThat(alerts.findById(alert).orElseThrow().getLastError()).isEqualTo("Email delivery could not be completed");
        assertThat(jdbc.queryForObject("select attempts from background_jobs where type = 'SEND_ALERT' and status = 'PENDING'", Integer.class))
                .isEqualTo(1);
        mvc.perform(post(path)).andExpect(status().isConflict());
        assertThat(notificationJobs()).isEqualTo(2);
        assertThat(readItem(item).getOnHand()).isEqualTo(5);
    }

    @Test
    void recoversExpiredAlertLeaseAndRejectsTheOldWorkersResult() {
        Long id = item("LAP-01", 15);
        apply(id, MovementType.OUT, 10, null);
        Long alert = alerts.findAll().getFirst().getId();
        var old = queue.claimNext(JobType.SEND_ALERT).orElseThrow();
        // Simulate a crash after SMTP accepted the email but before StockPilot recorded SENT.
        notifier.send(deliveryTransactions.prepare(old).orElseThrow());
        jdbc.update("update background_jobs set lease_until = timestamp '2000-01-01' where id = ?", old.jobId());
        assertThat(queue.recoverNext(JobType.SEND_ALERT)).isTrue();
        makeDue(old.jobId());
        var current = queue.claimNext(JobType.SEND_ALERT).orElseThrow();

        deliveryTransactions.complete(old);
        queue.recordTechnicalFailure(old);
        assertThat(jobStatus(old.jobId())).isEqualTo("PROCESSING");
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.QUEUED);

        delivery.deliver(current);
        assertThat(alerts.findById(alert).orElseThrow().getStatus()).isEqualTo(AlertStatus.SENT);
        assertThat(jobStatus(current.jobId())).isEqualTo("COMPLETED");
        verify(notifier, times(2)).send(any());
        assertThat(notificationJobs()).isEqualTo(1);
    }

    @Test
    void historyFiltersByItemStatusAndChannelForAuthenticatedAdmin() throws Exception {
        Long first = item("LAP-01", 15);
        Long second = item("LAP-02", 15);
        apply(first, MovementType.OUT, 10, null);
        worker.runCycle();
        apply(second, MovementType.OUT, 10, null);
        jdbc.update("update low_stock_alerts set created_at = timestamp '2000-01-01'");

        mvc.perform(get("/api/alerts").param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("LAP-01"))
                .andExpect(jsonPath("$.content[0].recipient").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get("/api/alerts").param("status", "SENT").param("channel", "EMAIL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("LAP-01"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(get("/api/alerts").param("channel", "SLACK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(get("/api/alerts").param("itemId", second.toString()).param("status", "QUEUED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("LAP-02"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(get("/api/alerts").param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/alerts").param("page", "2147483647")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/alerts").with(anonymous()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    private Long item(String sku, long stock) {
        Long id = items.saveAndFlush(new Item(sku, "Laptop", "each", 10L, 30L)).getId();
        jdbc.update("update items set on_hand = ? where id = ?", stock, id);
        return id;
    }

    private Item readItem(Long id) {
        return items.findById(id).orElseThrow();
    }

    private Long submit(Long id, MovementType type, long amount, AdjustmentDirection direction) {
        return movements.create(new MovementRequest(id, type, amount, direction,
                direction == null ? null : "Inventory count", null), UUID.randomUUID().toString(), "test").movement().id();
    }

    private Long apply(Long id, MovementType type, long amount, AdjustmentDirection direction) {
        Long movement = submit(id, type, amount, direction);
        processor.process(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow());
        return movement;
    }

    private void updateThreshold(Long id, long threshold) throws Exception {
        String request = """
                {"sku":"LAP-01","name":"Laptop","unit":"each","reorderLevel":%d,"reorderQty":30}
                """.formatted(threshold);
        mvc.perform(put("/api/items/{id}", id).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk());
    }

    private long notificationJobs() {
        return jdbc.queryForObject("select count(*) from background_jobs where type = 'SEND_ALERT'", Long.class);
    }

    private Long jobFor(Long alert) {
        return jdbc.queryForObject("select id from background_jobs where type = 'SEND_ALERT' and reference_id = ?", Long.class, alert);
    }

    private String jobStatus(Long job) {
        return jdbc.queryForObject("select status from background_jobs where id = ?", String.class, job);
    }

    private LocalDateTime availableAt(Long job) {
        return jdbc.queryForObject("select available_at from background_jobs where id = ?", LocalDateTime.class, job);
    }

    private void makeDue(Long job) {
        jdbc.update("update background_jobs set available_at = timestamp '2000-01-01' where id = ?", job);
    }
}
