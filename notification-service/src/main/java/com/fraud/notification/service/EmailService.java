package com.fraud.notification.service;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailUsername = "";

    @Value("${spring.mail.password:}")
    private String mailPassword = "";

    public boolean isEmailConfigured() {
        return mailUsername != null
                && !mailUsername.isBlank()
                && !mailUsername.equalsIgnoreCase("your_email@gmail.com")
                && !mailUsername.equalsIgnoreCase("test@gmail.com")
                && mailPassword != null
                && !mailPassword.isBlank()
                && !mailPassword.startsWith("your_")
                && !mailPassword.equals("test123");
    }

    public void sendHtml(String to, String subject, String htmlContent) {
        if (!isEmailConfigured()) {
            log.warn("[EMAIL] Skipping Gmail dispatch to {} (subject='{}') — configure EMAIL_USERNAME & 16-char Gmail App Password as EMAIL_PASSWORD in .env",
                    to, subject);
            return;
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(mailUsername.trim(), "SentinelPay Alerts");
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);

            mailSender.send(message);
            log.info("[EMAIL] Sent Gmail message to {} subject='{}'", to, subject);
        } catch (Exception e) {
            throw new RuntimeException("Email send failed: " + e.getMessage(), e);
        }
    }
}
