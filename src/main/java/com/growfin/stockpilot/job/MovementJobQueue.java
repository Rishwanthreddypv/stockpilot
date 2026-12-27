package com.growfin.stockpilot.job;

import com.growfin.stockpilot.alert.AlertStatus;
import com.growfin.stockpilot.alert.LowStockAlert;
import com.growfin.stockpilot.alert.LowStockAlertRepository;
import com.growfin.stockpilot.movement.MovementStatus;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.growfin.stockpilot.movement.StockMovement;
import com.growfin.stockpilot.movement.StockMovementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class MovementJobQueue {

    private static final String STOCK_FAILURE = "Stock processing could not be completed";
    private static final String DELIVERY_FAILURE = "Email delivery could not be completed";
    private static final String DELIVERY_REJECTED = "Email delivery was rejected";
    private static final String EXPIRED_LEASE = "Worker lease expired before processing finished";

    private final BackgroundJobRepository jobs;
    private final StockMovementRepository movements;
    private final LowStockAlertRepository alerts;
    private final WorkerSettings settings;
    private final ApplicationEventPublisher events;

    public MovementJobQueue(BackgroundJobRepository jobs, StockMovementRepository movements,
                            LowStockAlertRepository alerts, WorkerSettings settings, ApplicationEventPublisher events) {
        this.jobs = jobs;
        this.movements = movements;
        this.alerts = alerts;
        this.settings = settings;
        this.events = events;
    }

    // Commit the claim before processing starts. No items are locked and no SMTP work happens here.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<JobClaim> claimNext(JobType type) {
        return jobs.findClaimable(type.name(), LocalDateTime.now(), settings.maxAttempts()).map(job -> {
            if (type == JobType.PROCESS_MOVEMENT) {
                movements.findForUpdate(job.getReferenceId()).ifPresent(movement -> {
                    var previous = movement.getStatus();
                    movement.markProcessing();
                    if (movement.getStatus() != previous) {
                        events.publishEvent(new StockEvent(StockEvent.Type.MOVEMENT_UPDATED, movement.getId(), movement.getStatus()));
                    }
                });
            }
            return job.claimUntil(LocalDateTime.now().plus(Duration.ofMillis(settings.leaseDurationMs())));
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recoverNext(JobType type) {
        LocalDateTime now = LocalDateTime.now();
        var job = jobs.findRecoverable(type.name(), now, settings.maxAttempts());
        job.ifPresent(recoverable -> retryOrFail(recoverable, now,
                recoverable.isProcessing() ? EXPIRED_LEASE : technicalFailure(type), true));
        return job.isPresent();
    }

    // Any failed processing transaction has ended before the worker calls this method.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordTechnicalFailure(JobClaim claim) {
        jobs.findForUpdate(claim.jobId()).ifPresent(job -> {
            LocalDateTime now = LocalDateTime.now();
            if (job.ownsClaim(claim, now)) {
                retryOrFail(job, now, technicalFailure(job.getType()), true);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPermanentAlertFailure(JobClaim claim) {
        jobs.findForUpdate(claim.jobId()).ifPresent(job -> {
            LocalDateTime now = LocalDateTime.now();
            if (job.getType() == JobType.SEND_ALERT && job.ownsClaim(claim, now)) {
                retryOrFail(job, now, DELIVERY_REJECTED, false);
            }
        });
    }

    private void retryOrFail(BackgroundJob job, LocalDateTime now, String reason, boolean retryable) {
        if (job.getType() == JobType.SEND_ALERT) {
            updateAlert(job, now, reason, retryable);
        } else {
            updateMovement(job, now, reason);
        }
    }

    private void updateMovement(BackgroundJob job, LocalDateTime now, String reason) {
        StockMovement movement = movements.findForUpdate(job.getReferenceId()).orElse(null);
        if (movement == null) {
            job.fail("Movement record is missing");
        } else if (movement.getStatus() == MovementStatus.COMPLETED) {
            job.complete();
        } else if (movement.getStatus() == MovementStatus.FAILED) {
            job.fail(movement.getFailureReason());
        } else if (scheduleRetry(job, now, reason, true)) {
            movement.returnToPending();
            events.publishEvent(new StockEvent(StockEvent.Type.MOVEMENT_UPDATED, movement.getId(), movement.getStatus()));
        } else {
            movement.fail(reason);
            events.publishEvent(new StockEvent(StockEvent.Type.MOVEMENT_UPDATED, movement.getId(), movement.getStatus()));
        }
    }

    private void updateAlert(BackgroundJob job, LocalDateTime now, String reason, boolean retryable) {
        LowStockAlert alert = alerts.findForUpdate(job.getReferenceId()).orElse(null);
        if (alert == null) {
            job.fail("Alert record is missing");
        } else if (alert.getStatus() == AlertStatus.SENT) {
            job.complete();
        } else if (alert.getStatus() == AlertStatus.FAILED) {
            job.fail(alert.getLastError());
        } else if (scheduleRetry(job, now, reason, retryable)) {
            alert.recordRetry(reason);
        } else {
            alert.fail(reason);
            events.publishEvent(new StockEvent(StockEvent.Type.ALERT_UPDATED, alert.getId(), alert.getStatus()));
        }
    }

    // Both kinds of job use the same retry limit and backoff. Only safe summaries are stored.
    private boolean scheduleRetry(BackgroundJob job, LocalDateTime now, String reason, boolean retryable) {
        if (!retryable || job.getAttempts() >= settings.maxAttempts()) {
            job.fail(reason);
            return false;
        }
        job.retryAt(now.plus(Duration.ofMillis(settings.retryDelayMs(job.getAttempts()))), reason);
        return true;
    }

    private String technicalFailure(JobType type) {
        return type == JobType.SEND_ALERT ? DELIVERY_FAILURE : STOCK_FAILURE;
    }
}
