package com.growfin.stockpilot.user;

import com.growfin.stockpilot.error.DuplicateEmailException;
import com.growfin.stockpilot.error.InvalidUserRequestException;
import com.growfin.stockpilot.error.UserNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserService {

    private final AppUserRepository users;
    private final PasswordEncoder passwords;

    public UserService(AppUserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        if (!UserPasswords.fitsBcrypt(request.password())) {
            throw new InvalidUserRequestException("Password must be valid text of up to 72 UTF-8 bytes");
        }
        if (users.existsByEmail(request.email())) {
            throw new DuplicateEmailException();
        }
        // PasswordEncoder applies BCrypt with a random salt. The raw password never reaches the repository.
        var user = new AppUser(request.name(), request.email(), passwords.encode(request.password()), request.role());
        return toResponse(users.saveAndFlush(user));
    }

    public UserResponse get(Long id) {
        return toResponse(findUser(id));
    }

    public Page<UserResponse> list(int page, int size) {
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new InvalidUserRequestException("Page is too far into the result set");
        }
        return users.findAll(PageRequest.of(page, size, Sort.Direction.DESC, "createdAt", "id")).map(this::toResponse);
    }

    @Transactional
    public UserResponse update(Long id, UpdateUserRequest request) {
        users.lockAccountChanges();
        AppUser user = findUser(id);
        boolean removingActiveAdmin = user.isEnabled() && user.getRole() == UserRole.ADMIN
                && (!request.enabled() || request.role() != UserRole.ADMIN);
        if (removingActiveAdmin && users.countByRoleAndEnabledTrue(UserRole.ADMIN) <= 1) {
            throw new InvalidUserRequestException("The last enabled administrator cannot be disabled or demoted");
        }
        if (users.existsByEmailAndIdNot(request.email(), id)) {
            throw new DuplicateEmailException();
        }
        user.update(request.name(), request.email(), request.role(), request.enabled());
        users.flush();
        return toResponse(user);
    }

    private AppUser findUser(Long id) {
        return users.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    private UserResponse toResponse(AppUser user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), user.isEnabled(),
                user.getCreatedAt(), user.getUpdatedAt());
    }
}
