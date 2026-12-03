package com.healthdekho.insurance.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;

import com.healthdekho.insurance.ai.AdvisorPick;
import com.healthdekho.insurance.ai.AiProperties;
import com.healthdekho.insurance.ai.CustomerNeeds;
import com.healthdekho.insurance.ai.FitSignals;
import com.healthdekho.insurance.ai.InsuranceAdvisor;
import com.healthdekho.insurance.ai.RuleBasedRanker;
import com.healthdekho.insurance.ai.SuitabilityCalibrator;
import com.healthdekho.insurance.domain.Ages;
import com.healthdekho.insurance.domain.Formats;
import com.healthdekho.insurance.domain.GenerationSource;
import com.healthdekho.insurance.domain.Suitability;
import com.healthdekho.insurance.dto.recommendation.RecommendationRequest;
import com.healthdekho.insurance.dto.recommendation.RecommendationResponse;
import com.healthdekho.insurance.dto.recommendation.RecommendedProductResponse;
import com.healthdekho.insurance.entity.PolicyRecommendation;
import com.healthdekho.insurance.entity.Customer;
import com.healthdekho.insurance.entity.InsuranceProduct;
import com.healthdekho.insurance.exception.BusinessRuleException;
import com.healthdekho.insurance.exception.ResourceNotFoundException;
import com.healthdekho.insurance.repository.PolicyRecommendationRepository;
import com.healthdekho.insurance.repository.CustomerPolicyRepository;
import com.healthdekho.insurance.repository.CustomerRepository;
import com.healthdekho.insurance.repository.InsuranceProductRepository;
import com.healthdekho.insurance.security.AuthenticatedUser;

/**
 * Recommendation flow (architecture §8): eligibility is decided here in Java, the model only ranks
 * the eligible candidates, and whatever it returns is checked against them before it is saved.
 */
@Service
public class RecommendationService {

