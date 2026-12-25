package com.fraud.detection.controller;

import com.fraud.common.dto.FraudResult;
import com.fraud.common.dto.NotificationEvent;
import com.fraud.common.dto.TransactionEvent;
import com.fraud.detection.client.BankServiceClient;
import com.fraud.detection.dto.PendingReviewTransactionResponse;
import com.fraud.detection.model.PaymentRecord;
import com.fraud.detection.model.ReviewDecision;
import com.fraud.detection.model.ReviewDecisionRequest;
import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.security.AdminAuthorizationHelper;
import com.fraud.detection.service.DetectionBenchmarkService;
import com.fraud.detection.service.RedisService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@RestController
@RequestMapping("/api/admin/fraud")
public class AdminFraudController {

    private final RedisService redisService;
    private final PaymentProcessorService paymentProcessorService;
    private final AdminAuthorizationHelper adminAuthHelper;
    private final DetectionBenchmarkService benchmarkService;
    private final BankServiceClient bankServiceClient;
    private NotificationProducer notificationProducer;

    @Autowired(required = false)
    public void setNotificationProducer(NotificationProducer notificationProducer) {
        this.notificationProducer = notificationProducer;
    }

    @Autowired
    public AdminFraudController(RedisService redisService,
                                PaymentProcessorService paymentProcessorService,
                                AdminAuthorizationHelper adminAuthHelper,
                                DetectionBenchmarkService benchmarkService,
                                BankServiceClient bankServiceClient) {
        this.redisService = redisService;
        this.paymentProcessorService = paymentProcessorService;
        this.adminAuthHelper = adminAuthHelper;
        this.benchmarkService = benchmarkService;
        this.bankServiceClient = bankServiceClient;
    }

    public AdminFraudController(RedisService redisService,
                                PaymentProcessorService paymentProcessorService) {
        this(redisService, paymentProcessorService, new AdminAuthorizationHelper(), null, null);
    }

    // ─── Stats ───────────────────────────────────────────────────────────────

    @GetMapping("/stats")
    public ResponseEntity<?> getAdminStats(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        List<FraudResult> results = redisService.getAllRecentFraudResults();
        long total = results.size();
        long safe = results.stream().filter(r -> r.getStatus() == FraudResult.FraudStatus.SAFE).count();
        long review = results.stream().filter(r -> r.getStatus() == FraudResult.FraudStatus.REVIEW).count();
        long blocked = results.stream().filter(r -> r.getStatus() == FraudResult.FraudStatus.FRAUD).count();
        double fraudRate = total > 0 ? ((double) blocked / total) * 100.0 : 0.0;

        List<PendingReviewTransactionResponse> pendingQueue = redisService.getAllPendingReviewTransactions();
        List<Map<String, String>> blocklist = redisService.getBlocklist();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalAnalysed", total);
        stats.put("safeCount", safe);
        stats.put("reviewCount", review);
        stats.put("blockedCount", blocked);
        stats.put("fraudRate", String.format("%.1f%%", fraudRate));
        stats.put("pendingReviewCount", pendingQueue.size());
        stats.put("activeBlocklistCount", blocklist.size());
        stats.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(stats);
    }

    // ─── Transactions Ledger ─────────────────────────────────────────────────

    @GetMapping("/transactions")
    public ResponseEntity<?> getAllFraudTransactions(
            @RequestParam(value = "email", required = false) String email,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        return ResponseEntity.ok(redisService.getFraudResultsForAdmin(email));
    }

    // ─── Review Queue ────────────────────────────────────────────────────────

    @GetMapping("/review-queue")
    public ResponseEntity<?> getReviewQueue(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        List<PendingReviewTransactionResponse> pending = redisService.getAllPendingReviewTransactions();
        return ResponseEntity.ok(pending);
    }

