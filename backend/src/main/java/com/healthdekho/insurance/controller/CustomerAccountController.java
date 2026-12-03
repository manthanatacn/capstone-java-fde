package com.healthdekho.insurance.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.healthdekho.insurance.dto.account.AccountOverviewResponse;
import com.healthdekho.insurance.dto.account.AccountPaymentResponse;
import com.healthdekho.insurance.security.AuthenticatedUser;
import com.healthdekho.insurance.service.AccountService;

/** The signed-in customer's account: overview of all policies, and all payments in one list. Customers only. */
@RestController
@RequestMapping("/api/customers/me")
public class CustomerAccountController {

    private final AccountService accountService;

    public CustomerAccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/overview")
    public AccountOverviewResponse overview(AuthenticatedUser user) {
        return accountService.overview(user);
    }

    /** All payments, newest first; {@code ?policy=HDK-2026-1001} narrows them to one policy (one product). */
    @GetMapping("/payments")
    public List<AccountPaymentResponse> payments(AuthenticatedUser user,
                                                 @RequestParam(name = "policy", required = false) String policy) {
        return accountService.payments(user, policy);
    }
}
