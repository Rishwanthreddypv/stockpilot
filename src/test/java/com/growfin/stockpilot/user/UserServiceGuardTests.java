package com.growfin.stockpilot.user;

import com.growfin.stockpilot.error.DuplicateEmailException;
import com.growfin.stockpilot.error.InvalidUserRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class UserServiceGuardTests {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final UserService service = new UserService(users, passwords);

    @Test
    void rejectsUnencodablePasswordsAndOverflowingPaginationBeforeRepositoryCalls() {
        var request = new CreateUserRequest("New user", "user@example.test", "é".repeat(37), UserRole.STAFF);
        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidUserRequestException.class).hasMessageContaining("72 UTF-8 bytes");
        assertThatThrownBy(() -> service.list(Integer.MAX_VALUE, 2))
                .isInstanceOf(InvalidUserRequestException.class).hasMessageContaining("too far");
        verifyNoInteractions(users, passwords);
    }

    @Test
    void rejectsAnEmailConflictWithoutChangingTheExistingAccount() {
        var user = new AppUser("Existing", "old@example.test", "hash", UserRole.STAFF);
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(users.existsByEmailAndIdNot("taken@example.test", 1L)).thenReturn(true);

        assertThatThrownBy(() -> service.update(1L,
                new UpdateUserRequest("Changed", "taken@example.test", UserRole.MANAGER, true)))
                .isInstanceOf(DuplicateEmailException.class);
        assertThat(user.getEmail()).isEqualTo("old@example.test");
        assertThat(user.getRole()).isEqualTo(UserRole.STAFF);
        verify(users, never()).flush();
        verifyNoInteractions(passwords);
    }

    @Test
    void canReenableADisabledAdminAndRenameAnEnabledAdmin() {
        var user = new AppUser("Old name", "admin@example.test", "hash", UserRole.ADMIN);
        user.update("Old name", "admin@example.test", UserRole.ADMIN, false);
        when(users.findById(1L)).thenReturn(Optional.of(user));
        service.update(1L, new UpdateUserRequest("Enabled", "admin@example.test", UserRole.ADMIN, true));
        service.update(1L, new UpdateUserRequest("Renamed", "admin@example.test", UserRole.ADMIN, true));
        assertThat(user.isEnabled()).isTrue();
        assertThat(user.getName()).isEqualTo("Renamed");
        verify(users, never()).countByRoleAndEnabledTrue(UserRole.ADMIN);
        verifyNoInteractions(passwords);
    }
}
