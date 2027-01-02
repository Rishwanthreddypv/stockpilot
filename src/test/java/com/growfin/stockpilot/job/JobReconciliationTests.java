package com.growfin.stockpilot.job;

import com.growfin.stockpilot.alert.AlertChannel;
import com.growfin.stockpilot.alert.AlertDeliveryTransactions;
import com.growfin.stockpilot.alert.AlertSettings;
import com.growfin.stockpilot.alert.AlertStatus;
import com.growfin.stockpilot.alert.LowStockAlert;
import com.growfin.stockpilot.alert.LowStockAlertRepository;
import com.growfin.stockpilot.alert.LowStockAlertService;
import com.growfin.stockpilot.events.StockEvent;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.movement.MovementProcessor;
import com.growfin.stockpilot.movement.MovementStatus;
import com.growfin.stockpilot.movement.StockMovement;
import com.growfin.stockpilot.movement.StockMovementRepository;
import com.growfin.stockpilot.user.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class JobReconciliationTests {

    private static final JobClaim CLAIM = new JobClaim(1L, 2);
    private static final long REFERENCE = 9L;
    private static final String FAILURE = "previous business failure";

    private final BackgroundJobRepository jobs = mock(BackgroundJobRepository.class);
    private final StockMovementRepository movements = mock(StockMovementRepository.class);
    private final LowStockAlertRepository alerts = mock(LowStockAlertRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final MovementJobQueue queue = new MovementJobQueue(jobs, movements, alerts,
            new WorkerSettings(10, 3, 1000, 30000), events);
    private final AlertDeliveryTransactions delivery = new AlertDeliveryTransactions(jobs, alerts, events);

    private enum ReferenceState { MISSING, SUCCEEDED, FAILED }

    @Test
    void aClaimOnlyOwnsTheMatchingJobAndGenerationBeforeItsDeadline() {
        var persistentJob = new BackgroundJob(JobType.PROCESS_MOVEMENT, REFERENCE);
        ReflectionTestUtils.setField(persistentJob, "id", CLAIM.jobId());
        var now = LocalDateTime.of(2026, 12, 1, 8, 0);
        var expiry = now.plusSeconds(10);
        var activeClaim = persistentJob.claimUntil(expiry);
        assertThat(persistentJob.ownsClaim(activeClaim, now)).isTrue();
        assertThat(persistentJob.ownsClaim(new JobClaim(2L, activeClaim.attempt()), now)).isFalse();
        assertThat(persistentJob.ownsClaim(new JobClaim(activeClaim.jobId(), activeClaim.attempt() + 1), now)).isFalse();
        assertThat(persistentJob.ownsClaim(activeClaim, expiry)).isFalse();
        assertThat(persistentJob.ownsClaim(persistentJob.claimUntil(null), now)).isFalse();
    }

    @Test
    void manualRetryRefusesUnsupportedAlertChannelsBeforeQueuing() {
        var alert = mock(LowStockAlert.class);
        when(alert.getChannel()).thenReturn(AlertChannel.SLACK);
        when(alerts.findForUpdate(REFERENCE)).thenReturn(Optional.of(alert));
        var service = new LowStockAlertService(alerts, jobs,
                new AlertSettings("recipient@example.test", "sender@example.test"),
                mock(AppUserRepository.class), events);

        assertThatThrownBy(() -> service.retry(REFERENCE, "admin"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(jobs, events);
    }

    @ParameterizedTest
    @EnumSource(ReferenceState.class)
    void movementRecoveryReconcilesMissingAndTerminalReferences(ReferenceState state) {
        var job = recoverable(JobType.PROCESS_MOVEMENT);
        movement(state);

        assertThat(queue.recoverNext(JobType.PROCESS_MOVEMENT)).isTrue();

        switch (state) {
            case MISSING -> verify(job).fail("Movement record is missing");
            case SUCCEEDED -> verify(job).complete();
            case FAILED -> verify(job).fail(FAILURE);
        }
        verifyNoInteractions(alerts, events);
    }

    @ParameterizedTest
    @EnumSource(ReferenceState.class)
    void emailRecoveryDoesNotRetryMissingOrTerminalAlerts(ReferenceState state) {
        var job = recoverable(JobType.SEND_ALERT);
        alert(state);

        assertThat(queue.recoverNext(JobType.SEND_ALERT)).isTrue();

        verifyAlertResolution(job, state);
        verifyNoInteractions(movements, events);
    }

    @ParameterizedTest
    @EnumSource(ReferenceState.class)
    void deliveryPreparationDoesNotResendMissingOrTerminalAlerts(ReferenceState state) {
        var job = job(JobType.SEND_ALERT);
        when(job.ownsClaim(eq(CLAIM), any())).thenReturn(true);
        alert(state);

        assertThat(delivery.prepare(CLAIM)).isEmpty();

        verifyAlertResolution(job, state);
        verifyNoInteractions(events);
    }

    @Test
    void deliveryPreparationFailsAnUnsupportedChannelWithoutSending() {
        var job = job(JobType.SEND_ALERT);
        when(job.ownsClaim(eq(CLAIM), any())).thenReturn(true);
        var alert = mock(LowStockAlert.class);
        when(alerts.findForUpdate(REFERENCE)).thenReturn(Optional.of(alert));
        when(alert.getChannel()).thenReturn(AlertChannel.SLACK);
        when(alert.getStatus()).thenReturn(AlertStatus.QUEUED, AlertStatus.QUEUED, AlertStatus.FAILED);
        when(alert.getId()).thenReturn(REFERENCE);

        assertThat(delivery.prepare(CLAIM)).isEmpty();

        verify(alert).fail("Notification channel is not supported");
        verify(job).fail("Notification channel is not supported");
        verify(events).publishEvent(argThat((StockEvent event) ->
                event.type() == StockEvent.Type.ALERT_UPDATED && event.id() == REFERENCE));
    }

    @Test
    void ignoresWrongJobTypesAndSupersededPermanentFailureClaims() {
        job(JobType.PROCESS_MOVEMENT);
        queue.recordPermanentAlertFailure(CLAIM);
        assertThat(delivery.prepare(CLAIM)).isEmpty();

        var staleJob = job(JobType.SEND_ALERT);
        queue.recordPermanentAlertFailure(CLAIM);
        verify(staleJob, never()).fail(any());
        verifyNoInteractions(alerts, movements, events);
    }

    @Test
    void processorIgnoresMissingAndWrongTypeJobsAndPreservesArchivedFailures() {
        var items = mock(ItemRepository.class);
        var processor = new MovementProcessor(jobs, movements, items, mock(LowStockAlertService.class), events);
        processor.process(CLAIM);
        job(JobType.SEND_ALERT);
        processor.process(CLAIM);
        verifyNoInteractions(movements, items);

        var orphan = job(JobType.PROCESS_MOVEMENT);
        when(orphan.ownsClaim(eq(CLAIM), any())).thenReturn(true);
        processor.process(CLAIM);
        verify(orphan).fail("Movement record is missing");

        var archived = job(JobType.PROCESS_MOVEMENT);
        when(archived.ownsClaim(eq(CLAIM), any())).thenReturn(true);
        movement(ReferenceState.FAILED);
        processor.process(CLAIM);
        verify(archived).fail(FAILURE);
        verifyNoInteractions(items, events);
    }

    private BackgroundJob job(JobType type) {
        var job = mock(BackgroundJob.class);
        when(job.getType()).thenReturn(type);
        when(job.getReferenceId()).thenReturn(REFERENCE);
        when(jobs.findForUpdate(CLAIM.jobId())).thenReturn(Optional.of(job));
        return job;
    }

    private BackgroundJob recoverable(JobType type) {
        var job = job(type);
        when(jobs.findRecoverable(eq(type.name()), any(), eq(3))).thenReturn(Optional.of(job));
        return job;
    }

    private void movement(ReferenceState state) {
        if (state == ReferenceState.MISSING) {
            return;
        }
        var movement = mock(StockMovement.class);
        when(movements.findForUpdate(REFERENCE)).thenReturn(Optional.of(movement));
        when(movement.getStatus()).thenReturn(
                state == ReferenceState.SUCCEEDED ? MovementStatus.COMPLETED : MovementStatus.FAILED);
        when(movement.getFailureReason()).thenReturn(FAILURE);
    }

    private void alert(ReferenceState state) {
        if (state == ReferenceState.MISSING) {
            return;
        }
        var alert = mock(LowStockAlert.class);
        when(alerts.findForUpdate(REFERENCE)).thenReturn(Optional.of(alert));
        when(alert.getStatus()).thenReturn(state == ReferenceState.SUCCEEDED ? AlertStatus.SENT : AlertStatus.FAILED);
        when(alert.getLastError()).thenReturn(FAILURE);
    }

    private void verifyAlertResolution(BackgroundJob job, ReferenceState state) {
        switch (state) {
            case MISSING -> verify(job).fail("Alert record is missing");
            case SUCCEEDED -> verify(job).complete();
            case FAILED -> verify(job).fail(FAILURE);
        }
    }
}
