package com.fraud.detection.controller;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.common.dto.TransactionEvent;
import com.fraud.detection.dto.CreateSupportRequestDto;
import com.fraud.detection.dto.ResolveSupportRequestDto;
import com.fraud.detection.model.AdminSupportRequest;
import com.fraud.detection.model.PaymentRecord;
import com.fraud.detection.model.ReviewDecision;
import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.security.AdminAuthorizationHelper;
import com.fraud.detection.service.RedisService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SupportRequestController — Handles User-to-Admin action requests and
 * Admin Notification Alerts + request resolution.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class SupportRequestController {

    private final RedisService redisService;
    private final NotificationProducer notificationProducer;
    private final AdminAuthorizationHelper adminAuthHelper;
    private final PaymentProcessorService paymentProcessorService;

    // ─── User Endpoints (/api/fraud/requests/**) ──────────────────────────────

    @PostMapping("/api/fraud/requests")
    public ResponseEntity<?> createRequest(
            @Valid @RequestBody CreateSupportRequestDto dto,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail) {

        if (userEmail == null || userEmail.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Authentication required to submit a request"));
        }

        String normalizedEmail = userEmail.trim().toLowerCase();
        String requestId = "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        LocalDateTime now = LocalDateTime.now();

        AdminSupportRequest req = AdminSupportRequest.builder()
                .id(requestId)
                .requesterEmail(normalizedEmail)
                .requesterName(dto.getRequesterName() != null ? dto.getRequesterName().trim() : normalizedEmail)
                .requesterUpiId(dto.getRequesterUpiId() != null ? dto.getRequesterUpiId().trim() : "")
                .actionType(dto.getActionType())
                .status(AdminSupportRequest.Status.PENDING)
                .subject(dto.getSubject().trim())
                .reason(dto.getReason().trim())
                .accountNumber(trimOrNull(dto.getAccountNumber()))
                .amount(dto.getAmount())
                .transactionId(trimOrNull(dto.getTransactionId()))
                .targetItem(trimOrNull(dto.getTargetItem()))
                .targetType(dto.getTargetType() != null && !dto.getTargetType().isBlank() ? dto.getTargetType().trim() : "UPI_ID")
                .ruleUpdates(dto.getRuleUpdates())
                .createdAt(now)
                .updatedAt(now)
                .build();

        redisService.saveSupportRequest(req);
        redisService.recordAdminAudit("USER_REQUEST_CREATED", requestId,
                normalizedEmail + " requested " + dto.getActionType() + " — " + dto.getSubject().trim());

        notifyAdmins(req);
        log.info("[SUPPORT-REQ] Created requestId={} type={} from={}", requestId, req.getActionType(), normalizedEmail);

        return ResponseEntity.status(HttpStatus.CREATED).body(req);
    }

    @GetMapping("/api/fraud/requests/my")
    public ResponseEntity<?> getMyRequests(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail) {

        if (userEmail == null || userEmail.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Authentication required"));
        }

        List<AdminSupportRequest> requests = redisService.getSupportRequestsByUser(userEmail);
        return ResponseEntity.ok(requests);
    }

    // ─── Admin Notification & Action Endpoints (/api/admin/fraud/requests/**) ─

    @GetMapping("/api/admin/fraud/requests")
    public ResponseEntity<?> getAllRequestsForAdmin(
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!adminAuthHelper.isAdmin(userEmail, userRole)) {
            return adminAuthHelper.forbiddenResponse();
        }

        List<AdminSupportRequest> all = redisService.getAllSupportRequests();
        long pendingCount = all.stream()
                .filter(r -> r.getStatus() == AdminSupportRequest.Status.PENDING)
                .count();

        return ResponseEntity.ok(Map.of(
                "requests", all,
                "pendingCount", pendingCount
        ));
    }

    @PostMapping("/api/admin/fraud/requests/{requestId}/resolve")
    public ResponseEntity<?> resolveRequest(
            @PathVariable String requestId,
            @RequestBody(required = false) ResolveSupportRequestDto body,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!adminAuthHelper.isAdmin(userEmail, userRole)) {
            return adminAuthHelper.forbiddenResponse();
        }

        AdminSupportRequest req = redisService.getSupportRequest(requestId);
        if (req == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Support request not found: " + requestId));
        }

        String executionResult = body != null && body.getExecutionResult() != null
                ? body.getExecutionResult().trim()
                : "";

        if (body != null && body.isExecuteLocalAction() && executionResult.isBlank()) {
            executionResult = executeLocalFraudActionIfApplicable(req, userEmail);
        }

        if (executionResult.isBlank()) {
            executionResult = "Action " + req.getActionType() + " completed by " + userEmail;
        }

        LocalDateTime now = LocalDateTime.now();
        req.setStatus(AdminSupportRequest.Status.APPROVED);
        req.setHandledBy(userEmail);
        req.setAdminNote(body != null && body.getAdminNote() != null && !body.getAdminNote().isBlank()
                ? body.getAdminNote().trim()
                : "Approved and executed by administrator.");
        req.setExecutionResult(executionResult);
        req.setUpdatedAt(now);
        req.setResolvedAt(now);

        redisService.saveSupportRequest(req);
        redisService.recordAdminAudit("USER_REQUEST_APPROVED", requestId,
                "Admin " + userEmail + " resolved " + req.getActionType() + ": " + executionResult);

        notifyRequester(req, "REQUEST_APPROVED",
                "Approved (" + req.getActionType() + "): " + req.getAdminNote() + " | Result: " + executionResult);

        return ResponseEntity.ok(req);
    }

    @PostMapping("/api/admin/fraud/requests/{requestId}/reject")
    public ResponseEntity<?> rejectRequest(
            @PathVariable String requestId,
            @RequestBody(required = false) ResolveSupportRequestDto body,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!adminAuthHelper.isAdmin(userEmail, userRole)) {
            return adminAuthHelper.forbiddenResponse();
        }

        AdminSupportRequest req = redisService.getSupportRequest(requestId);
        if (req == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Support request not found: " + requestId));
        }

        String note = body != null && body.getAdminNote() != null && !body.getAdminNote().isBlank()
                ? body.getAdminNote().trim()
                : "Rejected after administrative review.";

        LocalDateTime now = LocalDateTime.now();
        req.setStatus(AdminSupportRequest.Status.REJECTED);
        req.setHandledBy(userEmail);
        req.setAdminNote(note);
        req.setExecutionResult("Request declined by admin");
        req.setUpdatedAt(now);
        req.setResolvedAt(now);

        redisService.saveSupportRequest(req);
        redisService.recordAdminAudit("USER_REQUEST_REJECTED", requestId,
                "Admin " + userEmail + " rejected " + req.getActionType() + ": " + note);

        notifyRequester(req, "REQUEST_REJECTED", "Declined (" + req.getActionType() + "): " + note);

        return ResponseEntity.ok(req);
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private String executeLocalFraudActionIfApplicable(AdminSupportRequest req, String adminEmail) {
        switch (req.getActionType()) {
            case APPROVE_REVIEW_TX, CANCEL_REVIEW_TX -> {
                if (req.getTransactionId() == null || req.getTransactionId().isBlank()) {
                    throw new IllegalArgumentException("Transaction ID is required for review decision");
                }
                ReviewDecision.Decision decision = req.getActionType() == AdminSupportRequest.ActionType.APPROVE_REVIEW_TX
                        ? ReviewDecision.Decision.APPROVE
                        : ReviewDecision.Decision.CANCEL;
                TransactionEvent reviewEvent = redisService.getReviewTransaction(req.getTransactionId());
                ReviewDecision saved = redisService.saveReviewDecision(ReviewDecision.builder()
                        .transactionId(req.getTransactionId())
                        .userId(adminEmail)
                        .decision(decision)
                        .decidedAt(LocalDateTime.now())
                        .amount(reviewEvent != null ? reviewEvent.getAmount() : null)
                        .payeeUpiId(reviewEvent != null ? reviewEvent.getPayeeUpiId() : null)
                        .build());
                if (decision == ReviewDecision.Decision.APPROVE && reviewEvent != null) {
                    PaymentRecord record = paymentProcessorService.processManuallyApprovedPayment(reviewEvent);
                    if (record != null) {
                        saved.setPaymentStatus(record.getPaymentStatus());
                    }
                }
                return "Review transaction " + req.getTransactionId() + " set to " + decision;
            }
            case ADD_BLOCKLIST -> {
                if (req.getTargetItem() == null || req.getTargetItem().isBlank()) {
                    throw new IllegalArgumentException("Target item is required to add to blocklist");
                }
                String type = req.getTargetType() != null ? req.getTargetType() : "UPI_ID";
                redisService.addToBlocklist(req.getTargetItem(), type, req.getReason());
                return "Added " + req.getTargetItem() + " (" + type + ") to blocklist";
            }
            case REMOVE_BLOCKLIST -> {
                if (req.getTargetItem() == null || req.getTargetItem().isBlank()) {
                    throw new IllegalArgumentException("Target item is required to remove from blocklist");
                }
                redisService.removeFromBlocklist(req.getTargetItem(), true);
                if (req.getRequesterUpiId() != null && !req.getRequesterUpiId().isBlank()) {
                    redisService.removeFromBlocklist(req.getRequesterUpiId(), true);
                }
                if (req.getRequesterEmail() != null && !req.getRequesterEmail().isBlank()) {
                    redisService.removeFromBlocklist(req.getRequesterEmail(), true);
                }
                return "Removed " + req.getTargetItem() + " and linked identifiers from blocklist";
            }
            case UPDATE_FRAUD_RULES -> {
                if (req.getRuleUpdates() == null || req.getRuleUpdates().isEmpty()) {
                    throw new IllegalArgumentException("Rule update values are required");
                }
                redisService.updateDynamicRules(req.getRuleUpdates());
                return "Updated dynamic fraud rules: " + req.getRuleUpdates();
            }
            default -> {
                return "Processed " + req.getActionType() + " request";
            }
        }
    }

    private void notifyAdmins(AdminSupportRequest req) {
        String targetSummary = buildTargetSummary(req);
        String msg = String.format("From %s (%s): %s — %s",
                req.getRequesterName(), req.getRequesterEmail(), req.getSubject(), req.getReason());

        for (String adminEmail : adminAuthHelper.getAdminEmailList()) {
            try {
                notificationProducer.send(NotificationEvent.builder()
                        .transactionId(req.getId())
                        .userEmail(adminEmail)
                        .payeeUpiId(req.getActionType().name() + (targetSummary.isBlank() ? "" : " (" + targetSummary + ")"))
                        .amount(req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO)
                        .status("ADMIN_REQUEST")
                        .message(msg)
                        .build());
            } catch (Exception e) {
                log.warn("[SUPPORT-REQ] Failed to enqueue admin email alert for {}: {}", adminEmail, e.getMessage());
            }
        }
    }

    private void notifyRequester(AdminSupportRequest req, String status, String message) {
        if (req.getRequesterEmail() == null || req.getRequesterEmail().isBlank()) return;
        try {
            notificationProducer.send(NotificationEvent.builder()
                    .transactionId(req.getId())
                    .userEmail(req.getRequesterEmail())
                    .payeeUpiId(req.getActionType().name())
                    .amount(req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO)
                    .status(status)
                    .message(message)
                    .build());
        } catch (Exception e) {
            log.warn("[SUPPORT-REQ] Failed to enqueue requester update for {}: {}", req.getRequesterEmail(), e.getMessage());
        }
    }

    private static String buildTargetSummary(AdminSupportRequest req) {
        if (req.getAccountNumber() != null && !req.getAccountNumber().isBlank()) return "Acct " + req.getAccountNumber();
        if (req.getTransactionId() != null && !req.getTransactionId().isBlank()) return "Tx " + req.getTransactionId();
        if (req.getTargetItem() != null && !req.getTargetItem().isBlank()) return req.getTargetItem();
        return "";
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }
}
