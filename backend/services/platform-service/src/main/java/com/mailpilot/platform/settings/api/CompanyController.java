package com.mailpilot.platform.settings.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.settings.application.CompanySettingsService;
import com.mailpilot.platform.settings.application.CompanySettingsService.CompanyInput;
import com.mailpilot.platform.settings.application.SettingsViews.Address;
import com.mailpilot.platform.settings.application.SettingsViews.CompanyView;
import com.mailpilot.platform.settings.application.SettingsViews.Display;
import com.mailpilot.platform.settings.application.SettingsViews.Logo;
import com.mailpilot.platform.settings.application.SettingsViews.OptionsView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The company profile, its display defaults and its logo. */
@RestController
@RequestMapping("/api/v1/platform")
@Tag(name = "Company", description = "Company profile and display defaults")
public class CompanyController {

    private final CompanySettingsService company;

    public CompanyController(CompanySettingsService company) {
        this.company = company;
    }

    @GetMapping("/company")
    @RequiresPermission("settings.company.view")
    @Operation(summary = "The company profile and display defaults, with version")
    public ApiResponse<CompanyView> get() {
        return ApiResponse.of(company.get());
    }

    public record AddressRequest(
            @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 100) String city,
            @Size(max = 100) String region,
            @Size(max = 20) String postalCode,
            @Size(max = 2) String country) {}

    public record DisplayRequest(
            @NotBlank String timeZone,
            @NotBlank String language,
            @NotBlank String dateFormat,
            @NotBlank String timeFormat) {}

    public record CompanyRequest(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 300) String website,
            @Size(max = 40) String industry,
            @Valid AddressRequest address,
            @NotNull @Valid DisplayRequest display) {}

    @PutMapping("/company")
    @RequiresPermission("settings.company.update")
    @Operation(summary = "Change the profile and display defaults; people without own choices follow within minutes")
    public ApiResponse<CompanyView> update(@Valid @RequestBody CompanyRequest r) {
        AddressRequest a = r.address() == null ? new AddressRequest(null, null, null, null, null, null) : r.address();
        DisplayRequest d = r.display();
        return ApiResponse.of(company.update(
                r.version(),
                new CompanyInput(
                        r.name(),
                        r.website(),
                        r.industry(),
                        new Address(a.line1(), a.line2(), a.city(), a.region(), a.postalCode(), a.country()),
                        new Display(d.timeZone(), d.language(), d.dateFormat(), d.timeFormat()))));
    }

    @PutMapping(value = "/company/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission("settings.company.update")
    @Operation(summary = "Replace the logo: PNG, JPEG or WebP, at most 1 MB")
    public ApiResponse<CompanyView> uploadLogo(@RequestParam("file") MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            return ApiResponse.of(company.replaceLogo(file.getOriginalFilename(), in));
        }
    }

    @DeleteMapping("/company/logo")
    @RequiresPermission("settings.company.update")
    @Operation(summary = "Remove the logo")
    public ApiResponse<CompanyView> removeLogo() {
        return ApiResponse.of(company.removeLogo());
    }

    /** Every signed-in person sees the logo (app header, later emails). */
    @GetMapping("/company/logo")
    @Operation(summary = "The logo image")
    public ResponseEntity<byte[]> logo() {
        Logo logo = company.logo();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(logo.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(logo.content());
    }

    /** Every signed-in person: their own preferences use the same lists. */
    @GetMapping("/settings/options")
    @Operation(summary = "Accepted values: languages, date and time formats, industries, countries, time zones")
    public ApiResponse<OptionsView> options() {
        return ApiResponse.of(company.options());
    }
}
