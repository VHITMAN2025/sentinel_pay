package com.fraud.detection.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * AdminSupportRequest — Structured user-to-admin action request persisted in Redis.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminSupportRequest {

    public enum ActionType {
        UNFREEZE_ACCOUNT,
        FREEZE_ACCOUNT,
        UNLOCK_UPI_PIN,
        BALANCE_CREDIT,
        BALANCE_DEBIT,
        APPROVE_REVIEW_TX,
        CANCEL_REVIEW_TX,
        REMOVE_BLOCKLIST,
        ADD_BLOCKLIST,
        UPDATE_FRAUD_RULES,
        GENERAL_SUPPORT
    }

    public enum Status {
        PENDING,
        APPROVED,
        REJECTED
    }

    private String id;
    private String requesterEmail;
    private String requesterName;
    private String requesterUpiId;

    private ActionType actionType;
    private Status status;

    private String subject;
    private String reason;

    // Structured action target details (filled by user depending on actionType)
    private String accountNumber;
    private BigDecimal amount;
    private String transactionId;
    private String targetItem;
    private String targetType;
    private Map<String, Object> ruleUpdates;

    // Admin resolution tracking
    private String handledBy;
    private String adminNote;
    private String executionResult;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime resolvedAt;
}
