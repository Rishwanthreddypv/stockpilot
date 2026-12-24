package com.growfin.stockpilot.error;

public class MovementNotFoundException extends RuntimeException {

    public MovementNotFoundException(Long id) {
        super("Movement " + id + " was not found");
    }
}
