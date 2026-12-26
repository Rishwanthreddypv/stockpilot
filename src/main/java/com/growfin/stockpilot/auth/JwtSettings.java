package com.growfin.stockpilot.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.Base64;

@ConfigurationProperties("stockpilot.jwt")
public record JwtSettings(String secret, @DefaultValue("https://stockpilot.local") String issuer,
                          @DefaultValue("1h") Duration ttl) {

    SecretKey signingKey() {
        if (issuer.isBlank() || ttl.compareTo(Duration.ofSeconds(1)) < 0 || ttl.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalStateException("JWT issuer is required and the lifetime must be between one second and 24 hours");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Set STOCKPILOT_JWT_SECRET to a Base64-encoded random key");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("STOCKPILOT_JWT_SECRET must be valid Base64");
        }
        if (bytes.length < 32) {
            throw new IllegalStateException("STOCKPILOT_JWT_SECRET must decode to at least 32 bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Override
    public String toString() {
        return "JwtSettings[secret omitted]";
    }
}
