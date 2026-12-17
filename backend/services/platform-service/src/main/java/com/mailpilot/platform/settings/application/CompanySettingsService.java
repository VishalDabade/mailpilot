package com.mailpilot.platform.settings.application;

import com.mailpilot.common.storage.FileStorage;
import com.mailpilot.common.storage.StoredFile;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.platform.settings.application.SettingsViews.Address;
import com.mailpilot.platform.settings.application.SettingsViews.CompanyView;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import com.mailpilot.platform.settings.application.SettingsViews.Logo;
import com.mailpilot.platform.settings.application.SettingsViews.OptionsView;
import com.mailpilot.platform.settings.domain.CompanySettings;
import com.mailpilot.platform.settings.domain.CompanySettingsRepository;
import com.mailpilot.platform.settings.domain.DisplayOptions;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The company profile and display defaults (module.md 3 and 22). One organization: one row, created at
 * first start from configuration. The logo is a PNG, JPEG or WebP file of at most 1 MB on the
 * server's disk; SVG is refused because it can carry scripts.
 */
@Service
public class CompanySettingsService {

    private static final Logger log = LoggerFactory.getLogger(CompanySettingsService.class);

    public static final int MAX_LOGO_BYTES = 1024 * 1024;
    public static final String LOGO_TOO_LARGE = "LOGO_TOO_LARGE";
    public static final String LOGO_TYPE_NOT_ALLOWED = "LOGO_TYPE_NOT_ALLOWED";
    public static final String NO_LOGO = "NO_LOGO";

    private final CompanySettingsRepository settings;
    private final FileStorage storage;
    private final SettingsProperties properties;

    public CompanySettingsService(
            CompanySettingsRepository settings, FileStorage storage, SettingsProperties properties) {
        this.settings = settings;
        this.storage = storage;
        this.properties = properties;
    }

