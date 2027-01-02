
package com.growfin.stockpilot.alert;

import java.time.LocalDateTime;

public interface AlertNotifier {

    void send(Notification notification);

    record Notification(
            String recipient,
            String itemName,
            String sku,
            long onHand,
            long reorderLevel,
            long reorderQty,
            LocalDateTime createdAt,
            String initiatorEmail
    ) {

        // Compatibility constructor for existing tests.
        public Notification(
                String recipient,
                String itemName,
                String sku,
                long onHand,
                long reorderLevel,
                long reorderQty,
                LocalDateTime createdAt) {

            this(
                    recipient,
                    itemName,
                    sku,
                    onHand,
                    reorderLevel,
                    reorderQty,
                    createdAt,
                    null
            );
        }
    }

    class PermanentFailure extends RuntimeException {

        public PermanentFailure(Throwable cause) {
            super(cause);
        }
    }
}
