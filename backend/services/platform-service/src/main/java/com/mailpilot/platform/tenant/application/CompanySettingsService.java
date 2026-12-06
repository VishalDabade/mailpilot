package com.mailpilot.platform.tenant.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.tenant.TenantContext;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.error.ApiErrorResponse.FieldErrorDetail;
import com.mailpilot.common.web.error.ApiException;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.platform.PlatformEvents;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Currency;
import java.util.IllformedLocaleException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The company's own settings (module 2.3): time zone, language, currency and date format; default
 * sender name, email and reply-to; the email footer with postal address and compliance contact; brand
 * colour. Changes are audited and announced as {@code CompanySettingsChanged}.
 */
@Service
public class CompanySettingsService {

    public static final List<String> DATE_FORMATS = List.of("DD/MM/YYYY", "MM/DD/YYYY", "YYYY-MM-DD", "D MMM YYYY");
    static final String DEFAULT_DATE_FORMAT = "DD/MM/YYYY";
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Set<String> AUDITED_AS_PRESENT = Set.of("footerText", "postalAddress");

    private final JdbcClient jdbc;
    private final AuditRecorder audit;
    private final OutboxEventPublisher events;
    private final Clock clock;

    public CompanySettingsService(JdbcClient jdbc, AuditRecorder audit, OutboxEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    public record CompanySettings(
            String timeZone,
            String locale,
            String currency,
            String dateFormat,
            String defaultSenderName,
            String defaultSenderEmail,
            String defaultReplyTo,
            String footerText,
            String postalAddress,
            String complianceEmail,
            String brandColor,
            Instant updatedAt,
            long version) {}

    public record SettingsInput(
            String timeZone,
            String locale,
            String currency,
            String dateFormat,
            String defaultSenderName,
            String defaultSenderEmail,
            String defaultReplyTo,
            String footerText,
            String postalAddress,
            String complianceEmail,
            String brandColor,
            Long version) {}

    /** A new company's row (provisioning), from its sign-up region and the platform defaults. */
    @Transactional
    public void createDefaults(String timeZone, String locale) {
        jdbc.sql(
                        """
                INSERT IGNORE INTO company_settings (tenant_id, time_zone, locale, currency, date_format)
                SELECT ?, ?, ?, default_currency, ? FROM platform_setting WHERE id = 1""")
                .params(tenant(), timeZone, locale, DEFAULT_DATE_FORMAT)
                .update();
    }

    @Transactional(readOnly = true)
    public CompanySettings get() {
        return jdbc.sql(
                        """
                SELECT time_zone, locale, currency, date_format, default_sender_name, default_sender_email,
                       default_reply_to, footer_text, postal_address, compliance_email, brand_color, updated_at, version
                FROM company_settings WHERE tenant_id = ?""")
                .param(tenant())
                .query((rs, i) -> new CompanySettings(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getString(7),
                        rs.getString(8),
                        rs.getString(9),
                        rs.getString(10),
                        rs.getString(11),
                        rs.getTimestamp(12) == null ? null : rs.getTimestamp(12).toInstant(),
                        rs.getLong(13)))
                .optional()
                .orElseThrow(() ->
                        new com.mailpilot.common.web.error.Exceptions.NotFoundException("Company settings not found."));
    }

    @Transactional
    public CompanySettings update(SettingsInput in) {
        List<FieldErrorDetail> errors = new ArrayList<>();
        String zone = zone(in.timeZone(), errors);
        String locale = locale(in.locale(), errors);
        String currency = currency(in.currency(), errors);
        String dateFormat = in.dateFormat() == null ? "" : in.dateFormat().strip();
        if (!DATE_FORMATS.contains(dateFormat)) {
            errors.add(new FieldErrorDetail("dateFormat", "Choose one of " + String.join(", ", DATE_FORMATS) + "."));
        }
        String senderName = text(in.defaultSenderName(), 100, "defaultSenderName", errors);
        if (senderName != null
                && (senderName.contains("\n") || senderName.contains("\r") || senderName.contains("\""))) {
            errors.add(new FieldErrorDetail("defaultSenderName", "Use a name without line breaks or quotes."));
        }
        String senderEmail = email(in.defaultSenderEmail(), "defaultSenderEmail", errors);
        String replyTo = email(in.defaultReplyTo(), "defaultReplyTo", errors);
        String footer = text(in.footerText(), 2000, "footerText", errors);
        String address = text(in.postalAddress(), 500, "postalAddress", errors);
        String compliance = email(in.complianceEmail(), "complianceEmail", errors);
        String color = blank(in.brandColor());
        if (color != null && !COLOR.matcher(color).matches()) {
            errors.add(new FieldErrorDetail("brandColor", "Use a colour like #1F6FEB."));
        }
        if (in.version() == null) {
            errors.add(new FieldErrorDetail("version", "Send the version you edited."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, "Check the highlighted fields.", errors);
        }
        CompanySettings before = get();
        int updated = jdbc.sql(
                        """
                UPDATE company_settings SET time_zone = ?, locale = ?, currency = ?, date_format = ?,
                       default_sender_name = ?, default_sender_email = ?, default_reply_to = ?, footer_text = ?,
                       postal_address = ?, compliance_email = ?, brand_color = ?, updated_at = ?, updated_by = ?,
                       version = version + 1
                WHERE tenant_id = ? AND version = ?""")
                .params(
                        zone,
                        locale,
                        currency,
                        dateFormat,
                        senderName,
                        senderEmail,
                        replyTo,
                        footer,
                        address,
                        compliance,
                        color == null ? null : color.toUpperCase(Locale.ROOT),
                        Timestamp.from(clock.instant()),
                        TenantContext.actorId().map(UuidBytes::toBytes).orElse(null),
                        tenant(),
                        in.version())
                .update();
        if (updated == 0) {
            throw new ConflictException(
                    ErrorCodes.STALE_VERSION, "Someone else changed the settings. Reload and try again.");
        }
        CompanySettings after = get();
        Map<String, Object> diff = diff(before, after);
        if (!diff.isEmpty()) {
            UUID tenantId = TenantContext.requireTenantId();
            audit.record("platform.company_settings.updated", "CompanySettings", tenantId, diff);
            events.publish(PlatformEvents.COMPANY_SETTINGS_CHANGED, 1, "Tenant", tenantId, payload(tenantId, after));
        }
        return after;
    }

    // ---- internals -----------------------------------------------------------------------------------

    private static Map<String, Object> diff(CompanySettings a, CompanySettings b) {
        Map<String, Object> d = new LinkedHashMap<>();
        track(d, "timeZone", a.timeZone(), b.timeZone());
        track(d, "locale", a.locale(), b.locale());
        track(d, "currency", a.currency(), b.currency());
        track(d, "dateFormat", a.dateFormat(), b.dateFormat());
        track(d, "defaultSenderName", a.defaultSenderName(), b.defaultSenderName());
        track(d, "defaultSenderEmail", a.defaultSenderEmail(), b.defaultSenderEmail());
        track(d, "defaultReplyTo", a.defaultReplyTo(), b.defaultReplyTo());
        track(d, "footerText", a.footerText(), b.footerText());
        track(d, "postalAddress", a.postalAddress(), b.postalAddress());
        track(d, "complianceEmail", a.complianceEmail(), b.complianceEmail());
        track(d, "brandColor", a.brandColor(), b.brandColor());
        return d;
    }

    /** Long texts are audited as "changed" only, not copied into the log. */
    private static void track(Map<String, Object> d, String field, String before, String after) {
        if (Objects.equals(before, after)) {
            return;
        }
        if (AUDITED_AS_PRESENT.contains(field)) {
            d.put(field, "changed");
            return;
        }
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("from", before);
        change.put("to", after);
        d.put(field, change);
    }

    private static Map<String, Object> payload(UUID tenantId, CompanySettings s) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("tenantId", tenantId.toString());
        p.put("timeZone", s.timeZone());
        p.put("locale", s.locale());
        p.put("currency", s.currency());
        p.put("dateFormat", s.dateFormat());
        p.put("defaultSenderName", s.defaultSenderName());
        p.put("defaultSenderEmail", s.defaultSenderEmail());
        p.put("defaultReplyTo", s.defaultReplyTo());
        p.put("footerText", s.footerText());
        p.put("postalAddress", s.postalAddress());
        p.put("complianceEmail", s.complianceEmail());
        p.put("brandColor", s.brandColor());
        return p;
    }

    private static String zone(String value, List<FieldErrorDetail> errors) {
        try {
            return ZoneId.of(value == null ? "" : value.strip()).getId();
        } catch (DateTimeException e) {
            errors.add(new FieldErrorDetail("timeZone", "Choose a time zone such as Asia/Kolkata."));
            return null;
        }
    }

    private static String locale(String value, List<FieldErrorDetail> errors) {
        String tag;
        try {
            tag = new Locale.Builder()
                    .setLanguageTag(value == null ? "" : value.strip())
                    .build()
                    .toLanguageTag();
        } catch (IllformedLocaleException e) {
            tag = "";
        }
        if (tag.isEmpty() || "und".equals(tag) || tag.length() > 16) {
            errors.add(new FieldErrorDetail("locale", "Choose a language such as en or en-IN."));
            return null;
        }
        return tag;
    }

    private static String currency(String value, List<FieldErrorDetail> errors) {
        String code = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        try {
            return Currency.getInstance(code).getCurrencyCode();
        } catch (IllegalArgumentException e) {
            errors.add(new FieldErrorDetail("currency", "Enter a 3-letter currency code, such as INR."));
            return null;
        }
    }

    private static String email(String value, String field, List<FieldErrorDetail> errors) {
        String v = blank(value);
        if (v != null && (v.length() > 254 || !EMAIL.matcher(v).matches())) {
            errors.add(new FieldErrorDetail(field, "Enter a valid email address."));
        }
        return v;
    }

    private static String text(String value, int max, String field, List<FieldErrorDetail> errors) {
        String v = blank(value);
        if (v != null && v.length() > max) {
            errors.add(new FieldErrorDetail(field, "Use at most " + max + " characters."));
        }
        return v;
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static byte[] tenant() {
        return UuidBytes.toBytes(TenantContext.requireTenantId());
    }
}
