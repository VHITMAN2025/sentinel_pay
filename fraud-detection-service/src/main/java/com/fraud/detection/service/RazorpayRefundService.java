package com.fraud.detection.service;

import com.fraud.detection.payment.RazorpayService;
import com.razorpay.RazorpayClient;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Slf4j
@Service
public class RazorpayRefundService {

    @Value("${razorpay.key-id:}")
    private String keyId;

    @Value("${razorpay.key-secret:}")
    private String keySecret;

    public void refund(String paymentId, int amountInInr) {
        refund(paymentId, BigDecimal.valueOf(amountInInr));
    }

    public void refund(String paymentId, BigDecimal amountInInr) {
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("Razorpay paymentId is required for refund");
        }
        if (RazorpayService.isPlaceholder(keyId) || RazorpayService.isPlaceholder(keySecret)) {
            throw new IllegalStateException("Razorpay keys are not configured for refund");
        }
        if (amountInInr == null || amountInInr.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Refund amount must be positive");
        }

        try {
            RazorpayClient client = new RazorpayClient(keyId, keySecret);

            long amountInPaise = amountInInr
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();

            JSONObject req = new JSONObject();
            req.put("amount", amountInPaise);

            client.payments.refund(paymentId, req);
            log.info("[RAZORPAY] Refund triggered for paymentId={} amountPaise={}", paymentId, amountInPaise);
        } catch (Exception e) {
            throw new RuntimeException("Refund failed: " + e.getMessage(), e);
        }
    }
}

