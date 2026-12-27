package com.growfin.stockpilot.job;

import com.growfin.stockpilot.alert.AlertNotifier;
import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.movement.AdjustmentDirection;
import com.growfin.stockpilot.movement.MovementProcessor;
import com.growfin.stockpilot.movement.MovementRequest;
import com.growfin.stockpilot.movement.MovementService;
import com.growfin.stockpilot.movement.MovementStatus;
import com.growfin.stockpilot.movement.MovementType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"stockpilot.worker.batch-size=3", "stockpilot.worker.initial-retry-delay-ms=10000"})
@AutoConfigureMockMvc
@WithMockUser(roles = "STAFF")
@ActiveProfiles("dev")
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MovementWorkerIntegrationTests {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ItemRepository items;
    @Autowired
    private BackgroundJobRepository jobs;
    @Autowired
    private MovementService movements;
    @Autowired
    private MovementWorker worker;
    @Autowired
    private MovementJobQueue queue;
    @Autowired
    private MovementProcessor processor;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private AlertNotifier notifier;

    private Long itemId;

    @BeforeEach
    void prepareInventory() {
        jdbc.update("delete from background_jobs");
        jdbc.update("delete from low_stock_alerts");
        jdbc.update("delete from stock_movements");
        jdbc.update("delete from items");
        itemId = createItem("LAP-01", 10);
    }

    @ParameterizedTest
    @CsvSource({"IN,,5,15", "OUT,,5,5", "ADJUSTMENT,INCREASE,5,15", "ADJUSTMENT,DECREASE,5,5", "OUT,,10,0"})
    void updatesConfirmedStockAndRecordsBothResults(MovementType type, AdjustmentDirection direction,
                                                    long quantity, long expectedBalance) throws Exception {
        Long movementId = submit(itemId, type, quantity, direction);
        Long jobId = jobFor(movementId);
        assertThat(movements.get(movementId).status()).isEqualTo(MovementStatus.PENDING);
        assertThat(job(jobId).status()).isEqualTo(JobStatus.PENDING);
        assertThat(stock(itemId)).isEqualTo(10);

        worker.runCycle();

        assertThat(stock(itemId)).isEqualTo(expectedBalance);
        assertCompleted(movementId, expectedBalance);
        assertThat(job(jobId).status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(job(jobId).attempts()).isEqualTo(1);
        assertThat(job(jobId).leaseUntil()).isNull();
        mvc.perform(get("/api/movements/{id}", movementId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.balanceAfter").value((int) expectedBalance))
                .andExpect(jsonPath("$.processedAt").isNotEmpty());
    }

    @ParameterizedTest
    @CsvSource({"OUT,", "ADJUSTMENT,DECREASE"})
    void rejectsInsufficientStockWithoutRetry(MovementType type, AdjustmentDirection direction) throws Exception {
        Long movementId = submit(itemId, type, 11, direction);
        Long jobId = jobFor(movementId);

        worker.runCycle();
        worker.runCycle();

        assertFailed(movementId, "Insufficient confirmed stock");
        assertThat(stock(itemId)).isEqualTo(10);
        assertThat(job(jobId).status()).isEqualTo(JobStatus.FAILED);
        assertThat(job(jobId).attempts()).isEqualTo(1);
        assertThat(job(jobId).lastError()).contains("Insufficient confirmed stock");
        mvc.perform(get("/api/movements/{id}", movementId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.balanceAfter").doesNotExist())
                .andExpect(jsonPath("$.failureReason").isNotEmpty());
    }

    @Test
    void overflowIsTerminalAndLeavesTheBalanceIntact() {
        jdbc.update("update items set on_hand = ? where id = ?", Long.MAX_VALUE, itemId);
        Long movementId = submit(itemId, MovementType.IN, 1, null);

        worker.runCycle();

        assertFailed(movementId, "maximum stock balance");
        assertThat(stock(itemId)).isEqualTo(Long.MAX_VALUE);
        assertThat(job(jobFor(movementId)).status()).isEqualTo(JobStatus.FAILED);
        assertThat(job(jobFor(movementId)).attempts()).isEqualTo(1);
    }

    @Test
    void usesConfiguredBatchSizeAndKeepsAutomaticPollingOffInTests() {
        assertThat(context.getBeansOfType(MovementSchedule.class)).isEmpty();
        for (int i = 0; i < 4; i++) {
            submit(itemId, MovementType.IN, 1, null);
        }

        worker.runCycle();

        assertThat(stock(itemId)).isEqualTo(13);
        assertThat(jdbc.queryForObject("select count(*) from background_jobs where status = 'PENDING'", Long.class))
                .isEqualTo(1);
        worker.runCycle();
        assertThat(stock(itemId)).isEqualTo(14);
    }

    @Test
    void claimsOnlyDueMovementJobsInAvailableTimeAndIdOrder() {
        Long first = jobFor(submit(itemId, MovementType.IN, 1, null));
        Long second = jobFor(submit(itemId, MovementType.IN, 1, null));
        Long older = jobFor(submit(itemId, MovementType.IN, 1, null));
        Long future = jobFor(submit(itemId, MovementType.IN, 1, null));
        jobs.saveAndFlush(new BackgroundJob(JobType.SEND_ALERT, first));
        jdbc.update("update background_jobs set available_at = timestamp '2000-01-02' where id in (?, ?)", first, second);
        jdbc.update("update background_jobs set available_at = timestamp '2000-01-01' where id = ?", older);
        jdbc.update("update background_jobs set available_at = timestamp '2099-01-01' where id = ?", future);

        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().jobId()).isEqualTo(older);
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().jobId()).isEqualTo(first);
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().jobId()).isEqualTo(second);
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT)).isEmpty();
        assertThat(job(future).attempts()).isZero();
        assertThat(jdbc.queryForObject("select status from background_jobs where type = 'SEND_ALERT'", String.class))
                .isEqualTo("PENDING");
    }

    @Test
    void concurrentClaimsChooseOneOwnerForOneJob() throws Exception {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        Long jobId = jobFor(movementId);

        var claims = concurrently(() -> queue.claimNext(JobType.PROCESS_MOVEMENT),
                () -> queue.claimNext(JobType.PROCESS_MOVEMENT));

        assertThat(claims).anyMatch(claim -> claim.isEmpty());
        assertThat(claims.stream().flatMap(java.util.Optional::stream).toList())
                .containsExactly(new JobClaim(jobId, 1));
        assertThat(movements.get(movementId).status()).isEqualTo(MovementStatus.PROCESSING);
        assertThat(job(jobId).leaseUntil()).isAfter(LocalDateTime.now());
    }

    @Test
    void skipsAJobRowHeldByAnotherTransaction() throws Exception {
        Long locked = jobFor(submit(itemId, MovementType.IN, 1, null));
        Long free = jobFor(submit(itemId, MovementType.IN, 1, null));

        whileHoldingRowLock("select id from background_jobs where id = ? for update", locked,
                () -> assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().jobId()).isEqualTo(free));

        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().jobId()).isEqualTo(locked);
    }

    @Test
    void simultaneousProcessingAndDuplicateJobApplyMovementOnlyOnce() throws Exception {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        JobClaim claim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        concurrently(() -> process(claim), () -> process(claim));
        var originalResult = movements.get(movementId);

        jobs.saveAndFlush(new BackgroundJob(JobType.PROCESS_MOVEMENT, movementId));
        worker.runCycle();

        assertThat(stock(itemId)).isEqualTo(15);
        assertThat(movements.get(movementId)).isEqualTo(originalResult);
        assertThat(jdbc.queryForObject("select count(*) from background_jobs where type = 'PROCESS_MOVEMENT' and status = 'COMPLETED'", Long.class))
                .isEqualTo(2);
    }

    @Test
    void simultaneousInMovementsDoNotLoseAnUpdate() throws Exception {
        Long first = submit(itemId, MovementType.IN, 5, null);
        Long second = submit(itemId, MovementType.IN, 5, null);
        JobClaim firstClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        JobClaim secondClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();

        concurrently(() -> process(firstClaim), () -> process(secondClaim));

        assertThat(stock(itemId)).isEqualTo(20);
        assertThat(List.of(movements.get(first).balanceAfter(), movements.get(second).balanceAfter()))
                .containsExactlyInAnyOrder(15L, 20L);
        assertThat(job(firstClaim.jobId()).status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(job(secondClaim.jobId()).status()).isEqualTo(JobStatus.COMPLETED);
    }

    @Test
    void simultaneousOutMovementsCannotOversell() throws Exception {
        Long first = submit(itemId, MovementType.OUT, 7, null);
        Long second = submit(itemId, MovementType.OUT, 7, null);
        JobClaim firstClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        JobClaim secondClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();

        concurrently(() -> process(firstClaim), () -> process(secondClaim));

        assertThat(stock(itemId)).isEqualTo(3);
        assertThat(List.of(movements.get(first).status(), movements.get(second).status()))
                .containsExactlyInAnyOrder(MovementStatus.COMPLETED, MovementStatus.FAILED);
        Long failed = movements.get(first).status() == MovementStatus.FAILED ? first : second;
        assertFailed(failed, "Insufficient confirmed stock");
        assertCompleted(failed.equals(first) ? second : first, 3);
    }

    @Test
    void lockedItemDoesNotBlockAnUnrelatedItem() throws Exception {
        Long other = createItem("OTHER", 4);
        Long first = submit(itemId, MovementType.IN, 5, null);
        Long second = submit(other, MovementType.IN, 2, null);
        JobClaim firstClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        JobClaim secondClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();

        whileHoldingRowLock("select id from items where id = ? for update", itemId,
                () -> processor.process(secondClaim));

        assertCompleted(second, 6);
        assertThat(stock(itemId)).isEqualTo(10);
        processor.process(firstClaim);
        assertCompleted(first, 15);
    }

    @Test
    void retriesTechnicalFailuresWithIncreasingDelaysThenStopsAtTheLimit() {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        Long jobId = jobFor(movementId);
        JobClaim first = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        LocalDateTime firstFailure = LocalDateTime.now();
        queue.recordTechnicalFailure(first);
        // The database stores microseconds, whereas the JVM clock can report nanoseconds.
        assertThat(job(jobId).availableAt()).isBetween(firstFailure.plusSeconds(10).minusNanos(999),
                LocalDateTime.now().plusSeconds(10).plusNanos(999));
        assertThat(job(jobId).status()).isEqualTo(JobStatus.PENDING);
        assertThat(job(jobId).lastError()).contains("could not be completed");
        assertThat(movements.get(movementId).status()).isEqualTo(MovementStatus.PENDING);
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT)).isEmpty();

        makeDue(jobId);
        JobClaim second = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        LocalDateTime secondFailure = LocalDateTime.now();
        queue.recordTechnicalFailure(second);
        assertThat(job(jobId).availableAt()).isBetween(secondFailure.plusSeconds(20).minusNanos(999),
                LocalDateTime.now().plusSeconds(20).plusNanos(999));

        makeDue(jobId);
        queue.recordTechnicalFailure(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow());
        worker.runCycle();

        assertFailed(movementId, "could not be completed");
        assertThat(job(jobId).status()).isEqualTo(JobStatus.FAILED);
        assertThat(job(jobId).attempts()).isEqualTo(3);
        assertThat(stock(itemId)).isEqualTo(10);
    }

    @Test
    void expiredLeaseCanRecoverButStaleClaimCannotWrite() {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        JobClaim oldClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        Long jobId = oldClaim.jobId();
        assertThat(queue.recoverNext(JobType.PROCESS_MOVEMENT)).isFalse();
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT)).isEmpty();
        assertThat(job(jobId).status()).isEqualTo(JobStatus.PROCESSING);

        expire(jobId);
        processor.process(oldClaim);
        assertThat(stock(itemId)).isEqualTo(10);
        assertThat(queue.recoverNext(JobType.PROCESS_MOVEMENT)).isTrue();
        assertThat(job(jobId).status()).isEqualTo(JobStatus.PENDING);
        assertThat(job(jobId).lastError()).contains("lease expired");
        assertThat(job(jobId).attempts()).isEqualTo(1);
        assertThat(job(jobId).leaseUntil()).isNull();
        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT)).isEmpty();

        makeDue(jobId);
        JobClaim newClaim = queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow();
        assertThat(newClaim.attempt()).isEqualTo(oldClaim.attempt() + 1);
        processor.process(oldClaim);
        queue.recordTechnicalFailure(oldClaim);
        assertThat(stock(itemId)).isEqualTo(10);
        assertThat(job(jobId).status()).isEqualTo(JobStatus.PROCESSING);
        assertThat(job(jobId).attempts()).isEqualTo(2);

        processor.process(newClaim);
        processor.process(oldClaim);
        queue.recordTechnicalFailure(oldClaim);
        assertCompleted(movementId, 15);
        assertThat(stock(itemId)).isEqualTo(15);
        assertThat(job(jobId).status()).isEqualTo(JobStatus.COMPLETED);
    }

    @Test
    void repeatedCrashesCannotExceedTheAttemptLimit() {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        Long jobId = jobFor(movementId);

        for (int attempt = 1; attempt <= 3; attempt++) {
            assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT).orElseThrow().attempt()).isEqualTo(attempt);
            expire(jobId);
            assertThat(queue.recoverNext(JobType.PROCESS_MOVEMENT)).isTrue();
            makeDue(jobId);
        }

        assertThat(queue.claimNext(JobType.PROCESS_MOVEMENT)).isEmpty();
        assertFailed(movementId, "lease expired");
        assertThat(job(jobId).status()).isEqualTo(JobStatus.FAILED);
        assertThat(job(jobId).attempts()).isEqualTo(3);
        assertThat(stock(itemId)).isEqualTo(10);
    }

    @Test
    void commitTimeDatabaseFailureRollsBackStockAndRetriesInAnotherTransaction() {
        Long movementId = submit(itemId, MovementType.IN, 5, null);
        Long jobId = jobFor(movementId);
        // A deferred trigger rejects the commit after PostgreSQL has received all three updates.
        jdbc.execute("""
                create function test_reject_completion() returns trigger language plpgsql as $$
                begin
                    if new.status = 'COMPLETED' then
                        raise exception 'test technical failure' using errcode = '40001';
                    end if;
                    return new;
                end;
                $$
                """);
        try {
            jdbc.execute("""
                    create constraint trigger test_reject_completion after update on background_jobs
                    deferrable initially deferred for each row execute function test_reject_completion()
                    """);
            worker.runCycle();
            assertThat(stock(itemId)).isEqualTo(10);
            assertThat(movements.get(movementId).status()).isEqualTo(MovementStatus.PENDING);
            assertThat(movements.get(movementId).balanceAfter()).isNull();
            assertThat(movements.get(movementId).processedAt()).isNull();
            assertThat(job(jobId).status()).isEqualTo(JobStatus.PENDING);
            assertThat(job(jobId).attempts()).isEqualTo(1);
            assertThat(job(jobId).lastError()).isEqualTo("Stock processing could not be completed");
        } finally {
            jdbc.execute("drop trigger if exists test_reject_completion on background_jobs");
            jdbc.execute("drop function test_reject_completion()");
        }

        makeDue(jobId);
        worker.runCycle();

        assertCompleted(movementId, 15);
        assertThat(stock(itemId)).isEqualTo(15);
        assertThat(job(jobId).attempts()).isEqualTo(2);
    }

    private Long createItem(String sku, long initialStock) {
        Long id = items.saveAndFlush(new Item(sku, "Item", "each", 5L, 10L)).getId();
        jdbc.update("update items set on_hand = ? where id = ?", initialStock, id);
        return id;
    }

    private Long submit(Long id, MovementType type, long quantity, AdjustmentDirection direction) {
        String reason = type == MovementType.ADJUSTMENT ? "Physical count" : null;
        return movements.create(new MovementRequest(id, type, quantity, direction, reason, null),
                UUID.randomUUID().toString(), "worker-test").movement().id();
    }

    private Long jobFor(Long movementId) {
        return jdbc.queryForObject("select id from background_jobs where type = 'PROCESS_MOVEMENT' and reference_id = ?",
                Long.class, movementId);
    }

    private JobState job(Long jobId) {
        return jdbc.queryForObject("select * from background_jobs where id = ?", (row, index) ->
                new JobState(JobStatus.valueOf(row.getString("status")), row.getInt("attempts"),
                        row.getObject("available_at", LocalDateTime.class), row.getObject("lease_until", LocalDateTime.class),
                        row.getString("last_error")), jobId);
    }

    private long stock(Long id) {
        return items.findById(id).orElseThrow().getOnHand();
    }

    private void assertCompleted(Long movementId, long expectedBalance) {
        var movement = movements.get(movementId);
        assertThat(movement.status()).isEqualTo(MovementStatus.COMPLETED);
        assertThat(movement.balanceAfter()).isEqualTo(expectedBalance);
        assertThat(movement.processedAt()).isNotNull();
        assertThat(movement.failureReason()).isNull();
    }

    private void assertFailed(Long movementId, String message) {
        var movement = movements.get(movementId);
        assertThat(movement.status()).isEqualTo(MovementStatus.FAILED);
        assertThat(movement.failureReason()).contains(message);
        assertThat(movement.balanceAfter()).isNull();
        assertThat(movement.processedAt()).isNotNull();
    }

    private void makeDue(Long jobId) {
        jdbc.update("update background_jobs set available_at = timestamp '2000-01-01' where id = ?", jobId);
    }

    private void expire(Long jobId) {
        jdbc.update("update background_jobs set lease_until = timestamp '2000-01-01' where id = ?", jobId);
    }

    private JobClaim process(JobClaim claim) {
        processor.process(claim);
        return claim;
    }

    private <T> List<T> concurrently(Callable<T> first, Callable<T> second) throws Exception {
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return first.call();
            });
            var two = executor.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return second.call();
            });
            try {
                return List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
            } finally {
                one.cancel(true);
                two.cancel(true);
            }
        }
    }

    private void whileHoldingRowLock(String lockSql, Long id, Runnable otherWorker) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
                jdbc.queryForObject(lockSql, Long.class, id);
                var other = executor.submit(otherWorker);
                try {
                    other.get(10, TimeUnit.SECONDS);
                } catch (Exception failure) {
                    throw new AssertionError("An unrelated worker should complete while the row remains locked", failure);
                }
            });
        }
    }

    private record JobState(JobStatus status, int attempts, LocalDateTime availableAt,
                            LocalDateTime leaseUntil, String lastError) {
    }
}
