package com.growfin.stockpilot.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 12, max = 72) String password,
        @NotNull UserRole role
) {
    public CreateUserRequest {
        email = UserEmail.normalize(email);
    }

    @Override
    public String toString() {
        return "CreateUserRequest[credentials omitted]";
    }
}
