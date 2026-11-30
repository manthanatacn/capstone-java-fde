package com.healthdekho.insurance.entity;

import java.math.BigDecimal;

import com.healthdekho.insurance.domain.Formats;
import com.healthdekho.insurance.domain.PolicyType;
import com.healthdekho.insurance.domain.PremiumFrequency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Product master (table {@code insurance_products}). Read-only from the application's point of view. */
@Entity
@Table(name = "insurance_products")
public class InsuranceProduct {

    static final int DEFAULT_MIN_ENTRY_AGE = 18;
    static final int DEFAULT_MAX_ENTRY_AGE = 65;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "product_id")
    private Long id;

    @Column(name = "product_code", nullable = false, unique = true, length = 30)
    private String productCode;

    @Column(name = "policy_name", nullable = false, length = 150)
    private String policyName;

    @Enumerated(EnumType.STRING)
    @Column(name = "policy_type", nullable = false, length = 50)
    private PolicyType policyType;

    @Column(name = "policy_term_years", nullable = false)
    private int termYears;

    @Column(name = "sum_insured", nullable = false, precision = 15, scale = 2)
    private BigDecimal sumInsured;

    @Enumerated(EnumType.STRING)
    @Column(name = "premium_frequency", nullable = false, length = 20)
    private PremiumFrequency premiumFrequency;

    @Column(name = "premium_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal premiumAmount;

    @Column(name = "min_entry_age")
    private Integer minEntryAge;

    @Column(name = "max_entry_age")
    private Integer maxEntryAge;

    @Column
    private Boolean active;

    protected InsuranceProduct() {
    }

    public InsuranceProduct(String productCode, String policyName, PolicyType policyType, int termYears,
                            PremiumFrequency premiumFrequency, BigDecimal premiumAmount, BigDecimal sumInsured,
                            int minEntryAge, int maxEntryAge) {
        this.productCode = productCode;
        this.policyName = policyName;
        this.policyType = policyType;
        this.termYears = termYears;
        this.premiumFrequency = premiumFrequency;
        this.premiumAmount = premiumAmount;
        this.sumInsured = sumInsured;
        this.minEntryAge = minEntryAge;
        this.maxEntryAge = maxEntryAge;
        this.active = true;
    }

    public Long getId() { return id; }
    public String getProductCode() { return productCode; }
    public String getPolicyName() { return policyName; }
    public PolicyType getPolicyType() { return policyType; }
    public int getTermYears() { return termYears; }
    public int getTermMonths() { return termYears * 12; }
    public PremiumFrequency getPremiumFrequency() { return premiumFrequency; }
    public BigDecimal getPremiumAmount() { return premiumAmount; }
    public BigDecimal getSumInsured() { return sumInsured; }
    public int getMinEntryAge() { return minEntryAge == null ? DEFAULT_MIN_ENTRY_AGE : minEntryAge; }
    public int getMaxEntryAge() { return maxEntryAge == null ? DEFAULT_MAX_ENTRY_AGE : maxEntryAge; }
    public boolean isActive() { return active == null || active; }

    /** The schema has no description column, so a one-line summary is built from the product's terms. */
    public String getDescription() {
        return "%s cover of %s over %s, premium %s %s.".formatted(
                policyType.label(), Formats.rupees(sumInsured), Formats.years(termYears),
                Formats.rupees(premiumAmount), premiumFrequency.name().toLowerCase().replace('_', '-'));
    }

    public boolean acceptsEntryAge(int age) {
        return age >= getMinEntryAge() && age <= getMaxEntryAge();
    }
}
