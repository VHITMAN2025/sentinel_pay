package com.fraud.bank.service;

import com.fraud.bank.dto.CreateFraudTransactionRequest;
import com.fraud.bank.entity.FraudTransaction;
import com.fraud.bank.repository.FraudTransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FraudTransactionServiceTest {

    @Mock
    private FraudTransactionRepository fraudTransactionRepository;

    @InjectMocks
    private FraudTransactionService fraudTransactionService;

    @Test
    void rejectsNonFraudStatusesSoTableStoresOnlyFraud() {
        CreateFraudTransactionRequest safeReq = CreateFraudTransactionRequest.builder()
                .transactionId("tx-safe-1")
                .userId("alice@gmail.com")
                .fraudStatus("SAFE")
                .amount(new BigDecimal("500"))
                .build();

        assertThrows(IllegalArgumentException.class, () -> fraudTransactionService.saveFraudOnly(safeReq));
        verify(fraudTransactionRepository, never()).save(any());
    }

    @Test
    void savesBlockedFraudTransactionToMysqlTable() {
        CreateFraudTransactionRequest req = CreateFraudTransactionRequest.builder()
                .transactionId("tx-fraud-1")
                .userId("Alice@Gmail.com")
                .payeeUpiId("paytm.verfiy@upi")
                .amount(new BigDecimal("999"))
                .fraudStatus("FRAUD")
                .confidenceScore(0.96)
                .detectionLayer("UPI_PHISHING_DETECTOR")
                .reason("Brand typosquatting detected")
                .build();

        when(fraudTransactionRepository.existsByTransactionId("tx-fraud-1")).thenReturn(false);
        when(fraudTransactionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        FraudTransaction saved = fraudTransactionService.saveFraudOnly(req);

        assertEquals("tx-fraud-1", saved.getTransactionId());
        assertEquals("alice@gmail.com", saved.getUserId());
        assertEquals("FRAUD", saved.getFraudStatus());
        assertEquals("UPI_PHISHING_DETECTOR", saved.getDetectionLayer());
    }

    @Test
    void queriesFraudTransactionsByUserEmail() {
        when(fraudTransactionRepository.findTop500ByUserIdContainingIgnoreCaseOrderByDetectedAtDesc("alice"))
                .thenReturn(List.of());

        fraudTransactionService.getFraudTransactions("alice");

        verify(fraudTransactionRepository).findTop500ByUserIdContainingIgnoreCaseOrderByDetectedAtDesc("alice");
    }
}
