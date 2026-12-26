package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.user.AppUserRepository;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JwtAccountAuthentication implements Converter<Jwt, AbstractAuthenticationToken> {

    private final AppUserRepository users;

    public JwtAccountAuthentication(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        // Spring calls this after signature and claim validation. Take authorities from the current account.
        Long id;
        try {
            id = Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException failure) {
            throw new InvalidBearerTokenException("Invalid access token");
        }
        var account = users.findById(id).filter(user -> user.isEnabled()
                        && user.getRole().name().equals(jwt.getClaims().get("role")))
                .orElseThrow(() -> new InvalidBearerTokenException("Invalid access token"));

        return new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + account.getRole().name())), account.getId().toString());
    }
}
