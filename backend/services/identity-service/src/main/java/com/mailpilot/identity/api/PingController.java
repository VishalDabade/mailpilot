package com.mailpilot.identity.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import java.time.Clock;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Proves the whole chain works: gateway → token → permission → service → standard envelope (F-01). */
@RestController
@RequestMapping("/api/v1/identity/ping")
public class PingController {

    private final Clock clock;

    public PingController(Clock clock) {
        this.clock = clock;
    }

    public record Ping(String service, Instant time) {}

    @GetMapping
    @RequiresPermission("system.monitoring.view")
    public ApiResponse<Ping> ping() {
        return ApiResponse.of(new Ping("identity-service", Instant.now(clock)));
    }
}