    @PostMapping("/review/{transactionId}")
    public ResponseEntity<?> submitAdminReviewDecision(
            @PathVariable String transactionId,
            @Valid @RequestBody ReviewDecisionRequest decisionRequest,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        TransactionEvent reviewEvent = redisService.getReviewTransaction(transactionId);
        ReviewDecision requested = ReviewDecision.builder()
                .transactionId(transactionId)
                .userId(userEmail)
                .decision(decisionRequest.getDecision())
                .decidedAt(LocalDateTime.now())
                .amount(reviewEvent != null ? reviewEvent.getAmount() : null)
                .payeeUpiId(reviewEvent != null ? reviewEvent.getPayeeUpiId() : null)
                .build();

        ReviewDecision saved = redisService.saveReviewDecision(requested);

        if (decisionRequest.getDecision() == ReviewDecision.Decision.APPROVE && reviewEvent != null) {
            try {
                PaymentRecord record = paymentProcessorService.processManuallyApprovedPayment(reviewEvent);
                if (record != null) {
                    saved.setPaymentStatus(record.getPaymentStatus());
                }
            } catch (Exception e) {
                log.error("[ADMIN-FRAUD-CTRL] Payment execution failed on admin approval for txId={}", transactionId, e);
            }
        }

        redisService.recordAdminAudit("REVIEW_DECISION", transactionId,
                "Admin decision: " + decisionRequest.getDecision() + (reviewEvent != null ? " for " + reviewEvent.getAmount() + " INR" : ""));

        return ResponseEntity.ok(saved);
    }

    // ─── Dynamic Rules ───────────────────────────────────────────────────────

    @GetMapping("/rules")
    public ResponseEntity<?> getFraudRules(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        return ResponseEntity.ok(redisService.getDynamicRules());
    }

    @PutMapping("/rules")
    public ResponseEntity<?> updateFraudRules(
            @RequestBody Map<String, Object> rules,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        redisService.updateDynamicRules(rules);
        return ResponseEntity.ok(Map.of("message", "Fraud rules updated successfully", "rules", rules));
    }

    // ─── Blocklist ───────────────────────────────────────────────────────────

    @GetMapping("/blocklist")
    public ResponseEntity<?> getBlocklist(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        return ResponseEntity.ok(redisService.getBlocklist());
    }

