package com.mailpilot.platform.tenant.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.tenant.application.CompanySettingsService;
import com.mailpilot.platform.tenant.application.CompanySettingsService.CompanySettings;
import com.mailpilot.platform.tenant.application.CompanySettingsService.SettingsInput;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's company settings (module 2.3). */
@RestController
@RequestMapping("/api/v1/platform/company-settings")
public class CompanySettingsController {

    private final CompanySettingsService settings;

    public CompanySettingsController(CompanySettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    @RequiresPermission("settings.view")
    public ApiResponse<CompanySettings> get() {
        return ApiResponse.of(settings.get());
    }

    @PutMapping
    @RequiresPermission("settings.manage")
    public ApiResponse<CompanySettings> update(@RequestBody SettingsInput request) {
        return ApiResponse.of(settings.update(request));
    }
}
