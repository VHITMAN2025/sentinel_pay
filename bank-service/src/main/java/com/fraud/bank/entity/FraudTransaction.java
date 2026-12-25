package com.fraud.bank.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * FraudTransaction — Persistent MySQL audit table storing ONLY blocked FRAUD transactions.
 *
 * Unlike bank_transactions (which records settled DEBIT/CREDIT/REFUND operations),
 * fraud_transactions records every transaction blocked with a FRAUD verdict so it
 * remains permanently auditable in MySQL beyond the 72h Redis cache TTL.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(
    name = "fraud_transactions",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = "transaction_id", name = "uk_fraud_tx_id")
    },
    indexes = {
        @Index(name = "idx_fraud_tx_user_detected_at", columnList = "user_id, detected_at")
    }
)
public class FraudTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false, length = 64)
    private String transactionId;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(name = "payee_upi_id")
    private String payeeUpiId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Builder.Default
    @Column(name = "fraud_status", nullable = false, length = 16)
    private String fraudStatus = "FRAUD";

    @Column(name = "confidence_score")
    private Double confidenceScore;

    @Column(name = "detection_layer", length = 64)
    private String detectionLayer;

    @Column(length = 500)
    private String reason;

    @Column(length = 128)
    private String location;

    @Column(length = 128)
    private String device;

    @Column(name = "merchant_category", length = 64)
    private String merchantCategory;

    @Column(name = "detected_at", nullable = false, updatable = false)
    private LocalDateTime detectedAt;

    @PrePersist
    public void prePersist() {
        if (this.detectedAt == null) {
            this.detectedAt = LocalDateTime.now();
        }
        if (this.fraudStatus == null || this.fraudStatus.isBlank()) {
            this.fraudStatus = "FRAUD";
        }
        if (this.amount == null) {
            this.amount = BigDecimal.ZERO;
        }
    }
}