    @PostMapping("/blocklist")
    public ResponseEntity<?> addToBlocklist(
            @RequestBody Map<String, String> body,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        String rawItem = body.get("item");
        String type = body.getOrDefault("type", "UPI_ID");
        String reason = body.getOrDefault("reason", "Suspicious activity detected by admin");
        String linkedItem = body.get("linkedItem");
        String linkedType = body.get("linkedType");

        if (rawItem == null || rawItem.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "item is required"));
        }

        String item = rawItem.trim();
        // Auto-resolve paired Gmail <-> UPI ID when blocking a user by either identifier
        if ((linkedItem == null || linkedItem.isBlank()) && bankServiceClient != null) {
            if ("USER_ID".equalsIgnoreCase(type) || "USER_EMAIL".equalsIgnoreCase(type)
                    || (item.contains("@") && !item.toLowerCase().endsWith("@upi"))) {
                String resolvedUpi = bankServiceClient.resolveUpiIdByEmail(item);
                if (resolvedUpi != null && !resolvedUpi.isBlank()) {
                    linkedItem = resolvedUpi;
                    linkedType = "UPI_ID";
                }
            } else if ("UPI_ID".equalsIgnoreCase(type)) {
                String resolvedEmail = bankServiceClient.resolveUserIdByUpiId(item);
                if (resolvedEmail != null && !resolvedEmail.isBlank()
                        && !resolvedEmail.endsWith("@simulated-bank.in")) {
                    linkedItem = resolvedEmail;
                    linkedType = "USER_EMAIL";
                }
            }
        }

        List<String> blockedItems = new ArrayList<>();
        String cleanLinked = (linkedItem != null && !linkedItem.isBlank()) ? linkedItem.trim() : null;
        redisService.addToBlocklist(item, type, reason, cleanLinked);
        blockedItems.add(item);

        if (cleanLinked != null && !cleanLinked.equalsIgnoreCase(item)) {
            String effectiveLinkedType = (linkedType != null && !linkedType.isBlank())
                    ? linkedType
                    : (cleanLinked.toLowerCase().endsWith("@upi") ? "UPI_ID" : "USER_EMAIL");
            redisService.addToBlocklist(cleanLinked, effectiveLinkedType, reason, item);
            blockedItems.add(cleanLinked);
        }

        notifyUserBlockChange(item, cleanLinked, reason, userEmail, true);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", blockedItems.size() > 1
                ? "User blocked across both Email/Gmail and UPI ID"
                : "Item added to blocklist");
        res.put("item", item);
        res.put("linkedItem", cleanLinked != null ? cleanLinked : "");
        res.put("blockedItems", blockedItems);
        return ResponseEntity.ok(res);
    }

    @DeleteMapping("/blocklist/{item}")
    public ResponseEntity<?> removeFromBlocklist(
            @PathVariable String item,
            @RequestParam(value = "removeLinked", defaultValue = "false") boolean removeLinked,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        Map<String, String> existing = redisService.getBlocklistEntry(item);
        String linked = existing != null ? existing.get("linkedItem") : null;
        redisService.removeFromBlocklist(item, removeLinked);
        notifyUserBlockChange(item, linked, "Restriction lifted by administrator", userEmail, false);
        return ResponseEntity.ok(Map.of("message", "Item removed from blocklist", "item", item, "removeLinked", removeLinked));
    }

    // ─── Audit Logs ──────────────────────────────────────────────────────────

    @GetMapping("/audit-logs")
    public ResponseEntity<?> getAuditLogs(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        return ResponseEntity.ok(redisService.getAdminAuditLogs());
    }

    // ─── System Health ───────────────────────────────────────────────────────

    @GetMapping("/system/health")
    public ResponseEntity<?> getSystemHealth(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();

        Map<String, Object> health = new LinkedHashMap<>();
        health.put("status", "HEALTHY");
        health.put("authService", "UP");
        health.put("bankService", "UP");
        health.put("transactionService", "UP");
        health.put("fraudDetectionService", "UP");
        health.put("redisCache", "CONNECTED");
        health.put("kafkaCluster", "ACTIVE");
        health.put("geminiAiModel", "ACTIVE (gemini-1.5-flash)");
        health.put("timestamp", LocalDateTime.now().toString());

        return ResponseEntity.ok(health);
    }

    // ─── Performance & Detection Accuracy Benchmark ──────────────────────────

    @GetMapping("/performance")
    public ResponseEntity<?> getPerformanceSummary(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        if (benchmarkService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Benchmark service unavailable"));
        }
        return ResponseEntity.ok(benchmarkService.getLivePerformanceSummary());
    }

    @PostMapping("/benchmark")
    public ResponseEntity<?> runDetectionBenchmark(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) return forbiddenResponse();
        if (benchmarkService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Benchmark service unavailable"));
        }
        return ResponseEntity.ok(benchmarkService.runEvaluationBenchmark());
    }

    private void notifyUserBlockChange(String item, String linkedItem, String reason,
                                       String adminEmail, boolean blocked) {
        if (notificationProducer == null) return;

        String targetEmail = resolveUserEmailForNotification(item, linkedItem);
        if (targetEmail == null) return;

        String status = blocked ? "USER_BLOCKED" : "USER_UNBLOCKED";
        String msg = blocked
                ? String.format("Your SentinelPay account (%s) has been restricted by administrator (%s). Reason: %s. All operations are suspended; log in to SentinelPay to contact admin for review.",
                        targetEmail, adminEmail != null ? adminEmail : "admin", reason)
                : String.format("Your SentinelPay account (%s) restriction has been lifted by administrator (%s). Full website access has been restored.",
                        targetEmail, adminEmail != null ? adminEmail : "admin");

        try {
            notificationProducer.send(NotificationEvent.builder()
                    .transactionId((blocked ? "BLK-" : "UNBLK-") + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                    .userEmail(targetEmail)
                    .payeeUpiId(linkedItem != null && !linkedItem.isBlank() ? linkedItem : item)
                    .amount(BigDecimal.ZERO)
                    .status(status)
                    .message(msg)
                    .build());
        } catch (Exception e) {
            log.warn("[ADMIN-FRAUD-CTRL] Failed to send {} notification to {}: {}", status, targetEmail, e.getMessage());
        }
    }

    private String resolveUserEmailForNotification(String item, String linkedItem) {
        for (String candidate : new String[]{item, linkedItem}) {
            if (candidate != null && !candidate.isBlank()) {
                String c = candidate.trim().toLowerCase();
                if (c.contains("@") && !c.endsWith("@upi") && !c.endsWith("@simulated-bank.in")) {
                    return candidate.trim();
                }
            }
        }
        if (bankServiceClient != null && item != null && item.contains("@")) {
            String resolved = bankServiceClient.resolveUserIdByUpiId(item.trim());
            if (resolved != null && !resolved.isBlank() && !resolved.endsWith("@simulated-bank.in")) {
                return resolved;
            }
        }
        return null;
    }

    private boolean isAdmin(String email, String role) {
        return adminAuthHelper.isAdmin(email, role);
    }

    private ResponseEntity<?> forbiddenResponse() {
        return adminAuthHelper.forbiddenResponse();
    }
}
