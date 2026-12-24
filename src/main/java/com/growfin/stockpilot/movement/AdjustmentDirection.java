package com.growfin.stockpilot.movement;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum AdjustmentDirection {
    INCREASE, DECREASE;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static AdjustmentDirection fromJson(String name) {
        return valueOf(name);
    }
}
