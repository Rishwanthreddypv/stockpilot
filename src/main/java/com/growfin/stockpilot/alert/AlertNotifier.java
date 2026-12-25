package com.growfin.stockpilot.alert;

import java.time.LocalDateTime;

// Delivery code receives a snapshot and can be replaced without changing inventory or job transactions.
public interface AlertNotifier {

    void send(Notification notification);

    record Notification(String recipient, String itemName, String sku, long onHand, long reorderLevel,
                        long reorderQty, LocalDateTime createdAt) {
    }

    class PermanentFailure extends RuntimeException {
        public PermanentFailure(Throwable cause) {
            super(cause);
        }
    }
}
