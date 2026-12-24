package com.growfin.stockpilot.error;

// Carries the field name for rules that depend on more than one request value.
public class InvalidMovementRequestException extends RuntimeException {

    private final String field;

    public InvalidMovementRequestException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
