package com.fraud.transaction.controller;

import com.fraud.transaction.client.FraudServiceClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.Map;

@Controller
public class PaymentPageController {

    @Value("${razorpay.key-id:not-configured}")
    private String razorpayKey;

    @Value("${FRONTEND_URL:http://localhost:3001}")
    private String frontendUrl;

    @Autowired
    private FraudServiceClient fraudServiceClient;

    @GetMapping("/start-payment")
    public String startPayment(@RequestParam String transactionId) {
        return "redirect:/pay?transactionId=" + transactionId;
    }

    @GetMapping("/pay")
    public String paymentPage(
            @RequestParam String transactionId,
            Model model) {

        model.addAttribute("transactionId", transactionId);
        model.addAttribute("frontendUrl", frontendUrl);

        Map<String, Object> paymentRecord =
                fraudServiceClient.getPaymentRecord(transactionId);

        if (paymentRecord == null || paymentRecord.get("razorpayOrderId") == null) {
            model.addAttribute("message", "Preparing payment... Please wait");
            return "loading";
        }

        String orderId = paymentRecord.get("razorpayOrderId").toString();
        BigDecimal amount = BigDecimal.ZERO;
        Object rawAmount = paymentRecord.get("amount");
        if (rawAmount != null) {
            try {
                amount = new BigDecimal(rawAmount.toString());
            } catch (NumberFormatException ignored) {
                amount = BigDecimal.ZERO;
            }
        }

        Object payerEmail = paymentRecord.get("payerEmail");
        Object payeeUpiId = paymentRecord.get("payeeUpiId");

        model.addAttribute("amount", amount);
        model.addAttribute("currency", "INR");
        model.addAttribute("merchantName", "SentinelPay");
        model.addAttribute("orderId", orderId);
        model.addAttribute("txnId", transactionId);
        model.addAttribute("rzpKey", razorpayKey);
        model.addAttribute("payerEmail", payerEmail != null ? payerEmail.toString() : "");
        model.addAttribute("payeeUpiId", payeeUpiId != null ? payeeUpiId.toString() : "");

        return "payment";
    }
}