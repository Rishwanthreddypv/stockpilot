package com.growfin.stockpilot.alert;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("stockpilot.alert")
@Validated
public record AlertSettings(
        @DefaultValue("inventory@example.test") @NotBlank @Email @Size(max = 255) String recipient,
        @DefaultValue("stockpilot@example.test") @NotBlank @Email @Size(max = 255) String from
) {
}
