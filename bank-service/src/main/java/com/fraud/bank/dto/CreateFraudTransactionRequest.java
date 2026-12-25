package com.fraud.bank.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateFraudTransactionRequest {

    @NotBlank(message = "transactionId is required")
    private String transactionId;

    @NotBlank(message = "userId is required")
    private String userId;

    private String payeeUpiId;
    private BigDecimal amount;
    private String fraudStatus;
    private Double confidenceScore;
    private String detectionLayer;
    private String reason;
    private String location;
    private String device;
    private String merchantCategory;
    private LocalDateTime detectedAt;
}
