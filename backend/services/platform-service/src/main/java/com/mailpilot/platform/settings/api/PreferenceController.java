package com.mailpilot.platform.settings.api;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.settings.application.PreferenceService;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import com.mailpilot.platform.settings.application.SettingsViews.PreferencesView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's own display preferences. No permission needed: everyone has their own. */
@RestController
@RequestMapping("/api/v1/platform/me/preferences")
@Tag(name = "My preferences", description = "Time zone, language, date and time format of the signed-in person")
public class PreferenceController {

    private final PreferenceService preferences;

    public PreferenceController(PreferenceService preferences) {
        this.preferences = preferences;
    }

    @GetMapping
    @Operation(summary = "My choices, the company defaults and what applies to me")
    public ApiResponse<PreferencesView> get() {
        return ApiResponse.of(preferences.of(me()));
    }

    /** Each value may be null: then the company default applies. */
    public record PreferencesRequest(
            @NotNull @PositiveOrZero Long version,
            String timeZone,
            String language,
            String dateFormat,
            String timeFormat) {}

    @PutMapping
    @Operation(summary = "Set my choices; leave one empty to follow the company")
    public ApiResponse<PreferencesView> update(@Valid @RequestBody PreferencesRequest r) {
        return ApiResponse.of(preferences.choose(
                me(), r.version(), new Display(r.timeZone(), r.language(), r.dateFormat(), r.timeFormat())));
    }

    private static UUID me() {
        return MailPilotSecurity.currentUser().orElseThrow().userId();
    }
}
