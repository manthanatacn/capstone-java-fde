package com.healthdekho.insurance.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.hibernate.annotations.Immutable;

import com.healthdekho.insurance.domain.PaymentMethod;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * One payment transaction (table {@code premium_payments}). Ledger rows are written once and never
 * updated. The amount is stored split into premium and penalty; the installment's amount_paid is the
 * sum of both.
 */
@Entity
@Immutable
@Table(name = "premium_payments")
public class PremiumPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "installment_id", nullable = false)
    private PremiumInstallment installment;

    @Column(name = "receipt_number", nullable = false, length = 50)
    private String receiptNumber;

    @Column(name = "payment_date", nullable = false)
    private LocalDate paymentDate;

    @Column(name = "premium_paid", nullable = false, precision = 15, scale = 2)
    private BigDecimal premiumPaid;

    @Column(name = "penalty_paid", precision = 15, scale = 2)
    private BigDecimal penaltyPaid;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 30)
    private PaymentMethod paymentMethod;

    @Column(name = "transaction_reference", unique = true, length = 100)
    private String transactionReference;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    protected PremiumPayment() {
    }

    /** {@code amountPaid} is the whole amount received; {@code penalty} is the part of it that is late penalty. */
    public PremiumPayment(PremiumInstallment installment, String receiptNumber, String transactionReference,
                          LocalDate paymentDate, BigDecimal amountPaid, BigDecimal penalty,
                          PaymentMethod paymentMethod) {
        this.installment = installment;
        this.receiptNumber = receiptNumber;
        this.transactionReference = transactionReference;
        this.paymentDate = paymentDate;
        this.premiumPaid = amountPaid.subtract(penalty);
        this.penaltyPaid = penalty;
        this.paymentMethod = paymentMethod;
    }

    public Long getId() { return id; }
    public PremiumInstallment getInstallment() { return installment; }
    public String getReceiptNumber() { return receiptNumber; }
    public String getTransactionReference() { return transactionReference != null ? transactionReference : receiptNumber; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public BigDecimal getPremiumPaid() { return premiumPaid; }
    public BigDecimal getPenaltyAmount() { return penaltyPaid == null ? BigDecimal.ZERO : penaltyPaid; }
    /** Premium and penalty together, as the customer paid it. */
    public BigDecimal getAmountPaid() { return premiumPaid.add(getPenaltyAmount()); }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
