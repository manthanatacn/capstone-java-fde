package com.healthdekho.insurance.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.healthdekho.insurance.entity.PremiumPayment;

public interface PremiumPaymentRepository extends JpaRepository<PremiumPayment, Long> {

    @Query("""
            select p from PremiumPayment p join fetch p.installment i
            where i.policy.id = :policyId
            order by p.paymentDate desc, p.id desc
            """)
    List<PremiumPayment> findHistoryForPolicy(Long policyId);

    /** Every payment on every policy of one customer, newest first, with policy and product loaded. */
    @Query("""
            select p from PremiumPayment p join fetch p.installment i join fetch i.policy pol join fetch pol.product
            where pol.customer.id = :customerId
            order by p.paymentDate desc, p.id desc
            """)
    List<PremiumPayment> findHistoryForCustomer(Long customerId);
}
