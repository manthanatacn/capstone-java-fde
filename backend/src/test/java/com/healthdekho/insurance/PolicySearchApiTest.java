package com.healthdekho.insurance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.healthdekho.insurance.support.IntegrationTest;

class PolicySearchApiTest extends IntegrationTest {

    private static final String SEARCH = "/api/policies/search";

    @Autowired
    private JdbcTemplate jdbc;

    // seed data (data.sql), as of TestClockConfig.TODAY = 2026-11-25:
    //   HDK-2026-1001 Rahul Sharma, HEALTH001, 2 of 60 monthly installments paid, March onwards overdue
    //   HDK-2026-1002 Priya Verma,  LIFE001,   1st installment paid late with an 85.00 penalty
    //   HDK-2026-1003 Amit Kumar,   MOTOR001,  nothing paid
    @Test
    void staffFindsPoliciesByPartialName() throws Exception {
        // "ar" matches Rahul Sharma and Amit Kumar
        mvc.perform(get(SEARCH).param("customerName", "ar").header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].policyNumber").value("HDK-2026-1001"))
                .andExpect(jsonPath("$.content[0].customerName").value("Rahul Sharma"))
                .andExpect(jsonPath("$.content[0].dateOfBirth").value("1990-05-15"))
                .andExpect(jsonPath("$.content[0].policyName").value("Health Plus Plan"))
                .andExpect(jsonPath("$.content[0].policyType").value("HEALTH"))
                .andExpect(jsonPath("$.content[0].startDate").value("2026-01-01"))
                .andExpect(jsonPath("$.content[0].maturityDate").value("2031-01-01"))
                .andExpect(jsonPath("$.content[0].premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.content[0].totalPremiumPayable").value(72000.00))
                .andExpect(jsonPath("$.content[0].totalPremiumPaid").value(2400.00))
                .andExpect(jsonPath("$.content[0].remainingPremium").value(69600.00))
                .andExpect(jsonPath("$.content[0].latePenalties").value(0.00))
                .andExpect(jsonPath("$.content[1].policyNumber").value("HDK-2026-1003"))
                .andExpect(jsonPath("$.content[1].customerName").value("Amit Kumar"))
                .andExpect(jsonPath("$.content[1].policyType").value("MOTOR"))
                .andExpect(jsonPath("$.content[1].totalPremiumPaid").value(0.00))
                .andExpect(jsonPath("$.content[1].remainingPremium").value(18000.00));
    }

    @Test
    void latePenaltyIsAddedToWhatRemains() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1002").header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].customerName").value("Priya Verma"))
                .andExpect(jsonPath("$.content[0].policyType").value("LIFE"))
                .andExpect(jsonPath("$.content[0].totalPremiumPayable").value(102000.00))
                .andExpect(jsonPath("$.content[0].latePenalties").value(85.00))
                .andExpect(jsonPath("$.content[0].totalPremiumPaid").value(935.00))
                .andExpect(jsonPath("$.content[0].remainingPremium").value(101150.00));
    }

    @Test
    void resultsCarryExactlyTheV2Fields() throws Exception {
        String body = mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> fields = new ArrayList<>();
        json.readTree(body).get("content").get(0).fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("policyNumber", "customerName", "dateOfBirth", "policyName", "policyType",
                "startDate", "maturityDate", "totalPremiumPayable", "premiumPaymentStatus", "totalPremiumPaid",
                "remainingPremium", "latePenalties");
    }

    @Test
    void premiumPaymentStatusIsWorkedOutFromDatesNotFromTheStoredStatus() throws Exception {
        // a stored status is only refreshed when the policy is opened, so it can be stale
        jdbc.update("update premium_installments set payment_status = 'PENDING'"
                + " where installment_number = 3 and policy_id ="
                + " (select policy_id from customer_policies where policy_number = 'HDK-2026-1003')");

        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1003").header("Authorization", bearer(OPS)))
                .andExpect(jsonPath("$.content[0].premiumPaymentStatus").value("OVERDUE"));
    }

    @Test
    void wildcardCharactersInANameAreMatchedLiterally() throws Exception {
        mvc.perform(get(SEARCH).param("customerName", "%%").header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void absurdPageNumberIsABadRequestNotAServerError() throws Exception {
        mvc.perform(get(SEARCH).param("customerName", "ar").param("page", "50000000").param("size", "50")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SEARCH_CRITERIA"));
    }

    @Test
    void badlyFormattedDateOfBirthIsAFieldError() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001").param("dateOfBirth", "15-04-1990")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.dateOfBirth").value("Enter a date as yyyy-mm-dd."));
    }

    @Test
    void searchByPolicyNumberShowsPremiumTotals() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001").header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].customerName").value("Rahul Sharma"))
                .andExpect(jsonPath("$.content[0].startDate").value("2026-01-01"))
                .andExpect(jsonPath("$.content[0].maturityDate").value("2031-01-01"))
                .andExpect(jsonPath("$.content[0].premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.content[0].totalPremiumPayable").value(72000.00))
                .andExpect(jsonPath("$.content[0].totalPremiumPaid").value(2400.00))
                .andExpect(jsonPath("$.content[0].remainingPremium").value(69600.00));
    }

    @Test
    void policyNumberWithMatchingDateOfBirthFindsThePolicy() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001").param("dateOfBirth", "1990-05-15")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void policyNumberWithWrongDateOfBirthIsAnEmptyPage() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001").param("dateOfBirth", "1990-05-16")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void dateOfBirthAloneIsRejected() throws Exception {
        mvc.perform(get(SEARCH).param("dateOfBirth", "1990-04-15").header("Authorization", bearer(OPS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SEARCH_CRITERIA"))
                .andExpect(jsonPath("$.detail").value(containsString("Policy Identifier")));
    }

    @Test
    void malformedDateOfBirthIsABadRequest() throws Exception {
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1001").param("dateOfBirth", "15/04/1990")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerOnlyGetsTheirOwnPoliciesBack() throws Exception {
        String rahul = bearer(RAHUL);
        mvc.perform(get(SEARCH).param("customerName", "priya").header("Authorization", rahul))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(get(SEARCH).param("policyNumber", "HDK-2026-1003").header("Authorization", rahul))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(get(SEARCH).param("customerName", "ar").header("Authorization", rahul))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].policyNumber").value("HDK-2026-1001"));
    }

    @Test
    void resultsArePaged() throws Exception {
        mvc.perform(get(SEARCH).param("customerName", "ar").param("page", "1").param("size", "1")
                        .header("Authorization", bearer(OPS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].policyNumber").value("HDK-2026-1003"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void defaultPageSizeIsTenAndLargerSizesAreCapped() throws Exception {
        String ops = bearer(OPS);
        mvc.perform(get(SEARCH).param("customerName", "ar").header("Authorization", ops))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10));
        mvc.perform(get(SEARCH).param("customerName", "ar").param("size", "500").header("Authorization", ops))
                .andExpect(jsonPath("$.size").value(50));
    }

    @Test
    void searchPathIsNotTreatedAsAPolicyNumber() throws Exception {
        // with no criteria, the search endpoint answers (400), not the policy lookup (which would 404)
        mvc.perform(get(SEARCH).header("Authorization", bearer(OPS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SEARCH_CRITERIA"));
    }

    @Test
    void searchNeedsAToken() throws Exception {
        mvc.perform(get(SEARCH).param("customerName", "ar"))
                .andExpect(status().isUnauthorized());
    }
}
