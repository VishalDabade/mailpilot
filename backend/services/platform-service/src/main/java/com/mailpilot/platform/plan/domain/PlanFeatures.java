package com.mailpilot.platform.plan.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Feature entitlements a plan can switch on (module 1.3, 5.6). The modules themselves arrive in later
 * phases and check these codes; keep codes stable once used.
 */
public final class PlanFeatures {

    public static final Map<String, String> CATALOGUE = catalogue();

    private PlanFeatures() {}

    private static Map<String, String> catalogue() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("ab_testing", "A/B testing");
        m.put("automation", "Automation and journeys");
        m.put("transactional_email", "Transactional email");
        m.put("forms", "Forms and landing pages");
        m.put("api_access", "API and webhooks");
        m.put("custom_tracking_domain", "Custom tracking domain");
        m.put("dedicated_ip", "Dedicated IP");
        m.put("advanced_reports", "Advanced reports");
        m.put("ai_assistant", "AI assistant");
        m.put("sms", "SMS");
        m.put("whatsapp", "WhatsApp");
        m.put("priority_support", "Priority support");
        return java.util.Collections.unmodifiableMap(m);
    }
}
