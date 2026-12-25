package com.fraud.detection.controller;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.detection.client.BankServiceClient;
import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.security.AdminAuthorizationHelper;
import com.fraud.detection.service.DetectionBenchmarkService;
import com.fraud.detection.service.RedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminFraudBlocklistAndSearchTest {

    @Mock
    private RedisService redisService;

    @Mock
    private PaymentProcessorService paymentProcessorService;

    @Mock
    private DetectionBenchmarkService benchmarkService;

    @Mock
    private BankServiceClient bankServiceClient;

    @Mock
    private NotificationProducer notificationProducer;

    private AdminFraudController controller;

    @BeforeEach
    void setUp() {
        AdminAuthorizationHelper helper = new AdminAuthorizationHelper(
                "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com"
        );
        controller = new AdminFraudController(
                redisService, paymentProcessorService, helper, benchmarkService, bankServiceClient
        );
        controller.setNotificationProducer(notificationProducer);
    }

    @Test
    void blockingUserByEmailAutomaticallyBlocksLinkedUpiId() {
        when(bankServiceClient.resolveUpiIdByEmail("alice@gmail.com")).thenReturn("alice@upi");

        var res = controller.addToBlocklist(
                Map.of("item", "alice@gmail.com", "type", "USER_EMAIL", "reason", "Fraud account"),
                "karthik@gmail.com",
                "ROLE_ADMIN"
        );

        assertEquals(HttpStatus.OK, res.getStatusCode());
        verify(redisService).addToBlocklist("alice@gmail.com", "USER_EMAIL", "Fraud account", "alice@upi");
        verify(redisService).addToBlocklist("alice@upi", "UPI_ID", "Fraud account", "alice@gmail.com");

        ArgumentCaptor<NotificationEvent> eventCaptor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationProducer).send(eventCaptor.capture());
        assertEquals("alice@gmail.com", eventCaptor.getValue().getUserEmail());
        assertEquals("USER_BLOCKED", eventCaptor.getValue().getStatus());
    }

    @Test
    void unblockingUserNotifiesAffectedEmail() {
        when(redisService.getBlocklistEntry("alice@gmail.com")).thenReturn(
                Map.of("item", "alice@gmail.com", "linkedItem", "alice@upi", "reason", "Fraud account")
        );

        var res = controller.removeFromBlocklist("alice@gmail.com", true, "karthik@gmail.com", "ROLE_ADMIN");

        assertEquals(HttpStatus.OK, res.getStatusCode());
        verify(redisService).removeFromBlocklist("alice@gmail.com", true);
        ArgumentCaptor<NotificationEvent> eventCaptor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationProducer).send(eventCaptor.capture());
        assertEquals("alice@gmail.com", eventCaptor.getValue().getUserEmail());
        assertEquals("USER_UNBLOCKED", eventCaptor.getValue().getStatus());
    }

    @Test
    void blockingUserByUpiIdAutomaticallyBlocksLinkedEmail() {
        when(bankServiceClient.resolveUserIdByUpiId("bob@upi")).thenReturn("bob@gmail.com");

        var res = controller.addToBlocklist(
                Map.of("item", "bob@upi", "type", "UPI_ID", "reason", "Scam UPI"),
                "thoranika@gmail.com",
                "ROLE_ADMIN"
        );

        assertEquals(HttpStatus.OK, res.getStatusCode());
        verify(redisService).addToBlocklist("bob@upi", "UPI_ID", "Scam UPI", "bob@gmail.com");
        verify(redisService).addToBlocklist("bob@gmail.com", "USER_EMAIL", "Scam UPI", "bob@upi");
    }

    @Test
    void getAllFraudTransactionsFiltersByUserGmail() {
        List<Map<String, Object>> aliceRows = List.of(
                Map.of("transactionId", "tx-1", "userId", "alice@gmail.com", "status", "SAFE"),
                Map.of("transactionId", "tx-2", "userId", "alice@gmail.com", "status", "FRAUD")
        );
        when(redisService.getFraudResultsForAdmin("alice@gmail.com")).thenReturn(aliceRows);

        var res = controller.getAllFraudTransactions("alice@gmail.com", "deepika@gmail.com", "ROLE_ADMIN");

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals(aliceRows, res.getBody());
    }
}
