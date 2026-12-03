package com.healthdekho.insurance.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.healthdekho.insurance.domain.Formats;
import com.healthdekho.insurance.domain.Suitability;
import com.healthdekho.insurance.entity.InsuranceProduct;

/**
 * Deterministic ranking used when the model is unavailable or gives nothing usable.
 * Points: requested type +3, a goal word that fits the product's type +2, term within 2 years of
 * the preferred term +2 (within 5 years +1).
 */
@Component
public class RuleBasedRanker {

    public static final String NAME = "rule-based";
    public static final String VERSION = "rules-v1";

    public List<AdvisorPick> rank(CustomerNeeds needs, List<InsuranceProduct> candidates, int limit) {
        Set<String> goalWords = FitSignals.goalWords(needs.goals());
        return candidates.stream()
                .map(product -> score(product, needs, goalWords))
                .sorted(Comparator.comparingInt(Scored::points).reversed()
                        .thenComparing(s -> s.product().getProductCode()))
                .limit(limit)
                .map(Scored::toPick)
                .toList();
    }

    /** The rule-based reason for one product; used when a model reason is unusable. */
    public String reasonFor(InsuranceProduct product, CustomerNeeds needs) {
        return score(product, needs, FitSignals.goalWords(needs.goals())).reason();
    }

    private static Scored score(InsuranceProduct product, CustomerNeeds needs, Set<String> goalWords) {
        FitSignals fit = FitSignals.of(product, needs, goalWords);
        List<String> reasons = new ArrayList<>();
        String type = product.getPolicyType().name().toLowerCase(Locale.ROOT);

        if (Boolean.TRUE.equals(fit.typeRequested())) {
            reasons.add("It is the %s cover you asked for.".formatted(type));
        }
        if (!fit.goalWords().isEmpty()) {
            reasons.add("Your goals mention %s, which %s insurance is meant for."
                    .formatted(String.join(", ", fit.goalWords()), type));
        }
        if (fit.termGapMonths() != null) {
            if (fit.termGapMonths() <= 24) {
                reasons.add(termReason(product, needs, "close to"));
            } else if (fit.termGapMonths() <= 60) {
                reasons.add(termReason(product, needs, "within five years of"));
            }
        }

        if (reasons.isEmpty()) {
            reasons.add("Open to you at age %d; a general option to consider.".formatted(needs.age()));
        }
        return new Scored(product, fit.points(), String.join(" ", reasons));
    }

    private static String termReason(InsuranceProduct product, CustomerNeeds needs, String closeness) {
        return "Its %s term is %s the %s you prefer."
                .formatted(duration(product.getTermMonths()), closeness, Formats.years(needs.preferredTermYears()));
    }

    private static String duration(int months) {
        return months % 12 == 0 ? (months / 12) + "-year" : months + "-month";
    }

    private record Scored(InsuranceProduct product, int points, String reason) {

        AdvisorPick toPick() {
            Suitability suitability = points >= 4 ? Suitability.HIGH
                    : points >= 2 ? Suitability.MEDIUM
                    : Suitability.LOW;
            return new AdvisorPick(product.getProductCode(), reason, suitability);
        }
    }
}
