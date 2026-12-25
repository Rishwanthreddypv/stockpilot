package com.growfin.stockpilot.alert;

import com.growfin.stockpilot.job.JobClaim;
import com.growfin.stockpilot.job.MovementJobQueue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertDeliveryService {

    private final AlertDeliveryTransactions delivery;
    private final AlertNotifier notifier;
    private final MovementJobQueue queue;

    public AlertDeliveryService(AlertDeliveryTransactions delivery, AlertNotifier notifier, MovementJobQueue queue) {
        this.delivery = delivery;
        this.notifier = notifier;
        this.queue = queue;
    }

    // Preparing and completing use separate transactions. No database locks are held during SMTP.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void deliver(JobClaim claim) {
        var notification = delivery.prepare(claim);
        if (notification.isEmpty()) {
            return;
        }
        try {
            notifier.send(notification.get());
        } catch (AlertNotifier.PermanentFailure failure) {
            queue.recordPermanentAlertFailure(claim);
            return;
        }
        // If the process stops between SMTP acceptance and this update, recovery can send the message again.
        delivery.complete(claim);
    }
}
