package com.growfin.stockpilot.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull UserRole role,
        @NotNull Boolean enabled
) {
    public UpdateUserRequest {
        email = UserEmail.normalize(email);
    }
}
