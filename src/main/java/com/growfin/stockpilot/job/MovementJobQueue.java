package com.growfin.stockpilot.job;

import com.growfin.stockpilot.movement.MovementStatus;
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

    private static final String TECHNICAL_FAILURE = "Stock processing could not be completed";
    private static final String EXPIRED_LEASE = "Worker lease expired before processing finished";

    private final BackgroundJobRepository jobs;
    private final StockMovementRepository movements;
    private final WorkerSettings settings;

    public MovementJobQueue(BackgroundJobRepository jobs, StockMovementRepository movements, WorkerSettings settings) {
        this.jobs = jobs;
        this.movements = movements;
        this.settings = settings;
    }

    // Commit the claim before processing starts. This transaction records ownership and never locks an item.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<JobClaim> claimNext() {
        return jobs.findClaimable(LocalDateTime.now(), settings.maxAttempts()).map(job -> {
            movements.findForUpdate(job.getReferenceId()).ifPresent(StockMovement::markProcessing);
            return job.claimUntil(LocalDateTime.now().plus(Duration.ofMillis(settings.leaseDurationMs())));
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recoverNext() {
        LocalDateTime now = LocalDateTime.now();
        var job = jobs.findRecoverable(now, settings.maxAttempts());
        job.ifPresent(recoverable -> retryOrFail(recoverable, now,
                recoverable.isProcessing() ? EXPIRED_LEASE : TECHNICAL_FAILURE));
        return job.isPresent();
    }

    // The worker calls this only after the processing transaction has rolled back.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordTechnicalFailure(JobClaim claim) {
        jobs.findForUpdate(claim.jobId()).ifPresent(job -> {
            LocalDateTime now = LocalDateTime.now();
            if (job.ownsClaim(claim, now)) {
                retryOrFail(job, now, TECHNICAL_FAILURE);
            }
        });
    }

    private void retryOrFail(BackgroundJob job, LocalDateTime now, String reason) {
        StockMovement movement = movements.findForUpdate(job.getReferenceId()).orElse(null);
        if (movement == null) {
            job.fail("Movement record is missing");
        } else if (movement.getStatus() == MovementStatus.COMPLETED) {
            job.complete();
        } else if (movement.getStatus() == MovementStatus.FAILED) {
            job.fail(movement.getFailureReason());
        } else if (job.getAttempts() >= settings.maxAttempts()) {
            movement.fail(reason);
            job.fail(reason);
        } else {
            // Retry metadata is committed with the PENDING movement state. A later poll picks it up when due.
            movement.returnToPending();
            job.retryAt(now.plus(Duration.ofMillis(settings.retryDelayMs(job.getAttempts()))), reason);
        }
    }
}
