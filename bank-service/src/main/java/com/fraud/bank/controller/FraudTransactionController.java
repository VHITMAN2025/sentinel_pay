package com.fraud.bank.controller;

import com.fraud.bank.dto.CreateFraudTransactionRequest;
import com.fraud.bank.entity.FraudTransaction;
import com.fraud.bank.service.FraudTransactionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequiredArgsConstructor
public class FraudTransactionController {

    private static final String INTERNAL_SERVICE_HEADER = "X-Internal-Service";

    private final FraudTransactionService fraudTransactionService;

    @Value("${admin.emails:karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com}")
    private String adminEmailsConfig = "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com";

    @PostMapping("/bank/fraud-transactions")
    public ResponseEntity<?> recordFraudTransaction(
            @Valid @RequestBody CreateFraudTransactionRequest request,
            HttpServletRequest httpRequest) {

        String caller = httpRequest.getHeader(INTERNAL_SERVICE_HEADER);
        if (!"fraud-detection-service".equalsIgnoreCase(caller)) {
            log.warn("[FRAUD-MYSQL-CTRL] Forbidden internal call from caller={}", caller);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Internal endpoint — fraud-detection-service header required"));
        }

        try {
            FraudTransaction saved = fraudTransactionService.saveFraudOnly(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/api/admin/bank/fraud-transactions")
    public ResponseEntity<?> getFraudTransactions(
            @RequestParam(value = "email", required = false) String email,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail,
            @RequestHeader(value = "X-User-Role", required = false) String userRole) {

        if (!isAdmin(userEmail, userRole)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Forbidden", "message", "Administrator privileges required."));
        }

        List<FraudTransaction> list = fraudTransactionService.getFraudTransactions(email);
        return ResponseEntity.ok(list);
    }

    private boolean isAdmin(String email, String role) {
        if (email == null || !"ROLE_ADMIN".equals(role)) return false;
        Set<String> allowed = Arrays.stream(adminEmailsConfig.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toSet());
        return allowed.contains(email.trim().toLowerCase());
    }
}
