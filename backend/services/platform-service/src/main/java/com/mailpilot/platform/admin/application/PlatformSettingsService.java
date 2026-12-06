package com.mailpilot.platform.admin.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.HashMap;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Platform-wide settings (module 1.5): the defaults new companies start with and the support
 * contact shown in emails. Maintenance mode and feature flags come with the Operations track.
 */
@Service
public class PlatformSettingsService {

    /** The single settings row, as an audit entity id. */
    static final UUID SETTINGS_ID = new UUID(0L, 1L);

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private final JdbcClient jdbc;
    private final AuditRecorder audit;
    private final Clock clock;

    public PlatformSettingsService(JdbcClient jdbc, AuditRecorder audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    public record Settings(
            String platformName,
            String supportEmail,
            String defaultCurrency,
            String defaultTimeZone,
            String defaultLocale,
            Instant updatedAt,
            UUID updatedBy,
            long version) {}

    public record SettingsInput(
            String platformName,
            String supportEmail,
            String defaultCurrency,
            String defaultTimeZone,
            String defaultLocale,
            Long version) {}

    @Transactional(readOnly = true)
    public Settings get() {
        return jdbc.sql(
                        """
                SELECT platform_name, support_email, default_currency, default_time_zone, default_locale,
                       updated_at, updated_by, version
                FROM platform_setting WHERE id = 1""")
                .query((rs, i) -> new Settings(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant(),
                        rs.getBytes(7) == null ? null : UuidBytes.fromBytes(rs.getBytes(7)),
                        rs.getLong(8)))
                .single();
    }

    @Transactional
    public Settings update(SettingsInput in) {
        String name = in.platformName() == null ? "" : in.platformName().strip();
        if (name.isEmpty() || name.length() > 100) {
            throw invalid("Give the platform a name of up to 100 characters.");
        }
        String email = in.supportEmail() == null || in.supportEmail().isBlank()
                ? null
                : in.supportEmail().strip();
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            throw invalid("Enter a valid support email address.");
        }
        String currency =
                in.defaultCurrency() == null ? "" : in.defaultCurrency().strip().toUpperCase(Locale.ROOT);
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException e) {
            throw invalid("Enter a 3-letter currency code, such as INR.");
        }
        String zone;
        try {
            zone = ZoneId.of(
                            in.defaultTimeZone() == null
                                    ? ""
                                    : in.defaultTimeZone().strip())
                    .getId();
        } catch (DateTimeException e) {
            throw invalid("Choose a time zone such as Asia/Kolkata.");
        }
        String locale;
        try {
            locale = new Locale.Builder()
                    .setLanguageTag(
                            in.defaultLocale() == null ? "" : in.defaultLocale().strip())
                    .build()
                    .toLanguageTag();
        } catch (IllformedLocaleException e) {
            locale = "";
        }
        if (locale.isEmpty() || "und".equals(locale)) {
            throw invalid("Choose a language such as en or en-IN.");
        }
        if (in.version() == null) {
            throw invalid("Send the version you edited.");
        }
        int updated = jdbc.sql(
                        """
                UPDATE platform_setting SET platform_name = ?, support_email = ?, default_currency = ?,
                       default_time_zone = ?, default_locale = ?, updated_at = ?, updated_by = ?, version = version + 1
                WHERE id = 1 AND version = ?""")
                .params(
                        name,
                        email,
                        currency,
                        zone,
                        locale,
                        Timestamp.from(clock.instant()),
                        TenantContext.actorId().map(UuidBytes::toBytes).orElse(null),
                        in.version())
                .update();
        if (updated == 0) {
            throw new ConflictException(
                    ErrorCodes.STALE_VERSION, "Someone else changed the settings. Reload and try again.");
        }
        Map<String, Object> changes = new HashMap<>();
        changes.put("platformName", name);
        changes.put("supportEmail", email);
        changes.put("defaultCurrency", currency);
        changes.put("defaultTimeZone", zone);
        changes.put("defaultLocale", locale);
        audit.record("platform.settings.updated", "PlatformSetting", SETTINGS_ID, changes);
        return get();
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException(ErrorCodes.VALIDATION_FAILED, message);
    }
}
