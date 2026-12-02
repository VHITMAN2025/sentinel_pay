package com.fraud.detection.controller;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.detection.model.PaymentRecord;
import com.fraud.detection.payment.RazorpayService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.service.RedisService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Hex;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/razorpay")
@RequiredArgsConstructor
public class RazorpayWebhookController {

    private final RedisService redisService;
    private final NotificationProducer notificationProducer;
    private final RazorpayService razorpayService;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Value("${razorpay.key-secret:}")
    private String razorpaySecret;

    @Value("${razorpay.webhook-secret:}")
    private String webhookSecret;

    // Redirect destination after Razorpay payment completes.
    // Injected from FRONTEND_URL env var; falls back to localhost:3001 for local dev.
    @Value("${frontend.url:http://localhost:3001}")
    private String frontendUrl;

    /**
     * Public Razorpay client config (publishable keyId + enabled flag).
     * Never exposes keySecret or webhookSecret.
     */
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getConfig() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", razorpayService.isConfigured());
        body.put("keyId", razorpayService.getKeyId());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/webhook")
    public ResponseEntity<String> handleWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {

        log.info("[RAZORPAY] Webhook received");

        if (signature == null || signature.isBlank()) {
            log.warn("[RAZORPAY] Missing X-Razorpay-Signature → rejecting webhook");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("MISSING_SIGNATURE");
        }

        String secretToUse = !RazorpayService.isPlaceholder(webhookSecret)
                ? webhookSecret
                : razorpaySecret;

        if (RazorpayService.isPlaceholder(secretToUse)) {
            log.error("[RAZORPAY] Webhook verification secret not configured");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("SECRET_NOT_CONFIGURED");
        }

        if (!verifySignature(payload, signature, secretToUse)) {
            log.warn("[RAZORPAY] Invalid X-Razorpay-Signature → rejecting webhook");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("INVALID_SIGNATURE");
        }

        try {
            JSONObject json = new JSONObject(payload);
            String event = json.optString("event", "UNKNOWN");
            JSONObject payloadObj = json.optJSONObject("payload");
            if (payloadObj == null) {
                return ResponseEntity.badRequest().body("MISSING_PAYLOAD");
            }

            JSONObject paymentEntity = payloadObj.optJSONObject("payment") != null
                    ? payloadObj.getJSONObject("payment").optJSONObject("entity")
                    : null;
            JSONObject orderEntity = payloadObj.optJSONObject("order") != null
                    ? payloadObj.getJSONObject("order").optJSONObject("entity")
                    : null;

            String orderId = paymentEntity != null
                    ? paymentEntity.optString("order_id", null)
                    : (orderEntity != null ? orderEntity.optString("id", null) : null);

            if (orderId == null || orderId.isBlank()) {
                log.error("[RAZORPAY] orderId missing in webhook payload for event={}", event);
                return ResponseEntity.badRequest().body("MISSING_ORDER_ID");
            }

            String txId = redisService.getTxIdByOrderId(orderId);
            if (txId == null) {
                log.warn("[RAZORPAY] txId not found (or already reconciled) for orderId={}", orderId);
                return ResponseEntity.ok("OK");
            }

            switch (event) {
                case "payment.captured", "order.paid" -> {
                    String paymentId = paymentEntity != null ? paymentEntity.optString("id", null) : null;
                    if (paymentId != null && !paymentId.isBlank()) {
                        redisService.savePaymentId(txId, paymentId);
                    }
                    redisService.markPaymentSuccess(txId, paymentId);
                    redisService.appendTimeline(txId, "RAZORPAY_CAPTURED");
                    redisTemplate.delete("razorpay:order:" + orderId);
                    notificationProducer.send(
                            buildNotification(txId, "SUCCESS", " Razorpay payment successful")
                    );
                    log.info("[TX-TRACE] txId={} stage=RAZORPAY_SUCCESS paymentId={}", txId, paymentId);
                }

                case "payment.failed" -> {
                    String reason = paymentEntity != null
                            ? paymentEntity.optString("error_description", "Razorpay payment failed")
                            : "Razorpay payment failed";
                    redisService.markPaymentFailed(txId, reason);
                    redisService.appendTimeline(txId, "RAZORPAY_FAILED");
                    notificationProducer.send(
                            buildNotification(txId, "FAILED", " " + reason)
                    );
                    log.warn("[TX-TRACE] txId={} stage=RAZORPAY_FAILED reason={}", txId, reason);
                }

                default -> log.info("[RAZORPAY] Unhandled webhook event={}", event);
            }

            return ResponseEntity.ok("OK");

        } catch (Exception e) {
            log.error("[RAZORPAY] Webhook error: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("ERROR");
        }
    }

    /**
     * POST /api/razorpay/verify (JSON API — used by React Dashboard checkout modal)
     */
    @PostMapping(value = "/verify", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> verifyPaymentJson(@RequestBody Map<String, String> body) {
        String razorpayPaymentId = body.get("razorpay_payment_id");
        String razorpayOrderId   = body.get("razorpay_order_id");
        String razorpaySignature = body.get("razorpay_signature");
        String transactionId     = body.get("transactionId");

        VerificationOutcome outcome = performVerification(
                razorpayPaymentId, razorpayOrderId, razorpaySignature, transactionId);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("verified", outcome.verified());
        response.put("status", outcome.verified() ? "SUCCESS" : "FAILED");
        response.put("transactionId", transactionId);
        response.put("razorpayOrderId", razorpayOrderId);
        response.put("razorpayPaymentId", razorpayPaymentId);
        response.put("message", outcome.message());

        return outcome.verified()
                ? ResponseEntity.ok(response)
                : ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /**
     * POST /api/razorpay/verify (Form-urlencoded — used by legacy payment.html form/redirect flow)
     */
    @PostMapping(value = "/verify", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public void verifyPaymentForm(
            @RequestParam String razorpay_payment_id,
            @RequestParam String razorpay_order_id,
            @RequestParam String razorpay_signature,
            @RequestParam String transactionId,
            HttpServletResponse response) throws IOException {

        VerificationOutcome outcome = performVerification(
                razorpay_payment_id, razorpay_order_id, razorpay_signature, transactionId);

        String targetStatus = outcome.verified() ? "success" : "failed";
        response.sendRedirect(
                frontendUrl + "/payment-result?transactionId=" + transactionId + "&status=" + targetStatus
        );
    }

    /**
     * POST /api/razorpay/fail — called by React Checkout when Razorpay's payment.failed event fires.
     * Validates that razorpay_order_id matches the stored PaymentRecord before marking FAILED.
     */
    @PostMapping(value = "/fail", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> recordPaymentFailure(@RequestBody Map<String, String> body) {
        String transactionId   = body.get("transactionId");
        String razorpayOrderId = body.get("razorpay_order_id");
        String reason          = body.getOrDefault("reason", "Razorpay payment failed");

        if (transactionId == null || transactionId.isBlank()
                || razorpayOrderId == null || razorpayOrderId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "updated", false,
                    "message", "transactionId and razorpay_order_id are required"
            ));
        }

        PaymentRecord record = redisService.getPaymentRecord(transactionId);
        if (record == null || !razorpayOrderId.equals(record.getRazorpayOrderId())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "updated", false,
                    "message", "Order mismatch or transaction not found"
            ));
        }

        redisService.markPaymentFailed(transactionId, reason);
        redisService.appendTimeline(transactionId, "RAZORPAY_FAILED");
        notificationProducer.send(buildNotification(transactionId, "FAILED", " " + reason));

        return ResponseEntity.ok(Map.of(
                "updated", true,
                "status", "FAILED",
                "transactionId", transactionId,
                "message", reason
        ));
    }

    private VerificationOutcome performVerification(
            String razorpayPaymentId,
            String razorpayOrderId,
            String razorpaySignature,
            String transactionId) {

        log.info("[RAZORPAY] Verifying payment for txId={} orderId={}", transactionId, razorpayOrderId);

        try {
            if (transactionId == null || transactionId.isBlank()
                    || razorpayPaymentId == null || razorpayPaymentId.isBlank()
                    || razorpayOrderId == null || razorpayOrderId.isBlank()
                    || razorpaySignature == null || razorpaySignature.isBlank()) {
                throw new IllegalArgumentException("Missing required Razorpay verification parameters");
            }

            if (RazorpayService.isPlaceholder(razorpaySecret)) {
                throw new IllegalStateException("Razorpay secret key is not configured on the server");
            }

            PaymentRecord record = redisService.getPaymentRecord(transactionId);
            if (record == null) {
                throw new IllegalStateException("Payment record not found for transactionId=" + transactionId);
            }

            if (record.getRazorpayOrderId() == null || !record.getRazorpayOrderId().equals(razorpayOrderId)) {
                throw new SecurityException("Razorpay order ID does not match transaction record");
            }

            String payload = razorpayOrderId + "|" + razorpayPaymentId;
            if (!verifySignature(payload, razorpaySignature, razorpaySecret)) {
                throw new SecurityException("Invalid Razorpay signature");
            }

            redisService.savePaymentId(transactionId, razorpayPaymentId);
            redisService.markPaymentSuccess(transactionId, razorpayPaymentId);
            redisService.appendTimeline(transactionId, "RAZORPAY_VERIFIED");
            redisTemplate.delete("razorpay:order:" + razorpayOrderId);

            notificationProducer.send(
                    buildNotification(transactionId, "SUCCESS", " Razorpay payment successful")
            );

            log.info("[TX-TRACE] txId={} stage=PAYMENT_SUCCESS paymentId={}", transactionId, razorpayPaymentId);
            return new VerificationOutcome(true, "Payment verified successfully");

        } catch (Exception e) {
            log.error("[TX-TRACE] txId={} stage=PAYMENT_FAILED reason={}",
                    transactionId, e.getMessage());

            if (transactionId != null && !transactionId.isBlank()) {
                redisService.markPaymentFailed(transactionId, e.getMessage());
                redisService.appendTimeline(transactionId, "RAZORPAY_FAILED");
                notificationProducer.send(
                        buildNotification(transactionId, "FAILED", " " + e.getMessage())
                );
            }
            return new VerificationOutcome(false, e.getMessage());
        }
    }

    private boolean verifySignature(String payload, String actualSignature, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey =
                    new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);

            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String generatedSignature = new String(Hex.encodeHex(hash));

            return MessageDigest.isEqual(
                    generatedSignature.getBytes(StandardCharsets.UTF_8),
                    actualSignature.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            log.error("[RAZORPAY] Signature verification error: {}", e.getMessage());
            return false;
        }
    }

    private NotificationEvent buildNotification(String txId, String status, String msg) {
        NotificationEvent n = new NotificationEvent();
        n.setTransactionId(txId);
        n.setStatus(status);
        n.setMessage(msg);

        PaymentRecord record = redisService.getPaymentRecord(txId);
        if (record != null) {
            n.setUserEmail(record.getPayerEmail());
            n.setPayeeEmail(record.getPayeeEmail());
            n.setPayeeUpiId(record.getPayeeUpiId());
            n.setAmount(record.getAmount());
        }

        return n;
    }

    private record VerificationOutcome(boolean verified, String message) {}
}