    /** Creates the settings from configuration at first start; an existing row is left alone. */
    @Transactional
    public void ensureExists() {
        if (settings.existsById(CompanySettings.ID)) {
            return;
        }
        SettingsProperties.CompanyDefaults d = properties.companyDefaults();
        SettingsValidation check = new SettingsValidation();
        check.display("", new Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat()), false);
        try {
            check.throwIfAny();
        } catch (BadRequestException e) {
            throw new IllegalStateException("mailpilot.platform.company-defaults are not valid: " + e.getDetails(), e);
        }
        settings.save(CompanySettings.initial(
                d.name(), new CompanySettings.Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat())));
        log.info("Company settings created from configuration");
    }

    @Transactional(readOnly = true)
    public CompanyView get() {
        return view(load());
    }

    /** What the company sets for everyone (for preferences). */
    @Transactional(readOnly = true)
    public CompanySettings current() {
        return load();
    }

    public record CompanyInput(String name, String website, String industry, Address address, Display display) {}

    @Transactional
    public CompanyView update(long expectedVersion, CompanyInput in) {
        CompanySettings s = load();
        if (!Objects.equals(s.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Someone else changed the company settings; reload and try again");
        }
        SettingsValidation check = new SettingsValidation();
        String website = check.website(SettingsValidation.blankToNull(in.website()));
        String industry = SettingsValidation.blankToNull(in.industry());
        check.industry(industry);
        Address a = in.address() == null ? new Address(null, null, null, null, null, null) : in.address();
        String country = SettingsValidation.blankToNull(a.country());
        check.country(country);
        check.display("display.", in.display(), false);
        check.throwIfAny();

        Display d = in.display();
        s.update(
                in.name().trim(),
                website,
                industry,
                new CompanySettings.Address(
                        SettingsValidation.blankToNull(a.line1()),
                        SettingsValidation.blankToNull(a.line2()),
                        SettingsValidation.blankToNull(a.city()),
                        SettingsValidation.blankToNull(a.region()),
                        SettingsValidation.blankToNull(a.postalCode()),
                        country),
                new CompanySettings.Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat()));
        settings.flush();
        return view(s);
    }

    /** Replaces the logo. The file's own bytes decide its type, not its name or the browser's word. */
    @Transactional
    public CompanyView replaceLogo(String originalName, InputStream content) {
        byte[] bytes = readAtMost(content, MAX_LOGO_BYTES);
        String type = imageType(bytes);
        if (type == null) {
            throw new BadRequestException(
                    LOGO_TYPE_NOT_ALLOWED,
                    "The logo must be a PNG, JPEG or WebP image",
                    List.of(new ApiFieldError("file", LOGO_TYPE_NOT_ALLOWED, "Choose a PNG, JPEG or WebP image.")));
        }
        CompanySettings s = load();
        String extension = type.substring(type.indexOf('/') + 1).replace("jpeg", "jpg");
        StoredFile stored = storage.store("company-logo", "logo." + extension, new ByteArrayInputStream(bytes));
        afterRollback(stored.key()); // never keep a file nobody points to
        String old = s.replaceLogo(stored.key(), type);
        settings.flush();
        afterCommitDelete(old);
        log.info("Company logo replaced ({} bytes, {})", bytes.length, type);
        return view(s);
    }

    @Transactional
    public CompanyView removeLogo() {
        CompanySettings s = load();
        String old = s.replaceLogo(null, null);
        settings.flush();
        afterCommitDelete(old);
        return view(s);
    }

    @Transactional(readOnly = true)
    public Logo logo() {
        CompanySettings s = load();
        if (s.getLogoKey() == null) {
            throw new NotFoundException(NO_LOGO, "The company has no logo");
        }
        try (InputStream in = storage.open(s.getLogoKey())
                .orElseThrow(() -> new NotFoundException(NO_LOGO, "The company has no logo"))) {
            return new Logo(in.readAllBytes(), s.getLogoContentType());
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the company logo", e);
        }
    }

    public OptionsView options() {
        return new OptionsView(
                OptionsView.of(DisplayOptions.LANGUAGES),
                OptionsView.of(DisplayOptions.DATE_FORMATS),
                OptionsView.of(DisplayOptions.TIME_FORMATS),
                OptionsView.of(DisplayOptions.INDUSTRIES),
                OptionsView.of(DisplayOptions.COUNTRIES),
                DisplayOptions.timeZoneList());
    }

    /** PNG, JPEG or WebP by their signatures; null for anything else (SVG, GIF, HTML, ...). */
    static String imageType(byte[] b) {
        if (startsWith(b, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (startsWith(b, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (startsWith(b, 0, 'R', 'I', 'F', 'F') && startsWith(b, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        return null;
    }

    private static boolean startsWith(byte[] bytes, int offset, int... expected) {
        if (bytes.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((bytes[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }

    private static byte[] readAtMost(InputStream in, int max) {
        try {
            byte[] bytes = in.readNBytes(max + 1);
            if (bytes.length > max) {
                throw new BadRequestException(
                        LOGO_TOO_LARGE,
                        "The logo can be at most 1 MB",
                        List.of(new ApiFieldError("file", LOGO_TOO_LARGE, "Choose an image of at most 1 MB.")));
            }
            return bytes.length == 0 ? new byte[0] : Arrays.copyOf(bytes, bytes.length);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the upload", e);
        }
    }

    private void afterCommitDelete(String key) {
        if (key == null) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(key);
            }
        });
    }

    private void afterRollback(String key) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    deleteQuietly(key);
                }
            }
        });
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not delete the old logo file {}", key, e);
        }
    }

    private CompanySettings load() {
        return settings.findById(CompanySettings.ID)
                .orElseThrow(
                        () -> new IllegalStateException("Company settings are missing; ensureExists runs at start"));
    }

    private static CompanyView view(CompanySettings s) {
        CompanySettings.Address a = s.getAddress();
        CompanySettings.Display d = s.getDisplay();
        return new CompanyView(
                s.getName(),
                s.getWebsite(),
                s.getIndustry(),
                new Address(a.line1(), a.line2(), a.city(), a.region(), a.postalCode(), a.country()),
                new Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat()),
                s.getLogoKey() != null,
                s.getUpdatedAt(),
                s.getUpdatedBy(),
                s.getVersion());
    }
}
