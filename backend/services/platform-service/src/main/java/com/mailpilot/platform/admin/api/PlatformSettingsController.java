package com.mailpilot.platform.admin.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.admin.application.PlatformSettingsService;
import com.mailpilot.platform.admin.application.PlatformSettingsService.Settings;
import com.mailpilot.platform.admin.application.PlatformSettingsService.SettingsInput;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform console: global settings (module 1.5). */
@RestController
@RequestMapping("/api/v1/platform/admin/settings")
public class PlatformSettingsController {

    private final PlatformSettingsService settings;

    public PlatformSettingsController(PlatformSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    @RequiresPermission("platform.tenant.view")
    public ApiResponse<Settings> get() {
        return ApiResponse.of(settings.get());
    }

    @PutMapping
    @RequiresPermission("platform.config.manage")
    public ApiResponse<Settings> update(@RequestBody SettingsInput request) {
        return ApiResponse.of(settings.update(request));
    }
}
