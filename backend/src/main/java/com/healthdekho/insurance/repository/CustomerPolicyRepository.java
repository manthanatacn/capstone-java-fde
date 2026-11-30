package com.healthdekho.insurance.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.healthdekho.insurance.entity.CustomerPolicy;

import jakarta.persistence.LockModeType;

public interface CustomerPolicyRepository extends JpaRepository<CustomerPolicy, Long> {

    @EntityGraph(attributePaths = "product")
    List<CustomerPolicy> findByCustomerIdOrderByStartDateDesc(Long customerId);

    @EntityGraph(attributePaths = {"product", "customer"})
    Optional<CustomerPolicy> findByPolicyNumber(String policyNumber);

    boolean existsByCustomerIdAndProductId(Long customerId, Long productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p.id from CustomerPolicy p where p.id = :policyId")
    Optional<Long> lockForPayment(Long policyId);

    /**
     * Next running number for HDK-YYYY-NNNN policy numbers (the seed data starts at 1001). The schema has
     * no sequence, so the transaction takes an advisory lock that is held until it commits; two concurrent
     * registrations therefore cannot be handed the same number.
     */
    @Query(value = """
            select coalesce(max(cast(substring(policy_number from '^HDK-[0-9]{4}-([0-9]+)$') as bigint)), 1000) + 1
            from customer_policies, (select pg_advisory_xact_lock(4711001)) as policy_number_lock
            """, nativeQuery = true)
    long nextPolicyNumberSequence();
}
