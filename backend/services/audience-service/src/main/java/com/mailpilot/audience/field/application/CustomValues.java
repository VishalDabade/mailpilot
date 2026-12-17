package com.mailpilot.audience.field.application;

import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.FieldType;
import com.mailpilot.common.web.error.ApiFieldError;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks a contact's custom values against the fields and returns them in stored form: text trimmed,
 * numbers as numbers, days as yyyy-MM-dd, yes/no as booleans, a choice exactly as the field spells it.
 * Empty values are left out. Problems are collected as {@code custom.<key>} field errors.
 */
public final class CustomValues {

    static final int MAX_TEXT = 1000;

    private CustomValues() {}

    public static Map<String, Object> check(
            List<CustomField> fields, Map<String, Object> input, List<ApiFieldError> errors) {
        Map<String, CustomField> byKey = new LinkedHashMap<>();
        fields.forEach(f -> byKey.put(f.getKey(), f));
        Map<String, Object> given = input == null ? Map.of() : input;
        for (String key : given.keySet()) {
            if (!byKey.containsKey(key)) {
                errors.add(
                        new ApiFieldError("custom." + key, "UNKNOWN_FIELD", "There is no custom field '" + key + "'"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (CustomField f : byKey.values()) {
            Object raw = given.get(f.getKey());
            if (blank(raw)) {
                if (f.isRequired()) {
                    errors.add(new ApiFieldError("custom." + f.getKey(), "REQUIRED", f.getLabel() + " is required"));
                }
                continue;
            }
            Object value = convert(f, raw);
            if (value == null) {
                errors.add(new ApiFieldError("custom." + f.getKey(), "INVALID_VALUE", message(f)));
            } else {
                out.put(f.getKey(), value);
            }
        }
        return out;
    }

    private static boolean blank(Object raw) {
        return raw == null || (raw instanceof String s && s.isBlank());
    }

    /** The stored form, or null when the value does not fit the field. */
    static Object convert(CustomField f, Object raw) {
        String text = String.valueOf(raw).trim();
        return switch (f.getType()) {
            case TEXT -> text.length() <= MAX_TEXT ? text : null;
            case NUMBER -> number(raw, text);
            case DATE -> day(text);
            case BOOLEAN ->
                raw instanceof Boolean b
                        ? b
                        : "true".equalsIgnoreCase(text) || "yes".equalsIgnoreCase(text)
                                ? Boolean.TRUE
                                : "false".equalsIgnoreCase(text) || "no".equalsIgnoreCase(text) ? Boolean.FALSE : null;
            case CHOICE ->
                f.getChoices().stream()
                        .filter(c -> c.equalsIgnoreCase(text))
                        .findFirst()
                        .orElse(null);
        };
    }

    private static Object number(Object raw, String text) {
        if (raw instanceof Boolean) {
            return null;
        }
        try {
            BigDecimal n = new BigDecimal(text);
            if (n.precision() - n.scale() > 15 || n.scale() > 6) {
                return null;
            }
            BigDecimal plain = n.stripTrailingZeros();
            return plain.scale() <= 0 ? (Object) plain.longValueExact() : (Object) plain.doubleValue();
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    private static String day(String text) {
        try {
            return LocalDate.parse(text).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String message(CustomField f) {
        return switch (f.getType()) {
            case TEXT -> f.getLabel() + " can have at most " + MAX_TEXT + " characters";
            case NUMBER -> f.getLabel() + " must be a number";
            case DATE -> f.getLabel() + " must be a date (yyyy-mm-dd)";
            case BOOLEAN -> f.getLabel() + " must be yes or no";
            case CHOICE -> f.getLabel() + " must be one of: " + String.join(", ", f.getChoices());
        };
    }

    /** A filter value in stored form, or null when it does not fit the field. */
    public static Object stored(CustomField f, String value) {
        return convert(f, value);
    }

    /** Whether a filter value fits the field, so a typo is a 400 rather than an empty page. */
    public static boolean fits(CustomField f, String value) {
        return f.getType() == FieldType.TEXT || convert(f, value) != null;
    }
}
