package com.growfin.stockpilot.job;

import com.growfin.stockpilot.alert.AlertDeliveryService;
import com.growfin.stockpilot.movement.MovementProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MovementWorker {

    private static final Logger log = LoggerFactory.getLogger(MovementWorker.class);

    private final MovementJobQueue queue;
    private final MovementProcessor processor;
    private final AlertDeliveryService delivery;
    private final WorkerSettings settings;

    public MovementWorker(MovementJobQueue queue, MovementProcessor processor, AlertDeliveryService delivery,
                          WorkerSettings settings) {
        this.queue = queue;
        this.processor = processor;
        this.delivery = delivery;
        this.settings = settings;
    }

    // Each kind of job gets a bounded batch. A notification failure never reruns a stock movement.
    public void runCycle() {
        runBatch(JobType.PROCESS_MOVEMENT);
        runBatch(JobType.SEND_ALERT);
    }

    private void runBatch(JobType type) {
        for (int i = 0; i < settings.batchSize(); i++) {
            if (!queue.recoverNext(type)) {
                break;
            }
        }
        for (int i = 0; i < settings.batchSize(); i++) {
            // Claim one at a time so a lease isn't ticking while earlier jobs in the batch run.
            var claim = queue.claimNext(type);
            if (claim.isEmpty()) {
                break;
            }
            processClaim(type, claim.get());
        }
    }

    private void processClaim(JobType type, JobClaim claim) {
        try {
            if (type == JobType.PROCESS_MOVEMENT) {
                processor.process(claim);
            } else {
                delivery.deliver(claim);
            }
        } catch (RuntimeException failure) {
            // Provider errors can contain addresses or connection details. Log only their class and the job ID.
            log.warn("{} job {} failed on attempt {} ({})", type, claim.jobId(), claim.attempt(),
                    failure.getClass().getSimpleName());
            try {
                queue.recordTechnicalFailure(claim);
            } catch (RuntimeException retryFailure) {
                // If PostgreSQL is unavailable here too, a later poll can recover the expired lease.
                log.warn("Could not record failure for {} job {} ({})", type, claim.jobId(),
                        retryFailure.getClass().getSimpleName());
            }
        }
    }
}
