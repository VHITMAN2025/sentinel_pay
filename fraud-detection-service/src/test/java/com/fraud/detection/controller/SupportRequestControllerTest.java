package com.fraud.detection.controller;

import com.fraud.common.dto.NotificationEvent;
import com.fraud.detection.dto.CreateSupportRequestDto;
import com.fraud.detection.dto.ResolveSupportRequestDto;
import com.fraud.detection.model.AdminSupportRequest;
import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.producer.NotificationProducer;
import com.fraud.detection.security.AdminAuthorizationHelper;
import com.fraud.detection.service.RedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupportRequestControllerTest {

    @Mock
    private RedisService redisService;

    @Mock
    private NotificationProducer notificationProducer;

    @Mock
    private PaymentProcessorService paymentProcessorService;

    private SupportRequestController controller;

    @BeforeEach
    void setUp() {
        AdminAuthorizationHelper helper = new AdminAuthorizationHelper(
                "karthik@gmail.com,thoranika@gmail.com,deepika@gmail.com"
        );
        controller = new SupportRequestController(
                redisService, notificationProducer, helper, paymentProcessorService
        );
    }

    @Test
    void createRequestPersistsAndNotifiesAllThreeAdmins() {
        CreateSupportRequestDto dto = CreateSupportRequestDto.builder()
                .actionType(AdminSupportRequest.ActionType.BALANCE_CREDIT)
                .requesterName("Alice")
                .requesterUpiId("alice@upi")
                .subject("Refund double debit")
                .reason("Charged twice on order")
                .accountNumber("SP11223344")
                .amount(new BigDecimal("500"))
                .build();

        when(redisService.saveSupportRequest(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = controller.createRequest(dto, "alice@gmail.com");

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        ArgumentCaptor<NotificationEvent> eventCaptor = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notificationProducer, times(3)).send(eventCaptor.capture());

        List<String> notifiedAdmins = eventCaptor.getAllValues().stream()
                .map(NotificationEvent::getUserEmail)
                .toList();
        assertEquals(List.of("karthik@gmail.com", "thoranika@gmail.com", "deepika@gmail.com"), notifiedAdmins);
    }

    @Test
    void allThreeAdminsCanViewRequestsWhileRegularUserIsForbidden() {
        when(redisService.getAllSupportRequests()).thenReturn(List.of());

        assertEquals(HttpStatus.OK, controller.getAllRequestsForAdmin("karthik@gmail.com", "ROLE_ADMIN").getStatusCode());
        assertEquals(HttpStatus.OK, controller.getAllRequestsForAdmin("thoranika@gmail.com", "ROLE_ADMIN").getStatusCode());
        assertEquals(HttpStatus.OK, controller.getAllRequestsForAdmin("deepika@gmail.com", "ROLE_ADMIN").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.getAllRequestsForAdmin("random@gmail.com", "ROLE_ADMIN").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.getAllRequestsForAdmin("thoranika@gmail.com", "ROLE_USER").getStatusCode());
    }

    @Test
    void adminResolveExecutesLocalBlocklistRemovalAndNotifiesRequester() {
        AdminSupportRequest existing = AdminSupportRequest.builder()
                .id("REQ-12345678")
                .requesterEmail("alice@gmail.com")
                .actionType(AdminSupportRequest.ActionType.REMOVE_BLOCKLIST)
                .targetItem("merchant@upi")
                .status(AdminSupportRequest.Status.PENDING)
                .subject("False blocklist entry")
                .reason("Verified merchant")
                .build();

        when(redisService.getSupportRequest("REQ-12345678")).thenReturn(existing);
        when(redisService.saveSupportRequest(any())).thenAnswer(inv -> inv.getArgument(0));

        ResolveSupportRequestDto body = ResolveSupportRequestDto.builder()
                .adminNote("Whitelisted after check")
                .executeLocalAction(true)
                .build();

        var response = controller.resolveRequest("REQ-12345678", body, "deepika@gmail.com", "ROLE_ADMIN");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(redisService).removeFromBlocklist("merchant@upi");
        verify(redisService).recordAdminAudit(eq("USER_REQUEST_APPROVED"), eq("REQ-12345678"), any());
        verify(notificationProducer).send(argThat(ev ->
                "alice@gmail.com".equals(ev.getUserEmail()) && "REQUEST_APPROVED".equals(ev.getStatus())));
    }
}
