package com.mailpilot.common.audit;

import com.mailpilot.common.crypto.Hashing;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Masks audit change sets before they leave the service (plan 9.6: never log secrets, tokens or full
 * emails). Secret-like fields become {@code "***"}; email addresses become {@code a***@example.com}.
 */
public final class AuditMasking {

    public static final String MASK = "***";
    private static final List<String> SECRET_WORDS = List.of(
            "password",
            "secret",
            "token",
            "apikey",
            "api_key",
            "privatekey",
            "private_key",
            "credential",
            "otp",
            "totp");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private AuditMasking() {}

    public static Map<String, Object> mask(Map<String, ?> changes) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (changes != null) {
            changes.forEach((key, value) -> out.put(key, isSecret(key) ? MASK : maskValue(value)));
        }
        return out;
    }

    static boolean isSecret(String key) {
        String k = key.toLowerCase(Locale.ROOT).replace("-", "_");
        return SECRET_WORDS.stream().anyMatch(k::contains);
    }

    @SuppressWarnings("unchecked")
    private static Object maskValue(Object value) {
        if (value instanceof String s && EMAIL.matcher(s).matches()) {
            return Hashing.maskEmail(s);
        }
        if (value instanceof Map<?, ?> map) {
            return mask((Map<String, ?>) map);
        }
        if (value instanceof Collection<?> list) {
            return list.stream().map(AuditMasking::maskValue).toList();
        }
        return value;
    }
}
