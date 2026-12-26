package com.growfin.stockpilot.error;

public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException() {
        super("Email is already in use");
    }
}
