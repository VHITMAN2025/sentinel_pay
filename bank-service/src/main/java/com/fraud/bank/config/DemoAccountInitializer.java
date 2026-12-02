package com.fraud.bank.config;

import com.fraud.bank.entity.BankAccount;
import com.fraud.bank.repository.BankAccountRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * DemoAccountInitializer — Seeds demo payee accounts on startup so Dashboard
 * fraud/review demo scenarios (typosquatting, phishing, mule surge, cold-start)
 * pass pre-flight UPI existence checks and flow through the full Kafka + Fraud
 * Detection pipeline.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemoAccountInitializer implements CommandLineRunner {

    private record DemoPayee(String userId, String upiId) {}

    private static final List<DemoPayee> DEMO_PAYEES = List.of(
            new DemoPayee("amazonn.demo@sentinelpay.demo", "amazonn@upi"),
            new DemoPayee("amazon.refund.demo@sentinelpay.demo", "amazon_refund@upi"),
            new DemoPayee("mule.receiver.demo@sentinelpay.demo", "mule_receiver@upi"),
            new DemoPayee("fresh.payee.demo@sentinelpay.demo", "fresh_payee@upi")
    );

    private final BankAccountRepository accountRepository;

    @Override
    public void run(String... args) {
        for (DemoPayee payee : DEMO_PAYEES) {
            try {
                if (accountRepository.existsByUpiId(payee.upiId())
                        || accountRepository.existsByUserId(payee.userId())) {
                    continue;
                }
                BankAccount account = BankAccount.builder()
                        .userId(payee.userId())
                        .upiId(payee.upiId())
                        .balance(new BigDecimal("10000.00"))
                        .build();
                accountRepository.save(account);
                log.info("[DEMO-SEEDER] Created demo payee account upiId={} userId={}",
                        payee.upiId(), payee.userId());
            } catch (Exception e) {
                log.warn("[DEMO-SEEDER] Could not seed demo payee upiId={}: {}",
                        payee.upiId(), e.getMessage());
            }
        }
    }
}
