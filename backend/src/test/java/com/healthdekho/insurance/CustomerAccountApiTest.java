package com.healthdekho.insurance;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.healthdekho.insurance.support.IntegrationTest;

class CustomerAccountApiTest extends IntegrationTest {

    private static final String OVERVIEW = "/api/customers/me/overview";
    private static final String PAYMENTS = "/api/customers/me/payments";
    private static final String AMIT = "amit@gmail.com"; // owns HDK-2026-1003 (MOTOR), nothing paid

    // as of TestClockConfig.TODAY = 2026-11-25:
    //   HDK-2026-1001 Rahul, 1,200 monthly from Jan 2026: #1-#2 paid, #3-#10 overdue, #11-#12 payable, #13 not yet
    //   HDK-2026-1002 Priya, 850 monthly from Mar 2026: #1 paid late with an 85.00 penalty
    //   HDK-2026-1003 Amit, 1,500 monthly from Jun 2026: #1-#5 overdue, #6-#7 payable

    @Test
    void overviewSummarisesEveryPolicyAndTheNextPayment() throws Exception {
        mvc.perform(get(OVERVIEW).header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyCount").value(1))
                .andExpect(jsonPath("$.activePolicyCount").value(1))
                .andExpect(jsonPath("$.overdueInstallments").value(8))
                .andExpect(jsonPath("$.totalPaid").value(2400.00))
                .andExpect(jsonPath("$.totalPenaltiesPaid").value(0.00))
                .andExpect(jsonPath("$.dueNowAmount").value(12000.00))
                .andExpect(jsonPath("$.dueNowPenalty").value(960.00))
                .andExpect(jsonPath("$.paymentCount").value(2))
                .andExpect(jsonPath("$.nextPayment.policyNumber").value("HDK-2026-1001"))
                .andExpect(jsonPath("$.nextPayment.installmentNumber").value(3))
                .andExpect(jsonPath("$.nextPayment.dueDate").value("2026-03-01"))
                .andExpect(jsonPath("$.nextPayment.amount").value(1200.00))
                .andExpect(jsonPath("$.nextPayment.penaltyIfPaidToday").value(120.00))
                .andExpect(jsonPath("$.nextPayment.status").value("OVERDUE"))
                .andExpect(jsonPath("$.nextPayment.payableNow").value(true))
                .andExpect(jsonPath("$.policies", hasSize(1)))
                .andExpect(jsonPath("$.policies[0].policyName").value("Health Plus Plan"))
                .andExpect(jsonPath("$.policies[0].policyType").value("HEALTH"))
                .andExpect(jsonPath("$.policies[0].premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.policies[0].installmentsPaid").value(2))
                .andExpect(jsonPath("$.policies[0].installmentsTotal").value(60))
                .andExpect(jsonPath("$.policies[0].remainingPremium").value(69600.00))
                .andExpect(jsonPath("$.policies[0].lastPaymentDate").value("2026-02-01"))
                .andExpect(jsonPath("$.policies[0].paymentCount").value(2));
    }

    @Test
    void dueNowCountsOverdueAndSoonDueInstallmentsOnly() throws Exception {
        mvc.perform(get(OVERVIEW).header("Authorization", bearer(AMIT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overdueInstallments").value(5))
                // #1-#7 can be paid today (overdue, or due within a month); 5 of them would carry 150.00 each
                .andExpect(jsonPath("$.dueNowAmount").value(10500.00))
                .andExpect(jsonPath("$.dueNowPenalty").value(750.00))
                .andExpect(jsonPath("$.totalPaid").value(0.00))
                .andExpect(jsonPath("$.nextPayment.installmentNumber").value(1))
                .andExpect(jsonPath("$.nextPayment.dueDate").value("2026-06-01"))
                .andExpect(jsonPath("$.policies[0].lastPaymentDate").doesNotExist());
    }

    @Test
    void aCustomerWithoutPoliciesGetsAnEmptyOverview() throws Exception {
        mvc.perform(get(OVERVIEW).header("Authorization", bearer(NEHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyCount").value(0))
                .andExpect(jsonPath("$.totalPaid").value(0.00))
                .andExpect(jsonPath("$.nextPayment").doesNotExist())
                .andExpect(jsonPath("$.policies", hasSize(0)));
    }

    @Test
    void paymentsAcrossPoliciesComeNewestFirst() throws Exception {
        mvc.perform(get(PAYMENTS).header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].transactionReference").value("TXN-1002"))
                .andExpect(jsonPath("$[0].receiptNumber").value("REC-1002"))
                .andExpect(jsonPath("$[0].paymentDate").value("2026-02-01"))
                .andExpect(jsonPath("$[0].policyNumber").value("HDK-2026-1001"))
                .andExpect(jsonPath("$[0].productCode").value("HEALTH001"))
                .andExpect(jsonPath("$[0].policyName").value("Health Plus Plan"))
                .andExpect(jsonPath("$[0].installmentNumber").value(2))
                .andExpect(jsonPath("$[0].premiumPeriod").value("2026-02"))
                .andExpect(jsonPath("$[0].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$[0].amountPaid").value(1200.00))
                .andExpect(jsonPath("$[1].transactionReference").value("TXN-1001"));
    }

    @Test
    void paymentsCanBeNarrowedToOnePolicy() throws Exception {
        mvc.perform(get(PAYMENTS).param("policy", "hdk-2026-1002").header("Authorization", bearer(PRIYA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].premiumPaid").value(850.00))
                .andExpect(jsonPath("$[0].penaltyAmount").value(85.00))
                .andExpect(jsonPath("$[0].amountPaid").value(935.00));
    }

    @Test
    void anotherCustomersPolicyGivesNoPayments() throws Exception {
        mvc.perform(get(PAYMENTS).param("policy", "HDK-2026-1002").header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void staffCannotUseTheCustomerAccount() throws Exception {
        mvc.perform(get(OVERVIEW).header("Authorization", bearer(OPS))).andExpect(status().isForbidden());
        mvc.perform(get(PAYMENTS).header("Authorization", bearer(OPS))).andExpect(status().isForbidden());
    }
}
