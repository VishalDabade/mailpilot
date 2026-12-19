package com.mailpilot.campaign.campaign.api;

import com.mailpilot.campaign.campaign.application.CampaignOverview;
import com.mailpilot.campaign.campaign.application.CampaignOverview.Overview;
import com.mailpilot.campaign.campaign.application.CampaignService;
import com.mailpilot.campaign.campaign.application.CampaignViews.AudienceView;
import com.mailpilot.campaign.campaign.application.CampaignViews.CampaignView;
import com.mailpilot.campaign.campaign.application.CampaignViews.Changes;
import com.mailpilot.campaign.campaign.application.CampaignViews.Content;
import com.mailpilot.campaign.campaign.application.CampaignViews.From;
import com.mailpilot.campaign.campaign.application.CampaignViews.Recipients;
import com.mailpilot.campaign.campaign.application.CampaignViews.SendTime;
import com.mailpilot.campaign.campaign.application.CampaignViews.Setup;
import com.mailpilot.campaign.campaign.application.CampaignViews.Subject;
import com.mailpilot.campaign.campaign.application.CampaignViews.Tracking;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.common.web.query.PageQuery;
import com.mailpilot.common.web.query.QuerySpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Campaigns (D-03): drafts built section by section. Sending comes with D-04, scheduling with D-06. */
@RestController
@RequestMapping("/api/v1/campaigns")
@Validated
@Tag(name = "Campaigns", description = "One email to lists, groups and segments")
public class CampaignController {

    private final CampaignService campaigns;
    private final CampaignOverview overview;

    public CampaignController(CampaignService campaigns, CampaignOverview overview) {
        this.campaigns = campaigns;
        this.overview = overview;
    }

    @GetMapping("/overview")
    @RequiresPermission(CampaignService.VIEW)
    @Operation(
            summary = "For the dashboard (T-04): campaigns in each status, the next scheduled ones, the latest"
                    + " drafts and failed ones, and recent sending activity (archived ones left out)")
    public ApiResponse<Overview> overview() {
        return ApiResponse.of(overview.overview());
    }

    @GetMapping
    @RequiresPermission(CampaignService.VIEW)
    @Operation(
            summary = "Campaigns, last changed first by default; q searches name and subject; filters"
                    + " status:eq:DRAFT|…|ARCHIVED (archived ones only with ARCHIVED) and owner:eq:me")
    public ApiResponse<List<CampaignView>> list(
            @QuerySpec(
                            sortable = {"updatedAt", "createdAt", "name", "scheduledAt"},
                            filterable = {"status", "owner"},
                            defaultSort = "updatedAt,desc",
                            searchable = true)
                    PageQuery query) {
        return ApiResponse.page(campaigns.list(query));
    }

    @GetMapping("/{id}")
    @RequiresPermission(CampaignService.VIEW)
    @Operation(summary = "One campaign")
    public ApiResponse<CampaignView> get(@PathVariable UUID id) {
        return ApiResponse.of(campaigns.get(id));
    }

    public record CreateRequest(@Size(max = 300) String name) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("campaign.campaign.create")
    @Operation(summary = "Start a draft")
    public ApiResponse<CampaignView> create(@Valid @RequestBody CreateRequest r) {
        return ApiResponse.of(campaigns.create(r.name()));
    }

    public record AudienceRequest(
            @Size(max = 20) List<UUID> lists,
            @Size(max = 20) List<UUID> groups,
            @Size(max = 20) List<UUID> segments,
            @Size(max = 20) List<UUID> excludeLists,
            @Size(max = 20) List<UUID> excludeGroups,
            @Size(max = 20) List<UUID> excludeSegments) {}

    public record SetupRequest(@Size(max = 300) String name, @Size(max = 2000) String description) {}

    public record RecipientsRequest(
            @Valid AudienceRequest audience, Integer estimate, @Size(max = 500) String summary) {}

    public record FromRequest(
            UUID senderId,
            @Size(max = 200) String name,
            @Size(max = 400) String email,
            @Size(max = 400) String replyTo) {}

    public record SubjectRequest(@Size(max = 500) String subject, @Size(max = 500) String previewText) {}

    public record SendTimeRequest(@NotNull String mode, Instant scheduledAt, @Size(max = 64) String timeZone) {}

    public record ContentRequest(UUID contentId) {}

    public record TrackingRequest(Boolean opens, Boolean clicks) {}

