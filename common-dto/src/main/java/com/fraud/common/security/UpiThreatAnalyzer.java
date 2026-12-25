package com.fraud.common.security;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * UpiThreatAnalyzer — Single source of truth shared between transaction-service and
 * fraud-detection-service for:
 *   1. Upgraded Brand Typosquatting & Phishing Detection (Unicode NFKC, Leetspeak/Homoglyph
 *      normalization, Damerau-Levenshtein transposition distance, compound glued-brand checks).
 *   2. Real-time QR Code URI & Payment Link Inspection (blocks malware .apk/.exe downloads,
 *      javascript:/data: XSS URIs, shortened URLs, raw-IP/external HTTP links, and phishing QRs).
 */
public final class UpiThreatAnalyzer {

    private UpiThreatAnalyzer() {}

    public static final Set<String> PROTECTED_BRANDS = Set.of(
            "amazon", "flipkart", "googlepay", "gpay", "phonepe", "paytm", "bhim", "razorpay",
            "sbi", "hdfc", "icici", "axis", "kotak", "pnb", "canara", "pmcares", "npci",
            "bescom", "tneb", "zomato", "swiggy", "netflix", "airtel", "jio", "cred",
            "irctc", "myntra", "meesho"
    );

    public static final Set<String> HIGH_RISK_KEYWORDS = Set.of(
            "refund", "cashback", "kyc", "support", "helpline", "lottery",
            "bonus", "billpay", "electricity", "rewards", "verify", "customercare",
            "tollfree", "prize", "giftcard", "winner", "urgent", "claim",
            "suspended", "blocked", "unblock", "official", "care", "helpdesk"
    );

    private static final Set<String> URL_SHORTENER_HOSTS = Set.of(
            "bit.ly", "tinyurl.com", "t.co", "goo.gl", "cutt.ly", "rb.gy",
            "is.gd", "ow.ly", "shorturl.at", "tiny.cc", "rebrand.ly"
    );

    private static final Pattern MALWARE_EXT_PATTERN =
            Pattern.compile(".*\\.(apk|exe|bat|cmd|ps1|msi|vbs|scr|jar|dll|hta)(\\?.*|#.*|$)", Pattern.CASE_INSENSITIVE);

    private static final Pattern IP_HOST_PATTERN =
            Pattern.compile("^\\d{1,3}(?:\\.\\d{1,3}){3}$");

    public record PhishingVerdict(
            boolean flagged,
            String reason,
            double confidenceScore,
            String matchedBrand
    ) {}

    public record LinkInspectionReport(
            String threatLevel,    // SAFE | WARNING | BLOCKED
            String category,
            boolean safeToProceed,
            String inputType,      // UPI_QR_URI | UPI_ID | EXTERNAL_URL | SCRIPT_INJECTION | UNKNOWN
            String payeeUpiId,
            String payeeName,
            BigDecimal amount,
            String note,
            List<String> findings,
            String recommendation
    ) {}

    // ─── 1. Upgraded Brand Typosquatting & Phishing Detector ──────────────────

