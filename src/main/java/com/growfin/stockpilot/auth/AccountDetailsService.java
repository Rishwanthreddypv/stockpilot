package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.user.AppUser;
import com.growfin.stockpilot.user.AppUserRepository;
import com.growfin.stockpilot.user.UserEmail;
import com.growfin.stockpilot.user.UserRole;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AccountDetailsService implements UserDetailsService {

    private final AppUserRepository users;

    public AccountDetailsService(AppUserRepository users) {
        this.users = users;
    }

    // AuthenticationManager uses these details to verify a BCrypt password and check whether the account is enabled.
    @Override
    public Principal loadUserByUsername(String username) {
        return users.findByEmail(UserEmail.normalize(username)).map(Principal::new)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    static class Principal extends User {

        private final Long id;
        private final UserRole role;

        Principal(AppUser user) {
            super(user.getEmail(), user.getPasswordHash(), user.isEnabled(), true, true, true,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
            this.id = user.getId();
            this.role = user.getRole();
        }

        Long id() {
            return id;
        }

        UserRole role() {
            return role;
        }
    }
}
