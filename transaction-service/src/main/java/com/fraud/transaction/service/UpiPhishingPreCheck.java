package com.fraud.transaction.service;

import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;

/**
 * UpiPhishingPreCheck — mirrors UpiPhishingDetector heuristics in transaction-service
 * so that unregistered brand-typosquatting or phishing UPI IDs (e.g. "paytmm@upi",
 * "sbi_kyc@upi") are NOT masked by a generic "UPI ID is not registered" error.
 * Instead, they are routed into Kafka so fraud-detection-service flags and explains
 * the typosquatting/phishing threat as FRAUD.
 */
@Component
public class UpiPhishingPreCheck {

    private static final Set<String> PROTECTED_BRANDS = Set.of(
            "amazon", "flipkart", "googlepay", "gpay", "phonepe", "paytm",
            "sbi", "hdfc", "icici", "axis", "kotak", "pmcares", "bescom",
            "tneb", "zomato", "swiggy", "netflix", "airtel", "jio", "cred"
    );

    private static final Set<String> HIGH_RISK_KEYWORDS = Set.of(
            "refund", "cashback", "kyc", "support", "helpline", "lottery",
            "bonus", "billpay", "electricity", "rewards", "verify", "customercare",
            "tollfree", "prize", "giftcard", "winner", "urgent"
    );

    public boolean isSuspectedPhishingOrTyposquatting(String upiId) {
        if (upiId == null || upiId.isBlank() || !upiId.contains("@")) {
            return false;
        }

        String handle = upiId.substring(0, upiId.indexOf("@")).toLowerCase().trim();
        String[] tokens = handle.split("[._\\-0-9]+");

        for (String brand : PROTECTED_BRANDS) {
            for (String token : tokens) {
                if (token.length() < 3) continue;

                int dist = computeLevenshteinDistance(token, brand);
                if (dist > 0 && dist <= (brand.length() > 4 ? 2 : 1)) {
                    return true;
                }

                if (token.equals(brand)) {
                    for (String otherToken : tokens) {
                        if (HIGH_RISK_KEYWORDS.contains(otherToken)) {
                            return true;
                        }
                    }
                }
            }
        }

        long matchedKeywords = Arrays.stream(tokens)
                .filter(HIGH_RISK_KEYWORDS::contains)
                .count();
        return matchedKeywords >= 2;
    }

    private int computeLevenshteinDistance(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                if (i == 0) {
                    dp[i][j] = j;
                } else if (j == 0) {
                    dp[i][j] = i;
                } else {
                    int cost = (a.charAt(i - 1) == b.charAt(j - 1)) ? 0 : 1;
                    dp[i][j] = Math.min(
                            Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                            dp[i - 1][j - 1] + cost
                    );
                }
            }
        }
        return dp[a.length()][b.length()];
    }
}
