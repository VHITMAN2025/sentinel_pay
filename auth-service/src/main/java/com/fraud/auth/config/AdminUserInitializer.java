package com.fraud.auth.config;

import com.fraud.auth.client.BankServiceClient;
import com.fraud.auth.entity.User;
import com.fraud.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AdminUserInitializer — Seeds configured admin accounts with ROLE_ADMIN on startup
 * if not already registered, and creates their associated bank accounts.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminUserInitializer implements CommandLineRunner {

    private static final String DEFAULT_ADMIN_PASS = "Admin@12345";
    private static final Map<String, AdminSeed> DEFAULT_ADMIN_SEEDS = new LinkedHashMap<>();

    static {
        DEFAULT_ADMIN_SEEDS.put("karthik@gmail.com", new AdminSeed("Karthik Admin", "karthik@upi"));
        DEFAULT_ADMIN_SEEDS.put("thoranika@gmail.com", new AdminSeed("Thoranika Admin", "thoranika@upi"));
        DEFAULT_ADMIN_SEEDS.put("deepika@gmail.com", new AdminSeed("Deepika Admin", "deepika@upi"));
    }

    @Value("${admin.emails:karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com}")
    private String adminEmailsConfig = "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com";

    private final UserRepository    userRepository;
    private final PasswordEncoder   passwordEncoder;
    private final BankServiceClient bankServiceClient;

    @Override
    public void run(String... args) {
        List<String> adminEmails = Arrays.stream(adminEmailsConfig.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();

        for (String adminEmail : adminEmails) {
            ensureAdminUser(adminEmail);
        }
    }

    private void ensureAdminUser(String adminEmail) {
        AdminSeed preset = DEFAULT_ADMIN_SEEDS.get(adminEmail);
        String defaultName = preset != null ? preset.name() : deriveName(adminEmail);
        String defaultUpi = preset != null ? preset.upiId() : deriveUpi(adminEmail);

        try {
            userRepository.findByEmail(adminEmail).ifPresentOrElse(
                user -> {
                    if (!"ROLE_ADMIN".equals(user.getRole())) {
                        user.setRole("ROLE_ADMIN");
                        userRepository.save(user);
                        log.info("[ADMIN-SEEDER] Upgraded {} to ROLE_ADMIN", adminEmail);
                    } else {
                        log.info("[ADMIN-SEEDER] Admin user {} already configured with ROLE_ADMIN", adminEmail);
                    }
                },
                () -> {
                    User admin = User.builder()
                            .name(defaultName)
                            .email(adminEmail)
                            .password(passwordEncoder.encode(DEFAULT_ADMIN_PASS))
                            .upiId(defaultUpi)
                            .role("ROLE_ADMIN")
                            .build();
                    userRepository.save(admin);
                    log.info("[ADMIN-SEEDER] Created default admin account: {} (password: {})", adminEmail, DEFAULT_ADMIN_PASS);
                    try {
                        bankServiceClient.createBankAccount(adminEmail, defaultUpi);
                        log.info("[ADMIN-SEEDER] Created bank account for admin {}", adminEmail);
                    } catch (Exception e) {
                        log.warn("[ADMIN-SEEDER] Bank account creation deferred or skipped for {}: {}", adminEmail, e.getMessage());
                    }
                }
            );
        } catch (Exception e) {
            log.error("[ADMIN-SEEDER] Error ensuring admin account {}: {}", adminEmail, e.getMessage(), e);
        }
    }

    private static String deriveName(String email) {
        String local = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        if (local.isBlank()) return "Admin";
        return Character.toUpperCase(local.charAt(0)) + local.substring(1) + " Admin";
    }

    private static String deriveUpi(String email) {
        String local = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        String clean = local.toLowerCase().replaceAll("[^a-z0-9]", "");
        return (clean.isBlank() ? "admin" : clean) + "@upi";
    }

    private record AdminSeed(String name, String upiId) {}
}
