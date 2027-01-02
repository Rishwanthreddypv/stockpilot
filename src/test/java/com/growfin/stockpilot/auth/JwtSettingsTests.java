package com.growfin.stockpilot.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSettingsTests {

    @Test
    void validatesTheConfiguredBase64KeyBeforeStarting() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[31]);
        assertThatThrownBy(() -> new JwtSettings(null, "issuer", Duration.ofHours(1)).signingKey())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("STOCKPILOT_JWT_SECRET");
        assertThatThrownBy(() -> new JwtSettings("invalid!", "issuer", Duration.ofHours(1)).signingKey())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Base64");
        assertThatThrownBy(() -> new JwtSettings(shortKey, "issuer", Duration.ofHours(1)).signingKey())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        assertThat(new JwtSettings(key, "issuer", Duration.ofHours(1)).signingKey().getAlgorithm()).isEqualTo("HmacSHA256");
    }

    @Test
    void enforcesIssuerAndLifetimeBoundariesWithoutIncludingTheSecretInDiagnostics() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        assertThatThrownBy(() -> new JwtSettings(key, " ", Duration.ofHours(1)).signingKey())
                .hasMessageContaining("JWT issuer");
        assertThatThrownBy(() -> new JwtSettings(key, "issuer", Duration.ofMillis(999)).signingKey())
                .hasMessageContaining("one second");
        assertThatThrownBy(() -> new JwtSettings(key, "issuer", Duration.ofHours(24).plusSeconds(1)).signingKey())
                .hasMessageContaining("24 hours");
        assertThatThrownBy(() -> new JwtSettings(" ", "issuer", Duration.ofSeconds(1)).signingKey())
                .hasMessageContaining("STOCKPILOT_JWT_SECRET");
        assertThat(new JwtSettings(key, "issuer", Duration.ofSeconds(1)).signingKey().getEncoded()).hasSize(32);
        var longest = new JwtSettings(key, "issuer", Duration.ofHours(24));
        assertThat(longest.signingKey().getEncoded()).hasSize(32);
        assertThat(longest.toString()).doesNotContain(key);
    }
}
