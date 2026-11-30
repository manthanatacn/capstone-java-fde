package com.healthdekho.insurance.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Optional;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.healthdekho.insurance.domain.Role;
import com.healthdekho.insurance.dto.auth.LoginRequest;
import com.healthdekho.insurance.dto.auth.LoginResponse;
import com.healthdekho.insurance.dto.auth.UserProfileResponse;
import com.healthdekho.insurance.exception.ResourceNotFoundException;
import com.healthdekho.insurance.repository.CustomerRepository;
import com.healthdekho.insurance.security.AppUserPrincipal;
import com.healthdekho.insurance.security.AuthProperties;
import com.healthdekho.insurance.security.AuthenticatedUser;
import com.healthdekho.insurance.security.JwtTokenService;

/**
 * MVP login: the email picks the user, and the password must equal the one shared password from the
 * environment. Staff come from STAFF_EMAILS; customers from the customers table.
 */
@Service
public class AuthService {

    static final String STAFF_NAME = "Operations Desk";
    /** Staff are not stored in the database; their id is this base plus their position in STAFF_EMAILS. */
    static final long STAFF_ID_BASE = 9000;

    private final JwtTokenService tokenService;
    private final CustomerRepository customers;
    private final AuthProperties properties;

    public AuthService(JwtTokenService tokenService, CustomerRepository customers, AuthProperties properties) {
        this.tokenService = tokenService;
        this.customers = customers;
        this.properties = properties;
    }

    /** Throws BadCredentialsException, mapped to 401 "Invalid email or password." by the global handler. */
    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String email = request.email().trim();
        // look the user up even when the password is wrong, so both failures take the same path
        Optional<AppUserPrincipal> user = findUser(email);
        if (!passwordMatches(request.password()) || user.isEmpty()) {
            throw new BadCredentialsException("Invalid email or password");
        }
        AppUserPrincipal principal = user.get();
        JwtTokenService.IssuedToken token = tokenService.issue(principal);
        return new LoginResponse(token.value(), token.expiresAt(), profileOf(principal.id(), principal.role()));
    }

    @Transactional(readOnly = true)
    public UserProfileResponse currentProfile(AuthenticatedUser user) {
        return profileOf(user.id(), user.role());
    }

    private Optional<AppUserPrincipal> findUser(String email) {
        return customers.findByEmailIgnoreCase(email)
                .map(c -> new AppUserPrincipal(c.getId(), c.getEmail(), c.getFullName(), Role.CUSTOMER))
                .or(() -> staffIndex(email)
                        .map(i -> new AppUserPrincipal(STAFF_ID_BASE + i + 1,
                                properties.staffEmails().get(i), STAFF_NAME, Role.STAFF)));
    }

    private Optional<Integer> staffIndex(String email) {
        String wanted = email.toLowerCase(Locale.ROOT);
        for (int i = 0; i < properties.staffEmails().size(); i++) {
            if (properties.staffEmails().get(i).toLowerCase(Locale.ROOT).equals(wanted)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }

    /** Constant-time comparison, so the response time says nothing about how much of the password was right. */
    private boolean passwordMatches(String given) {
        byte[] expected = properties.sharedPassword().getBytes(StandardCharsets.UTF_8);
        byte[] actual = (given == null ? "" : given).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    private UserProfileResponse profileOf(Long id, Role role) {
        return switch (role) {
            case CUSTOMER -> customers.findById(id)
                    .map(c -> new UserProfileResponse(c.getId(), c.getFullName(), c.getEmail(), Role.CUSTOMER,
                            c.getDateOfBirth(), c.getPhone()))
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
            case STAFF -> {
                int index = (int) (id - STAFF_ID_BASE - 1);
                if (index < 0 || index >= properties.staffEmails().size()) {
                    throw new ResourceNotFoundException("User not found");
                }
                yield new UserProfileResponse(id, STAFF_NAME, properties.staffEmails().get(index), Role.STAFF,
                        null, null);
            }
        };
    }
}
