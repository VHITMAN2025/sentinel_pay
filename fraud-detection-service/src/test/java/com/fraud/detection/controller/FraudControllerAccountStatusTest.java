package com.fraud.detection.controller;

import com.fraud.detection.client.BankServiceClient;
import com.fraud.detection.config.FraudRulesProperties;
import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.service.FraudDetectionService;
import com.fraud.detection.service.RedisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudControllerAccountStatusTest {

    @Mock
    private FraudDetectionService fraudDetectionService;

    @Mock
    private RedisService redisService;

    @Mock
    private PaymentProcessorService paymentProcessorService;

    @Mock
    private BankServiceClient bankServiceClient;

    @Mock
    private FraudRulesProperties fraudRulesProperties;

    @InjectMocks
    private FraudController fraudController;

    @Test
    void returnsBlockedStatusWithReasonWhenUserEmailIsBlocklisted() {
        when(redisService.getBlocklistEntry("alice@gmail.com")).thenReturn(Map.of(
                "item", "alice@gmail.com",
                "linkedItem", "alice@upi",
                "reason", "Suspicious mule activity",
                "addedAt", "2026-12-25T10:00:00"
        ));

        var res = fraudController.getAccountBlockStatus("alice@gmail.com", null, null);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals(true, res.getBody().get("blocked"));
        assertEquals("Suspicious mule activity", res.getBody().get("reason"));
        assertEquals("alice@gmail.com", res.getBody().get("blockedItem"));
        assertEquals("alice@upi", res.getBody().get("linkedItem"));
    }

    @Test
    void detectsBlockViaLinkedUpiWhenOnlyUpiWasBlocklisted() {
        when(redisService.getBlocklistEntry("bob@gmail.com")).thenReturn(null);
        when(bankServiceClient.resolveUpiIdByEmail("bob@gmail.com")).thenReturn("bob@upi");
        when(redisService.getBlocklistEntry("bob@upi")).thenReturn(Map.of(
                "item", "bob@upi",
                "reason", "UPI phishing complaint",
                "addedAt", "2026-12-25T11:30:00"
        ));

        var res = fraudController.getAccountBlockStatus("bob@gmail.com", null, null);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals(true, res.getBody().get("blocked"));
        assertEquals("UPI phishing complaint", res.getBody().get("reason"));
    }

    @Test
    void returnsNotBlockedWhenNeitherEmailNorUpiIsBlocklisted() {
        when(redisService.getBlocklistEntry("clean@gmail.com")).thenReturn(null);
        when(bankServiceClient.resolveUpiIdByEmail("clean@gmail.com")).thenReturn("clean@upi");
        when(redisService.getBlocklistEntry("clean@upi")).thenReturn(null);

        var res = fraudController.getAccountBlockStatus("clean@gmail.com", null, null);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals(false, res.getBody().get("blocked"));
    }
}
