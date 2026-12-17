package com.mailpilot.platform.settings.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import com.mailpilot.platform.settings.domain.DisplayOptions;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Checks settings against DisplayOptions and collects every problem, so a form shows them all at once. */
final class SettingsValidation {

    private final List<ApiFieldError> problems = new ArrayList<>();

    /** @param optional true for personal choices, where an empty value means "the company default" */
    void display(String prefix, Display d, boolean optional) {
        Display display = d == null ? new Display(null, null, null, null) : d;
        oneOf(
                prefix + "timeZone",
                display.timeZone(),
                optional,
                DisplayOptions.isTimeZone(display.timeZone()),
                "time zone");
        oneOf(
                prefix + "language",
                display.language(),
                optional,
                known(DisplayOptions.LANGUAGES, display.language()),
                "language");
        oneOf(
                prefix + "dateFormat",
                display.dateFormat(),
                optional,
                known(DisplayOptions.DATE_FORMATS, display.dateFormat()),
                "date format");
        oneOf(
                prefix + "timeFormat",
                display.timeFormat(),
                optional,
                known(DisplayOptions.TIME_FORMATS, display.timeFormat()),
                "time format");
    }

    /** Map.of and TreeMap refuse a null lookup; an empty value is handled by the caller. */
    private static boolean known(Map<String, String> options, String value) {
        return value != null && options.containsKey(value);
    }

    void industry(String value) {
        if (value != null && !DisplayOptions.INDUSTRIES.containsKey(value)) {
            problems.add(new ApiFieldError("industry", "INVALID_VALUE", "Choose an industry from the list."));
        }
    }

    void country(String value) {
        if (value != null && !DisplayOptions.COUNTRIES.containsKey(value)) {
            problems.add(new ApiFieldError("address.country", "INVALID_VALUE", "Choose a country from the list."));
        }
    }

    /** Adds https:// when no scheme is given; only http and https addresses with a host are accepted. */
    String website(String value) {
        if (value == null) {
            return null;
        }
        String withScheme = value.matches("(?i)^[a-z][a-z0-9+.-]*://.*") ? value : "https://" + value;
        try {
            URI uri = new URI(withScheme);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("http") || scheme.equals("https"))
                    && uri.getHost() != null
                    && uri.getHost().contains(".")) {
                return withScheme;
            }
        } catch (URISyntaxException e) {
            // reported below
        }
        problems.add(new ApiFieldError("website", "INVALID_URL", "Enter a web address such as https://example.com."));
        return null;
    }

    void throwIfAny() {
        if (!problems.isEmpty()) {
            throw new BadRequestException(
                    ErrorCodes.VALIDATION_FAILED, "Please correct the highlighted fields", List.copyOf(problems));
        }
    }

    private void oneOf(String field, String value, boolean optional, boolean known, String what) {
        if (value == null) {
            if (!optional) {
                problems.add(new ApiFieldError(field, "REQUIRED", "Choose a " + what + "."));
            }
        } else if (!known) {
            problems.add(new ApiFieldError(field, "INVALID_VALUE", "Choose a " + what + " from the list."));
        }
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
