package com.growfin.stockpilot.events;

import java.time.Instant;

public record StockEvent(Type type, Long id, String timestamp, String status) {

    public StockEvent(Type type, Long id) {
        this(type, id, Instant.now().toString(), null);
    }

    public StockEvent(Type type, Long id, Enum<?> status) {
        this(type, id, Instant.now().toString(), status.name());
    }

    // The same names appear in the SSE frame and in its JSON data.
    public enum Type {
        MOVEMENT_UPDATED("movement.updated"),
        STOCK_UPDATED("stock.updated"),
        ALERT_CREATED("alert.created"),
        ALERT_UPDATED("alert.updated");

        private final String eventName;

        Type(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }

        public boolean restricted() {
            return this == ALERT_CREATED || this == ALERT_UPDATED;
        }
    }

    public record Data(Long id, String type, String timestamp, String status) {}
}
