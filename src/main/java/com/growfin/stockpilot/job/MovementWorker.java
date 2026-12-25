package com.growfin.stockpilot.job;

import com.growfin.stockpilot.movement.MovementProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MovementWorker {

    private static final Logger log = LoggerFactory.getLogger(MovementWorker.class);

    private final MovementJobQueue queue;
    private final MovementProcessor processor;
    private final WorkerSettings settings;

    public MovementWorker(MovementJobQueue queue, MovementProcessor processor, WorkerSettings settings) {
        this.queue = queue;
        this.processor = processor;
        this.settings = settings;
    }

    // The cycle has no transaction of its own. Each service call commits or rolls back separately.
    public void runCycle() {
        for (int i = 0; i < settings.batchSize(); i++) {
            if (!queue.recoverNext()) {
                break;
            }
        }
        for (int i = 0; i < settings.batchSize(); i++) {
            // Claim one at a time so a lease isn't ticking while earlier jobs in the batch run.
            var claim = queue.claimNext();
            if (claim.isEmpty()) {
                break;
            }
            processClaim(claim.get());
        }
    }

    private void processClaim(JobClaim claim) {
        try {
            processor.process(claim);
        } catch (RuntimeException failure) {
            log.warn("Stock movement job {} failed on attempt {}", claim.jobId(), claim.attempt(), failure);
            // The failed transaction has ended. Save the retry in a new transaction.
            try {
                queue.recordTechnicalFailure(claim);
            } catch (RuntimeException retryFailure) {
                // If PostgreSQL is unavailable here too, the lease gives another poll a way to recover the job.
                log.warn("Could not record failure for movement job {}", claim.jobId(), retryFailure);
            }
        }
    }
}