    /** The sections to change; leave a section out to keep it. */
    public record UpdateRequest(
            @NotNull @PositiveOrZero Long version,
            @Valid SetupRequest setup,
            @Valid RecipientsRequest recipients,
            @Valid FromRequest from,
            @Valid SubjectRequest subject,
            @Valid SendTimeRequest sendTime,
            ContentRequest content,
            TrackingRequest tracking) {

        Changes changes() {
            return new Changes(
                    setup == null ? null : new Setup(setup.name(), setup.description()),
                    recipients == null
                            ? null
                            : new Recipients(
                                    audience(recipients.audience()), recipients.estimate(), recipients.summary()),
                    from == null ? null : new From(from.senderId(), from.name(), from.email(), from.replyTo()),
                    subject == null ? null : new Subject(subject.subject(), subject.previewText()),
                    sendTime == null
                            ? null
                            : new SendTime(sendTime.mode(), sendTime.scheduledAt(), sendTime.timeZone()),
                    content == null ? null : new Content(content.contentId()),
                    tracking == null ? null : new Tracking(tracking.opens(), tracking.clicks()));
        }

        private static AudienceView audience(AudienceRequest a) {
            return a == null
                    ? null
                    : new AudienceView(
                            a.lists(),
                            a.groups(),
                            a.segments(),
                            a.excludeLists(),
                            a.excludeGroups(),
                            a.excludeSegments());
        }
    }

    @PutMapping("/{id}")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Change sections of a draft: setup, recipients, from, subject, sendTime, content, tracking")
    public ApiResponse<CampaignView> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r) {
        return ApiResponse.of(campaigns.update(id, r.version(), r.changes()));
    }

    public record SendRequest(@NotNull @PositiveOrZero Long version) {}

    @PostMapping("/{id}/send")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Send a finished draft now; it becomes Processing, then Sending and Sent")
    public ApiResponse<CampaignView> send(@PathVariable UUID id, @Valid @RequestBody SendRequest r) {
        return ApiResponse.of(campaigns.send(id, r.version()));
    }

    @PostMapping("/{id}/schedule")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Schedule a finished draft for its Send time; it goes out by itself then")
    public ApiResponse<CampaignView> schedule(@PathVariable UUID id, @Valid @RequestBody SendRequest r) {
        return ApiResponse.of(campaigns.schedule(id, r.version()));
    }

    public record RescheduleRequest(
            @NotNull @PositiveOrZero Long version,
            @NotNull Instant scheduledAt,
            @NotNull @Size(max = 64) String timeZone) {}

    @PutMapping("/{id}/schedule")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Give a scheduled campaign a new time")
    public ApiResponse<CampaignView> reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest r) {
        return ApiResponse.of(campaigns.reschedule(id, r.version(), r.scheduledAt(), r.timeZone()));
    }

    @DeleteMapping("/{id}/schedule")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Take a campaign off the schedule; it is a draft again")
    public ApiResponse<CampaignView> unschedule(@PathVariable UUID id, @RequestParam long version) {
        return ApiResponse.of(campaigns.unschedule(id, version));
    }

    @PostMapping("/{id}/pause")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Pause sending; emails not sent yet wait")
    public ApiResponse<CampaignView> pause(@PathVariable UUID id) {
        return ApiResponse.of(campaigns.pause(id));
    }

    @PostMapping("/{id}/resume")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Go on sending a paused campaign")
    public ApiResponse<CampaignView> resume(@PathVariable UUID id) {
        return ApiResponse.of(campaigns.resume(id));
    }

    @PostMapping("/{id}/cancel")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Stop sending for good; emails not sent yet are not sent")
    public ApiResponse<CampaignView> cancel(@PathVariable UUID id) {
        return ApiResponse.of(campaigns.cancel(id));
    }

    /** {@code contentId}: the copy of the campaign's email the caller made in content-service, if any. */
    public record CopyRequest(UUID contentId) {}

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission("campaign.campaign.create")
    @Operation(summary = "Duplicate a campaign as a new draft")
    public ApiResponse<CampaignView> copy(@PathVariable UUID id, @RequestBody(required = false) CopyRequest r) {
        return ApiResponse.of(campaigns.copy(id, r == null ? null : r.contentId()));
    }

    public record ArchiveRequest(@NotNull Boolean archived) {}

    @PutMapping("/{id}/archived")
    @RequiresPermission(CampaignService.UPDATE)
    @Operation(summary = "Archive a campaign (kept out of the list), or restore it")
    public ApiResponse<CampaignView> archive(@PathVariable UUID id, @Valid @RequestBody ArchiveRequest r) {
        return ApiResponse.of(campaigns.archive(id, r.archived()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(CampaignService.DELETE)
    @Operation(summary = "Delete a draft for good")
    public void delete(@PathVariable UUID id) {
        campaigns.delete(id);
    }
}
