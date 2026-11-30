package com.healthdekho.insurance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.healthdekho.insurance.support.IntegrationTest;
import com.healthdekho.insurance.support.TestClockConfig;

class PolicyRegistrationApiTest extends IntegrationTest {

    // seed data (data.sql): Rahul holds HEALTH001; Neha (34 on TODAY) holds nothing.
    // Products: LIFE001, HEALTH001, MOTOR001, HEALTH002, all active.
    private static final LocalDate TODAY = TestClockConfig.TODAY;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void dashboardListsTheSignedInCustomersPolicies() throws Exception {
        mvc.perform(get("/api/customers/me/policies").header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].policyNumber").value("HDK-2026-1001"))
                .andExpect(jsonPath("$[0].productCode").value("HEALTH001"))
                .andExpect(jsonPath("$[0].policyName").value("Health Plus Plan"))
                .andExpect(jsonPath("$[0].policyType").value("HEALTH"))
                .andExpect(jsonPath("$[0].termMonths").value(60))
                .andExpect(jsonPath("$[0].startDate").value("2026-01-01"))
                .andExpect(jsonPath("$[0].maturityDate").value("2031-01-01"))
                .andExpect(jsonPath("$[0].premiumFrequency").value("MONTHLY"))
                .andExpect(jsonPath("$[0].premiumAmount").value(1200.00))
                .andExpect(jsonPath("$[0].sumInsured").value(500000.00))
                .andExpect(jsonPath("$[0].totalPremiumPayable").value(72000.00))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }

