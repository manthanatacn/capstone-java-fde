package com.healthdekho.insurance.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;

/**
 * MVP login: users have no passwords of their own. Everyone signs in with their email and the single
 * shared password from APP_SHARED_PASSWORD. Operations staff are the emails listed in STAFF_EMAILS
 * (comma-separated); every other email must belong to a row in customers.
 */
@Validated
@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(@NotBlank(message = "APP_SHARED_PASSWORD must be set") String sharedPassword,
                             List<String> staffEmails) {

    public AuthProperties {
        staffEmails = staffEmails == null ? List.of() : staffEmails.stream()
                .map(String::trim)
                .filter(e -> !e.isEmpty())
                .toList();
    }
}
