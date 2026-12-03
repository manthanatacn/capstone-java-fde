package com.healthdekho.insurance.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.healthdekho.insurance.domain.InstallmentRules;
import com.healthdekho.insurance.domain.Money;
import com.healthdekho.insurance.domain.PaymentStatus;
import com.healthdekho.insurance.domain.PolicyStatus;
import com.healthdekho.insurance.domain.PremiumTotals;
import com.healthdekho.insurance.dto.account.AccountOverviewResponse;
import com.healthdekho.insurance.dto.account.AccountPaymentResponse;
import com.healthdekho.insurance.dto.account.PolicyOverview;
import com.healthdekho.insurance.dto.account.UpcomingPayment;
import com.healthdekho.insurance.entity.CustomerPolicy;
import com.healthdekho.insurance.entity.PremiumInstallment;
import com.healthdekho.insurance.entity.PremiumPayment;
import com.healthdekho.insurance.repository.CustomerPolicyRepository;
import com.healthdekho.insurance.repository.PremiumPaymentRepository;
import com.healthdekho.insurance.security.AuthenticatedUser;

/**
 * The signed-in customer's whole account: every policy with its next due installment, and every payment
 * across policies. Uses the same installment rules as the payment screen, so the figures always agree.
 */
@Service
public class AccountService {

    private static final Comparator<UpcomingPayment> SOONEST_FIRST =
            Comparator.comparing(UpcomingPayment::dueDate).thenComparing(UpcomingPayment::policyNumber);

    private final CustomerPolicyRepository policies;
    private final PremiumPaymentRepository payments;
    private final PolicyLookupService lookupService;
    private final Clock clock;

    public AccountService(CustomerPolicyRepository policies, PremiumPaymentRepository payments,
                          PolicyLookupService lookupService, Clock clock) {
        this.policies = policies;
        this.payments = payments;
        this.lookupService = lookupService;
        this.clock = clock;
    }

    // not read-only: refreshing installment statuses for today writes any that changed (ADR-5)
    @Transactional
    public AccountOverviewResponse overview(AuthenticatedUser user) {
        LocalDate today = LocalDate.now(clock);
        Map<Long, List<PremiumPayment>> paymentsByPolicy = payments.findHistoryForCustomer(user.id()).stream()
                .collect(Collectors.groupingBy(p -> p.getInstallment().getPolicy().getId()));

        List<PolicyOverview> items = new ArrayList<>();
        for (CustomerPolicy policy : policies.findByCustomerIdOrderByStartDateDesc(user.id())) {
            List<PremiumInstallment> schedule = lookupService.currentInstallments(policy, today);
            items.add(overviewOf(policy, schedule, paymentsByPolicy.getOrDefault(policy.getId(), List.of()), today));
        }
        // most pressing first: the policy whose next installment is due soonest; fully paid policies last
        items.sort(Comparator.comparing(PolicyOverview::nextPayment, Comparator.nullsLast(SOONEST_FIRST))
                .thenComparing(PolicyOverview::policyNumber));

        UpcomingPayment next = items.stream()
                .map(PolicyOverview::nextPayment)
                .filter(Objects::nonNull)
                .min(SOONEST_FIRST)
                .orElse(null);
        List<PremiumPayment> all = paymentsByPolicy.values().stream().flatMap(List::stream).toList();
        return new AccountOverviewResponse(
                items.size(),
                (int) items.stream().filter(p -> p.status() == PolicyStatus.ACTIVE).count(),
                items.stream().mapToInt(PolicyOverview::overdueInstallments).sum(),
                sum(items.stream().map(PolicyOverview::totalPaid).toList()),
                sum(all.stream().map(PremiumPayment::getPenaltyAmount).toList()),
                sum(items.stream().map(PolicyOverview::dueNowAmount).toList()),
                sum(items.stream().map(PolicyOverview::dueNowPenalty).toList()),
                all.size(),
                next,
                items);
    }

