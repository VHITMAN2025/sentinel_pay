package com.fraud.detection.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AdminAuthorizationHelper — Centralised admin allowlist check shared by all admin
 * controllers and support notification routing inside fraud-detection-service.
 */
@Component
public class AdminAuthorizationHelper {

    @Value("${admin.emails:karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com}")
    private String adminEmailsConfig = "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com";

    public AdminAuthorizationHelper() {}

    public AdminAuthorizationHelper(String adminEmailsConfig) {
        if (adminEmailsConfig != null && !adminEmailsConfig.isBlank()) {
            this.adminEmailsConfig = adminEmailsConfig;
        }
    }

    public Set<String> getAdminEmailSet() {
        return Arrays.stream(adminEmailsConfig.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toSet());
    }

    public List<String> getAdminEmailList() {
        return Arrays.stream(adminEmailsConfig.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();
    }

    public boolean isAdmin(String email, String role) {
        return email != null
                && "ROLE_ADMIN".equals(role)
                && getAdminEmailSet().contains(email.trim().toLowerCase());
    }

    public ResponseEntity<Map<String, String>> forbiddenResponse() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of(
                        "error", "Forbidden",
                        "message", "Access restricted: Only authorized SentinelPay administrators have administrative privileges."
                ));
    }
}
