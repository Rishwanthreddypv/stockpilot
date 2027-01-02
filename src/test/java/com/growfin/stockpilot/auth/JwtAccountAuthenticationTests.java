package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.user.AppUserRepository;
import com.growfin.stockpilot.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class JwtAccountAuthenticationTests {

    @Test
    void keepsLoginPasswordsAndTokensOutOfDiagnosticStrings() {
        var request = new LoginRequest(null, "example-password");
        var response = new LoginResponse("example-token", "Bearer", 60, UserRole.ADMIN);
        assertThat(request.email()).isNull(); // Bean Validation rejects it before authentication.
        assertThat(request.toString()).doesNotContain(request.password());
        assertThat(response.toString()).doesNotContain(response.accessToken());
    }

    @Test
    void rejectsNonnumericSubjectBeforeLookingUpAccount() {
        var users = mock(AppUserRepository.class);
        var converter = new JwtAccountAuthentication(users);
        var decoded = Jwt.withTokenValue("test-token").header("alg", "HS256")
                .subject("no-account-id").claim("role", "ADMIN").build();

        assertThatThrownBy(() -> converter.convert(decoded))
                .isInstanceOf(InvalidBearerTokenException.class).hasMessage("Invalid access token");
        verifyNoInteractions(users);
    }
}
