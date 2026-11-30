package com.healthdekho.insurance.service;

import java.util.Optional;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.healthdekho.insurance.domain.Role;
import com.healthdekho.insurance.dto.auth.LoginRequest;
import com.healthdekho.insurance.dto.auth.LoginResponse;
import com.healthdekho.insurance.dto.auth.UserProfileResponse;
import com.healthdekho.insurance.entity.Customer;
import com.healthdekho.insurance.entity.UserCredential;
import com.healthdekho.insurance.exception.ResourceNotFoundException;
import com.healthdekho.insurance.repository.CustomerRepository;
import com.healthdekho.insurance.repository.UserCredentialRepository;
import com.healthdekho.insurance.security.AppUserPrincipal;
import com.healthdekho.insurance.security.AuthenticatedUser;
import com.healthdekho.insurance.security.JwtTokenService;

/**
 * Local setup: every user has their own password, stored as a BCrypt hash in user_credentials.
 * Customers are identified by their customers row (the JWT carries customer_id); staff by their
 * credential row.
 */
@Service
public class AuthService {

    /** Checked when the email is unknown, so a wrong email and a wrong password take the same time. */
    private static final String DUMMY_HASH =
            "{bcrypt}$2a$10$zsYhy39HhGD5neLohwsSpOEExi4hAmONz0sstpKa5lO.QxxzhCR2m";

    private final JwtTokenService tokenService;
    private final CustomerRepository customers;
    private final UserCredentialRepository credentials;
    private final PasswordEncoder passwordEncoder;

    public AuthService(JwtTokenService tokenService, CustomerRepository customers,
                       UserCredentialRepository credentials, PasswordEncoder passwordEncoder) {
        this.tokenService = tokenService;
        this.customers = customers;
        this.credentials = credentials;
        this.passwordEncoder = passwordEncoder;
    }

    /** Throws BadCredentialsException, mapped to 401 "Invalid email or password." by the global handler. */
    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        Optional<UserCredential> credential = credentials.findByEmailIgnoreCase(request.email().trim());
        String hash = credential.map(UserCredential::getPasswordHash).orElse(DUMMY_HASH);
        boolean passwordOk = passwordEncoder.matches(request.password(), hash);
        if (credential.isEmpty() || !passwordOk || !credential.get().isActive()) {
            throw new BadCredentialsException("Invalid email or password");
        }
        AppUserPrincipal principal = principalFor(credential.get());
        JwtTokenService.IssuedToken token = tokenService.issue(principal);
        return new LoginResponse(token.value(), token.expiresAt(), profileOf(principal.id(), principal.role()));
    }

    @Transactional(readOnly = true)
    public UserProfileResponse currentProfile(AuthenticatedUser user) {
        return profileOf(user.id(), user.role());
    }

    private AppUserPrincipal principalFor(UserCredential credential) {
        if (credential.getRole() == Role.CUSTOMER) {
            Customer customer = customers.findByEmailIgnoreCase(credential.getEmail())
                    .orElseThrow(() -> new BadCredentialsException("No customer for this sign-in"));
            return new AppUserPrincipal(customer.getId(), customer.getEmail(), customer.getFullName(), Role.CUSTOMER);
        }
        return new AppUserPrincipal(credential.getId(), credential.getEmail(), credential.getFullName(), Role.STAFF);
    }

    private UserProfileResponse profileOf(Long id, Role role) {
        return switch (role) {
            case CUSTOMER -> customers.findById(id)
                    .map(c -> new UserProfileResponse(c.getId(), c.getFullName(), c.getEmail(), Role.CUSTOMER,
                            c.getDateOfBirth(), c.getPhone()))
                    .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
            case STAFF -> credentials.findById(id)
                    .filter(c -> c.getRole() == Role.STAFF)
                    .map(c -> new UserProfileResponse(c.getId(), c.getFullName(), c.getEmail(), Role.STAFF,
                            null, null))
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        };
    }
}
