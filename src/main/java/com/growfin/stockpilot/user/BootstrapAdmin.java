package com.growfin.stockpilot.user;

import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(prefix = "stockpilot.admin", name = "enabled", havingValue = "true")
public class BootstrapAdmin implements ApplicationRunner {

    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final Validator validator;
    private final CreateUserRequest initialAccount;

    // Bootstrap reads secrets from runtime configuration. It has no HTTP endpoint and no default password.
    public BootstrapAdmin(AppUserRepository users, PasswordEncoder passwords, Validator validator,
                          @Value("${stockpilot.admin.name:}") String name,
                          @Value("${stockpilot.admin.email:}") String email,
                          @Value("${stockpilot.admin.password:}") String password) {
        this.users = users;
        this.passwords = passwords;
        this.validator = validator;
        this.initialAccount = new CreateUserRequest(name, email, password, UserRole.ADMIN);
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!validator.validate(initialAccount).isEmpty() || !UserPasswords.fitsBcrypt(initialAccount.password())) {
            throw new IllegalStateException("Enabled administrator bootstrap requires a valid name, email and password");
        }

        users.lockAccountChanges();
        if (users.countByRoleAndEnabledTrue(UserRole.ADMIN) > 0) {
            return;
        }
        if (users.existsByEmail(initialAccount.email())) {
            throw new IllegalStateException("Administrator bootstrap email is already in use");
        }
        users.saveAndFlush(new AppUser(initialAccount.name(), initialAccount.email(),
                passwords.encode(initialAccount.password()), UserRole.ADMIN));
    }
}
