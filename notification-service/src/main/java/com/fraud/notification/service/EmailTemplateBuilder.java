package com.fraud.notification.service;

import com.fraud.common.dto.NotificationEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class EmailTemplateBuilder {

    public String build(String status, String amount, String payee) {
        String safeStatus = HtmlUtils.htmlEscape(status != null ? status : "INFO");
        String safeAmount = HtmlUtils.htmlEscape(amount != null ? amount : "0");
        String safePayee  = HtmlUtils.htmlEscape(payee != null ? payee : "N/A");
        String color = statusColor(status);

        return """
        <html>
        <body style="font-family: Arial, sans-serif; background:#f4f6f8; padding:20px;">
            <div style="max-width:480px; margin:auto; background:white; padding:24px; border-radius:12px; border:1px solid #e2e8f0;">
                <h2 style="color:%s; margin-top:0;">%s</h2>
                <p style="font-size:16px;"><b>Amount:</b> ₹%s</p>
                <p style="font-size:14px;"><b>Details:</b> %s</p>
                <hr style="border:none; border-top:1px solid #e2e8f0; margin:16px 0;"/>
                <p style="font-size:12px; color:#64748b; margin-bottom:0;">
                    This is an automated security notification from SentinelPay Fraud Detection System.
                </p>
            </div>
        </body>
        </html>
        """.formatted(color, safeStatus, safeAmount, safePayee);
    }

    public String buildEventEmail(NotificationEvent event) {
        String status = event.getStatus() != null ? event.getStatus() : "INFO";
        if ("ADMIN_REQUEST".equals(status) || "REQUEST_APPROVED".equals(status)
                || "REQUEST_REJECTED".equals(status) || "USER_BLOCKED".equals(status)
                || "USER_UNBLOCKED".equals(status)) {
            return buildRequestEmail(event, status);
        }
        String amount = event.getAmount() != null ? String.valueOf(event.getAmount()) : "0";
        String target = event.getPayeeUpiId() != null && !event.getPayeeUpiId().isBlank()
                ? event.getPayeeUpiId() + " — " + (event.getMessage() != null ? event.getMessage() : "")
                : (event.getMessage() != null ? event.getMessage() : "Transaction update");
        return build(status, amount, target);
    }

    private String buildRequestEmail(NotificationEvent event, String status) {
        String color = statusColor(status);
        String heading = switch (status) {
            case "USER_BLOCKED" -> "Your SentinelPay Account Has Been Restricted";
            case "USER_UNBLOCKED" -> "Your SentinelPay Account Restriction Was Lifted";
            case "ADMIN_REQUEST" -> "New User Action Request Requires Review";
            case "REQUEST_APPROVED" -> "Your Admin Request Was Approved & Executed";
            case "REQUEST_REJECTED" -> "Update on Your SentinelPay Admin Request";
            default -> "SentinelPay Request Notification";
        };
        String refId = HtmlUtils.htmlEscape(event.getTransactionId() != null ? event.getTransactionId() : "N/A");
        String subjectTarget = HtmlUtils.htmlEscape(event.getPayeeUpiId() != null ? event.getPayeeUpiId() : "Account / System");
        String message = HtmlUtils.htmlEscape(event.getMessage() != null ? event.getMessage() : "Check SentinelPay Portal for details.");
        String amountRow = (event.getAmount() != null && event.getAmount().signum() > 0)
                ? "<p style=\"font-size:14px;\"><b>Requested Amount:</b> ₹" + HtmlUtils.htmlEscape(String.valueOf(event.getAmount())) + "</p>"
                : "";

        return """
        <html>
        <body style="font-family: Arial, sans-serif; background:#f4f6f8; padding:20px;">
            <div style="max-width:520px; margin:auto; background:white; padding:24px; border-radius:12px; border:1px solid #e2e8f0;">
                <div style="display:inline-block; background:%s; color:white; font-weight:bold; font-size:12px; padding:4px 10px; border-radius:6px; margin-bottom:10px;">
                    %s
                </div>
                <h2 style="color:#0f172a; margin:8px 0 14px;">%s</h2>
                <p style="font-size:14px;"><b>Request ID:</b> %s</p>
                <p style="font-size:14px;"><b>Target / Action Scope:</b> %s</p>
                %s
                <p style="font-size:14px; background:#f8fafc; padding:12px; border-radius:8px; border:1px solid #e2e8f0;">%s</p>
                <hr style="border:none; border-top:1px solid #e2e8f0; margin:16px 0;"/>
                <p style="font-size:12px; color:#64748b; margin-bottom:0;">
                    Open SentinelPay &rarr; Admin Portal &rarr; Requests &amp; Alerts to take action.
                </p>
            </div>
        </body>
        </html>
        """.formatted(color, HtmlUtils.htmlEscape(status), heading, refId, subjectTarget, amountRow, message);
    }

    private String statusColor(String status) {
        if (status == null) return "#3498db";
        return switch (status) {
            case "SUCCESS", "SAFE", "REQUEST_APPROVED", "USER_UNBLOCKED" -> "#10b981";
            case "FAILED", "FRAUD", "BLOCKED", "REQUEST_REJECTED", "USER_BLOCKED" -> "#ef4444";
            case "REVIEW", "ADMIN_REQUEST" -> "#f59e0b";
            default -> "#3b82f6";
        };
    }
}