    @Test
    void customerWithoutPoliciesGetsAnEmptyList() throws Exception {
        mvc.perform(get("/api/customers/me/policies").header("Authorization", bearer(NEHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void availableProductsExcludeHeldAndInactiveProducts() throws Exception {
        addProduct("OLD001", "LIFE", 18, 60, false);

        mvc.perform(get("/api/products/available").header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[*].productCode", not(hasItem("HEALTH001"))))
                .andExpect(jsonPath("$[*].productCode", not(hasItem("OLD001"))));

        mvc.perform(get("/api/products/available").header("Authorization", bearer(NEHA)))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[*].productCode", hasItem("HEALTH001")));
    }

    @Test
    void singleProductIsReturnedOnlyWhileActive() throws Exception {
        addProduct("OLD001", "LIFE", 18, 60, false);
        String token = bearer(NEHA);
        mvc.perform(get("/api/products/MOTOR001").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyName").value("Motor Shield Plan"))
                .andExpect(jsonPath("$.policyType").value("MOTOR"))
                .andExpect(jsonPath("$.termMonths").value(12))
                .andExpect(jsonPath("$.maxEntryAge").value(80))
                .andExpect(jsonPath("$.description").isNotEmpty());
        mvc.perform(get("/api/products/OLD001").header("Authorization", token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/products/NO-SUCH").header("Authorization", token))
                .andExpect(status().isNotFound());
    }

    @Test
    void previewFillsCustomerAndProductAndCalculatesFromToday() throws Exception {
        mvc.perform(get("/api/policies/registration-preview").param("productCode", "LIFE001")
                        .header("Authorization", bearer(NEHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customer.fullName").value("Neha Singh"))
                .andExpect(jsonPath("$.customer.dateOfBirth").value("1992-11-25"))
                .andExpect(jsonPath("$.customer.email").value(NEHA))
                .andExpect(jsonPath("$.customer.phone").value("9876543213"))
                .andExpect(jsonPath("$.product.productCode").value("LIFE001"))
                .andExpect(jsonPath("$.product.premiumAmount").value(850.00))
                .andExpect(jsonPath("$.startDate").value("2026-11-25"))
                .andExpect(jsonPath("$.maturityDate").value("2036-11-25"))
                .andExpect(jsonPath("$.installmentCount").value(120))
                .andExpect(jsonPath("$.totalPremiumPayable").value(102000.00))
                .andExpect(jsonPath("$.ageAtStart").value(34))
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.ineligibilityReason").value(nullValue()));
    }

    @Test
    void previewReportsIneligibilityInsteadOfFailing() throws Exception {
        addProduct("SENIOR001", "HEALTH", 55, 75, true);

        mvc.perform(get("/api/policies/registration-preview").param("productCode", "SENIOR001")
                        .param("startDate", "2026-12-01")
                        .header("Authorization", bearer(NEHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value("2026-12-01"))
                .andExpect(jsonPath("$.maturityDate").value("2031-12-01"))
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.ineligibilityReason")
                        .value("Customer age 34 is outside the entry age 55–75 for this product."));

        mvc.perform(get("/api/policies/registration-preview").param("productCode", "HEALTH001")
                        .header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.ineligibilityReason").value(matchesPattern("You already hold .*")));
    }

    @Test
    void previewRejectsStartDateOutsideTheWindow() throws Exception {
        mvc.perform(get("/api/policies/registration-preview").param("productCode", "LIFE001")
                        .param("startDate", TODAY.plusDays(91).toString())
                        .header("Authorization", bearer(NEHA)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("START_DATE_OUT_OF_RANGE"));
    }

    @Test
    void registrationCreatesPolicyWithFullSchedule() throws Exception {
        String token = bearer(NEHA);
        String body = register(token, Map.of("productCode", "MOTOR001", "startDate", TODAY.toString()))
                .andExpect(status().isCreated())
                // the seed data ends at HDK-2026-1003
                .andExpect(jsonPath("$.policyNumber").value("HDK-2026-1004"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.policy.productCode").value("MOTOR001"))
                .andExpect(jsonPath("$.policy.startDate").value("2026-11-25"))
                .andExpect(jsonPath("$.policy.maturityDate").value("2027-11-25"))
                .andExpect(jsonPath("$.policy.premiumFrequency").value("MONTHLY"))
                .andExpect(jsonPath("$.policy.totalPremiumPayable").value(18000.00))
                .andExpect(jsonPath("$.policy.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        String policyNumber = json.readTree(body).get("policyNumber").asText();

        Map<String, Object> policy = jdbc.queryForMap("""
                select policy_term_years, premium_amount, sum_insured, policy_status
                from customer_policies where policy_number = ?""", policyNumber);
        assertThat(policy.get("policy_term_years")).isEqualTo(1);
        assertThat(policy.get("premium_amount").toString()).isEqualTo("1500.00");
        assertThat(policy.get("policy_status")).isEqualTo("ACTIVE");

        Map<String, Object> schedule = jdbc.queryForMap("""
                select count(*) as installments, min(i.due_date) as first_due, max(i.due_date) as last_due,
                       sum(i.premium_amount) as total, min(i.grace_period_end_date) as first_grace
                from premium_installments i join customer_policies p on p.policy_id = i.policy_id
                where p.policy_number = ?""", policyNumber);
        assertThat(schedule.get("installments")).isEqualTo(12L);
        assertThat(schedule.get("first_due").toString()).isEqualTo("2026-11-25");
        assertThat(schedule.get("first_grace").toString()).isEqualTo("2026-12-25");
        assertThat(schedule.get("last_due").toString()).isEqualTo("2027-10-25");
        assertThat(schedule.get("total").toString()).isEqualTo("18000.00");

        mvc.perform(get("/api/customers/me/policies").header("Authorization", token))
                .andExpect(jsonPath("$[0].policyNumber").value(policyNumber));
        mvc.perform(get("/api/products/available").header("Authorization", token))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[*].productCode", not(hasItem("MOTOR001"))));
    }

    @Test
    void customerCanRegisterFromTheirOwnRecommendation() throws Exception {
        register(bearer(NEHA), Map.of("productCode", "LIFE001", "startDate", TODAY.toString(),
                "recommendationItemId", recommendationId(NEHA, "LIFE001")))
                .andExpect(status().isCreated());
    }

    @Test
    void secondRegistrationOfTheSameProductIsAConflict() throws Exception {
        register(bearer(RAHUL), Map.of("productCode", "HEALTH001", "startDate", TODAY.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_POLICY"));
    }

    @Test
    void ageOutsideTheEntryBandIsRejected() throws Exception {
        addProduct("SENIOR001", "HEALTH", 55, 75, true);

        register(bearer(NEHA), Map.of("productCode", "SENIOR001", "startDate", TODAY.toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ENTRY_AGE_NOT_ELIGIBLE"))
                .andExpect(jsonPath("$.detail").value("Customer age 34 is outside the entry age 55–75 for this product."));
    }

    @Test
    void startDateInThePastOrTooFarAheadIsRejected() throws Exception {
        String token = bearer(NEHA);
        register(token, Map.of("productCode", "LIFE001", "startDate", TODAY.minusDays(1).toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("START_DATE_OUT_OF_RANGE"));
        register(token, Map.of("productCode", "LIFE001", "startDate", TODAY.plusDays(91).toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("START_DATE_OUT_OF_RANGE"));
        register(token, Map.of("productCode", "LIFE001", "startDate", TODAY.plusDays(90).toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyNumber").value("HDK-2027-1004"));
    }

    @Test
    void inactiveProductCannotBeRegistered() throws Exception {
        addProduct("OLD001", "LIFE", 18, 60, false);

        register(bearer(NEHA), Map.of("productCode", "OLD001", "startDate", TODAY.toString()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_AVAILABLE"));
    }

    @Test
    void missingStartDateIsAFieldError() throws Exception {
        register(bearer(NEHA), Map.of("productCode", "LIFE001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.startDate").value("Start date is required"));
    }

    @Test
    void recommendationOfAnotherCustomerIsRejected() throws Exception {
        // Rahul's recommendation for HEALTH002, a product Neha could otherwise register
        register(bearer(NEHA), Map.of("productCode", "HEALTH002", "startDate", TODAY.toString(),
                "recommendationItemId", recommendationId(RAHUL, "HEALTH002")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_RECOMMENDATION_ITEM"));
    }

    @Test
    void recommendationForADifferentProductIsRejected() throws Exception {
        // Neha's own recommendation, but for LIFE001
        register(bearer(NEHA), Map.of("productCode", "MOTOR001", "startDate", TODAY.toString(),
                "recommendationItemId", recommendationId(NEHA, "LIFE001")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_RECOMMENDATION_ITEM"));
    }

    @Test
    void staffCannotUseRegistrationEndpoints() throws Exception {
        String token = bearer(OPS);
        register(token, Map.of("productCode", "LIFE001", "startDate", TODAY.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/policies/registration-preview").param("productCode", "LIFE001")
                        .header("Authorization", token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/products/available").header("Authorization", token))
                .andExpect(status().isForbidden());
    }

    @Test
    void badlyFormattedStartDateIsAFieldError() throws Exception {
        register(bearer(NEHA), Map.of("productCode", "HEALTH001", "startDate", "01-12-2026"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.startDate").value("Enter a date as yyyy-mm-dd."));
    }

    /** Extra product for one test; rolled back with the test. Five years, monthly. */
    private void addProduct(String code, String type, int minAge, int maxAge, boolean active) {
        jdbc.update("""
                insert into insurance_products (product_code, policy_name, policy_type, policy_term_years,
                    sum_insured, premium_frequency, premium_amount, min_entry_age, max_entry_age, active)
                values (?, ?, ?, 5, 300000, 'MONTHLY', 900, ?, ?, ?)""",
                code, code + " Plan", type, minAge, maxAge, active);
    }

    private long recommendationId(String email, String productCode) {
        return jdbc.queryForObject("""
                select min(r.recommendation_id) from policy_recommendations r
                join customers c on c.customer_id = r.customer_id
                join insurance_products p on p.product_id = r.product_id
                where c.email = ? and p.product_code = ?""", Long.class, email, productCode);
    }

    private ResultActions register(String token, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/policies")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
