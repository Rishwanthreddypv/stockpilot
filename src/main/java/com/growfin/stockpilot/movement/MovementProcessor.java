
package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.alert.LowStockAlertService;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobClaim;
import com.growfin.stockpilot.job.JobType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class MovementProcessor {

    private final BackgroundJobRepository jobs;
    private final StockMovementRepository movements;
    private final ItemRepository items;
    private final LowStockAlertService alerts;
    private final ApplicationEventPublisher events;

    public MovementProcessor(
            BackgroundJobRepository jobs,
            StockMovementRepository movements,
            ItemRepository items,
            LowStockAlertService alerts,
            ApplicationEventPublisher events) {

        this.jobs = jobs;
        this.movements = movements;
        this.items = items;
        this.alerts = alerts;
        this.events = events;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(JobClaim claim) {

        BackgroundJob job =
                jobs.findForUpdate(claim.jobId()).orElse(null);

        if (job == null
                || job.getType() != JobType.PROCESS_MOVEMENT
                || !job.ownsClaim(claim, LocalDateTime.now())) {
            return;
        }

        StockMovement movement =
                movements.findForUpdate(job.getReferenceId())
                        .orElse(null);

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

        Item item = items.findForMovementUpdate(movement.getId())
                .orElseThrow();

        long balance;

        try {
            balance = StockBalance.calculate(
                    item.getOnHand(),
                    movement.getQuantity(),
                    movement.getType(),
                    movement.getDirection()
            );
        } catch (StockBalance.BusinessFailure failure) {

            movement.fail(failure.getMessage());
            job.fail(failure.getMessage());

            events.publishEvent(
                    new StockEvent(
                            StockEvent.Type.MOVEMENT_UPDATED,
                            movement.getId(),
                            movement.getStatus()
                    )
            );
            return;
        }

        item.applyConfirmedBalance(balance);

        // UPDATED: Pass the movement creator's employee ID.
        alerts.updateEpisode(
                item,
                true,
                movement.getCreatedBy()
        );

        movement.complete(balance);
        job.complete();

        events.publishEvent(
                new StockEvent(
                        StockEvent.Type.MOVEMENT_UPDATED,
                        movement.getId(),
                        movement.getStatus()
                )
        );

        events.publishEvent(
                new StockEvent(
                        StockEvent.Type.STOCK_UPDATED,
                        item.getId()
                )
        );
    }
}
