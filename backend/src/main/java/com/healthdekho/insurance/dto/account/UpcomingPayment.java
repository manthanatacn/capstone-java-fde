package com.healthdekho.insurance.dto.account;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.healthdekho.insurance.domain.PaymentStatus;

/**
 * The earliest installment of a policy that is not fully paid. {@code amount} is what is still owed on it;
 * {@code penaltyIfPaidToday} is the late penalty a payment today would add on top.
 */
public record UpcomingPayment(String policyNumber, String policyName, int installmentNumber, LocalDate dueDate,
                              LocalDate gracePeriodEndDate, BigDecimal amount, BigDecimal penaltyIfPaidToday,
                              PaymentStatus status, boolean payableNow) {
}
