package com.healthdekho.insurance.ai;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.entity.InsuranceProduct;

/**
 * How well one candidate product matches what the customer asked for, worked out in Java. The model gets
 * these facts in its prompt so its grades rest on the same ground the rule-based ranker uses.
 *
 * @param typeRequested null when the customer gave no preferred type
 * @param goalWords     words from the customer's goals that point at this product's type (at most three)
 * @param termGapMonths distance from the preferred term, null when none was given
 */
public record FitSignals(Boolean typeRequested, List<String> goalWords, Integer termGapMonths, boolean goalsGiven,
                         int productTermMonths, Integer preferredTermMonths) {

    /** Points: requested type 3, a goal word for the product's type 2, term within 2 years 2 (within 5 years 1). */
    public static final int MAX_POINTS = 7;

    // matched as word prefixes so "hospitalisation", "vehicles" and "children" count
    private static final Map<PolicyType, List<String>> GOAL_STEMS = Map.of(
            PolicyType.HEALTH, List.of("health", "medic", "hospital", "illness", "disease", "cancer", "critical",
                    "surgery", "treatment"),
            PolicyType.LIFE, List.of("family", "income", "protect", "loan", "mortgage", "depend", "life",
                    "secur", "financ", "child", "future"),
            PolicyType.MOTOR, List.of("car", "vehicle", "motor", "bike", "scooter", "accident", "driv", "road"));
    private static final int MAX_GOAL_WORDS = 3;

    public static FitSignals of(InsuranceProduct product, CustomerNeeds needs) {
        return of(product, needs, goalWords(needs.goals()));
    }

    /** {@code words} is {@link #goalWords(String)} of the same needs, computed once for all candidates. */
    static FitSignals of(InsuranceProduct product, CustomerNeeds needs, Set<String> words) {
        Boolean typeRequested = needs.policyType() == null ? null : product.getPolicyType() == needs.policyType();
        List<String> stems = GOAL_STEMS.getOrDefault(product.getPolicyType(), List.of());
        List<String> matched = words.stream()
                .filter(word -> stems.stream().anyMatch(word::startsWith))
                .limit(MAX_GOAL_WORDS)
                .toList();
        Integer preferredMonths = needs.preferredTermYears() == null ? null : needs.preferredTermYears() * 12;
        Integer gap = preferredMonths == null ? null : Math.abs(product.getTermMonths() - preferredMonths);
        return new FitSignals(typeRequested, matched, gap, !words.isEmpty(), product.getTermMonths(), preferredMonths);
    }

    public int points() {
        int points = 0;
        if (Boolean.TRUE.equals(typeRequested)) {
            points += 3;
        }
        if (!goalWords.isEmpty()) {
            points += 2;
        }
        if (termGapMonths != null) {
            if (termGapMonths <= 24) {
                points += 2;
            } else if (termGapMonths <= 60) {
                points += 1;
            }
        }
        return points;
    }

    /** One line of plain facts for the prompt, e.g. "type requested: yes; goal words: car; term 12 vs preferred 36 months; fit 7 of 7". */
    public String describe() {
        String type = typeRequested == null ? "no preferred type given"
                : typeRequested ? "type requested: yes" : "type requested: no";
        String goals = !goalsGiven ? "no goals given"
                : goalWords.isEmpty() ? "goal words for this type: none" : "goal words for this type: " + String.join(", ", goalWords);
        String term = preferredTermMonths == null ? "no preferred term given"
                : "term %d months vs preferred %d months".formatted(productTermMonths, preferredTermMonths);
        return "%s; %s; %s; system fit %d of %d".formatted(type, goals, term, points(), MAX_POINTS);
    }

    static Set<String> goalWords(String goals) {
        if (goals == null || goals.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(goals.toLowerCase(Locale.ROOT).split("[^a-z]+"))
                .filter(word -> !word.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
