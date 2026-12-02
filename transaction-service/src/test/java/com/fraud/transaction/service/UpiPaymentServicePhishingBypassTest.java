package com.fraud.transaction.service;

import com.fraud.common.dto.TransactionEvent;
import com.fraud.transaction.client.BankServiceValidationClient;
import com.fraud.transaction.dto.UpiPaymentRequest;
import com.fraud.transaction.exception.TransactionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UpiPaymentServicePhishingBypassTest {

    @Mock private KafkaProducerService kafkaProducerService;
    @Mock private BankServiceValidationClient bankValidationClient;
    @Mock private RateLimitService rateLimitService;

    private UpiPaymentService upiPaymentService;

    @BeforeEach
    void setUp() {
        upiPaymentService = new UpiPaymentService(
                kafkaProducerService,
                bankValidationClient,
                rateLimitService,
                new UpiPhishingPreCheck()
        );
    }

    @Test
    void routesUnregisteredBrandTyposquattingToKafkaInsteadOfUpiNotFound() {
        UpiPaymentRequest req = request("paytmm@upi");
        when(rateLimitService.isAllowed("payer@example.com")).thenReturn(true);
        when(bankValidationClient.isUpiIdRegistered("paytmm@upi")).thenReturn(false);

        String txId = upiPaymentService.initiateUpiPayment(req, "payer@example.com");

        assertNotNull(txId);
        verify(kafkaProducerService).publishTransaction(any(TransactionEvent.class));
    }

    @Test
    void routesUnregisteredPhishingKeywordUpiToKafkaInsteadOfUpiNotFound() {
        UpiPaymentRequest req = request("sbi_kyc_update@okaxis");
        when(rateLimitService.isAllowed("payer@example.com")).thenReturn(true);
        when(bankValidationClient.isUpiIdRegistered("sbi_kyc_update@okaxis")).thenReturn(false);

        String txId = upiPaymentService.initiateUpiPayment(req, "payer@example.com");

        assertNotNull(txId);
        verify(kafkaProducerService).publishTransaction(any(TransactionEvent.class));
    }

    @Test
    void stillRejectsOrdinaryUnregisteredUpiIds() {
        UpiPaymentRequest req = request("unknownperson123@upi");
        when(rateLimitService.isAllowed("payer@example.com")).thenReturn(true);
        when(bankValidationClient.isUpiIdRegistered("unknownperson123@upi")).thenReturn(false);

        TransactionException ex = assertThrows(
                TransactionException.class,
                () -> upiPaymentService.initiateUpiPayment(req, "payer@example.com")
        );

        assertTrue(ex.getMessage().contains("Payee UPI ID is not registered"));
        verify(kafkaProducerService, never()).publishTransaction(any());
    }

    private UpiPaymentRequest request(String payeeUpiId) {
        UpiPaymentRequest req = new UpiPaymentRequest();
        req.setPayeeUpiId(payeeUpiId);
        req.setAmount(new BigDecimal("500.00"));
        req.setPaymentMode("BANK");
        req.setUpiPin("212006");
        req.setDevice("Web");
        req.setLocation("Chennai");
        req.setMerchantCategory("Other");
        return req;
    }
}
