package com.healthdekho.insurance.dto.account;

import java.math.BigDecimal;
import java.util.List;

/**
 * Everything the customer dashboard summarises, across all of the customer's policies.
 * dueNowAmount is what is owed on installments that can be paid today; dueNowPenalty is the late
 * penalty paying them today would add. nextPayment is the earliest unpaid installment of any policy.
 * Policies are ordered by their next due date, the most pressing first.
 */
public record AccountOverviewResponse(int policyCount, int activePolicyCount, int overdueInstallments,
                                      BigDecimal totalPaid, BigDecimal totalPenaltiesPaid,
                                      BigDecimal dueNowAmount, BigDecimal dueNowPenalty, int paymentCount,
                                      UpcomingPayment nextPayment, List<PolicyOverview> policies) {
}
