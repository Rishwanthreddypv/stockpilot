package com.growfin.stockpilot.user;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum UserRole {
    ADMIN, STAFF, MANAGER;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static UserRole fromJson(String name) {
        return valueOf(name);
    }
}
