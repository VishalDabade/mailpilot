package com.mailpilot.platform.settings.application;

import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.ConflictException;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import com.mailpilot.platform.settings.application.SettingsViews.PreferencesView;
import com.mailpilot.platform.settings.domain.CompanySettings;
import com.mailpilot.platform.settings.domain.UserPreference;
import com.mailpilot.platform.settings.domain.UserPreferenceRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A person's own time zone, language, date and time format; each left empty follows the company. */
@Service
public class PreferenceService {

    private final UserPreferenceRepository preferences;
    private final CompanySettingsService company;
    private final Clock clock;

    public PreferenceService(UserPreferenceRepository preferences, CompanySettingsService company, Clock clock) {
        this.preferences = preferences;
        this.company = company;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PreferencesView of(UUID userId) {
        return view(preferences.findById(userId).orElse(null));
    }

    /** @param expectedVersion the version from the last GET; 0 before the first save */
    @Transactional
    public PreferencesView choose(UUID userId, long expectedVersion, Display own) {
        Display choice = own == null
                ? new Display(null, null, null, null)
                : new Display(
                        SettingsValidation.blankToNull(own.timeZone()),
                        SettingsValidation.blankToNull(own.language()),
                        SettingsValidation.blankToNull(own.dateFormat()),
                        SettingsValidation.blankToNull(own.timeFormat()));
        SettingsValidation check = new SettingsValidation();
        check.display("", choice, true);
        check.throwIfAny();

        UserPreference p = preferences.findById(userId).orElseGet(() -> new UserPreference(userId));
        if (p.getVersion() != expectedVersion) {
            throw new ConflictException(
                    ErrorCodes.VERSION_CONFLICT, "Your preferences were changed elsewhere; reload and try again");
        }
        p.choose(
                new CompanySettings.Display(
                        choice.timeZone(), choice.language(), choice.dateFormat(), choice.timeFormat()),
                now());
        UserPreference saved = preferences.saveAndFlush(p);
        return view(saved);
    }

    private PreferencesView view(UserPreference p) {
        CompanySettings settings = company.current();
        CompanySettings.Display companyDisplay = settings.getDisplay();
        CompanySettings.Display own = p == null ? new CompanySettings.Display(null, null, null, null) : p.getOwn();
        CompanySettings.Display effective = p == null ? companyDisplay : p.over(companyDisplay);
        return new PreferencesView(
                display(own),
                display(companyDisplay),
                display(effective),
                settings.getName(),
                p == null ? 0 : p.getVersion());
    }

    private static Display display(CompanySettings.Display d) {
        return new Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
