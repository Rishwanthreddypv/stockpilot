package com.growfin.stockpilot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
public class SecurityConfiguration {

    // The dev profile makes it possible to try item and movement requests in Postman before JWT is available.
    @Bean
    @Profile("dev")
    @Order(1)
    SecurityFilterChain devInventorySecurity(HttpSecurity http) {
        // Spring Security uses the first matching chain. Only item and movement URLs enter this chain,
        // so allowing anonymous requests and turning off CSRF here applies only to those URLs.
        return http
                .securityMatcher("/api/items", "/api/items/**", "/api/movements", "/api/movements/**")
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .build();
    }

    @Bean
    @Profile("dev")
    @Order(2)
    SecurityFilterChain devAlertHistorySecurity(HttpSecurity http) {
        return http
                .securityMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/alerts"))
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(3)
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
