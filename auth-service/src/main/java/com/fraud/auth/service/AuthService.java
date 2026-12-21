package com.fraud.auth.service;

import com.fraud.auth.client.BankServiceClient;
import com.fraud.auth.dto.AuthResponse;
import com.fraud.auth.dto.LoginRequest;
import com.fraud.auth.dto.RegisterRequest;
import com.fraud.auth.entity.User;
import com.fraud.auth.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * AuthService — core authentication business logic.
 */
@Slf4j
@Service
public class AuthService {

    private static final String GOOGLE_TOKEN_INFO_URL =
            "https://oauth2.googleapis.com/tokeninfo?id_token={idToken}";

    private final UserRepository    userRepository;
    private final PasswordEncoder   passwordEncoder;
    private final JwtService        jwtService;
    private final BankServiceClient bankServiceClient;
    private final RestTemplate      restTemplate;

    @Value("${google.client-id:}")
    private String googleClientId = "";

    @Value("${admin.emails:karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com}")
    private String adminEmailsConfig = "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com";

    @Lazy
    @Autowired
    private AuthService self;

    @Autowired
    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       BankServiceClient bankServiceClient,
                       RestTemplate restTemplate) {
        this.userRepository    = userRepository;
        this.passwordEncoder   = passwordEncoder;
        this.jwtService        = jwtService;
        this.bankServiceClient = bankServiceClient;
        this.restTemplate      = restTemplate;
    }

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       BankServiceClient bankServiceClient) {
        this(userRepository, passwordEncoder, jwtService, bankServiceClient, new RestTemplate());
    }

    // ─── Register ────────────────────────────────────────────────────────────

    public AuthResponse register(RegisterRequest request) {
        String email = request.getEmail().toLowerCase().trim();

        // DB work — committed before bank-service call
        AuthService txDelegate = self != null ? self : this;
        RegistrationResult result = txDelegate.registerUserInternal(email,
                request.getName().trim(),
                request.getPassword());

        // Bank-service call runs AFTER DB transaction committed — non-fatal
        bankServiceClient.createBankAccount(email, result.upiId());

        return buildAuthResponse(email, result.name(), result.upiId(), result.role(), "Registration successful");
    }

    @Transactional
    public RegistrationResult registerUserInternal(String email, String name, String rawPassword) {
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email is already registered: " + email);
        }

        String upiId = generateUniqueUpiId(name);
        String role = isAdminEmail(email) ? "ROLE_ADMIN" : "ROLE_USER";

        User user = User.builder()
                .name(name)
                .email(email)
                .password(passwordEncoder.encode(rawPassword))
                .upiId(upiId)
                .role(role)
                .build();

        try {
            user = userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            log.warn("[AUTH] Constraint violation on save: email={}", email);
            if (userRepository.existsByEmail(email)) {
                throw new IllegalArgumentException("Email is already registered: " + email);
            }
            throw new IllegalArgumentException("Registration failed due to a conflict. Please try again.");
        }

        log.info("[AUTH] User persisted: email={} upiId={} role={}", email, upiId, role);
        return new RegistrationResult(user.getName(), upiId, role);
    }

    // ─── Login ───────────────────────────────────────────────────────────────

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String email = request.getEmail().toLowerCase().trim();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Invalid email or password");
        }

        log.info("[AUTH] Login successful: email={}", email);

        String role = syncUserRole(user, email);
        return buildAuthResponse(email, user.getName(), user.getUpiId(), role, "Login successful");
    }

    // ─── Google OAuth ────────────────────────────────────────────────────────

    public Map<String, Object> getGoogleConfig() {
        boolean configured = isGoogleConfigured();
        return Map.of(
                "enabled", configured,
                "clientId", configured ? googleClientId.trim() : ""
        );
    }

    @SuppressWarnings("unchecked")
    public AuthResponse googleLogin(String idToken) {
        if (!isGoogleConfigured()) {
            throw new IllegalStateException("Google Sign-In is not configured on the server. Set GOOGLE_CLIENT_ID in .env.");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new IllegalArgumentException("Google ID token is required");
        }

        Map<String, Object> tokenInfo;
        try {
            tokenInfo = restTemplate.getForObject(GOOGLE_TOKEN_INFO_URL, Map.class, idToken.trim());
        } catch (RestClientException e) {
            log.warn("[AUTH-GOOGLE] Token verification HTTP call failed: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid or expired Google credential");
        }

        if (tokenInfo == null || tokenInfo.get("email") == null) {
            throw new IllegalArgumentException("Invalid Google token response");
        }

        String audience = String.valueOf(tokenInfo.getOrDefault("aud", "")).trim();
        if (!googleClientId.trim().equals(audience)) {
            log.warn("[AUTH-GOOGLE] Audience mismatch: expected={} actual={}", googleClientId, audience);
            throw new IllegalArgumentException("Google token was not issued for this application");
        }

        String emailVerified = String.valueOf(tokenInfo.getOrDefault("email_verified", "false"));
        if (!"true".equalsIgnoreCase(emailVerified)) {
            throw new IllegalArgumentException("Google email address is not verified");
        }

        Object expObj = tokenInfo.get("exp");
        if (expObj != null) {
            try {
                long exp = Long.parseLong(String.valueOf(expObj));
                if (exp < Instant.now().getEpochSecond()) {
                    throw new IllegalArgumentException("Google token has expired");
                }
            } catch (NumberFormatException ignored) {
                // Non-numeric exp claim already checked downstream if invalid
            }
        }

        String email = String.valueOf(tokenInfo.get("email")).toLowerCase().trim();
        String rawName = tokenInfo.get("name") != null ? String.valueOf(tokenInfo.get("name")).trim() : "";
        if (rawName.isBlank()) {
            rawName = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        }
        final String displayName = rawName;

        User existing = userRepository.findByEmail(email).orElse(null);
        if (existing != null) {
            String role = syncUserRole(existing, email);
            log.info("[AUTH-GOOGLE] Existing user authenticated via Google: email={} role={}", email, role);
            return buildAuthResponse(email, existing.getName(), existing.getUpiId(), role, "Google sign-in successful");
        }

        AuthService txDelegate = self != null ? self : this;
        RegistrationResult created = txDelegate.registerUserInternal(
                email,
                displayName,
                UUID.randomUUID().toString() + "Aa1!"
        );

        try {
            bankServiceClient.createBankAccount(email, created.upiId());
        } catch (Exception e) {
            log.warn("[AUTH-GOOGLE] Bank account creation deferred/skipped for {}: {}", email, e.getMessage());
        }

        log.info("[AUTH-GOOGLE] Provisioned new user via Google: email={} upiId={} role={}", email, created.upiId(), created.role());
        return buildAuthResponse(email, created.name(), created.upiId(), created.role(), "Google account linked successfully");
    }

    // ─── Refresh Token ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AuthResponse refresh(String refreshToken) {
        if (refreshToken == null || !jwtService.isRefreshTokenValid(refreshToken)) {
            throw new IllegalArgumentException("Invalid or expired refresh token");
        }

        String email = jwtService.extractEmail(refreshToken);
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + email));

        String role = isAdminEmail(email) ? "ROLE_ADMIN" : "ROLE_USER";
        log.info("[AUTH] Token refreshed successfully for email={}", email);
        return buildAuthResponse(email, user.getName(), user.getUpiId(), role, "Token refreshed successfully");
    }

    // ─── Private Helpers ─────────────────────────────────────────────────────

    private AuthResponse buildAuthResponse(String email, String name, String upiId, String role, String message) {
        String token = jwtService.generateToken(email, role, name, upiId);
        String refreshToken = jwtService.generateRefreshToken(email);
        return AuthResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .email(email)
                .name(name)
                .upiId(upiId)
                .role(role)
                .message(message)
                .build();
    }

    private String syncUserRole(User user, String email) {
        String role = "ROLE_USER";
        if (isAdminEmail(email)) {
            role = "ROLE_ADMIN";
            if (!"ROLE_ADMIN".equals(user.getRole())) {
                user.setRole("ROLE_ADMIN");
                userRepository.save(user);
            }
        } else if ("ROLE_ADMIN".equals(user.getRole())) {
            user.setRole("ROLE_USER");
            userRepository.save(user);
        } else if (user.getRole() != null) {
            role = user.getRole();
        }
        return role;
    }

    private boolean isAdminEmail(String email) {
        if (email == null) return false;
        Set<String> allowedAdmins = Arrays.stream(adminEmailsConfig.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toSet());
        return allowedAdmins.contains(email.trim().toLowerCase());
    }

    private boolean isGoogleConfigured() {
        return googleClientId != null
                && !googleClientId.isBlank()
                && !googleClientId.trim().startsWith("your_");
    }

    private String generateUniqueUpiId(String name) {
        String base = name.toLowerCase()
                          .replaceAll("[^a-z0-9]", "")
                          .trim();

        if (base.isEmpty()) {
            base = "user";
        }

        String candidate = base + "@upi";
        int suffix = 1;

        while (userRepository.existsByUpiId(candidate)) {
            candidate = base + suffix + "@upi";
            suffix++;
        }

        return candidate;
    }

    // ─── Internal DTO ────────────────────────────────────────────────────────

    public record RegistrationResult(String name, String upiId, String role) {}
}
