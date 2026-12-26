package com.growfin.stockpilot.user;

import java.time.LocalDateTime;

public record UserResponse(Long id, String name, String email, UserRole role, boolean enabled,
                           LocalDateTime createdAt, LocalDateTime updatedAt) {
}
