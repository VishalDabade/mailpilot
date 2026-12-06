package com.mailpilot.hello.ping.api;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.web.ApiResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/hello")
public class PingController {

    /** Public: listed in {@code mailpilot.security.public-paths}. */
    @GetMapping("/ping")
    public ApiResponse<Map<String, String>> ping() {
        return ApiResponse.of(Map.of("status", "ok"));
    }

    /** Any signed-in caller: shows what the service sees in the token. */
    @GetMapping("/me")
    public ApiResponse<MeView> me() {
        MailPilotPrincipal me = MailPilotSecurity.currentUser();
        return ApiResponse.of(new MeView(me.userId(), me.userType().name(), me.tenantId(), me.name()));
    }

    public record MeView(UUID userId, String userType, UUID tenantId, String name) {}
}
