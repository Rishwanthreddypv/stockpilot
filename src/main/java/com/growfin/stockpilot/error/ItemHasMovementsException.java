package com.growfin.stockpilot.error;

public class ItemHasMovementsException extends RuntimeException {

    public ItemHasMovementsException() {
        super("Items with movement history cannot be deleted");
    }
}
