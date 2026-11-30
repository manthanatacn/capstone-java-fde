package com.healthdekho.insurance.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;
import com.healthdekho.insurance.domain.Suitability;
import com.healthdekho.insurance.entity.InsuranceProduct;

class RuleBasedRankerTest {

    private final RuleBasedRanker ranker = new RuleBasedRanker();

    private final InsuranceProduct life20 = product("LIFE-20", PolicyType.LIFE, 20);
    private final InsuranceProduct life10 = product("LIFE-10", PolicyType.LIFE, 10);
    private final InsuranceProduct health = product("HEALTH-1", PolicyType.HEALTH, 1);
    private final InsuranceProduct motor = product("MOTOR-1", PolicyType.MOTOR, 1);
    private final List<InsuranceProduct> all = List.of(life20, life10, health, motor);

    @Test
    void goalWordsPointAtTheMatchingType() {
        List<AdvisorPick> picks = ranker.rank(needs("Cover for hospitalisation and medical bills", null, null), all, 3);

        assertThat(picks.getFirst().productCode()).isEqualTo("HEALTH-1");
        assertThat(picks.getFirst().suitability()).isEqualTo(Suitability.MEDIUM);
        assertThat(picks.getFirst().reason()).contains("hospitalisation", "medical");
    }

    @Test
    void vehicleWordsMatchTheMotorPlan() {
        List<AdvisorPick> picks = ranker.rank(needs("Insurance for my new car against accidents", null, null), all, 3);

        assertThat(picks.getFirst().productCode()).isEqualTo("MOTOR-1");
    }

    @Test
    void requestedTypeGoalAndTermTogetherGiveHighSuitability() {
        List<AdvisorPick> picks = ranker.rank(needs("protect my family income", 20, PolicyType.LIFE), all, 3);

        assertThat(picks).extracting(AdvisorPick::productCode).startsWith("LIFE-20", "LIFE-10");
        assertThat(picks.getFirst().suitability()).isEqualTo(Suitability.HIGH);
        assertThat(picks.getFirst().reason()).contains("life cover you asked for", "20-year term is close to the 20 years you prefer");
    }

    @Test
    void preferredTermBreaksTiesBetweenProductsOfTheSameType() {
        List<AdvisorPick> picks = ranker.rank(needs(null, 10, PolicyType.LIFE), List.of(life20, life10), 3);

        assertThat(picks).extracting(AdvisorPick::productCode).containsExactly("LIFE-10", "LIFE-20");
    }

    @Test
    void returnsAtMostTheLimit() {
        assertThat(ranker.rank(needs("family", null, null), all, 3)).hasSize(3);
        assertThat(ranker.rank(needs("family", null, null), all, 1)).hasSize(1);
    }

    @Test
    void nothingMatchingStillGivesADeterministicLowSuitabilityList() {
        List<AdvisorPick> picks = ranker.rank(needs("something unrelated", null, null), all, 3);

        assertThat(picks).extracting(AdvisorPick::productCode).containsExactly("HEALTH-1", "LIFE-10", "LIFE-20");
        assertThat(picks).allSatisfy(pick -> {
            assertThat(pick.suitability()).isEqualTo(Suitability.LOW);
            assertThat(pick.reason()).isNotBlank();
        });
    }

    @Test
    void emptyCandidatesGiveEmptyList() {
        assertThat(ranker.rank(needs("health", null, null), List.of(), 3)).isEmpty();
    }

    private static CustomerNeeds needs(String goals, Integer termYears, PolicyType type) {
        return new CustomerNeeds(36, goals, termYears, type);
    }

    private static InsuranceProduct product(String code, PolicyType type, int termYears) {
        return new InsuranceProduct(code, code + " plan", type, termYears, PremiumFrequency.YEARLY,
                new BigDecimal("1000.00"), new BigDecimal("100000.00"), 18, 65);
    }
}
