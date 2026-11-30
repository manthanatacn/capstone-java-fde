package com.healthdekho.insurance.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.healthdekho.insurance.domain.PolicyStatus;
import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;

class CustomerPolicyTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 20);
    private static final LocalDate MATURITY = LocalDate.of(2027, 11, 20);

    private final InsuranceProduct product = new InsuranceProduct("HEALTH001", "Health Plus Plan", PolicyType.HEALTH,
            1, PremiumFrequency.YEARLY, new BigDecimal("18000.00"), new BigDecimal("1000000.00"), 18, 65);

    private final CustomerPolicy policy = new CustomerPolicy("HDK-2026-1002",
            new Customer("Priya Verma", LocalDate.of(1985, 8, 20), "priya@gmail.com", "9876543211", "Noida"),
            product, START, MATURITY, new BigDecimal("18000.00"));

    @Test
    void contractedValuesAreCopiedFromTheProduct() {
        assertThat(policy.getTermYears()).isEqualTo(1);
        assertThat(policy.getTermMonths()).isEqualTo(12);
        assertThat(policy.getPremiumFrequency()).isEqualTo(PremiumFrequency.YEARLY);
        assertThat(policy.getPremiumAmount()).isEqualByComparingTo("18000.00");
        assertThat(policy.getSumInsured()).isEqualByComparingTo("1000000.00");
    }

    @Test
    void policyIsActiveUntilTheDayBeforeItsMaturityDate() {
        assertThat(policy.effectiveStatus(START)).isEqualTo(PolicyStatus.ACTIVE);
        assertThat(policy.effectiveStatus(MATURITY.minusDays(1))).isEqualTo(PolicyStatus.ACTIVE);
    }

    @Test
    void policyHasMaturedOnItsMaturityDate() {
        assertThat(policy.effectiveStatus(MATURITY)).isEqualTo(PolicyStatus.MATURED);
        assertThat(policy.effectiveStatus(MATURITY.plusDays(1))).isEqualTo(PolicyStatus.MATURED);
    }

    @Test
    void aLapsedPolicyStaysLapsedUntilMaturity() {
        ReflectionTestUtils.setField(policy, "status", PolicyStatus.LAPSED);

        assertThat(policy.effectiveStatus(START)).isEqualTo(PolicyStatus.LAPSED);
        assertThat(policy.effectiveStatus(MATURITY)).isEqualTo(PolicyStatus.MATURED);
    }
}
