package com.healthdekho.insurance.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.healthdekho.insurance.entity.PolicyRecommendation;

public interface PolicyRecommendationRepository extends JpaRepository<PolicyRecommendation, Long> {
}