    static final String FALLBACK_NOTICE =
            "Our AI advisor is unavailable right now, so these suggestions come from our standard matching rules.";

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);
    private static final int MAX_REASON_LENGTH = 1000;
    private static final int MAX_GOAL_LENGTH = 500;

    private final CustomerRepository customers;
    private final InsuranceProductRepository products;
    private final CustomerPolicyRepository policies;
    private final PolicyRecommendationRepository recommendations;
    private final InsuranceAdvisor advisor;
    private final RuleBasedRanker ranker;
    private final AiProperties properties;
    private final Clock clock;

    public RecommendationService(CustomerRepository customers, InsuranceProductRepository products,
                                 CustomerPolicyRepository policies, PolicyRecommendationRepository recommendations,
                                 InsuranceAdvisor advisor, RuleBasedRanker ranker, AiProperties properties,
                                 Clock clock) {
        this.customers = customers;
        this.products = products;
        this.policies = policies;
        this.recommendations = recommendations;
        this.advisor = advisor;
        this.ranker = ranker;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public RecommendationResponse recommend(AuthenticatedUser user, RecommendationRequest input) {
        Customer customer = customers.findById(user.id())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        LocalDate today = LocalDate.now(clock);
        LocalDate dateOfBirth = input.dateOfBirth() != null ? input.dateOfBirth() : customer.getDateOfBirth();
        if (dateOfBirth.isAfter(today)) {
            // bean validation checks this against the system clock; this is the check against the app clock
            throw new BusinessRuleException("DATE_OF_BIRTH_IN_FUTURE", "Date of birth cannot be in the future.");
        }
        String goals = StringUtils.hasText(input.goals()) ? input.goals().trim() : null;
        CustomerNeeds needs = new CustomerNeeds(Ages.ageOn(dateOfBirth, today), goals,
                input.preferredTermYears(), input.policyType());

        List<InsuranceProduct> candidates = candidatesFor(customer, needs, today);
        Outcome outcome = candidates.isEmpty() ? noCandidates(needs) : rank(needs, candidates);

        // one row per recommended product; the model (or "rule-based") is recorded in ai_model
        List<PolicyRecommendation> saved = new ArrayList<>();
        for (ValidPick pick : outcome.picks()) {
            saved.add(recommendations.save(new PolicyRecommendation(customer, pick.product(),
                    goalText(goals, needs), needs.age(), pick.reason(), pick.suitability().name(),
                    outcome.modelName())));
        }
        return toResponse(saved, outcome, needs.age(), OffsetDateTime.now(clock));
    }

    private List<InsuranceProduct> candidatesFor(Customer customer, CustomerNeeds needs, LocalDate today) {
        // registration checks entry age against the profile date of birth, so a product the customer
        // could not register must not be suggested even if the date typed into the form would qualify
        int profileAge = Ages.ageOn(customer.getDateOfBirth(), today);
        Set<Long> held = policies.findByCustomerIdOrderByStartDateDesc(customer.getId()).stream()
                .map(policy -> policy.getProduct().getId())
                .collect(Collectors.toSet());
        return products.findByActiveTrueOrderByPolicyTypeAscPolicyNameAsc().stream()
                .filter(product -> !held.contains(product.getId()))
                .filter(product -> product.acceptsEntryAge(needs.age()) && product.acceptsEntryAge(profileAge))
                .filter(product -> needs.policyType() == null || product.getPolicyType() == needs.policyType())
                .toList();
    }

    private Outcome noCandidates(CustomerNeeds needs) {
        String type = needs.policyType() == null ? "" : needs.policyType().name().toLowerCase(Locale.ROOT) + " ";
        String notice = "There are no %sproducts open to someone aged %d that you don't already hold."
                .formatted(type, needs.age());
        return new Outcome(GenerationSource.RULE_BASED, RuleBasedRanker.NAME, null, RuleBasedRanker.VERSION, null,
                List.of(), notice);
    }

    private Outcome rank(CustomerNeeds needs, List<InsuranceProduct> candidates) {
        try {
            InsuranceAdvisor.Result result = advisor.rank(needs, candidates);
            List<ValidPick> picks = result == null ? List.of() : validate(result.picks(), candidates);
            if (!picks.isEmpty()) {
                return new Outcome(GenerationSource.MODEL, result.modelName(), result.modelVersion(),
                        properties.promptVersion(), result.promptText(), refine(picks, needs), null);
            }
            log.warn("Model answer had no usable picks, using rule-based ranking");
        } catch (RuntimeException ex) {
            // the customer should never see an error because the model is down
            logModelFailure(ex);
        }
        List<AdvisorPick> picks = ranker.rank(needs, candidates, properties.maxRecommendations());
        return new Outcome(GenerationSource.RULE_BASED, RuleBasedRanker.NAME, null, RuleBasedRanker.VERSION, null,
                refine(validate(picks, candidates), needs), FALLBACK_NOTICE);
    }

    /**
     * Replaces any reason that only repeats the customer's goals with the rule-based reason for that product,
     * then calibrates the grades so they separate the picks (see {@link SuitabilityCalibrator}).
     */
    private List<ValidPick> refine(List<ValidPick> picks, CustomerNeeds needs) {
        List<ValidPick> explained = picks.stream()
                .map(pick -> echoesGoals(pick.reason(), needs.goals())
                        ? new ValidPick(pick.product(), ranker.reasonFor(pick.product(), needs), pick.suitability())
                        : pick)
                .toList();
        List<Suitability> grades = SuitabilityCalibrator.calibrate(
                explained.stream().map(ValidPick::suitability).toList(),
                explained.stream().map(pick -> FitSignals.of(pick.product(), needs).points()).toList());
        List<ValidPick> refined = new ArrayList<>(explained.size());
        for (int i = 0; i < explained.size(); i++) {
            ValidPick pick = explained.get(i);
            if (pick.suitability() != grades.get(i)) {
                log.info("Suitability of {} adjusted from {} to {}", pick.product().getProductCode(),
                        pick.suitability(), grades.get(i));
            }
            refined.add(new ValidPick(pick.product(), pick.reason(), grades.get(i)));
        }
        return refined;
    }

    /** True when the reason is the customer's goals again, with little or nothing added. */
    static boolean echoesGoals(String reason, String goals) {
        if (goals == null) {
            return false;
        }
        String said = normalized(reason);
        String asked = normalized(goals);
        if (asked.isEmpty()) {
            return false;
        }
        return said.equals(asked) || (said.contains(asked) && said.length() <= asked.length() + 15);
    }

    private static String normalized(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Keeps picks whose code is a candidate, first occurrence only, capped at the configured maximum. */
    private List<ValidPick> validate(List<AdvisorPick> picks, List<InsuranceProduct> candidates) {
        if (picks == null) {
            return List.of();
        }
        Map<String, InsuranceProduct> byCode = candidates.stream()
                .collect(Collectors.toMap(InsuranceProduct::getProductCode, Function.identity()));
        Set<String> seen = new HashSet<>();
        List<ValidPick> valid = new ArrayList<>();
        for (AdvisorPick pick : picks) {
            if (valid.size() == properties.maxRecommendations()) {
                break;
            }
            if (pick == null || pick.productCode() == null || pick.suitability() == null
                    || !StringUtils.hasText(pick.reason())) {
                continue;
            }
            String code = pick.productCode().trim().toUpperCase(Locale.ROOT);
            InsuranceProduct product = byCode.get(code);
            if (product == null) {
                log.info("Dropped recommended code {}: not an eligible candidate", code);
                continue;
            }
            if (seen.add(code)) {
                valid.add(new ValidPick(product, truncate(pick.reason().trim()), pick.suitability()));
            }
        }
        return valid;
    }

    /** Says which kind of failure it was, so an operator can tell a bad key from a provider outage. */
    private static void logModelFailure(RuntimeException ex) {
        if (ex instanceof ResourceAccessException io) {
            // the root cause's type (ConnectException, SocketTimeoutException) tells an outage from a slow model
            log.warn("Model unreachable, using rule-based ranking: {}", io.getMostSpecificCause().toString());
        } else if (ex instanceof NonTransientAiException) {
            log.warn("Model rejected the request (check AI_API_KEY and AI_MODEL), using rule-based ranking: {}",
                    ex.getMessage());
        } else if (ex instanceof TransientAiException) {
            log.warn("Model temporarily unavailable after retries, using rule-based ranking: {}", ex.getMessage());
        } else {
            log.warn("Model call failed, using rule-based ranking: {}", ex.toString());
        }
    }

    private static String truncate(String reason) {
        return reason.length() <= MAX_REASON_LENGTH ? reason : reason.substring(0, MAX_REASON_LENGTH);
    }

    /** customer_goal holds the goals as typed, plus any preferred term or type, so the row is self-explanatory. */
    private static String goalText(String goals, CustomerNeeds needs) {
        List<String> parts = new ArrayList<>();
        if (goals != null) {
            parts.add(goals);
        }
        if (needs.preferredTermYears() != null) {
            parts.add("Preferred term: " + Formats.years(needs.preferredTermYears()));
        }
        if (needs.policyType() != null) {
            parts.add("Preferred type: " + needs.policyType().name());
        }
        String text = String.join(". ", parts);
        return text.isEmpty() ? null : text.length() <= MAX_GOAL_LENGTH ? text : text.substring(0, MAX_GOAL_LENGTH);
    }

    private static RecommendationResponse toResponse(List<PolicyRecommendation> saved, Outcome outcome, int age,
                                                     OffsetDateTime generatedAt) {
        List<RecommendedProductResponse> items = new ArrayList<>();
        for (int i = 0; i < saved.size(); i++) {
            PolicyRecommendation row = saved.get(i);
            InsuranceProduct p = row.getProduct();
            items.add(new RecommendedProductResponse(row.getId(), i + 1, p.getProductCode(),
                    p.getPolicyName(), p.getPolicyType(), p.getTermMonths(), p.getSumInsured(),
                    p.getPremiumFrequency(), p.getPremiumAmount(), row.getRecommendationReason(),
                    outcome.picks().get(i).suitability()));
        }
        Long requestId = saved.isEmpty() ? null : saved.get(0).getId();
        return new RecommendationResponse(requestId, age, outcome.source(), outcome.modelName(), generatedAt,
                outcome.notice(), items);
    }

    private record ValidPick(InsuranceProduct product, String reason, Suitability suitability) {
    }

    private record Outcome(GenerationSource source, String modelName, String modelVersion, String promptVersion,
                           String promptText, List<ValidPick> picks, String notice) {
    }
}