    public static PhishingVerdict checkPayeeUpi(String upiId) {
        if (upiId == null || upiId.isBlank() || !upiId.contains("@")) {
            return new PhishingVerdict(false, null, 0.0, null);
        }

        int atIdx = upiId.indexOf('@');
        String rawHandle = upiId.substring(0, atIdx).toLowerCase().trim();
        String pspDomain = upiId.substring(atIdx + 1).toLowerCase().trim();

        // Check suspicious PSP domains masquerading as verification/support portals
        if (HIGH_RISK_KEYWORDS.contains(pspDomain)) {
            return new PhishingVerdict(
                    true,
                    String.format("Phishing Alert: Payee UPI ID '%s' uses high-risk fake PSP domain '@%s'.", upiId, pspDomain),
                    0.94,
                    pspDomain
            );
        }

        // Normalize Unicode confusables + leetspeak (0->o, 1->i, 3->e, 4->a, 5->s, 7->t, 8->b)
        String normalizedHandle = normalizeConfusables(rawHandle);
        String[] rawTokens = rawHandle.split("[._\\-]+");
        String[] normTokens = normalizedHandle.split("[._\\-0-9]+");

        Set<String> allCandidateTokens = new LinkedHashSet<>();
        for (String t : rawTokens) {
            String alphaOnly = t.replaceAll("[0-9]+", "");
            if (!t.isBlank()) allCandidateTokens.add(t);
            if (!alphaOnly.isBlank()) allCandidateTokens.add(alphaOnly);
        }
        for (String t : normTokens) {
            if (!t.isBlank()) allCandidateTokens.add(t);
        }

        boolean obfuscatedByLeetspeak = !normalizedHandle.equals(rawHandle);

        // 1a. Token-level Damerau-Levenshtein + Brand+Keyword check
        for (String brand : PROTECTED_BRANDS) {
            for (String token : allCandidateTokens) {
                if (token.length() < 3) continue;

                int dist = computeDamerauLevenshtein(token, brand);
                int maxDist = brand.length() > 4 ? 2 : 1;

                if (dist > 0 && dist <= maxDist) {
                    return new PhishingVerdict(
                            true,
                            String.format("Brand Typosquatting Alert: Payee UPI ID '%s' is impersonating '%s' (Damerau-Levenshtein edit distance: %d). This is an active phishing attempt.",
                                    upiId, brand, dist),
                            0.95,
                            brand
                    );
                }

                // Exact brand token after homoglyph normalization (e.g. amaz0n -> amazon, p4ytm -> paytm)
                if (token.equals(brand)) {
                    if (obfuscatedByLeetspeak) {
                        // Only flag if raw token wasn't plain brand (homoglyph substitution)
                        boolean hadRawExact = Arrays.stream(rawHandle.split("[._\\-]+")).anyMatch(brand::equals);
                        if (!hadRawExact) {
                            return new PhishingVerdict(
                                    true,
                                    String.format("Brand Typosquatting Alert: Payee UPI ID '%s' uses homoglyph/leetspeak substitution to impersonate '%s'.",
                                            upiId, brand),
                                    0.95,
                                    brand
                            );
                        }
                    }

                    for (String otherToken : allCandidateTokens) {
                        if (HIGH_RISK_KEYWORDS.contains(otherToken)) {
                            return new PhishingVerdict(
                                    true,
                                    String.format("Phishing Alert: Payee UPI ID '%s' combines trusted brand '%s' with high-risk keyword '%s' (impersonation fraud).",
                                            upiId, brand, otherToken),
                                    0.92,
                                    brand
                            );
                        }
                    }
                }
            }
        }

        // 1b. Compound / glued brand+keyword check without separators (e.g., paytmcare@upi, amazonrefund@upi, sbikycupdate@upi)
        String compact = normalizedHandle.replaceAll("[^a-z]", "");
        for (String brand : PROTECTED_BRANDS) {
            if (brand.length() < 3 || !compact.contains(brand)) continue;
            if (compact.equals(brand)) continue;
            for (String kw : HIGH_RISK_KEYWORDS) {
                if (compact.contains(kw)) {
                    return new PhishingVerdict(
                            true,
                            String.format("Phishing Alert: Payee UPI ID '%s' embeds protected brand '%s' alongside scam keyword '%s'.",
                                    upiId, brand, kw),
                            0.93,
                            brand
                    );
                }
            }
        }

        // 2. Multiple high-risk phishing keywords check (e.g., electricity.billpay.urgent@upi)
        long matchedKeywords = allCandidateTokens.stream()
                .filter(HIGH_RISK_KEYWORDS::contains)
                .distinct()
                .count();
        if (matchedKeywords < 2) {
            long compactKeywordHits = HIGH_RISK_KEYWORDS.stream()
                    .filter(kw -> kw.length() >= 4 && compact.contains(kw))
                    .count();
            matchedKeywords = Math.max(matchedKeywords, compactKeywordHits);
        }

        if (matchedKeywords >= 2) {
            return new PhishingVerdict(
                    true,
                    String.format("Social Engineering Alert: Payee UPI ID '%s' contains multiple suspicious scam keywords (phishing score elevated).",
                            upiId),
                    0.88,
                    null
            );
        }

        return new PhishingVerdict(false, null, 0.0, null);
    }

