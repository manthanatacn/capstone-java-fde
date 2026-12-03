package com.healthdekho.insurance.dto.account;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.healthdekho.insurance.domain.PolicyStatus;
import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;
import com.healthdekho.insurance.domain.PremiumPaymentStatus;

/** One policy as the customer's overview shows it. nextPayment and lastPaymentDate may be null. */
public record PolicyOverview(String policyNumber, String productCode, String policyName, PolicyType policyType,
                             PolicyStatus status, PremiumPaymentStatus premiumPaymentStatus,
                             PremiumFrequency premiumFrequency, BigDecimal premiumAmount, BigDecimal sumInsured,
                             LocalDate maturityDate, int installmentsPaid, int installmentsTotal,
                             int overdueInstallments, BigDecimal totalPremiumPayable, BigDecimal totalPaid,
                             BigDecimal remainingPremium, BigDecimal dueNowAmount, BigDecimal dueNowPenalty,
                             UpcomingPayment nextPayment, LocalDate lastPaymentDate, int paymentCount) {
}
