package com.fraud.detection.service;

import com.fraud.common.dto.FraudResult;
import com.fraud.common.dto.TransactionEvent;
import com.fraud.detection.config.FraudRulesProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DetectionBenchmarkServiceTest {

    @Mock
    private FraudDetectionService fraudDetectionService;

    @Mock
    private RedisService redisService;

    private DetectionBenchmarkService benchmarkService;

    @BeforeEach
    void setUp() {
        FraudRulesProperties props = new FraudRulesProperties();
        props.setHighAmountThreshold(new BigDecimal("10000"));
        props.setDailyAmountLimit(new BigDecimal("100000"));
        benchmarkService = new DetectionBenchmarkService(
                fraudDetectionService, redisService, props, new SimpleMeterRegistry()
        );
    }

    @Test
    void computesLiveLatencyPercentilesAndLayerAverages() {
        when(redisService.getDetectionLatencies()).thenReturn(List.of(
                Map.of("layer", "RULE_BASED", "elapsedMs", 10L),
                Map.of("layer", "RULE_BASED", "elapsedMs", 20L),
                Map.of("layer", "AI", "elapsedMs", 400L)
        ));

        Map<String, Object> summary = benchmarkService.getLivePerformanceSummary();

        assertEquals(3, summary.get("sampleCount"));
        assertEquals(10L, summary.get("minLatencyMs"));
        assertEquals(400L, summary.get("maxLatencyMs"));
        assertEquals(20L, summary.get("p50LatencyMs"));
        assertEquals(400L, summary.get("p95LatencyMs"));
    }

    @Test
    void runsTenCaseBenchmarkAndCalculatesConfusionMatrixAndAccuracy() {
        when(fraudDetectionService.analyzeTransaction(any(TransactionEvent.class))).thenAnswer(inv -> {
            TransactionEvent ev = inv.getArgument(0);
            String id = ev.getTransactionId();
            FraudResult.FraudStatus status = FraudResult.FraudStatus.SAFE;
            String layer = "AI";
            if (id.endsWith("-4") || id.endsWith("-5")) {
                status = FraudResult.FraudStatus.REVIEW;
                layer = "RULE_BASED";
            } else if (id.endsWith("-6") || id.endsWith("-7") || id.endsWith("-8") || id.endsWith("-9") || id.endsWith("-10")) {
                status = FraudResult.FraudStatus.FRAUD;
                layer = "UPI_PHISHING_DETECTOR";
            }
            return FraudResult.builder()
                    .transactionId(id)
                    .status(status)
                    .detectionLayer(layer)
                    .confidenceScore(0.8)
                    .reason("Bench verdict")
                    .build();
        });

        Map<String, Object> result = benchmarkService.runEvaluationBenchmark();

        assertEquals(10, result.get("totalCases"));
        assertEquals(10, result.get("exactMatches"));
        assertEquals(100.0, result.get("exactAccuracyPct"));
        assertEquals(100.0, result.get("precisionPct"));
        assertEquals(100.0, result.get("recallPct"));
        assertEquals(100.0, result.get("f1ScorePct"));
        verify(redisService, atLeastOnce()).cleanupBenchmarkArtifacts(any(), any());
    }
}
