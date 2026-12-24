package com.growfin.stockpilot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
public class SecurityConfiguration {

    // The dev profile makes it possible to try Item CRUD in Postman before adding application authentication.
    @Bean
    @Profile("dev")
    @Order(1)
    SecurityFilterChain devItemSecurity(HttpSecurity http) {
        // Spring Security uses the first matching chain. Only item URLs enter this chain,
        // so allowing anonymous requests and turning off CSRF here applies only to those URLs.
        return http
                .securityMatcher("/api/items", "/api/items/**")
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain applicationSecurity(HttpSecurity http) {
        // This chain handles every remaining request. Spring Security keeps CSRF enabled by default.
        return http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .formLogin(withDefaults())
                .httpBasic(withDefaults())
                .build();
    }
}
