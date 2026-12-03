package com.healthdekho.insurance.dto.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import com.healthdekho.insurance.domain.PaymentMethod;
import com.healthdekho.insurance.domain.PolicyType;

/** One recorded payment, with the policy and product it was made for. amountPaid = premiumPaid + penaltyAmount. */
public record AccountPaymentResponse(String transactionReference, String receiptNumber, LocalDate paymentDate,
                                     String policyNumber, String productCode, String policyName,
                                     PolicyType policyType, int installmentNumber, YearMonth premiumPeriod,
                                     BigDecimal premiumPaid, BigDecimal penaltyAmount, BigDecimal amountPaid,
                                     PaymentMethod paymentMethod) {
}
