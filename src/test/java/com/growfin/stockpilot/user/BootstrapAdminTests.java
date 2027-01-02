package com.growfin.stockpilot.user;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BootstrapAdminTests {

    @Test
    void missingInitialCredentialsFailBeforeTouchingTheDatabase() {
        var users = mock(AppUserRepository.class);
        var passwords = mock(PasswordEncoder.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var bootstrap = new BootstrapAdmin(users, passwords, factory.getValidator(), "", "", "");
            assertThatThrownBy(() -> bootstrap.run(new DefaultApplicationArguments()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("bootstrap requires");
        }
        verifyNoInteractions(users, passwords);
    }

    @Test
    void rejectsAPasswordOverTheBcryptByteLimitBeforeLockingAccounts() {
        var users = mock(AppUserRepository.class);
        var passwords = mock(PasswordEncoder.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var bootstrap = new BootstrapAdmin(users, passwords, factory.getValidator(),
                    "Seed admin", "admin@example.test", "é".repeat(37));
            assertThatThrownBy(() -> bootstrap.run(new DefaultApplicationArguments()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("bootstrap requires");
        }
        verifyNoInteractions(users, passwords);
    }

    @Test
    void doesNotReuseAnEmailBelongingToAnExistingAccount() {
        var users = mock(AppUserRepository.class);
        var passwords = mock(PasswordEncoder.class);
        when(users.existsByEmail("admin@example.test")).thenReturn(true);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var bootstrap = new BootstrapAdmin(users, passwords, factory.getValidator(),
                    "Seed admin", "admin@example.test", "test-password-123");
            assertThatThrownBy(() -> bootstrap.run(new DefaultApplicationArguments()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("email is already in use");
        }
        verifyNoInteractions(passwords);
    }
}
