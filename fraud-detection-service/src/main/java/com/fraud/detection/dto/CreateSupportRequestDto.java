package com.fraud.detection.dto;

import com.fraud.detection.model.AdminSupportRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSupportRequestDto {

    @NotNull(message = "Action type is required")
    private AdminSupportRequest.ActionType actionType;

    private String requesterName;
    private String requesterUpiId;

    @NotBlank(message = "Subject is required")
    private String subject;

    @NotBlank(message = "Reason / details are required")
    private String reason;

    private String accountNumber;
    private BigDecimal amount;
    private String transactionId;
    private String targetItem;
    private String targetType;
    private Map<String, Object> ruleUpdates;
}
