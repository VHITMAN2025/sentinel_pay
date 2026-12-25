package com.fraud.detection.service;

import com.fraud.common.security.UpiThreatAnalyzer;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * UpiPhishingDetector — Technique 1: Phishing & Brand Typosquatting Detection
 *
 * Delegates to the shared UpiThreatAnalyzer in common-dto (Unicode NFKC,
 * leetspeak/homoglyph normalization, Damerau-Levenshtein transposition distance,
 * and compound brand+keyword heuristics).
 */
@Component
public class UpiPhishingDetector {

    private static final Logger log = LoggerFactory.getLogger(UpiPhishingDetector.class);

    @Getter
    @AllArgsConstructor
    public static class PhishingCheckResult {
        private final boolean flagged;
        private final String reason;
        private final double confidenceScore;
        private final String matchedBrand;
    }

    public PhishingCheckResult checkPayeeUpi(String upiId) {
        UpiThreatAnalyzer.PhishingVerdict verdict = UpiThreatAnalyzer.checkPayeeUpi(upiId);
        if (verdict.flagged()) {
            log.warn("[PHISHING-DETECTOR] Flagged UPI '{}': brand={} reason={}",
                    upiId, verdict.matchedBrand(), verdict.reason());
        }
        return new PhishingCheckResult(
                verdict.flagged(),
                verdict.reason(),
                verdict.confidenceScore(),
                verdict.matchedBrand()
        );
    }

    public int computeLevenshteinDistance(String a, String b) {
        return UpiThreatAnalyzer.computeDamerauLevenshtein(a, b);
    }
}
