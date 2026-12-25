package com.fraud.bank.service;

import com.fraud.bank.dto.CreateFraudTransactionRequest;
import com.fraud.bank.entity.FraudTransaction;
import com.fraud.bank.repository.FraudTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class FraudTransactionService {

    private final FraudTransactionRepository fraudTransactionRepository;

    @Transactional
    public FraudTransaction saveFraudOnly(CreateFraudTransactionRequest request) {
        String status = request.getFraudStatus() != null && !request.getFraudStatus().isBlank()
                ? request.getFraudStatus().trim().toUpperCase()
                : "FRAUD";
        if (!"FRAUD".equals(status)) {
            throw new IllegalArgumentException("Only FRAUD transactions can be stored in fraud_transactions table");
        }

        if (fraudTransactionRepository.existsByTransactionId(request.getTransactionId())) {
            return fraudTransactionRepository.findByTransactionId(request.getTransactionId()).orElse(null);
        }

        String truncatedReason = request.getReason();
        if (truncatedReason != null && truncatedReason.length() > 500) {
            truncatedReason = truncatedReason.substring(0, 497) + "...";
        }

        FraudTransaction entity = FraudTransaction.builder()
                .transactionId(request.getTransactionId().trim())
                .userId(request.getUserId().trim().toLowerCase())
                .payeeUpiId(request.getPayeeUpiId())
                .amount(request.getAmount() != null ? request.getAmount() : BigDecimal.ZERO)
                .fraudStatus("FRAUD")
                .confidenceScore(request.getConfidenceScore())
                .detectionLayer(request.getDetectionLayer())
                .reason(truncatedReason)
                .location(request.getLocation())
                .device(request.getDevice())
                .merchantCategory(request.getMerchantCategory())
                .detectedAt(request.getDetectedAt() != null ? request.getDetectedAt() : LocalDateTime.now())
                .build();

        try {
            FraudTransaction saved = fraudTransactionRepository.save(entity);
            log.warn("[FRAUD-MYSQL] Persisted FRAUD transaction to MySQL fraud_transactions: txId={} user={} layer={}",
                    saved.getTransactionId(), saved.getUserId(), saved.getDetectionLayer());
            return saved;
        } catch (DataIntegrityViolationException e) {
            return fraudTransactionRepository.findByTransactionId(request.getTransactionId()).orElse(null);
        }
    }

    @Transactional(readOnly = true)
    public List<FraudTransaction> getFraudTransactions(String emailFilter) {
        if (emailFilter != null && !emailFilter.isBlank()) {
            return fraudTransactionRepository.findTop500ByUserIdContainingIgnoreCaseOrderByDetectedAtDesc(emailFilter.trim());
        }
        return fraudTransactionRepository.findTop500ByOrderByDetectedAtDesc();
    }
}
