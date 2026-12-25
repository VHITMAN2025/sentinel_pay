package com.fraud.transaction.service;

import com.fraud.common.security.UpiThreatAnalyzer;
import org.springframework.stereotype.Component;

/**
 * UpiPhishingPreCheck — routes unregistered brand-typosquatting or phishing UPI IDs
 * into Kafka so fraud-detection-service flags and explains the threat as FRAUD
 * instead of stopping at "UPI ID is not registered".
 */
@Component
public class UpiPhishingPreCheck {

    public boolean isSuspectedPhishingOrTyposquatting(String upiId) {
        return UpiThreatAnalyzer.checkPayeeUpi(upiId).flagged();
    }
}
