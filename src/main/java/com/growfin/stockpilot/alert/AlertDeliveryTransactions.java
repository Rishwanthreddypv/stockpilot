package com.growfin.stockpilot.alert;

import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobClaim;
import com.growfin.stockpilot.job.JobType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class AlertDeliveryTransactions {

    private final BackgroundJobRepository jobs;
    private final LowStockAlertRepository alerts;
    private final ApplicationEventPublisher events;

    public AlertDeliveryTransactions(BackgroundJobRepository jobs, LowStockAlertRepository alerts,
                                     ApplicationEventPublisher events) {
        this.jobs = jobs;
        this.alerts = alerts;
        this.events = events;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<AlertNotifier.Notification> prepare(JobClaim claim) {
        return findOwnedJob(claim).flatMap(this::findQueuedAlert).map(LowStockAlert::notification);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(JobClaim claim) {
        // Recheck ownership after SMTP. Recovery may have issued another claim while the send was in progress.
        findOwnedJob(claim).ifPresent(job -> findQueuedAlert(job).ifPresent(alert -> {
            alert.markSent();
            job.complete();
            events.publishEvent(new StockEvent(StockEvent.Type.ALERT_UPDATED, alert.getId(), alert.getStatus()));
        }));
    }

    private Optional<BackgroundJob> findOwnedJob(JobClaim claim) {
        return jobs.findForUpdate(claim.jobId())
                .filter(job -> job.getType() == JobType.SEND_ALERT && job.ownsClaim(claim, LocalDateTime.now()));
    }

    private Optional<LowStockAlert> findQueuedAlert(BackgroundJob job) {
        LowStockAlert alert = alerts.findForUpdate(job.getReferenceId()).orElse(null);
        if (alert == null) {
            job.fail("Alert record is missing");
        } else if (alert.getStatus() == AlertStatus.SENT) {
            job.complete();
        } else if (alert.getStatus() == AlertStatus.FAILED) {
            job.fail(alert.getLastError());
        } else if (alert.getChannel() != AlertChannel.EMAIL) {
            String reason = "Notification channel is not supported";
            alert.fail(reason);
            job.fail(reason);
            events.publishEvent(new StockEvent(StockEvent.Type.ALERT_UPDATED, alert.getId(), alert.getStatus()));
        } else {
            return Optional.of(alert);
        }
        return Optional.empty();
    }
}
