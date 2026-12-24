package com.growfin.stockpilot.movement;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum MovementType {
    IN, OUT, ADJUSTMENT;


    @JsonCreator(mode = JsonCreator.Mode.DELEGATING) //JSON to java objects
    public static MovementType fromJson(String name) {
        return valueOf(name);
    }
}
