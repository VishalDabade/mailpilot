package com.mailpilot.platform.tenant.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.tenant.application.OrganizationService;
import com.mailpilot.platform.tenant.application.OrganizationService.OrganizationView;
import com.mailpilot.platform.tenant.application.OrganizationService.UpdateOrganization;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Module 2.1 organisation profile. */
@RestController
@RequestMapping("/api/v1/platform/organization")
public class OrganizationController {

    private final OrganizationService organizations;

    public OrganizationController(OrganizationService organizations) {
        this.organizations = organizations;
    }

    @GetMapping
    @RequiresPermission("org.view")
    public ApiResponse<OrganizationView> get() {
        return ApiResponse.of(organizations.get());
    }

    @PatchMapping
    @RequiresPermission("org.manage")
    public ApiResponse<OrganizationView> update(@Valid @RequestBody OrganizationRequest request) {
        return ApiResponse.of(organizations.update(new UpdateOrganization(
                request.displayName().strip(),
                blankToNull(request.legalName()),
                blankToNull(request.industry()),
                blankToNull(request.website()),
                blankToNull(request.taxId()))));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record OrganizationRequest(
            @NotBlank(message = "Enter the organisation name.")
                    @Size(max = 160, message = "Use at most 160 characters.")
                    String displayName,
            @Size(max = 200, message = "Use at most 200 characters.") String legalName,
            @Size(max = 80, message = "Use at most 80 characters.") String industry,
            @Size(max = 255, message = "Use at most 255 characters.")
                    @Pattern(
                            regexp = "^$|^https?://\\S+$",
                            message = "Enter a web address starting with http:// or https://.")
                    String website,
            @Size(max = 64, message = "Use at most 64 characters.") String taxId) {}
}
