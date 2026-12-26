package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.error.InvalidUserRequestException;
import com.growfin.stockpilot.user.UserPasswords;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class AuthService {

    private final AuthenticationManager authentication;
    private final JwtEncoder tokens;
    private final JwtSettings settings;

    public AuthService(AuthenticationManager authentication, JwtEncoder tokens, JwtSettings settings) {
        this.authentication = authentication;
        this.tokens = tokens;
        this.settings = settings;
    }

    public LoginResponse login(LoginRequest request) {
        if (!UserPasswords.fitsBcrypt(request.password())) {
            throw new InvalidUserRequestException("Password must be valid text of up to 72 UTF-8 bytes");
        }
        var account = (AccountDetailsService.Principal) authentication.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password())).getPrincipal();

        // JWTs are signed claims. Use the immutable database ID because a user can change their email.
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var claims = JwtClaimsSet.builder()
                .subject(account.id().toString())
                .issuer(settings.issuer())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(settings.ttl().toSeconds()))
                .claim("role", account.role().name())
                .build();
        String token = tokens.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new LoginResponse(token, "Bearer", settings.ttl().toSeconds(), account.role());
    }
}
