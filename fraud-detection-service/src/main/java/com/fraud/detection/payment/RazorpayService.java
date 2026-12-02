package com.fraud.detection.payment;

import com.fraud.common.dto.TransactionEvent;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * RazorpayService — server-side Razorpay Order creation.
 *
 * Called ONLY when:
 *   1. Fraud verdict = SAFE
 *   2. paymentMode = "RAZORPAY"
 *
 * Creates a Razorpay Order on the server. The React client (or legacy /pay page)
 * then completes the payment using Razorpay's Checkout SDK with the returned orderId.
 *
 * When {@code razorpay.enabled=false} or keys are unconfigured, {@code createOrder()}
 * returns {@code null}, causing PaymentProcessorService to fall back to BANK mode.
 */
@Slf4j
@Service
public class RazorpayService {

    @Value("${razorpay.key-id:}")
    private String razorpayKeyId;

    @Value("${razorpay.key-secret:}")
    private String razorpayKeySecret;

    @Value("${razorpay.enabled:false}")
    private boolean razorpayEnabled;

    private static final String CURRENCY = "INR";
    private static final int MAX_RECEIPT_LENGTH = 40;

    public boolean isEnabled() {
        return razorpayEnabled;
    }

    public boolean isConfigured() {
        return razorpayEnabled
                && !isPlaceholder(razorpayKeyId)
                && !isPlaceholder(razorpayKeySecret);
    }

    public String getKeyId() {
        return isPlaceholder(razorpayKeyId) ? "" : razorpayKeyId;
    }

    /**
     * Create a Razorpay order for the given SAFE-verified transaction.
     *
     * @param event SAFE-verified TransactionEvent from PaymentProcessorService
     * @return Razorpay order ID (e.g. "order_xxxxx") on success,
     *         {@code null} if disabled, misconfigured, or SDK call failed.
     */
    public String createOrder(TransactionEvent event) {
        if (!razorpayEnabled) {
            log.info("[RAZORPAY] Disabled (razorpay.enabled=false) — "
                    + "returning null to trigger BANK fallback. txId={}",
                    event.getTransactionId());
            return null;
        }

        if (isPlaceholder(razorpayKeyId) || isPlaceholder(razorpayKeySecret)) {
            log.error("[RAZORPAY] API keys not configured (missing or placeholder). "
                    + "Set RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET in .env. txId={}",
                    event.getTransactionId());
            return null;
        }

        if (event.getAmount() == null || event.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            log.error("[RAZORPAY] Invalid amount={} for txId={}",
                    event.getAmount(), event.getTransactionId());
            return null;
        }

        try {
            RazorpayClient razorpayClient = createRazorpayClient();

            long amountInPaise = event.getAmount()
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();

            String txId = event.getTransactionId();
            String receipt = (txId != null && txId.length() > MAX_RECEIPT_LENGTH)
                    ? txId.substring(0, MAX_RECEIPT_LENGTH)
                    : txId;

            JSONObject notes = new JSONObject();
            notes.put("transactionId", txId);
            if (event.getPayeeUpiId() != null) notes.put("payeeUpiId", event.getPayeeUpiId());
            if (event.getPayerUserId() != null) notes.put("payerEmail", event.getPayerUserId());

            JSONObject orderRequest = new JSONObject();
            orderRequest.put("amount", amountInPaise);
            orderRequest.put("currency", CURRENCY);
            orderRequest.put("receipt", receipt);
            orderRequest.put("notes", notes);

            Order order = razorpayClient.orders.create(orderRequest);
            String orderId = order.get("id").toString();

            log.info("[RAZORPAY] ✓ Order created: orderId={} txId={} amount={} INR ({} paise)",
                    orderId, txId, event.getAmount(), amountInPaise);
            return orderId;

        } catch (Exception e) {
            log.error("[RAZORPAY] ✗ Order creation failed for txId={}: {}",
                    event.getTransactionId(), e.getMessage(), e);
            return null;
        }
    }

    protected RazorpayClient createRazorpayClient() throws RazorpayException {
        return new RazorpayClient(razorpayKeyId, razorpayKeySecret);
    }

    public static boolean isPlaceholder(String value) {
        return value == null
                || value.isBlank()
                || "not-configured".equalsIgnoreCase(value)
                || value.startsWith("rzp_test_your_")
                || value.startsWith("your_razorpay_");
    }
}
