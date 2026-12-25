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

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudControllerInspectLinkTest {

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
    void allowsVerifiedSafeUpiQrWithinNpciLimit() {
        when(redisService.isBlocklisted("sharma.groceries@okhdfcbank")).thenReturn(false);
        when(bankServiceClient.resolveUserIdByUpiId("sharma.groceries@okhdfcbank")).thenReturn("sharma@gmail.com");
        when(redisService.isBlocklisted("sharma@gmail.com")).thenReturn(false);
        when(fraudRulesProperties.getDailyAmountLimit()).thenReturn(new BigDecimal("100000"));
        when(fraudRulesProperties.getHighAmountThreshold()).thenReturn(new BigDecimal("10000"));

        var res = fraudController.inspectPaymentLink(Map.of(
                "payload", "upi://pay?pa=sharma.groceries@okhdfcbank&pn=Sharma%20Groceries&am=250&tn=Groceries"
        ));

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("SAFE", res.getBody().get("threatLevel"));
        assertEquals(true, res.getBody().get("safeToProceed"));
        assertEquals("sharma.groceries@okhdfcbank", res.getBody().get("payeeUpiId"));
    }

    @Test
    void blocksQrWhenLinkedUserEmailIsOnAdminBlocklist() {
        when(redisService.isBlocklisted("scammer@upi")).thenReturn(false);
        when(bankServiceClient.resolveUserIdByUpiId("scammer@upi")).thenReturn("scammer@gmail.com");
        when(redisService.isBlocklisted("scammer@gmail.com")).thenReturn(true);

        var res = fraudController.inspectPaymentLink(Map.of(
                "payload", "upi://pay?pa=scammer@upi&pn=QuickShop&am=500"
        ));

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("BLOCKED", res.getBody().get("threatLevel"));
        assertEquals("ADMIN_BLOCKLIST", res.getBody().get("category"));
        assertEquals(false, res.getBody().get("safeToProceed"));
    }

    @Test
    void blocksQrExceedingNpciDailyLimit() {
        when(redisService.isBlocklisted("shop@upi")).thenReturn(false);
        when(bankServiceClient.resolveUserIdByUpiId("shop@upi")).thenReturn(null);
        when(fraudRulesProperties.getDailyAmountLimit()).thenReturn(new BigDecimal("100000"));

        var res = fraudController.inspectPaymentLink(Map.of(
                "payload", "upi://pay?pa=shop@upi&pn=Shop&am=150000"
        ));

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("BLOCKED", res.getBody().get("threatLevel"));
        assertEquals("NPCI_LIMIT_EXCEEDED", res.getBody().get("category"));
        assertEquals(false, res.getBody().get("safeToProceed"));
    }

    @Test
    void blocksMalwareApkLink() {
        var res = fraudController.inspectPaymentLink(Map.of(
                "payload", "https://pay-verify-bonus.xyz/upi-reward.apk"
        ));

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals("BLOCKED", res.getBody().get("threatLevel"));
        assertEquals("MALWARE_DOWNLOAD", res.getBody().get("category"));
        assertEquals(false, res.getBody().get("safeToProceed"));
    }
}
