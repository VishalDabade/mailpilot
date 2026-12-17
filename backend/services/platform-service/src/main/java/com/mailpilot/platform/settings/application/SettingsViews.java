package com.mailpilot.platform.settings.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the settings APIs return (never entities). */
public final class SettingsViews {

    private SettingsViews() {}

    public record Address(String line1, String line2, String city, String region, String postalCode, String country) {}

    /** How dates, times and numbers look; in personal choices, null means "the company default". */
    public record Display(String timeZone, String language, String dateFormat, String timeFormat) {}

    public record CompanyView(
            String name,
            String website,
            String industry,
            Address address,
            Display display,
            boolean hasLogo,
            Instant updatedAt,
            UUID updatedBy,
            long version) {}

    /**
     * @param own the person's choices (null parts follow the company)
     * @param company the company defaults
     * @param effective what applies to them
     */
    public record PreferencesView(Display own, Display company, Display effective, String companyName, long version) {}

    public record Option(String value, String label) {}

    /** Everything the settings accept, for the screens' pickers. */
    public record OptionsView(
            List<Option> languages,
            List<Option> dateFormats,
            List<Option> timeFormats,
            List<Option> industries,
            List<Option> countries,
            List<String> timeZones) {

        static List<Option> of(Map<String, String> map) {
            return map.entrySet().stream()
                    .map(e -> new Option(e.getKey(), e.getValue()))
                    .toList();
        }
    }

    /** A stored logo to send back. */
    public record Logo(byte[] content, String contentType) {}
}
