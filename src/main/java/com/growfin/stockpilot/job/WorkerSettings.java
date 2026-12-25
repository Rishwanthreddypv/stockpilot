package com.growfin.stockpilot.job;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("stockpilot.worker")
@Validated
public record WorkerSettings(
        @DefaultValue("10") @Min(1) int batchSize,
        @DefaultValue("3") @Min(1) @Max(31) int maxAttempts,
        @DefaultValue("1000") @Min(1) @Max(3_600_000) long initialRetryDelayMs,
        @DefaultValue("30000") @Min(1) long leaseDurationMs
) {
    long retryDelayMs(int attempts) {
        // Each failed attempt doubles the delay. The cap keeps the interval practical.
        long multiplier = 1L << Math.max(0, attempts - 1);
        return Math.min(initialRetryDelayMs * multiplier, 3_600_000L);
    }
}
