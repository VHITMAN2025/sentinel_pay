package com.fraud.detection.service;

import com.fraud.common.dto.FraudResult;
import com.fraud.common.dto.FraudResult.FraudStatus;
import com.fraud.common.dto.TransactionEvent;
import com.fraud.detection.config.FraudRulesProperties;
import com.fraud.detection.model.UserTransactionHistory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * DetectionBenchmarkService — Computes real performance telemetry from live Kafka
 * latency samples + runs an isolated 10-case labeled evaluation suite directly
 * against FraudDetectionService to measure Precision, Recall, F1, Accuracy & Latency.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DetectionBenchmarkService {

    private final FraudDetectionService fraudDetectionService;
    private final RedisService redisService;
    private final FraudRulesProperties fraudRules;
    private final MeterRegistry meterRegistry;

    public Map<String, Object> getLivePerformanceSummary() {
        List<Map<String, Object>> samples = redisService.getDetectionLatencies();
        List<Long> latencies = samples.stream()
                .map(s -> s.get("elapsedMs"))
                .filter(Objects::nonNull)
                .map(v -> ((Number) v).longValue())
                .sorted()
                .toList();

        double avgMs = latencies.isEmpty() ? 0.0
                : latencies.stream().mapToLong(Long::longValue).average().orElse(0.0);
        long minMs = latencies.isEmpty() ? 0L : latencies.get(0);
        long maxMs = latencies.isEmpty() ? 0L : latencies.get(latencies.size() - 1);
        long p50Ms = percentile(latencies, 50);
        long p95Ms = percentile(latencies, 95);

        Map<String, List<Long>> byLayer = new LinkedHashMap<>();
        for (Map<String, Object> s : samples) {
            String layer = String.valueOf(s.getOrDefault("layer", "UNKNOWN"));
            Object ms = s.get("elapsedMs");
            if (ms instanceof Number num) {
                byLayer.computeIfAbsent(layer, k -> new ArrayList<>()).add(num.longValue());
            }
        }
        List<Map<String, Object>> layerLatencies = new ArrayList<>();
        byLayer.forEach((layer, vals) -> {
            double layerAvg = vals.stream().mapToLong(Long::longValue).average().orElse(0.0);
            layerLatencies.add(Map.of(
                    "layer", layer,
                    "count", vals.size(),
                    "avgMs", round2(layerAvg)
            ));
        });

        double safeCount = getCounterValue("fraud.safe");
        double blockedCount = getCounterValue("fraud.blocked");

        Map<String, Object> perf = new LinkedHashMap<>();
        perf.put("sampleCount", latencies.size());
        perf.put("avgLatencyMs", round2(avgMs));
        perf.put("p50LatencyMs", p50Ms);
        perf.put("p95LatencyMs", p95Ms);
        perf.put("minLatencyMs", minMs);
        perf.put("maxLatencyMs", maxMs);
        perf.put("meterSafeCount", (long) safeCount);
        perf.put("meterFlaggedCount", (long) blockedCount);
        perf.put("layerLatencies", layerLatencies);
        perf.put("recentSamples", samples.size() > 15 ? samples.subList(0, 15) : samples);
        perf.put("thresholds", Map.of(
                "highAmountThreshold", fraudRules.getHighAmountThreshold(),
                "dailyAmountLimit", fraudRules.getDailyAmountLimit(),
                "maxTransactionsPerDay", fraudRules.getMaxTransactionsPerDay(),
                "impossibleTravelMinutes", fraudRules.getImpossibleTravelMinutes(),
                "reviewConfidenceMin", fraudRules.getReviewConfidenceMin(),
                "reviewConfidenceMax", fraudRules.getReviewConfidenceMax()
        ));
        return perf;
    }

    public Map<String, Object> runEvaluationBenchmark() {
        String runId = UUID.randomUUID().toString().substring(0, 6);
        String baseUser = "bench-" + runId + "-normal@sentinelpay.test";
        String travelUser = "bench-" + runId + "-travel@sentinelpay.test";
        String utilityUser = "bench-" + runId + "-utility@sentinelpay.test";

        seedTravelBaseline(travelUser);
        List<BenchmarkScenario> scenarios = buildBenchmarkScenarios(runId, baseUser, utilityUser, travelUser);

        List<Map<String, Object>> caseResults = new ArrayList<>();
        List<Long> latencies = new ArrayList<>();
        Set<String> tempUsers = new HashSet<>(List.of(baseUser, travelUser, utilityUser));
        Set<String> tempPayees = new HashSet<>();

        int exactMatches = 0;
        int tp = 0, fp = 0, tn = 0, fn = 0;

        long suiteStart = System.currentTimeMillis();
        try {
            for (BenchmarkScenario sc : scenarios) {
                tempUsers.add(sc.event().getUserId());
                if (sc.event().getPayeeUpiId() != null) {
                    tempPayees.add(sc.event().getPayeeUpiId());
                }

                long start = System.currentTimeMillis();
                FraudResult actual = fraudDetectionService.analyzeTransaction(sc.event());
                long elapsed = Math.max(1L, System.currentTimeMillis() - start);
                latencies.add(elapsed);

                FraudStatus actualStatus = actual != null && actual.getStatus() != null
                        ? actual.getStatus()
                        : FraudStatus.REVIEW;
                boolean exactMatch = actualStatus == sc.expectedStatus();
                if (exactMatch) exactMatches++;

                boolean expectedPositive = sc.expectedStatus() != FraudStatus.SAFE;
                boolean actualPositive = actualStatus != FraudStatus.SAFE;

                if (expectedPositive && actualPositive) tp++;
                else if (!expectedPositive && actualPositive) fp++;
                else if (!expectedPositive && !actualPositive) tn++;
                else fn++;

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", sc.name());
                row.put("category", sc.category());
                row.put("expected", sc.expectedStatus().name());
                row.put("actual", actualStatus.name());
                row.put("match", exactMatch);
                row.put("layer", actual != null ? actual.getDetectionLayer() : "UNKNOWN");
                row.put("confidenceScore", actual != null ? actual.getConfidenceScore() : 0.0);
                row.put("reason", actual != null ? actual.getReason() : "");
                row.put("latencyMs", elapsed);
                caseResults.add(row);
            }
        } finally {
            for (String u : tempUsers) {
                for (String p : tempPayees) {
                    redisService.cleanupBenchmarkArtifacts(u, p);
                }
                redisService.cleanupBenchmarkArtifacts(u, null);
            }
        }

        long totalDurationMs = Math.max(1L, System.currentTimeMillis() - suiteStart);
        List<Long> sortedLat = latencies.stream().sorted().toList();
        double avgMs = sortedLat.stream().mapToLong(Long::longValue).average().orElse(0.0);
        long p50Ms = percentile(sortedLat, 50);
        long p95Ms = percentile(sortedLat, 95);
        double throughput = round2((scenarios.size() * 1000.0) / totalDurationMs);

        int total = scenarios.size();
        double exactAccuracy = total > 0 ? round2((exactMatches * 100.0) / total) : 0.0;
        double binaryAccuracy = total > 0 ? round2(((tp + tn) * 100.0) / total) : 0.0;
        double precision = (tp + fp) > 0 ? round2((tp * 100.0) / (tp + fp)) : 100.0;
        double recall = (tp + fn) > 0 ? round2((tp * 100.0) / (tp + fn)) : 100.0;
        double f1 = (precision + recall) > 0 ? round2((2.0 * precision * recall) / (precision + recall)) : 0.0;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("runId", runId);
        summary.put("executedAt", LocalDateTime.now().toString());
        summary.put("totalCases", total);
        summary.put("exactMatches", exactMatches);
        summary.put("exactAccuracyPct", exactAccuracy);
        summary.put("binaryDetectionAccuracyPct", binaryAccuracy);
        summary.put("precisionPct", precision);
        summary.put("recallPct", recall);
        summary.put("f1ScorePct", f1);
        summary.put("confusionMatrix", Map.of("tp", tp, "fp", fp, "tn", tn, "fn", fn));
        summary.put("performance", Map.of(
                "totalDurationMs", totalDurationMs,
                "avgLatencyMs", round2(avgMs),
                "p50LatencyMs", p50Ms,
                "p95LatencyMs", p95Ms,
                "minLatencyMs", sortedLat.isEmpty() ? 0L : sortedLat.get(0),
                "maxLatencyMs", sortedLat.isEmpty() ? 0L : sortedLat.get(sortedLat.size() - 1),
                "throughputTxPerSec", throughput
        ));
        summary.put("cases", caseResults);

        log.info("[BENCHMARK] Run {} completed: exactAccuracy={}% precision={}% recall={}% f1={}% totalMs={}",
                runId, exactAccuracy, precision, recall, f1, totalDurationMs);
        return summary;
    }

    private void seedTravelBaseline(String travelUser) {
        try {
            UserTransactionHistory hist = UserTransactionHistory.builder()
                    .userId(travelUser)
                    .knownLocations(new LinkedHashSet<>(List.of("Delhi", "Mumbai")))
                    .build();
            hist.addTransaction(tx("TXB-SEED-1", travelUser, "600", "seed-shop@upi",
                    "Delhi", "Pixel-Android", "Utilities", LocalDateTime.now().minusMinutes(2)));
            redisService.saveHistory(hist);
        } catch (Exception e) {
            log.debug("[BENCHMARK] Travel baseline seed skipped: {}", e.getMessage());
        }
    }

    private List<BenchmarkScenario> buildBenchmarkScenarios(String runId, String baseUser,
                                                            String utilityUser, String travelUser) {
        LocalDateTime now = LocalDateTime.now();

        BigDecimal highThreshold = fraudRules.getHighAmountThreshold() != null
                ? fraudRules.getHighAmountThreshold() : new BigDecimal("10000");
        BigDecimal dailyLimit = fraudRules.getDailyAmountLimit() != null
                ? fraudRules.getDailyAmountLimit() : new BigDecimal("100000");

        return List.of(
                new BenchmarkScenario("Baseline Grocery Payment", "SAFE Baseline", FraudStatus.SAFE,
                        tx("TXB-" + runId + "-1", baseUser, "450", "bench-grocer-" + runId + "@upi", "Hyderabad", "Chrome-Desktop", "Food", now.minusMinutes(25))),
                new BenchmarkScenario("Baseline Retail Transfer", "SAFE Baseline", FraudStatus.SAFE,
                        tx("TXB-" + runId + "-2", baseUser, "1200", "bench-books-" + runId + "@upi", "Hyderabad", "Chrome-Desktop", "Retail", now.minusMinutes(18))),
                new BenchmarkScenario("Baseline Utility Bill", "SAFE Baseline", FraudStatus.SAFE,
                        tx("TXB-" + runId + "-3", utilityUser, "800", "bench-power-" + runId + "@upi", "Bengaluru", "Pixel-Android", "Utilities", now.minusMinutes(15))),
                new BenchmarkScenario("High-Value Threshold Review", "Rule Engine (Amount)", FraudStatus.REVIEW,
                        tx("TXB-" + runId + "-4", baseUser, highThreshold.add(new BigDecimal("2500")).toPlainString(), "bench-laptop-" + runId + "@upi", "Hyderabad", "Chrome-Desktop", "Electronics", now.minusMinutes(10))),
                new BenchmarkScenario("New Device Soft Anomaly", "Behaviour History (Device)", FraudStatus.REVIEW,
                        tx("TXB-" + runId + "-5", baseUser, "1500", "bench-cafe-" + runId + "@upi", "Hyderabad", "Unknown-New-iOS18", "Food", now.minusMinutes(6))),
                new BenchmarkScenario("Brand Typosquatting (Paytm Lookalike)", "UPI Phishing Guard", FraudStatus.FRAUD,
                        tx("TXB-" + runId + "-6", baseUser, "999", "paytm.verfiy@upi", "Hyderabad", "Chrome-Desktop", "Other", now.minusMinutes(4))),
                new BenchmarkScenario("Phishing Keyword Impersonation", "UPI Phishing Guard", FraudStatus.FRAUD,
                        tx("TXB-" + runId + "-7", baseUser, "1999", "kyc.urgent.refund@upi", "Hyderabad", "Chrome-Desktop", "Other", now.minusMinutes(3))),
                new BenchmarkScenario("NPCI Daily Limit Exceeded", "Regulatory Rule (NPCI)", FraudStatus.FRAUD,
                        tx("TXB-" + runId + "-8", baseUser, dailyLimit.add(new BigDecimal("5000")).toPlainString(), "bench-jewels-" + runId + "@upi", "Hyderabad", "Chrome-Desktop", "Retail", now.minusMinutes(2))),
                new BenchmarkScenario("Unknown Location Anomaly (New City)", "Rule Engine (Location)", FraudStatus.FRAUD,
                        tx("TXB-" + runId + "-9", baseUser, "1800", "bench-hotel-" + runId + "@upi", "London", "Chrome-Desktop", "Travel", now.minusMinutes(1))),
                new BenchmarkScenario("Impossible Travel (< 5 min across cities)", "Behaviour History (Travel)", FraudStatus.FRAUD,
                        tx("TXB-" + runId + "-10", travelUser, "2200", "bench-flight-" + runId + "@upi", "Mumbai", "Pixel-Android", "Travel", now))
        );
    }

    private TransactionEvent tx(String txId, String userId, String amount, String payeeUpiId,
                                String location, String device, String category, LocalDateTime ts) {
        return TransactionEvent.builder()
                .transactionId(txId)
                .userId(userId)
                .payerUserId(userId)
                .amount(new BigDecimal(amount))
                .payeeUpiId(payeeUpiId)
                .location(location)
                .device(device)
                .merchantCategory(category)
                .paymentMode("BANK")
                .timestamp(ts)
                .build();
    }

    private double getCounterValue(String name) {
        if (meterRegistry == null) return 0.0;
        Counter c = meterRegistry.find(name).counter();
        return c != null ? c.count() : 0.0;
    }

    private static long percentile(List<Long> sorted, int pct) {
        if (sorted == null || sorted.isEmpty()) return 0L;
        int idx = (int) Math.ceil((pct / 100.0) * sorted.size()) - 1;
        idx = Math.max(0, Math.min(idx, sorted.size() - 1));
        return sorted.get(idx);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record BenchmarkScenario(String name, String category, FraudStatus expectedStatus, TransactionEvent event) {}
}
