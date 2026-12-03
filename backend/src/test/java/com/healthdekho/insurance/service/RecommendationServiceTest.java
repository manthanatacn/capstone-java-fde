package com.healthdekho.insurance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.healthdekho.insurance.ai.AdvisorPick;
import com.healthdekho.insurance.ai.AiProperties;
import com.healthdekho.insurance.ai.CustomerNeeds;
import com.healthdekho.insurance.ai.InsuranceAdvisor;
import com.healthdekho.insurance.ai.RuleBasedRanker;
import com.healthdekho.insurance.domain.GenerationSource;
import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;
import com.healthdekho.insurance.domain.Role;
import com.healthdekho.insurance.domain.Suitability;
import com.healthdekho.insurance.dto.recommendation.RecommendationRequest;
import com.healthdekho.insurance.dto.recommendation.RecommendationResponse;
import com.healthdekho.insurance.dto.recommendation.RecommendedProductResponse;
import com.healthdekho.insurance.entity.Customer;
import com.healthdekho.insurance.entity.CustomerPolicy;
import com.healthdekho.insurance.entity.InsuranceProduct;
import com.healthdekho.insurance.entity.PolicyRecommendation;
import com.healthdekho.insurance.repository.PolicyRecommendationRepository;
import com.healthdekho.insurance.repository.CustomerPolicyRepository;
import com.healthdekho.insurance.repository.CustomerRepository;
import com.healthdekho.insurance.repository.InsuranceProductRepository;
import com.healthdekho.insurance.security.AuthenticatedUser;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private static final AuthenticatedUser USER = new AuthenticatedUser(1L, "rahul@gmail.com", "Rahul Sharma", Role.CUSTOMER);

    @Mock CustomerRepository customers;
    @Mock InsuranceProductRepository products;
    @Mock CustomerPolicyRepository policies;
    @Mock PolicyRecommendationRepository recommendations;
    @Mock InsuranceAdvisor advisor;
    @Captor ArgumentCaptor<List<InsuranceProduct>> candidatesCaptor;

    // aged 36 on TODAY
    private final Customer customer = withId(new Customer("Rahul Sharma", LocalDate.of(1990, 4, 15),
            "rahul@gmail.com", "9876543210", "Delhi"), 1L);
    private final InsuranceProduct heldLife = product(1L, "LIFE001", PolicyType.LIFE, 18, 60);
    private final InsuranceProduct health = product(2L, "HEALTH001", PolicyType.HEALTH, 18, 65);
    private final InsuranceProduct motor = product(3L, "MOTOR001", PolicyType.MOTOR, 21, 55);
    private final InsuranceProduct family = product(4L, "HEALTH002", PolicyType.HEALTH, 25, 60);
    private final InsuranceProduct life2 = product(5L, "LIFE002", PolicyType.LIFE, 30, 55);
    private final InsuranceProduct seniorsOnly = product(6L, "HEALTH-SENIOR", PolicyType.HEALTH, 55, 75);

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(TODAY.atTime(10, 0).atZone(ZONE).toInstant(), ZONE);
        service = new RecommendationService(customers, products, policies, recommendations, advisor, new RuleBasedRanker(),
                new AiProperties("rec-v1", 3), clock);
        when(customers.findById(1L)).thenReturn(Optional.of(customer));
        when(policies.findByCustomerIdOrderByStartDateDesc(1L)).thenReturn(List.of(
                new CustomerPolicy("HDK-2026-1001", customer, heldLife, TODAY, TODAY.plusYears(10),
                        new BigDecimal("102000.00"))));
        when(products.findByActiveTrueOrderByPolicyTypeAscPolicyNameAsc())
                .thenReturn(List.of(heldLife, health, family, motor, life2, seniorsOnly));
        // not every test saves (no picks means no rows), so this stub is lenient
        lenient().when(recommendations.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void hallucinatedCodesAreDropped() {
        modelReturns(pick("FAKE-999"), pick("HEALTH001"), pick("motor001 "));

        RecommendationResponse response = service.recommend(USER, goals("health"));

        assertThat(response.source()).isEqualTo(GenerationSource.MODEL);
        assertThat(response.items()).extracting(RecommendedProductResponse::productCode)
                .containsExactly("HEALTH001", "MOTOR001");
        assertThat(response.items()).extracting(RecommendedProductResponse::rank).containsExactly(1, 2);
        assertThat(response.notice()).isNull();
    }

    @Test
    void duplicatesAreDropped() {
        modelReturns(pick("HEALTH001"), pick("HEALTH001"), pick("LIFE002"));

        RecommendationResponse response = service.recommend(USER, goals("health"));

        assertThat(response.items()).extracting(RecommendedProductResponse::productCode)
                .containsExactly("HEALTH001", "LIFE002");
    }

    @Test
    void heldAndIneligibleProductsAreNeverSentOrReturned() {
        modelReturns(pick("LIFE001"), pick("HEALTH-SENIOR"), pick("HEALTH002"));

        RecommendationResponse response = service.recommend(USER, goals("cover"));

        verify(advisor).rank(any(), candidatesCaptor.capture());
        assertThat(candidatesCaptor.getValue()).extracting(InsuranceProduct::getProductCode)
                .doesNotContain("LIFE001", "HEALTH-SENIOR");
        assertThat(response.items()).extracting(RecommendedProductResponse::productCode)
                .containsExactly("HEALTH002");
    }

    @Test
    void typeFilterIsAppliedBeforeTheModelCall() {
        modelReturns(pick("HEALTH001"));

        service.recommend(USER, new RecommendationRequest(null, null, null, PolicyType.HEALTH));

        verify(advisor).rank(any(), candidatesCaptor.capture());
        assertThat(candidatesCaptor.getValue()).extracting(InsuranceProduct::getProductCode)
                .containsExactly("HEALTH001", "HEALTH002");
    }

    @Test
    void resultIsCappedAtTheConfiguredMaximum() {
        modelReturns(pick("HEALTH001"), pick("HEALTH002"), pick("MOTOR001"), pick("LIFE002"));

        RecommendationResponse response = service.recommend(USER, goals("anything"));

        assertThat(response.items()).hasSize(3);
    }

    @Test
    void modelExceptionFallsBackToRuleBasedRanking() {
        when(advisor.rank(any(), anyList())).thenThrow(new RuntimeException("connection refused"));

        RecommendationResponse response = service.recommend(USER, goals("hospital bills"));

        assertThat(response.source()).isEqualTo(GenerationSource.RULE_BASED);
        assertThat(response.modelName()).isEqualTo(RuleBasedRanker.NAME);
        assertThat(response.notice()).isEqualTo(RecommendationService.FALLBACK_NOTICE);
        assertThat(response.items()).isNotEmpty().first()
                .extracting(RecommendedProductResponse::policyType).isEqualTo(PolicyType.HEALTH);
    }

    @Test
    void emptyModelAnswerFallsBack() {
        modelReturns();

        assertThat(service.recommend(USER, goals("health")).source()).isEqualTo(GenerationSource.RULE_BASED);
    }

    @Test
    void answerWithOnlyInvalidCodesFallsBack() {
        modelReturns(pick("LIFE001"), pick("NOPE"));

        RecommendationResponse response = service.recommend(USER, goals("health"));

        assertThat(response.source()).isEqualTo(GenerationSource.RULE_BASED);
        assertThat(response.items()).isNotEmpty()
                .extracting(RecommendedProductResponse::productCode).doesNotContain("LIFE001", "NOPE");
    }

    @Test
    void picksWithoutReasonOrSuitabilityAreDropped() {
        modelReturns(new AdvisorPick("HEALTH001", " ", Suitability.HIGH),
                new AdvisorPick("HEALTH002", "Good fit.", null), pick("MOTOR001"));

        RecommendationResponse response = service.recommend(USER, goals("health"));

        assertThat(response.items()).extracting(RecommendedProductResponse::productCode).containsExactly("MOTOR001");
    }

    @Test
    void noCandidatesMeansNoModelCallAndAnExplanation() {
        RecommendationRequest eightyYearsOld = new RecommendationRequest(LocalDate.of(1946, 1, 1), null, null, null);

        RecommendationResponse response = service.recommend(USER, eightyYearsOld);

        verifyNoInteractions(advisor);
        assertThat(response.calculatedAge()).isEqualTo(80);
        assertThat(response.source()).isEqualTo(GenerationSource.RULE_BASED);
        assertThat(response.items()).isEmpty();
        assertThat(response.notice()).contains("no products open to someone aged 80");
        verify(recommendations, never()).save(any());
    }

    @Test
    void ageComesFromTheProfileUnlessADateOfBirthIsGiven() {
        modelReturns(pick("HEALTH001"));

        assertThat(service.recommend(USER, goals("health")).calculatedAge()).isEqualTo(36);
        assertThat(service.recommend(USER, new RecommendationRequest(LocalDate.of(2000, 11, 26), null, null, null))
                .calculatedAge()).isEqualTo(25);
    }

    @Test
    void oneRowIsSavedPerRecommendedProduct() {
        when(advisor.rank(any(), anyList())).thenReturn(new InsuranceAdvisor.Result(
                List.of(pick("HEALTH001"), new AdvisorPick("HEALTH002", "Covers the family.", Suitability.HIGH)),
                "gpt-4o-mini", "gpt-4o-mini-2024-07-18", "the prompt"));
        ArgumentCaptor<PolicyRecommendation> saved = ArgumentCaptor.forClass(PolicyRecommendation.class);

        service.recommend(USER, new RecommendationRequest(null, "  health  ", 1, null));

        verify(recommendations, times(2)).save(saved.capture());
        List<PolicyRecommendation> rows = saved.getAllValues();
        assertThat(rows).extracting(row -> row.getProduct().getProductCode()).containsExactly("HEALTH001", "HEALTH002");
        PolicyRecommendation second = rows.get(1);
        assertThat(second.getCustomer()).isSameAs(customer);
        assertThat(second.getCustomerGoal()).isEqualTo("health. Preferred term: 1 year");
        assertThat(second.getCustomerAge()).isEqualTo(36);
        assertThat(second.getRecommendationReason()).isEqualTo("Covers the family.");
        // the model graded it HIGH below a MEDIUM pick; grades never rise down the list
        assertThat(second.getSuitabilityDescription()).isEqualTo("MEDIUM");
        assertThat(second.getAiModel()).isEqualTo("gpt-4o-mini");
    }

    @Test
    void onlyTheFirstPickCanBeHigh() {
        modelReturns(new AdvisorPick("HEALTH001", "Covers hospital bills for you.", Suitability.HIGH),
                new AdvisorPick("HEALTH002", "Covers your whole family.", Suitability.HIGH),
                new AdvisorPick("LIFE002", "Protects your family's income.", Suitability.HIGH));

        RecommendationResponse response = service.recommend(USER, goals("health cover for my family"));

        assertThat(response.items()).extracting(RecommendedProductResponse::suitability)
                .containsExactly(Suitability.HIGH, Suitability.MEDIUM, Suitability.MEDIUM);
    }

    @Test
    void threeEqualGradesAreSpread() {
        modelReturns(pick("HEALTH001"), pick("HEALTH002"), pick("LIFE002"));

        RecommendationResponse response = service.recommend(USER, goals("health cover for my family"));

        assertThat(response.items()).extracting(RecommendedProductResponse::suitability)
                .containsExactly(Suitability.MEDIUM, Suitability.MEDIUM, Suitability.LOW);
    }

    @Test
    void highNeedsSupportFromTheFitSignals() {
        modelReturns(new AdvisorPick("MOTOR001", "Covers your car against damage.", Suitability.HIGH));

        // no goal word, type or term points at motor cover, so HIGH is not backed by anything
        RecommendationResponse response = service.recommend(USER, goals("something affordable"));

        assertThat(response.items()).extracting(RecommendedProductResponse::suitability)
                .containsExactly(Suitability.MEDIUM);
    }

    @Test
    void aReasonThatOnlyRepeatsTheGoalsIsReplaced() {
        modelReturns(new AdvisorPick("HEALTH001", "Health cover for my family.", Suitability.HIGH));

        RecommendationResponse response = service.recommend(USER, goals("health cover for my family"));

        assertThat(response.items().getFirst().reason())
                .isNotEqualToIgnoringCase("Health cover for my family.")
                .contains("Your goals mention health");
    }

    @Test
    void echoesGoalsSpotsCopiedGoalsOnly() {
        assertThat(RecommendationService.echoesGoals("I wanted something for my XUV", "I wanted something for my XUV"))
                .isTrue();
        assertThat(RecommendationService.echoesGoals("Need cover for my CAR.", "need cover for my car")).isTrue();
        assertThat(RecommendationService.echoesGoals(
                "This plan provides cover for your CAR, which is the primary goal you mentioned.", "car")).isFalse();
        assertThat(RecommendationService.echoesGoals("Covers your parents.", null)).isFalse();
    }

    private void modelReturns(AdvisorPick... picks) {
        when(advisor.rank(any(CustomerNeeds.class), anyList()))
                .thenReturn(new InsuranceAdvisor.Result(List.of(picks), "gpt-4o-mini", null, "prompt"));
    }

    private static AdvisorPick pick(String code) {
        return new AdvisorPick(code, "Fits your goals.", Suitability.MEDIUM);
    }

    private static RecommendationRequest goals(String goals) {
        return new RecommendationRequest(null, goals, null, null);
    }

    private static InsuranceProduct product(Long id, String code, PolicyType type, int minAge, int maxAge) {
        InsuranceProduct product = new InsuranceProduct(code, code + " plan", type, 10,
                PremiumFrequency.YEARLY, new BigDecimal("5000.00"), new BigDecimal("500000.00"), minAge, maxAge);
        return withId(product, id);
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
