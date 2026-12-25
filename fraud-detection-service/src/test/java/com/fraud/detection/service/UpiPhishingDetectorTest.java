package com.fraud.detection.service;

import com.fraud.common.security.UpiThreatAnalyzer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpiPhishingDetectorTest {

    private UpiPhishingDetector detector;

    @BeforeEach
    void setUp() {
        detector = new UpiPhishingDetector();
    }

    @Test
    void detectsBrandTyposquattingSingleEdit() {
        // "amazonn" is edit distance 1 from "amazon"
        UpiPhishingDetector.PhishingCheckResult result = detector.checkPayeeUpi("amazonn@upi");
        assertTrue(result.isFlagged());
        assertEquals("amazon", result.getMatchedBrand());
        assertTrue(result.getReason().contains("Brand Typosquatting Alert"));
    }

    @Test
    void detectsBrandTyposquattingPhonepe() {
        // "phonpe" is edit distance 1 from "phonepe"
        UpiPhishingDetector.PhishingCheckResult result = detector.checkPayeeUpi("phonpe.merchant@ybl");
        assertTrue(result.isFlagged());
        assertEquals("phonepe", result.getMatchedBrand());
    }

    @Test
    void detectsBrandWithHighRiskKeywordCombination() {
        // "sbi" + "kyc"
        UpiPhishingDetector.PhishingCheckResult result = detector.checkPayeeUpi("sbi_kyc_verification@okaxis");
        assertTrue(result.isFlagged());
        assertEquals("sbi", result.getMatchedBrand());
        assertTrue(result.getReason().contains("Phishing Alert"));
    }

    @Test
    void detectsMultiplePhishingKeywords() {
        // "electricity" + "billpay" + "urgent"
        UpiPhishingDetector.PhishingCheckResult result = detector.checkPayeeUpi("electricity.billpay.urgent@oksbi");
        assertTrue(result.isFlagged());
        assertTrue(result.getReason().contains("Social Engineering Alert"));
    }

    @Test
    void allowsLegitimateUpiId() {
        UpiPhishingDetector.PhishingCheckResult result = detector.checkPayeeUpi("karthik@upi");
        assertFalse(result.isFlagged());

        UpiPhishingDetector.PhishingCheckResult result2 = detector.checkPayeeUpi("sharma.groceries@okhdfcbank");
        assertFalse(result2.isFlagged());
    }

    @Test
    void detectsLeetspeakHomoglyphsAndTransposition() {
        var leetAmazon = detector.checkPayeeUpi("amaz0n@upi");
        assertTrue(leetAmazon.isFlagged());
        assertEquals("amazon", leetAmazon.getMatchedBrand());

        var leetGpay = detector.checkPayeeUpi("g00glepay.refund@ybl");
        assertTrue(leetGpay.isFlagged());

        var leetPaytm = detector.checkPayeeUpi("p4ytm@upi");
        assertTrue(leetPaytm.isFlagged());
        assertEquals("paytm", leetPaytm.getMatchedBrand());

        // "gpya" is 1 Damerau-Levenshtein transposition from 4-char brand "gpay"
        var transposed = detector.checkPayeeUpi("gpya@upi");
        assertTrue(transposed.isFlagged());
        assertEquals("gpay", transposed.getMatchedBrand());
    }

    @Test
    void detectsGluedBrandCompoundAndSuspiciousPspDomain() {
        var glued = detector.checkPayeeUpi("paytmcare@upi");
        assertTrue(glued.isFlagged());
        assertEquals("paytm", glued.getMatchedBrand());

        var fakePsp = detector.checkPayeeUpi("merchant123@verify");
        assertTrue(fakePsp.isFlagged());
        assertEquals("verify", fakePsp.getMatchedBrand());
    }

    @Test
    void inspectsMalwareLinksXssAndQrPayloads() {
        var apkReport = UpiThreatAnalyzer.inspectPayload("https://pay-verify-bonus.xyz/upi-reward.apk");
        assertEquals("BLOCKED", apkReport.threatLevel());
        assertEquals("MALWARE_DOWNLOAD", apkReport.category());
        assertFalse(apkReport.safeToProceed());

        var xssReport = UpiThreatAnalyzer.inspectPayload("javascript:alert(document.cookie)");
        assertEquals("BLOCKED", xssReport.threatLevel());
        assertEquals("SCRIPT_INJECTION", xssReport.category());
        assertFalse(xssReport.safeToProceed());

        var shortenerReport = UpiThreatAnalyzer.inspectPayload("https://bit.ly/free-paytm-reward");
        assertEquals("BLOCKED", shortenerReport.threatLevel());
        assertFalse(shortenerReport.safeToProceed());

        var collectQr = UpiThreatAnalyzer.inspectPayload("upi://collect?pa=vendor@upi&am=500");
        assertEquals("WARNING", collectQr.threatLevel());
        assertEquals("SUSPICIOUS_COLLECT_OR_MANDATE_QR", collectQr.category());
        assertFalse(collectQr.safeToProceed());

        var embeddedUrlQr = UpiThreatAnalyzer.inspectPayload("upi://pay?pa=shop@upi&am=100&url=https://evil.xyz/payload.apk");
        assertEquals("BLOCKED", embeddedUrlQr.threatLevel());
        assertEquals("QR_EMBEDDED_MALICIOUS_LINK", embeddedUrlQr.category());
        assertFalse(embeddedUrlQr.safeToProceed());

        var safeQr = UpiThreatAnalyzer.inspectPayload("upi://pay?pa=sharma.groceries@okhdfcbank&pn=Sharma%20Groceries&am=250&tn=Groceries");
        assertEquals("SAFE", safeQr.threatLevel());
        assertTrue(safeQr.safeToProceed());
        assertEquals("sharma.groceries@okhdfcbank", safeQr.payeeUpiId());
        assertEquals("Sharma Groceries", safeQr.payeeName());
    }
}
