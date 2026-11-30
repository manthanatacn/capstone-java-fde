package com.healthdekho.insurance.security;

import com.healthdekho.insurance.domain.Role;

/** What the login flow knows about a user once their email has been matched. */
public record AppUserPrincipal(Long id, String email, String fullName, Role role) {
}
