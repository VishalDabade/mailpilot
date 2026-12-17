package com.mailpilot.platform.notification.api;

import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.platform.notification.application.NotificationService;
import com.mailpilot.platform.notification.application.NotificationViews.NotificationPage;
import com.mailpilot.platform.notification.application.NotificationViews.NotificationView;
import com.mailpilot.platform.notification.application.NotificationViews.PreferenceChoice;
import com.mailpilot.platform.notification.application.NotificationViews.PreferenceView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person's own notifications and choices (F-06). No permission needed: everyone has
 * their own, and nobody reaches anyone else's.
 */
@RestController
@RequestMapping("/api/v1/platform/me")
@Validated
@Tag(name = "Notifications", description = "Your notifications and which ones you get")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    private static UUID me() {
        return MailPilotSecurity.currentUser().orElseThrow().userId();
    }

    @GetMapping("/notifications")
    @Operation(summary = "Your notifications, newest first; pass nextBefore as before for the next page")
    public ApiResponse<NotificationPage> list(
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.of(notifications.page(me(), before, unreadOnly, size));
    }

    @GetMapping("/notifications/unread-count")
    @Operation(summary = "How many of your notifications are unread (the bell's number)")
    public ApiResponse<Map<String, Long>> unreadCount() {
        return ApiResponse.of(Map.of("count", notifications.unreadCount(me())));
    }

    @PostMapping("/notifications/{id}/read")
    @Operation(summary = "Mark one of your notifications as read")
    public ApiResponse<NotificationView> read(@PathVariable UUID id) {
        return ApiResponse.of(notifications.markRead(me(), id));
    }

    @PostMapping("/notifications/read-all")
    @Operation(summary = "Mark all your notifications as read")
    public ApiResponse<Map<String, Integer>> readAll() {
        return ApiResponse.of(Map.of("updated", notifications.markAllRead(me())));
    }

    @GetMapping("/notification-preferences")
    @Operation(summary = "Every kind of notification, with whether you get it in the app and by email")
    public ApiResponse<List<PreferenceView>> preferences() {
        return ApiResponse.of(notifications.preferences(me()));
    }

    public record ChoiceRequest(@NotBlank @Size(max = 60) String kind, boolean inApp, boolean email) {}

    public record PreferencesRequest(@NotNull @Size(max = 200) List<@Valid ChoiceRequest> preferences) {}

    @PutMapping("/notification-preferences")
    @Operation(summary = "Change your choices; kinds not listed keep theirs. Security notices stay on")
    public ApiResponse<List<PreferenceView>> choose(@Valid @RequestBody PreferencesRequest r) {
        return ApiResponse.of(notifications.choose(
                me(),
                r.preferences().stream()
                        .map(c -> new PreferenceChoice(c.kind(), c.inApp(), c.email()))
                        .toList()));
    }
}
