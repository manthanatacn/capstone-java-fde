package com.healthdekho.insurance.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;
import com.healthdekho.insurance.entity.InsuranceProduct;

class FitSignalsTest {

    private final InsuranceProduct motor = new InsuranceProduct("MOTOR001", "Motor Shield Plan", PolicyType.MOTOR, 1,
            PremiumFrequency.MONTHLY, new BigDecimal("1500.00"), new BigDecimal("500000.00"), 18, 65);

    @Test
    void everyMatchCountsAndIsDescribed() {
        FitSignals fit = FitSignals.of(motor, new CustomerNeeds(30, "Need cover for my CAR and bike", 3, PolicyType.MOTOR));

        assertThat(fit.points()).isEqualTo(FitSignals.MAX_POINTS);
        assertThat(fit.goalWords()).containsExactly("car", "bike");
        assertThat(fit.describe()).isEqualTo("type requested: yes; goal words for this type: car, bike; "
                + "term 12 months vs preferred 36 months; system fit 7 of 7");
    }

    @Test
    void nothingGivenMeansNoPoints() {
        FitSignals fit = FitSignals.of(motor, new CustomerNeeds(30, null, null, null));

        assertThat(fit.points()).isZero();
        assertThat(fit.describe()).isEqualTo(
                "no preferred type given; no goals given; no preferred term given; system fit 0 of 7");
    }

    @Test
    void goalsAboutAnotherTypeDoNotCount() {
        FitSignals fit = FitSignals.of(motor, new CustomerNeeds(30, "health cover for my parents", 12, null));

        assertThat(fit.goalWords()).isEmpty();
        // a 1-year term is 11 years from the preferred 12: no term points either
        assertThat(fit.points()).isZero();
        assertThat(fit.describe()).contains("goal words for this type: none");
    }
}
