package com.growfin.stockpilot.error;

// Signals that no item exists for the requested ID. The global handler turns it into a 404 response.
public class ItemNotFoundException extends RuntimeException {

    public ItemNotFoundException(Long id) {
        super("Item " + id + " was not found");
    }
}
