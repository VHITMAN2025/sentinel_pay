package com.fraud.detection.payment;

import com.fraud.common.dto.TransactionEvent;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class RazorpayServiceTest {

    @Test
    void returnsNullWhenDisabled() {
        RazorpayService service = new RazorpayService();
        ReflectionTestUtils.setField(service, "razorpayEnabled", false);
        ReflectionTestUtils.setField(service, "razorpayKeyId", "rzp_test_123");
        ReflectionTestUtils.setField(service, "razorpayKeySecret", "secret_123");

        String orderId = service.createOrder(sampleEvent());

        assertNull(orderId);
        assertFalse(service.isConfigured());
    }

    @Test
    void returnsNullWhenPlaceholderKeysArePresent() {
        RazorpayService service = new RazorpayService();
        ReflectionTestUtils.setField(service, "razorpayEnabled", true);
        ReflectionTestUtils.setField(service, "razorpayKeyId", "rzp_test_your_key_id");
        ReflectionTestUtils.setField(service, "razorpayKeySecret", "your_razorpay_key_secret");

        String orderId = service.createOrder(sampleEvent());

        assertNull(orderId);
        assertFalse(service.isConfigured());
        assertEquals("", service.getKeyId());
    }

    @Test
    void reportsConfiguredWhenEnabledWithRealLookingKeys() {
        RazorpayService service = new RazorpayService();
        ReflectionTestUtils.setField(service, "razorpayEnabled", true);
        ReflectionTestUtils.setField(service, "razorpayKeyId", "rzp_test_RealKey123");
        ReflectionTestUtils.setField(service, "razorpayKeySecret", "realSecret123");

        assertTrue(service.isConfigured());
        assertEquals("rzp_test_RealKey123", service.getKeyId());
    }

    private TransactionEvent sampleEvent() {
        return TransactionEvent.builder()
                .transactionId("tx-rzp-1")
                .payerUserId("payer@example.com")
                .payeeUpiId("payee@upi")
                .amount(new BigDecimal("199.50"))
                .paymentMode("RAZORPAY")
                .build();
    }
}
