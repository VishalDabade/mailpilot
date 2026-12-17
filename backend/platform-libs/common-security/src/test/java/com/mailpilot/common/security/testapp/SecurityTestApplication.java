package com.mailpilot.common.security.testapp;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.security.web.AccessDeniedRecorder;
import com.mailpilot.common.web.ApiResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
public class SecurityTestApplication {

    /** Keeps refused requests in memory so tests can check the access log hook. */
    static final List<AccessDeniedRecorder.AccessDenial> DENIALS = new CopyOnWriteArrayList<>();

    @Bean
    AccessDeniedRecorder testAccessDeniedRecorder() {
        return DENIALS::add;
    }

    @RestController
    static class SecuredController {

        @GetMapping("/api/v1/secure/me")
        ApiResponse<Map<String, String>> me() {
            var user = MailPilotSecurity.currentUser().orElseThrow();
            return ApiResponse.of(Map.of(
                    "user", user.userId().toString(),
                    "email", String.valueOf(user.email()),
                    "actor", ActorContext.current().map(Object::toString).orElse("none"),
                    "ownOnly", String.valueOf(user.ownRecordsOnly("campaign.campaign.view"))));
        }

        @RequiresPermission("audience.contact.view")
        @GetMapping("/api/v1/secure/contacts")
        ApiResponse<String> contacts() {
            return ApiResponse.of("contact list");
        }

        @RequiresPermission({"campaign.campaign.send", "campaign.campaign.schedule"})
        @GetMapping("/api/v1/secure/campaign-send")
        ApiResponse<String> send() {
            return ApiResponse.of("send");
        }

        @GetMapping("/api/public/ping")
        ApiResponse<String> ping() {
            return ApiResponse.of("pong");
        }
    }

    @RequiresPermission("system.config.configure")
    @RestController
    static class SystemController {

        @GetMapping("/api/v1/system-secure/config")
        ApiResponse<String> config() {
            return ApiResponse.of("config");
        }
    }
}
