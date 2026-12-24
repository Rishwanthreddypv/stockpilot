package com.growfin.stockpilot.error;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("Idempotency-Key was already used for a different movement request");
    }
}
