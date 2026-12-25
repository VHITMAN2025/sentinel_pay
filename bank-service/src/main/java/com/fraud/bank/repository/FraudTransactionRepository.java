package com.fraud.bank.repository;

import com.fraud.bank.entity.FraudTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FraudTransactionRepository extends JpaRepository<FraudTransaction, Long> {

    boolean existsByTransactionId(String transactionId);

    Optional<FraudTransaction> findByTransactionId(String transactionId);

    List<FraudTransaction> findTop500ByOrderByDetectedAtDesc();

    List<FraudTransaction> findTop500ByUserIdContainingIgnoreCaseOrderByDetectedAtDesc(String email);
}
