package com.fraud.detection.controller;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.detection.model.PaymentRecord;
import com.fraud.detection.model.PaymentStatus;
import com.fraud.detection.payment.RazorpayService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.service.RedisService;
import org.apache.commons.codec.binary.Hex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RazorpayWebhookControllerTest {

    private static final String KEY_SECRET = "test_secret_123456";
    private static final String WEBHOOK_SECRET = "whsec_test_987654";

    @Mock
    private RedisService redisService;

    @Mock
    private NotificationProducer notificationProducer;

    @Mock
    private RazorpayService razorpayService;

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @InjectMocks
    private RazorpayWebhookController controller;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "razorpaySecret", KEY_SECRET);
        ReflectionTestUtils.setField(controller, "webhookSecret", WEBHOOK_SECRET);
        ReflectionTestUtils.setField(controller, "frontendUrl", "http://localhost:3001");
    }

    @Test
    void getConfigExposesOnlyPublicKeyAndEnabledState() {
        when(razorpayService.isConfigured()).thenReturn(true);
        when(razorpayService.getKeyId()).thenReturn("rzp_test_abc123");

        var response = controller.getConfig();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(true, response.getBody().get("enabled"));
        assertEquals("rzp_test_abc123", response.getBody().get("keyId"));
        assertFalse(response.getBody().containsKey("keySecret"));
    }

    @Test
    void verifyPaymentJsonAcceptsValidSignatureAndMarksSuccess() throws Exception {
        String orderId = "order_123";
        String paymentId = "pay_456";
        String txId = "tx-001";
        String sig = hmacSha256(orderId + "|" + paymentId, KEY_SECRET);

        when(redisService.getPaymentRecord(txId)).thenReturn(PaymentRecord.builder()
                .transactionId(txId)
                .paymentStatus(PaymentStatus.RAZORPAY_ORDER_CREATED)
                .razorpayOrderId(orderId)
                .payerEmail("payer@example.com")
                .payeeUpiId("payee@upi")
                .amount(new BigDecimal("250.00"))
                .build());

        var response = controller.verifyPaymentJson(Map.of(
                "razorpay_order_id", orderId,
                "razorpay_payment_id", paymentId,
                "razorpay_signature", sig,
                "transactionId", txId
        ));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Boolean.TRUE, response.getBody().get("verified"));
        assertEquals("SUCCESS", response.getBody().get("status"));
        verify(redisService).savePaymentId(txId, paymentId);
        verify(redisService).markPaymentSuccess(txId, paymentId);
        verify(redisTemplate).delete("razorpay:order:" + orderId);
        verify(notificationProducer).send(any(NotificationEvent.class));
    }

    @Test
    void verifyPaymentJsonRejectsInvalidSignature() {
        String orderId = "order_123";
        String txId = "tx-001";

        when(redisService.getPaymentRecord(txId)).thenReturn(PaymentRecord.builder()
                .transactionId(txId)
                .paymentStatus(PaymentStatus.RAZORPAY_ORDER_CREATED)
                .razorpayOrderId(orderId)
                .build());

        var response = controller.verifyPaymentJson(Map.of(
                "razorpay_order_id", orderId,
                "razorpay_payment_id", "pay_456",
                "razorpay_signature", "invalid_sig",
                "transactionId", txId
        ));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(Boolean.FALSE, response.getBody().get("verified"));
        verify(redisService).markPaymentFailed(eq(txId), anyString());
        verify(redisService, never()).markPaymentSuccess(anyString(), any());
    }

    @Test
    void verifyPaymentJsonRejectsMismatchedOrderId() throws Exception {
        String paymentId = "pay_456";
        String txId = "tx-001";
        String sig = hmacSha256("order_other|" + paymentId, KEY_SECRET);

        when(redisService.getPaymentRecord(txId)).thenReturn(PaymentRecord.builder()
                .transactionId(txId)
                .paymentStatus(PaymentStatus.RAZORPAY_ORDER_CREATED)
                .razorpayOrderId("order_expected")
                .build());

        var response = controller.verifyPaymentJson(Map.of(
                "razorpay_order_id", "order_other",
                "razorpay_payment_id", paymentId,
                "razorpay_signature", sig,
                "transactionId", txId
        ));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(Boolean.FALSE, response.getBody().get("verified"));
        verify(redisService).markPaymentFailed(eq(txId), contains("does not match"));
    }

    @Test
    void webhookRejectsMissingOrInvalidSignature() {
        var missingRes = controller.handleWebhook("{}", null);
        assertEquals(HttpStatus.BAD_REQUEST, missingRes.getStatusCode());

        var badSigRes = controller.handleWebhook("{\"event\":\"payment.captured\"}", "bad_signature");
        assertEquals(HttpStatus.UNAUTHORIZED, badSigRes.getStatusCode());
        verify(redisService, never()).markPaymentSuccess(anyString(), any());
    }

    @Test
    void webhookProcessesPaymentCapturedWhenSignatureIsValid() throws Exception {
        String payload = """
                {
                  "event": "payment.captured",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_webhook_1",
                        "order_id": "order_webhook_1"
                      }
                    }
                  }
                }
                """;
        String sig = hmacSha256(payload, WEBHOOK_SECRET);

        when(redisService.getTxIdByOrderId("order_webhook_1")).thenReturn("tx-webhook-1");
        when(redisService.getPaymentRecord("tx-webhook-1")).thenReturn(PaymentRecord.builder()
                .transactionId("tx-webhook-1")
                .payerEmail("payer@example.com")
                .payeeUpiId("payee@upi")
                .amount(new BigDecimal("500.00"))
                .build());

        var res = controller.handleWebhook(payload, sig);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        verify(redisService).savePaymentId("tx-webhook-1", "pay_webhook_1");
        verify(redisService).markPaymentSuccess("tx-webhook-1", "pay_webhook_1");
        verify(redisTemplate).delete("razorpay:order:order_webhook_1");
        verify(notificationProducer).send(any(NotificationEvent.class));
    }

    private String hmacSha256(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new String(Hex.encodeHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8))));
    }
}
