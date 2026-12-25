package com.growfin.stockpilot.error;

public class ItemHasAlertsException extends RuntimeException {

    public ItemHasAlertsException() {
        super("Items with alert history cannot be deleted");
    }
}
