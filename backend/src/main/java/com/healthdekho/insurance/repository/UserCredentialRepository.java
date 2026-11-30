package com.healthdekho.insurance.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.healthdekho.insurance.entity.UserCredential;

public interface UserCredentialRepository extends JpaRepository<UserCredential, Long> {

    Optional<UserCredential> findByEmailIgnoreCase(String email);
}
