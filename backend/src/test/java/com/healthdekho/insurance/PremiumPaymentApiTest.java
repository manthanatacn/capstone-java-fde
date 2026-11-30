package com.healthdekho.insurance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.healthdekho.insurance.entity.Customer;
import com.healthdekho.insurance.entity.CustomerPolicy;
import com.healthdekho.insurance.entity.InsuranceProduct;
import com.healthdekho.insurance.entity.PremiumInstallment;
import com.healthdekho.insurance.repository.CustomerPolicyRepository;
import com.healthdekho.insurance.repository.CustomerRepository;
import com.healthdekho.insurance.repository.InsuranceProductRepository;
import com.healthdekho.insurance.support.IntegrationTest;
import com.healthdekho.insurance.support.TestClockConfig;

class PremiumPaymentApiTest extends IntegrationTest {

    // seed data (data.sql), as of TestClockConfig.TODAY = 2026-11-25. All monthly, grace = due + 1 month.
    //   HDK-2026-1001 Rahul, HEALTH001 1200.00 x 60 from 2026-01-01: #1-#2 paid, #3-#10 overdue,
    //                 #11 (due 2026-11-01) pending, #12 (due 2026-12-01) payable early, #13 not payable yet
    //   HDK-2026-1002 Priya, LIFE001 850.00 x 120 from 2026-03-01: #1 paid on 2026-04-10 with an 85.00 penalty
    //   HDK-2026-1003 Amit,  MOTOR001 1500.00 x 12 from 2026-06-01: nothing paid, #1-#5 overdue
    private static final String RAHUL_POLICY = "HDK-2026-1001";
    private static final String PRIYA_POLICY = "HDK-2026-1002";
    private static final String AMIT_POLICY = "HDK-2026-1003";
    private static final String AMIT = "amit@gmail.com";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private InsuranceProductRepository products;

    @Autowired
    private CustomerPolicyRepository policies;

    @Test
    void policyDetailShowsTotalsForTheOwner() throws Exception {
        mvc.perform(get("/api/policies/" + RAHUL_POLICY).header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("Rahul Sharma"))
                .andExpect(jsonPath("$.policyName").value("Health Plus Plan"))
                .andExpect(jsonPath("$.policyType").value("HEALTH"))
                .andExpect(jsonPath("$.termMonths").value(60))
                .andExpect(jsonPath("$.totalPremiumPayable").value(72000.00))
                .andExpect(jsonPath("$.latePenalties").value(0.00))
                .andExpect(jsonPath("$.totalPremiumPaid").value(2400.00))
                .andExpect(jsonPath("$.remainingPremium").value(69600.00))
                .andExpect(jsonPath("$.paidInstallments").value(2))
                .andExpect(jsonPath("$.totalInstallments").value(60))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.fullyPaidOn").value(nullValue()));
    }

