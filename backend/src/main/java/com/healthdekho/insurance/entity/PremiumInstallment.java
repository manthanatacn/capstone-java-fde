package com.healthdekho.insurance.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import org.hibernate.annotations.DynamicUpdate;

import com.healthdekho.insurance.domain.PaymentStatus;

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
 * One scheduled premium (table {@code premium_installments}). Payments on a policy are serialised by a
 * row lock on the policy; {@code @DynamicUpdate} makes a read that only refreshes payment_status write
 * that column alone, so it can never overwrite amounts recorded by a concurrent payment.
 */
@Entity
@DynamicUpdate
@Table(name = "premium_installments")
public class PremiumInstallment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "installment_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "policy_id", nullable = false)
    private CustomerPolicy policy;

    @Column(name = "installment_number", nullable = false)
    private int installmentNumber;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "grace_period_end_date", nullable = false)
    private LocalDate gracePeriodEndDate;

    @Column(name = "premium_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal scheduledAmount;

    /** Late penalty charged on this installment. */
    @Column(name = "penalty_amount", precision = 15, scale = 2)
    private BigDecimal penaltyAmount = BigDecimal.ZERO;

    /** Everything paid against this installment, premium and penalty together. */
    @Column(name = "amount_paid", precision = 15, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", length = 20)
    private PaymentStatus paymentStatus = PaymentStatus.PENDING;

    protected PremiumInstallment() {
    }

    public PremiumInstallment(int installmentNumber, LocalDate dueDate, LocalDate gracePeriodEndDate,
                              BigDecimal scheduledAmount) {
        this.installmentNumber = installmentNumber;
        this.dueDate = dueDate;
        this.gracePeriodEndDate = gracePeriodEndDate;
        this.scheduledAmount = scheduledAmount;
    }

    void attachTo(CustomerPolicy policy) {
        this.policy = policy;
    }

    /** Amount still owed on this installment, penalty included. */
    public BigDecimal getOutstandingAmount() {
        return scheduledAmount.add(getPenaltyAmount()).subtract(getPaidAmount());
    }

    /** The premium period this installment covers, e.g. 2026-11. */
    public YearMonth getPremiumPeriod() {
        return YearMonth.from(dueDate);
    }

    public void applyPenalty(BigDecimal penalty) {
        this.penaltyAmount = getPenaltyAmount().add(penalty);
    }

    public void recordPayment(BigDecimal amount) {
        this.paidAmount = getPaidAmount().add(amount);
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public Long getId() { return id; }
    public CustomerPolicy getPolicy() { return policy; }
    public int getInstallmentNumber() { return installmentNumber; }
    public LocalDate getDueDate() { return dueDate; }
    public LocalDate getGracePeriodEndDate() { return gracePeriodEndDate; }
    public BigDecimal getScheduledAmount() { return scheduledAmount; }
    public BigDecimal getPenaltyAmount() { return penaltyAmount == null ? BigDecimal.ZERO : penaltyAmount; }
    public BigDecimal getPaidAmount() { return paidAmount == null ? BigDecimal.ZERO : paidAmount; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
}
