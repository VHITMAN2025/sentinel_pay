package com.fraud.notification.consumer;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.notification.service.EmailService;
import com.fraud.notification.service.EmailTemplateBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationConsumer {

    private final EmailService emailService;
    private final EmailTemplateBuilder templateBuilder;

    @KafkaListener(
            topics = "${kafka.topic.notifications:notifications}",
            groupId = "${kafka.consumer.group-id:notification-group}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consume(NotificationEvent event) {
        String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            traceId = "NO_TRACE-" + event.getTransactionId();
        }

        log.info("[NOTIFICATION] traceId={} Received → {}", traceId, event);

        try {
            String status = event.getStatus() != null ? event.getStatus() : "INFO";
            String email = event.getUserEmail();

            if (email == null || email.isBlank()) {
                log.warn("[NOTIFICATION] traceId={} Missing email, skipping notification. txId={}",
                        traceId, event.getTransactionId());
                return;
            }

            String subject = resolveSubject(status, event.getTransactionId());
            String html = templateBuilder.buildEventEmail(event);

            emailService.sendHtml(email, subject, html);
            log.info("[NOTIFICATION] traceId={} Notification processed for {} (subject='{}')",
                    traceId, email, subject);

        } catch (Exception e) {
            log.error("[NOTIFICATION] traceId={} Email sending failed for txId={} error={}",
                    traceId,
                    event.getTransactionId(),
                    e.getMessage()
            );
        }
    }

    private String resolveSubject(String status, String referenceId) {
        return switch (status) {
            case "USER_BLOCKED" -> "[SentinelPay Security Notice] Your Account Has Been Restricted by Admin";
            case "USER_UNBLOCKED" -> "[SentinelPay] Your Account Restriction Has Been Lifted";
            case "ADMIN_REQUEST" -> "[SentinelPay Admin Alert] New User Request (" + referenceId + ")";
            case "REQUEST_APPROVED" -> "[SentinelPay] Your Admin Request Was Approved (" + referenceId + ")";
            case "REQUEST_REJECTED" -> "[SentinelPay] Update on Your Admin Request (" + referenceId + ")";
            case "FRAUD", "BLOCKED" -> "[SentinelPay Security Alert] Suspicious Transaction Blocked";
            case "REVIEW" -> "[SentinelPay Review] Transaction Held for Verification";
            default -> "[SentinelPay] UPI Transaction Notification (" + status + ")";
        };
    }
}