    @Test
    void seededLatePaymentShowsItsPenalty() throws Exception {
        String priya = bearer(PRIYA);
        mvc.perform(get("/api/policies/" + PRIYA_POLICY).header("Authorization", priya))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPremiumPayable").value(102000.00))
                .andExpect(jsonPath("$.latePenalties").value(85.00))
                .andExpect(jsonPath("$.totalPremiumPaid").value(935.00))
                .andExpect(jsonPath("$.remainingPremium").value(101150.00))
                .andExpect(jsonPath("$.paidInstallments").value(1));

        mvc.perform(get("/api/policies/" + PRIYA_POLICY + "/payments").header("Authorization", priya))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].transactionReference").value("TXN-1003"))
                .andExpect(jsonPath("$[0].paymentDate").value("2026-04-10"))
                .andExpect(jsonPath("$[0].amountPaid").value(935.00))
                .andExpect(jsonPath("$[0].penaltyAmount").value(85.00))
                .andExpect(jsonPath("$[0].paymentMethod").value("UPI"));
    }

    @Test
    void scheduleShowsOverdueInstallmentWithPenaltyPreview() throws Exception {
        mvc.perform(get("/api/policies/" + AMIT_POLICY + "/installments").header("Authorization", bearer(AMIT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(12)))
                .andExpect(jsonPath("$[0].installmentNumber").value(1))
                .andExpect(jsonPath("$[0].premiumPeriod").value("2026-06"))
                .andExpect(jsonPath("$[0].dueDate").value("2026-06-01"))
                .andExpect(jsonPath("$[0].gracePeriodEndDate").value("2026-07-01"))
                .andExpect(jsonPath("$[0].status").value("OVERDUE"))
                .andExpect(jsonPath("$[0].payable").value(true))
                .andExpect(jsonPath("$[0].penaltyIfPaidToday").value(150.00))
                .andExpect(jsonPath("$[5].dueDate").value("2026-11-01"))
                .andExpect(jsonPath("$[5].status").value("PENDING"))
                .andExpect(jsonPath("$[5].penaltyIfPaidToday").value(0.00))
                .andExpect(jsonPath("$[6].dueDate").value("2026-12-01"))
                .andExpect(jsonPath("$[6].payable").value(true))
                .andExpect(jsonPath("$[7].payable").value(false));
    }

    @Test
    void payingOverdueInstallmentAddsPenaltyOnceAndMarksItPaid() throws Exception {
        String amit = bearer(AMIT);
        long overdue = installmentId(AMIT_POLICY, 1);

        pay(amit, AMIT_POLICY, Map.of(overdue, "1650.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentDate").value("2026-11-25"))
                .andExpect(jsonPath("$.paymentMethod").value("UPI"))
                .andExpect(jsonPath("$.totalPaid").value(1650.00))
                .andExpect(jsonPath("$.totalPenalty").value(150.00))
                .andExpect(jsonPath("$.premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.remainingPremium").value(16500.00))
                .andExpect(jsonPath("$.lines", hasSize(1)))
                .andExpect(jsonPath("$.lines[0].transactionReference").value(matchesPattern("TXN-HD-[0-9A-F]{12}")))
                .andExpect(jsonPath("$.lines[0].installmentNumber").value(1))
                .andExpect(jsonPath("$.lines[0].penaltyApplied").value(150.00))
                .andExpect(jsonPath("$.lines[0].installmentStatus").value("PAID"))
                .andExpect(jsonPath("$.lines[0].installmentOutstanding").value(0.00));

        // the ledger row splits the amount into premium and penalty
        Map<String, Object> row = jdbc.queryForMap("""
                select premium_paid, penalty_paid, receipt_number, payment_method
                from premium_payments where installment_id = ?""", overdue);
        assertThat((BigDecimal) row.get("premium_paid")).isEqualByComparingTo("1500.00");
        assertThat((BigDecimal) row.get("penalty_paid")).isEqualByComparingTo("150.00");
        assertThat(row.get("receipt_number").toString()).matches("REC-HD-[0-9A-F]{12}");
        assertThat(row.get("payment_method")).isEqualTo("UPI");
        // and the installment holds the total, the way data.sql computes it
        Map<String, Object> installment = jdbc.queryForMap("""
                select amount_paid, penalty_amount, payment_status from premium_installments
                where installment_id = ?""", overdue);
        assertThat((BigDecimal) installment.get("amount_paid")).isEqualByComparingTo("1650.00");
        assertThat((BigDecimal) installment.get("penalty_amount")).isEqualByComparingTo("150.00");
        assertThat(installment.get("payment_status")).isEqualTo("PAID");

        mvc.perform(get("/api/policies/" + AMIT_POLICY + "/payments").header("Authorization", amit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].installmentNumber").value(1))
                .andExpect(jsonPath("$[0].premiumPeriod").value("2026-06"))
                .andExpect(jsonPath("$[0].amountPaid").value(1650.00))
                .andExpect(jsonPath("$[0].penaltyAmount").value(150.00));
    }

    @Test
    void policyTotalsReconcileAfterALatePayment() throws Exception {
        String amit = bearer(AMIT);
        pay(amit, AMIT_POLICY, Map.of(installmentId(AMIT_POLICY, 1), "1650.00"))
                .andExpect(status().isCreated());

        // payable is the contract total; the penalty is its own line: payable + penalties - paid = remaining
        mvc.perform(get("/api/policies/" + AMIT_POLICY).header("Authorization", amit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPremiumPayable").value(18000.00))
                .andExpect(jsonPath("$.latePenalties").value(150.00))
                .andExpect(jsonPath("$.totalPremiumPaid").value(1650.00))
                .andExpect(jsonPath("$.remainingPremium").value(16500.00))
                .andExpect(jsonPath("$.paidInstallments").value(1));
    }

    @Test
    void latePaymentThatDoesNotCoverThePenaltyIsRejected() throws Exception {
        pay(bearer(AMIT), AMIT_POLICY, Map.of(installmentId(AMIT_POLICY, 1), "150.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AMOUNT_BELOW_PENALTY"));
    }

    @Test
    void amountAbovePenaltyInclusiveOutstandingIsRejected() throws Exception {
        pay(bearer(AMIT), AMIT_POLICY, Map.of(installmentId(AMIT_POLICY, 1), "1650.01"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_OUTSTANDING"));
    }

    @Test
    void partialPaymentLeavesInstallmentPartiallyPaid() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 11), "500"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].amountPaid").value(500.00))
                .andExpect(jsonPath("$.lines[0].penaltyApplied").value(0.00))
                .andExpect(jsonPath("$.lines[0].installmentStatus").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.lines[0].installmentOutstanding").value(700.00))
                .andExpect(jsonPath("$.premiumPaymentStatus").value("OVERDUE"))
                .andExpect(jsonPath("$.remainingPremium").value(69100.00));
    }

    @Test
    void alreadyPaidInstallmentIsAConflict() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 1), "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSTALLMENT_ALREADY_PAID"));
    }

    @Test
    void sameInstallmentTwiceInOneRequestIsRejected() throws Exception {
        long id = installmentId(RAHUL_POLICY, 11);
        String body = """
                {"paymentMethod":"UPI","items":[{"installmentId":%d,"amount":100},{"installmentId":%d,"amount":100}]}
                """.formatted(id, id);
        mvc.perform(post("/api/policies/" + RAHUL_POLICY + "/payments").header("Authorization", bearer(RAHUL))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DUPLICATE_INSTALLMENT_IN_REQUEST"));
    }

    @Test
    void installmentDueWithinAMonthCanBePaidEarly() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 12), "1200.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].installmentStatus").value("PAID"));
    }

    @Test
    void installmentDueMoreThanAMonthAheadIsNotPayable() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 13), "1200.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSTALLMENT_NOT_PAYABLE"));
    }

    @Test
    void installmentFromAnotherPolicyIsRejected() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(PRIYA_POLICY, 2), "100"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSTALLMENT_NOT_IN_POLICY"));
    }

    @Test
    void zeroAmountAndMissingMethodFailValidation() throws Exception {
        String body = """
                {"items":[{"installmentId":%d,"amount":0}]}
                """.formatted(installmentId(RAHUL_POLICY, 11));
        mvc.perform(post("/api/policies/" + RAHUL_POLICY + "/payments").header("Authorization", bearer(RAHUL))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.paymentMethod").exists())
                .andExpect(jsonPath("$.errors['items[0].amount']").exists());
    }

    @Test
    void oneBadLineRejectsTheWholeRequest() throws Exception {
        String rahul = bearer(RAHUL);
        long eleventh = installmentId(RAHUL_POLICY, 11);
        pay(rahul, RAHUL_POLICY, Map.of(eleventh, "1200.00", installmentId(RAHUL_POLICY, 13), "1200.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSTALLMENT_NOT_PAYABLE"));

        mvc.perform(get("/api/policies/" + RAHUL_POLICY + "/installments").header("Authorization", rahul))
                .andExpect(jsonPath("$[10].installmentNumber").value(11))
                .andExpect(jsonPath("$[10].paidAmount").value(0.00))
                .andExpect(jsonPath("$[10].status").value("PENDING"));
        assertThat(jdbc.queryForObject("select count(*) from premium_payments where installment_id = ?",
                Integer.class, eleventh)).isZero();
    }

    @Test
    void anotherCustomersPolicyIsNotFound() throws Exception {
        String rahul = bearer(RAHUL);
        mvc.perform(get("/api/policies/" + AMIT_POLICY).header("Authorization", rahul))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/policies/" + AMIT_POLICY + "/installments").header("Authorization", rahul))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/policies/" + AMIT_POLICY + "/payments").header("Authorization", rahul))
                .andExpect(status().isNotFound());
        pay(rahul, AMIT_POLICY, Map.of(installmentId(AMIT_POLICY, 1), "100"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownPolicyIsNotFound() throws Exception {
        mvc.perform(get("/api/policies/HDK-2099-9999").header("Authorization", bearer(OPS)))
                .andExpect(status().isNotFound());
    }

    @Test
    void policyNumberIsMatchedCaseInsensitively() throws Exception {
        mvc.perform(get("/api/policies/hdk-2026-1001").header("Authorization", bearer(RAHUL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber").value(RAHUL_POLICY));
    }

    @Test
    void staffCanOpenAndPayAnyPolicy() throws Exception {
        String ops = bearer(OPS);
        mvc.perform(get("/api/policies/" + PRIYA_POLICY).header("Authorization", ops))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("Priya Verma"));
        pay(ops, RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 11), "1200.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].installmentStatus").value("PAID"));
    }

    @Test
    void policyBecomesFullyPaidOnlyWhenItsLastInstallmentIsPaid() throws Exception {
        long installmentId = createSingleInstallmentPolicyForNeha("HDK-TEST-0001");
        String neha = bearer(NEHA);

        pay(neha, "HDK-TEST-0001", Map.of(installmentId, "1000.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.premiumPaymentStatus").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.remainingPremium").value(500.00));
        mvc.perform(get("/api/policies/HDK-TEST-0001").header("Authorization", neha))
                .andExpect(jsonPath("$.fullyPaidOn").value(nullValue()));

        pay(neha, "HDK-TEST-0001", Map.of(installmentId, "500.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.premiumPaymentStatus").value("FULLY_PAID"))
                .andExpect(jsonPath("$.remainingPremium").value(0.00));

        mvc.perform(get("/api/policies/HDK-TEST-0001").header("Authorization", neha))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.premiumPaymentStatus").value("FULLY_PAID"))
                .andExpect(jsonPath("$.fullyPaidOn").value("2026-11-25"))
                .andExpect(jsonPath("$.paidInstallments").value(1))
                .andExpect(jsonPath("$.totalPremiumPaid").value(1500.00));
    }

    @Test
    void payingAnInstallmentOtherThanTheLastDoesNotMarkThePolicyFullyPaid() throws Exception {
        String rahul = bearer(RAHUL);
        pay(rahul, RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 11), "1200.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].installmentStatus").value("PAID"))
                .andExpect(jsonPath("$.premiumPaymentStatus").value("OVERDUE"));
        mvc.perform(get("/api/policies/" + RAHUL_POLICY).header("Authorization", rahul))
                .andExpect(jsonPath("$.fullyPaidOn").value(nullValue()));
    }

    @Test
    void unknownPaymentMethodIsAFieldError() throws Exception {
        mvc.perform(post("/api/policies/" + RAHUL_POLICY + "/payments")
                        .header("Authorization", bearer(RAHUL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"BITCOIN\",\"items\":[{\"installmentId\":1,\"amount\":100}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.paymentMethod").value("Choose one of: UPI, NET_BANKING, CARD, CASH, CHEQUE."));
    }

    @Test
    void overLongAmountExplainsTheLimit() throws Exception {
        pay(bearer(RAHUL), RAHUL_POLICY, Map.of(installmentId(RAHUL_POLICY, 11), "1E+20"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['items[0].amount']")
                        .value("Enter an amount up to 12 digits with at most 2 decimal places"));
    }

    @Test
    void overpaymentMessageUsesRupeeFormatting() throws Exception {
        pay(bearer(AMIT), AMIT_POLICY, Map.of(installmentId(AMIT_POLICY, 1), "1650.01"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value(
                        "Installment 1 has ₹1,650.00 outstanding, including a late penalty of ₹150.00. ₹1,650.01 is more than that."));
    }

    private ResultActions pay(String token, String policyNumber, Map<Long, String> amounts) throws Exception {
        List<Map<String, Object>> items = amounts.entrySet().stream()
                .map(e -> Map.<String, Object>of("installmentId", e.getKey(), "amount", new BigDecimal(e.getValue())))
                .toList();
        return mvc.perform(post("/api/policies/" + policyNumber + "/payments")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("paymentMethod", "UPI", "items", items))));
    }

    private long installmentId(String policyNumber, int installmentNumber) {
        return jdbc.queryForObject("""
                select i.installment_id from premium_installments i
                join customer_policies p on p.policy_id = i.policy_id
                where p.policy_number = ? and i.installment_number = ?""",
                Long.class, policyNumber, installmentNumber);
    }

    /** One installment of 1500.00 due today, so two payments can settle the whole policy. */
    private long createSingleInstallmentPolicyForNeha(String policyNumber) {
        Customer neha = customers.findByEmailIgnoreCase(NEHA).orElseThrow();
        InsuranceProduct motor = products.findByProductCode("MOTOR001").orElseThrow();
        LocalDate start = TestClockConfig.TODAY;
        CustomerPolicy policy = new CustomerPolicy(policyNumber, neha, motor, start, start.plusMonths(12),
                motor.getPremiumAmount());
        PremiumInstallment only = new PremiumInstallment(1, start, start.plusMonths(1), motor.getPremiumAmount());
        policy.addInstallment(only);
        policies.saveAndFlush(policy);
        return only.getId();
    }
}