    /**
     * Payments across all the customer's policies, newest first. With {@code policyNumber}, only that
     * policy's; a policy number the customer does not hold simply gives an empty list.
     */
    @Transactional(readOnly = true)
    public List<AccountPaymentResponse> payments(AuthenticatedUser user, String policyNumber) {
        String only = StringUtils.hasText(policyNumber) ? policyNumber.trim().toUpperCase(Locale.ROOT) : null;
        return payments.findHistoryForCustomer(user.id()).stream()
                .filter(p -> only == null || only.equals(p.getInstallment().getPolicy().getPolicyNumber()))
                .map(AccountService::toResponse)
                .toList();
    }

    private static PolicyOverview overviewOf(CustomerPolicy policy, List<PremiumInstallment> schedule,
                                             List<PremiumPayment> policyPayments, LocalDate today) {
        PremiumTotals totals = PolicyLookupService.totals(policy, schedule);
        int paid = 0;
        int overdue = 0;
        BigDecimal dueNow = BigDecimal.ZERO;
        BigDecimal dueNowPenalty = BigDecimal.ZERO;
        PremiumInstallment firstUnpaid = null;
        for (PremiumInstallment installment : schedule) {
            PaymentStatus status = installment.getPaymentStatus();
            if (status == PaymentStatus.PAID) {
                paid++;
                continue;
            }
            if (firstUnpaid == null) {
                // the schedule is in installment order, so this is the earliest one still owed
                firstUnpaid = installment;
            }
            if (status == PaymentStatus.OVERDUE) {
                overdue++;
            }
            if (InstallmentRules.isPayable(status, installment.getDueDate(), today)) {
                dueNow = dueNow.add(installment.getOutstandingAmount());
                dueNowPenalty = dueNowPenalty.add(penaltyIfPaidToday(installment, today));
            }
        }
        LocalDate lastPayment = policyPayments.stream()
                .map(PremiumPayment::getPaymentDate)
                .max(LocalDate::compareTo)
                .orElse(null);
        return new PolicyOverview(
                policy.getPolicyNumber(),
                policy.getProduct().getProductCode(),
                policy.getProduct().getPolicyName(),
                policy.getProduct().getPolicyType(),
                policy.effectiveStatus(today),
                PolicyLookupService.premiumPaymentStatus(schedule),
                policy.getPremiumFrequency(),
                policy.getPremiumAmount(),
                policy.getSumInsured(),
                policy.getMaturityDate(),
                paid,
                schedule.size(),
                overdue,
                totals.totalPremiumPayable(),
                totals.totalPremiumPaid(),
                totals.remainingPremium(),
                Money.normalize(dueNow),
                Money.normalize(dueNowPenalty),
                firstUnpaid == null ? null : upcoming(policy, firstUnpaid, today),
                lastPayment,
                policyPayments.size());
    }

    private static UpcomingPayment upcoming(CustomerPolicy policy, PremiumInstallment installment, LocalDate today) {
        return new UpcomingPayment(
                policy.getPolicyNumber(),
                policy.getProduct().getPolicyName(),
                installment.getInstallmentNumber(),
                installment.getDueDate(),
                installment.getGracePeriodEndDate(),
                Money.normalize(installment.getOutstandingAmount()),
                penaltyIfPaidToday(installment, today),
                installment.getPaymentStatus(),
                InstallmentRules.isPayable(installment.getPaymentStatus(), installment.getDueDate(), today));
    }

    private static BigDecimal penaltyIfPaidToday(PremiumInstallment installment, LocalDate today) {
        return InstallmentRules.penaltyIfPaidOn(today, installment.getGracePeriodEndDate(),
                installment.getPenaltyAmount(), installment.getOutstandingAmount());
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return Money.normalize(amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static AccountPaymentResponse toResponse(PremiumPayment payment) {
        PremiumInstallment installment = payment.getInstallment();
        CustomerPolicy policy = installment.getPolicy();
        return new AccountPaymentResponse(
                payment.getTransactionReference(),
                payment.getReceiptNumber(),
                payment.getPaymentDate(),
                policy.getPolicyNumber(),
                policy.getProduct().getProductCode(),
                policy.getProduct().getPolicyName(),
                policy.getProduct().getPolicyType(),
                installment.getInstallmentNumber(),
                installment.getPremiumPeriod(),
                Money.normalize(payment.getPremiumPaid()),
                Money.normalize(payment.getPenaltyAmount()),
                Money.normalize(payment.getAmountPaid()),
                payment.getPaymentMethod());
    }
}
