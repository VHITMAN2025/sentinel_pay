package com.fraud.detection.controller;

import com.fraud.detection.payment.PaymentProcessorService;
import com.fraud.detection.service.FraudDetectionService;
import com.fraud.detection.service.RedisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudControllerMyResultsTest {

    @Mock
    private FraudDetectionService fraudDetectionService;

    @Mock
    private RedisService redisService;

    @Mock
    private PaymentProcessorService paymentProcessorService;

    @InjectMocks
    private FraudController fraudController;

    @Test
    void rejectsUnauthenticatedRequest() {
        var res = fraudController.getMyFraudResults(null, new MockHttpServletRequest());
        assertEquals(HttpStatus.UNAUTHORIZED, res.getStatusCode());
    }

    @Test
    void returnsPersistedResultsForAuthenticatedUser() {
        List<Map<String, Object>> expected = List.of(
                Map.of("transactionId", "tx-1", "status", "SAFE", "confidenceScore", 0.12)
        );
        when(redisService.getUserFraudAnalyticsResults("alice@gmail.com")).thenReturn(expected);

        var res = fraudController.getMyFraudResults("alice@gmail.com", new MockHttpServletRequest());
        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertEquals(expected, res.getBody());
    }
}
