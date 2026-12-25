package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobClaim;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class MovementProcessor {

    private final BackgroundJobRepository jobs;
    private final StockMovementRepository movements;
    private final ItemRepository items;

    public MovementProcessor(BackgroundJobRepository jobs, StockMovementRepository movements, ItemRepository items) {
        this.jobs = jobs;
        this.movements = movements;
        this.items = items;
    }

    // Commit the stock, movement result and job result together. An exception rolls all three back.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(JobClaim claim) {
        BackgroundJob job = jobs.findForUpdate(claim.jobId()).orElse(null);
        // Check the lease after acquiring the job lock. Recovery skips the row until this transaction finishes.
        if (job == null || !job.ownsClaim(claim, LocalDateTime.now())) {
            return;
        }

        StockMovement movement = movements.findForUpdate(job.getReferenceId()).orElse(null);
        if (movement == null) {
            job.fail("Movement record is missing");
            return;
        }
        if (movement.getStatus() == MovementStatus.COMPLETED) {
            job.complete();
            return;
        }
        if (movement.getStatus() == MovementStatus.FAILED) {
            job.fail(movement.getFailureReason());
            return;
        }

        // Pessimistic locking makes the next worker wait and read the balance after this transaction commits.
        Item item = items.findForMovementUpdate(movement.getId()).orElseThrow();
        long balance;
        try {
            balance = StockBalance.calculate(item.getOnHand(), movement.getQuantity(),
                    movement.getType(), movement.getDirection());
        } catch (StockBalance.BusinessFailure failure) {
            // A valid database transaction can record this business result immediately. Retrying won't fix it.
            movement.fail(failure.getMessage());
            job.fail(failure.getMessage());
            return;
        }

        item.applyConfirmedBalance(balance);
        movement.complete(balance);
        job.complete();
    }
}
