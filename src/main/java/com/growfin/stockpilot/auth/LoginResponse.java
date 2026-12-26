package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.user.UserRole;

public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserRole role) {
    @Override
    public String toString() {
        return "LoginResponse[token omitted]";
    }
}
