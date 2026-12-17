package com.mailpilot.platform.settings.domain;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The values the settings accept. The screens get the same lists from the API, so what can be chosen
 * is what is accepted. The screens are in English; the language decides how dates and numbers look and
 * the language of Ant Design's own texts (and later of emails).
 */
public final class DisplayOptions {

    /** Language tag → name, in the order the screens show them. */
    public static final Map<String, String> LANGUAGES = ordered(
            "en-IN", "English (India)",
            "en-GB", "English (United Kingdom)",
            "en-US", "English (United States)",
            "hi-IN", "Hindi (India)");

    /** Date pattern → example. */
    public static final Map<String, String> DATE_FORMATS = ordered(
            "DD_MM_YYYY", "31-12-2026",
            "MM_DD_YYYY", "12/31/2026",
            "YYYY_MM_DD", "2026-12-31",
            "DD_MMM_YYYY", "31 Dec 2026");

    public static final Map<String, String> TIME_FORMATS = ordered("H12", "1:30 PM", "H24", "13:30");

    public static final Map<String, String> INDUSTRIES = ordered(
            "RETAIL_ECOMMERCE", "Retail and e-commerce",
            "SOFTWARE_TECHNOLOGY", "Software and technology",
            "EDUCATION", "Education",
            "HEALTHCARE", "Healthcare",
            "FINANCIAL_SERVICES", "Financial services",
            "REAL_ESTATE", "Real estate",
            "TRAVEL_HOSPITALITY", "Travel and hospitality",
            "MEDIA_ENTERTAINMENT", "Media and entertainment",
            "FOOD_BEVERAGE", "Food and beverage",
            "MANUFACTURING", "Manufacturing",
            "PROFESSIONAL_SERVICES", "Professional services",
            "NONPROFIT", "Non-profit",
            "GOVERNMENT", "Government",
            "OTHER", "Other");

    /** Region time zones (Asia/Kolkata), plus UTC; no legacy aliases such as "IST" or "Etc/GMT+5". */
    public static final Set<String> TIME_ZONES = timeZones();

    /** ISO 3166-1 alpha-2 code → English name, by name. */
    public static final Map<String, String> COUNTRIES = countries();

    private DisplayOptions() {}

    public static boolean isTimeZone(String value) {
        return value != null && TIME_ZONES.contains(value);
    }

    private static Set<String> timeZones() {
        Set<String> zones = new TreeSet<>();
        for (String id : ZoneId.getAvailableZoneIds()) {
            String area = id.contains("/") ? id.substring(0, id.indexOf('/')) : "";
            if (Set.of(
                            "Africa",
                            "America",
                            "Antarctica",
                            "Asia",
                            "Atlantic",
                            "Australia",
                            "Europe",
                            "Indian",
                            "Pacific")
                    .contains(area)) {
                zones.add(id);
            }
        }
        zones.add("UTC");
        return Set.copyOf(zones);
    }

    private static Map<String, String> countries() {
        Map<String, String> byCode = new LinkedHashMap<>();
        Arrays.stream(Locale.getISOCountries())
                .map(code -> Map.entry(code, Locale.of("", code).getDisplayCountry(Locale.ENGLISH)))
                .sorted(Map.Entry.comparingByValue())
                .forEach(e -> byCode.put(e.getKey(), e.getValue()));
        return java.util.Collections.unmodifiableMap(byCode);
    }

    /** Sorted list of the time zones, for the screens. */
    public static List<String> timeZoneList() {
        return new TreeSet<>(TIME_ZONES).stream().toList();
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return java.util.Collections.unmodifiableMap(map);
    }
}