    // ─── 2. Real-Time QR Code & Payment Link Inspector ────────────────────────

    public static LinkInspectionReport inspectPayload(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return new LinkInspectionReport(
                    "BLOCKED", "EMPTY_INPUT", false, "UNKNOWN",
                    null, null, null, null,
                    List.of("No QR code payload, payment link, or UPI ID provided."),
                    "Enter or scan a valid UPI QR / handle to inspect."
            );
        }

        String trimmed = rawInput.trim();
        String lower = trimmed.toLowerCase();
        List<String> findings = new ArrayList<>();

        // A. Script / XSS Injection URIs
        if (lower.startsWith("javascript:") || lower.startsWith("vbscript:") || lower.startsWith("data:")
                || lower.contains("<script") || lower.contains("onerror=") || lower.contains("onload=")) {
            findings.add("Executable script or XSS payload detected in URI scheme.");
            return new LinkInspectionReport(
                    "BLOCKED", "SCRIPT_INJECTION", false, "SCRIPT_INJECTION",
                    null, null, null, null, findings,
                    "Do NOT open this link. Malicious script injection attempt blocked."
            );
        }

        // B. Direct URL / Web Link / Malware Check (http, https, file, www)
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("file://") || lower.startsWith("www.")) {
            return inspectExternalUrl(trimmed, findings);
        }

        // C. UPI QR Deep-Link (`upi://pay?...` or `upi://collect?...` or `upi://mandate?...`)
        if (lower.startsWith("upi://")) {
            return inspectUpiQrUri(trimmed, findings);
        }

        // D. Plain UPI handle (`merchant@upi`)
        if (trimmed.contains("@") && !trimmed.contains(" ") && !trimmed.contains("/")) {
            PhishingVerdict pv = checkPayeeUpi(trimmed);
            if (pv.flagged()) {
                findings.add(pv.reason());
                return new LinkInspectionReport(
                        "BLOCKED", "UPI_PHISHING_IMPERSONATION", false, "UPI_ID",
                        trimmed, null, null, null, findings,
                        "Blocked: Payee handle matches brand impersonation or phishing heuristics."
                );
            }
            findings.add("UPI handle passed brand typosquatting and phishing keyword screening.");
            return new LinkInspectionReport(
                    "SAFE", "VERIFIED_UPI_HANDLE", true, "UPI_ID",
                    trimmed, null, null, null, findings,
                    "Handle looks structurally clean. Still verify recipient identity before confirming PIN."
            );
        }

        findings.add("Unrecognized or suspicious QR/link format. Genuine UPI QRs must begin with 'upi://pay?' or be a '@upi' handle.");
        return new LinkInspectionReport(
                "BLOCKED", "MALFORMED_OR_SUSPICIOUS_PAYLOAD", false, "UNKNOWN",
                null, null, null, null, findings,
                "Reject unverified QR contents that do not match the NPCI 'upi://pay' specification."
        );
    }

    private static LinkInspectionReport inspectExternalUrl(String rawUrl, List<String> findings) {
        String candidate = rawUrl.toLowerCase().startsWith("www.") ? "https://" + rawUrl : rawUrl;
        String lower = candidate.toLowerCase();

        boolean isMalwareFile = MALWARE_EXT_PATTERN.matcher(lower).matches();
        if (isMalwareFile) {
            findings.add("Executable or Android APK malware download extension detected in URL.");
        }

        String host = "";
        boolean hasAtTrick = false;
        try {
            URI uri = URI.create(candidate);
            host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
            hasAtTrick = uri.getRawUserInfo() != null && !uri.getRawUserInfo().isBlank();
        } catch (Exception e) {
            findings.add("Malformed URL structure (possible parser confusion attack).");
        }

        if (hasAtTrick) {
            findings.add("URL contains embedded '@' userinfo credential obfuscation (common phishing redirect trick).");
        }
        if (!host.isBlank() && IP_HOST_PATTERN.matcher(host).matches()) {
            findings.add("URL targets a raw IP address (" + host + ") instead of a verified bank domain.");
        }
        if (URL_SHORTENER_HOSTS.contains(host)) {
            findings.add("URL uses a link shortener (" + host + ") hiding the final malware or phishing destination.");
        }
        if (lower.startsWith("http://")) {
            findings.add("Unencrypted HTTP transport detected (no TLS/HTTPS).");
        }
        for (String brand : PROTECTED_BRANDS) {
            if (lower.contains(brand) && (hasAtTrick || URL_SHORTENER_HOSTS.contains(host) || isMalwareFile
                    || (!host.endsWith(brand + ".in") && !host.endsWith(brand + ".com")))) {
                findings.add("External URL references protected brand '" + brand + "' on untrusted host '" + host + "'.");
                break;
            }
        }
        for (String kw : HIGH_RISK_KEYWORDS) {
            if (lower.contains(kw)) {
                findings.add("URL contains high-risk social engineering keyword '" + kw + "'.");
                break;
            }
        }

        if (findings.isEmpty()) {
            findings.add("External web URL detected inside payment/QR scanner. Legitimate UPI QR codes use 'upi://pay', never external websites.");
        }

        String category = isMalwareFile ? "MALWARE_DOWNLOAD" : "PHISHING_OR_MALICIOUS_LINK";
        return new LinkInspectionReport(
                "BLOCKED", category, false, "EXTERNAL_URL",
                null, null, null, null, findings,
                "Blocked! Never open external URLs or install apps (.apk/.exe) from payment QR codes or SMS/WhatsApp links."
        );
    }

    private static LinkInspectionReport inspectUpiQrUri(String rawUri, List<String> findings) {
        URI uri;
        try {
            uri = URI.create(rawUri);
        } catch (Exception e) {
            findings.add("Malformed UPI QR URI cannot be safely parsed.");
            return new LinkInspectionReport(
                    "BLOCKED", "MALFORMED_UPI_QR", false, "UPI_QR_URI",
                    null, null, null, null, findings,
                    "Do not scan or pay corrupted/tampered QR payloads."
            );
        }

        String action = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
        Map<String, String> params = parseQueryParams(uri.getRawQuery());

        String pa = params.get("pa");
        String pn = params.get("pn");
        String tn = params.get("tn");
        String urlParam = params.get("url");
        if (urlParam == null) urlParam = params.get("refurl");

        BigDecimal amount = null;
        if (params.get("am") != null && !params.get("am").isBlank()) {
            try {
                amount = new BigDecimal(params.get("am").trim());
            } catch (NumberFormatException e) {
                findings.add("Invalid amount parameter ('am') inside UPI QR code.");
            }
        }

        if (urlParam != null && !urlParam.isBlank()) {
            LinkInspectionReport nestedUrl = inspectExternalUrl(urlParam, new ArrayList<>());
            findings.add("QR embeds external URL '" + urlParam + "': " + String.join(" ", nestedUrl.findings()));
            return new LinkInspectionReport(
                    "BLOCKED", "QR_EMBEDDED_MALICIOUS_LINK", false, "UPI_QR_URI",
                    pa, pn, amount, tn, findings,
                    "Blocked: QR payload attempts to redirect or trigger an external/malware URL."
            );
        }

        if (pa == null || pa.isBlank() || !pa.contains("@")) {
            findings.add("Missing or invalid payee VPA ('pa') inside UPI QR payload.");
            return new LinkInspectionReport(
                    "BLOCKED", "INVALID_UPI_QR", false, "UPI_QR_URI",
                    pa, pn, amount, tn, findings,
                    "Blocked: Valid UPI QR codes must include a valid payee VPA ('pa')."
            );
        }

        PhishingVerdict pv = checkPayeeUpi(pa);
        if (pv.flagged()) {
            findings.add(pv.reason());
            return new LinkInspectionReport(
                    "BLOCKED", "UPI_PHISHING_IMPERSONATION", false, "UPI_QR_URI",
                    pa, pn, amount, tn, findings,
                    "Blocked! This QR code points to a brand-impersonating or phishing UPI handle."
            );
        }

        if ("collect".equals(action) || "mandate".equals(action)) {
            findings.add("Caution: QR uses 'upi://" + action + "' instead of standard 'upi://pay' (auto-debit / collect scam risk).");
            return new LinkInspectionReport(
                    "WARNING", "SUSPICIOUS_COLLECT_OR_MANDATE_QR", false, "UPI_QR_URI",
                    pa, pn, amount, tn, findings,
                    "Reject unexpected collect/mandate QR codes—receiving money NEVER requires scanning a QR or entering your UPI PIN."
            );
        }

        if (tn != null) {
            String tnLower = normalizeConfusables(tn.toLowerCase());
            for (String kw : Set.of("lottery", "prize", "refund", "kyc", "claim", "urgent", "winner")) {
                if (tnLower.contains(kw)) {
                    findings.add("QR transaction note ('tn') contains scam lure keyword '" + kw + "'.");
                    return new LinkInspectionReport(
                            "BLOCKED", "SCAM_QR_LURE", false, "UPI_QR_URI",
                            pa, pn, amount, tn, findings,
                            "Blocked: Payment note uses classic scam/social-engineering wording."
                    );
                }
            }
        }

        findings.add("Valid 'upi://pay' structure verified; payee handle '" + pa + "' passed brand impersonation and malware checks.");
        return new LinkInspectionReport(
                "SAFE", "VERIFIED_UPI_QR", true, "UPI_QR_URI",
                pa, pn, amount, tn, findings,
                "QR code verified safe to populate payment form."
        );
    }

    private static Map<String, String> parseQueryParams(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return map;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8).toLowerCase();
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    /**
     * Normalize Unicode confusables (NFKC) and leetspeak digits/symbols used by scammers
     * (e.g., "amaz0n" -> "amazon", "p4ytm" -> "paytm", "g00glepay" -> "googlepay", "ph0n3p3" -> "phonepe").
     */
    public static String normalizeConfusables(String input) {
        if (input == null) return "";
        String nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC).toLowerCase();
        StringBuilder sb = new StringBuilder(nfkc.length());
        for (int i = 0; i < nfkc.length(); i++) {
            char c = nfkc.charAt(i);
            switch (c) {
                case '0' -> sb.append('o');
                case '1' -> sb.append('i');
                case '3' -> sb.append('e');
                case '4' -> sb.append('a');
                case '5' -> sb.append('s');
                case '7' -> sb.append('t');
                case '8' -> sb.append('b');
                case '$' -> sb.append('s');
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Damerau-Levenshtein (Optimal String Alignment) distance — treats single-character
     * adjacent transpositions (e.g. "paymt" vs "paytm") as edit distance 1.
     */
    public static int computeDamerauLevenshtein(String a, String b) {
        if (a == null || b == null) return Integer.MAX_VALUE;
        int lenA = a.length();
        int lenB = b.length();
        int[][] dp = new int[lenA + 1][lenB + 1];

        for (int i = 0; i <= lenA; i++) dp[i][0] = i;
        for (int j = 0; j <= lenB; j++) dp[0][j] = j;

        for (int i = 1; i <= lenA; i++) {
            for (int j = 1; j <= lenB; j++) {
                int cost = (a.charAt(i - 1) == b.charAt(j - 1)) ? 0 : 1;
                int val = Math.min(
                        Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                        dp[i - 1][j - 1] + cost
                );
                if (i > 1 && j > 1
                        && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    val = Math.min(val, dp[i - 2][j - 2] + 1);
                }
                dp[i][j] = val;
            }
        }
        return dp[lenA][lenB];
    }
}
