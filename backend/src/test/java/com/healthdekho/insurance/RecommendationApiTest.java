package com.healthdekho.insurance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.healthdekho.insurance.ai.AdvisorPick;
import com.healthdekho.insurance.ai.InsuranceAdvisor;
import com.healthdekho.insurance.domain.Suitability;
import com.healthdekho.insurance.support.IntegrationTest;

class RecommendationApiTest extends IntegrationTest {

    // seed data: Rahul (36) holds HEALTH001; Neha (34) holds nothing.
    // Products: LIFE001 (18-60), HEALTH001 (18-65), MOTOR001 (18-80), HEALTH002 (18-65).

    @MockitoBean
    InsuranceAdvisor advisor;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void rahulNeverGetsTheHealthPlanHeAlreadyHolds() throws Exception {
        modelReturns("HEALTH001", "HEALTH002");

        recommend(RAHUL, "{\"goals\":\"health cover for my family\",\"policyType\":\"HEALTH\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("MODEL"))
                .andExpect(jsonPath("$.calculatedAge").value(36))
                .andExpect(jsonPath("$.items[*].productCode").value(not(hasItem("HEALTH001"))))
                .andExpect(jsonPath("$.items[0].productCode").value("HEALTH002"))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[0].premiumAmount").value(2000.00));
    }

    @Test
    void oneRowPerRecommendedProductIsPersisted() throws Exception {
        modelReturns("HEALTH001", "HEALTH002");

        String body = recommend(NEHA, "{\"goals\":\"health cover for my parents\",\"policyType\":\"HEALTH\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        JsonNode response = json.readTree(body);
        long firstId = response.get("items").get(0).get("itemId").asLong();
        long secondId = response.get("items").get(1).get("itemId").asLong();
        assertThat(response.get("requestId").asLong()).isEqualTo(firstId);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                select c.email, p.product_code, r.customer_goal, r.customer_age, r.recommendation_reason,
                       r.suitability_description, r.ai_model, r.created_at
                from policy_recommendations r
                join customers c on c.customer_id = r.customer_id
                join insurance_products p on p.product_id = r.product_id
                where r.recommendation_id in (?, ?) order by r.recommendation_id""", firstId, secondId);
        assertThat(rows).extracting(row -> row.get("product_code")).containsExactly("HEALTH001", "HEALTH002");
        assertThat(rows.getFirst())
                .containsEntry("email", NEHA)
                .containsEntry("customer_goal", "health cover for my parents. Preferred type: HEALTH")
                .containsEntry("customer_age", 34)
                .containsEntry("recommendation_reason", "Matches what you described.")
                .containsEntry("suitability_description", "HIGH")
                .containsEntry("ai_model", "gpt-4o-mini");
        assertThat(rows.getFirst().get("created_at")).isNotNull();
    }

    @Test
    void modelFailureFallsBackToRulesWithoutAnError() throws Exception {
        when(advisor.rank(any(), anyList())).thenThrow(new IllegalStateException("AI API key is not configured"));

        String body = recommend(NEHA, "{\"goals\":\"medical and hospital costs\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("RULE_BASED"))
                .andExpect(jsonPath("$.modelName").value("rule-based"))
                .andExpect(jsonPath("$.notice").isNotEmpty())
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].policyType").value("HEALTH"))
                .andReturn().getResponse().getContentAsString();

        long firstId = json.readTree(body).get("items").get(0).get("itemId").asLong();
        assertThat(jdbc.queryForObject("select ai_model from policy_recommendations where recommendation_id = ?",
                String.class, firstId)).isEqualTo("rule-based");
    }

    @Test
    void noEligibleProductsSkipsTheModelAndExplains() throws Exception {
        long before = recommendationCount();

        recommend(NEHA, "{\"dateOfBirth\":\"1940-01-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculatedAge").value(86))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.notice").isNotEmpty());

        verifyNoInteractions(advisor);
        assertThat(recommendationCount()).isEqualTo(before);
    }

    @Test
    void inactiveProductIsNeverRecommended() throws Exception {
        addProduct("OLDHEALTH", 18, 65, false);
        modelReturns("OLDHEALTH", "HEALTH001");

        recommend(NEHA, "{\"policyType\":\"HEALTH\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].productCode").value(everyItem(not("OLDHEALTH"))))
                .andExpect(jsonPath("$.items[0].productCode").value("HEALTH001"));
    }

    @Test
    void requestWithNoInputsIsRejected() throws Exception {
        recommend(NEHA, "{\"goals\":\"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.recommendationRequest").isNotEmpty());
        verifyNoInteractions(advisor);
    }

    @Test
    void futureDateOfBirthIsRejected() throws Exception {
        recommend(NEHA, "{\"dateOfBirth\":\"2030-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.dateOfBirth").value("Date of birth cannot be in the future"));
    }

    @Test
    void outOfRangeTermAndLongGoalsAreRejected() throws Exception {
        String goals = "a".repeat(501);
        recommend(NEHA, "{\"goals\":\"" + goals + "\",\"preferredTermYears\":41}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.goals").isNotEmpty())
                .andExpect(jsonPath("$.errors.preferredTermYears").isNotEmpty());
    }

    @Test
    void staffCannotAskForRecommendations() throws Exception {
        recommend(OPS, "{\"goals\":\"health\"}").andExpect(status().isForbidden());
    }

    @Test
    void anonymousCallerIsRejected() throws Exception {
        mvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON).content("{\"goals\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void productsTheProfileAgeCannotRegisterAreNotSuggestedEvenForAnOlderTypedDateOfBirth() throws Exception {
        // Neha is 34 on her profile; SENIOR001 needs 55-75, and registration checks the profile age
        addProduct("SENIOR001", 55, 75, true);
        modelReturns("SENIOR001", "HEALTH001");

        recommend(NEHA, "{\"dateOfBirth\":\"1970-05-05\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculatedAge").value(56))
                .andExpect(jsonPath("$.items[*].productCode", not(hasItem("SENIOR001"))))
                .andExpect(jsonPath("$.items[*].productCode", hasItem("HEALTH001")));
    }

    @Test
    void fractionalTermIsRejectedNotTruncated() throws Exception {
        recommend(NEHA, "{\"preferredTermYears\":2.7}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.preferredTermYears").value("Enter a whole number."));
    }

    @Test
    void preferredTermIsStoredWithTheGoal() throws Exception {
        modelReturns("LIFE001");

        String body = recommend(NEHA, "{\"preferredTermYears\":20}")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        long id = json.readTree(body).get("items").get(0).get("itemId").asLong();
        assertThat(jdbc.queryForObject(
                "select customer_goal from policy_recommendations where recommendation_id = ?",
                String.class, id)).isEqualTo("Preferred term: 20 years");
    }

    @Test
    void unknownPolicyTypeListsTheAllowedValues() throws Exception {
        recommend(NEHA, "{\"policyType\":\"CAR\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.policyType").value("Choose one of: LIFE, HEALTH, MOTOR."));
    }

    /** Extra HEALTH product for one test; rolled back with the test. */
    private void addProduct(String code, int minAge, int maxAge, boolean active) {
        jdbc.update("""
                insert into insurance_products (product_code, policy_name, policy_type, policy_term_years,
                    sum_insured, premium_frequency, premium_amount, min_entry_age, max_entry_age, active)
                values (?, ?, 'HEALTH', 5, 300000, 'MONTHLY', 900, ?, ?, ?)""",
                code, code + " Plan", minAge, maxAge, active);
    }

    private long recommendationCount() {
        return jdbc.queryForObject("select count(*) from policy_recommendations", Long.class);
    }

    private ResultActions recommend(String email, String body) throws Exception {
        return mvc.perform(post("/api/recommendations")
                .header("Authorization", bearer(email))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void modelReturns(String... codes) {
        List<AdvisorPick> picks = Arrays.stream(codes)
                .map(code -> new AdvisorPick(code, "Matches what you described.", Suitability.HIGH))
                .toList();
        when(advisor.rank(any(), anyList())).thenReturn(new InsuranceAdvisor.Result(picks, "gpt-4o-mini",
                "gpt-4o-mini-2024-07-18", "prompt sent to the model"));
    }
}
