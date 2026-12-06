package com.mailpilot.identity.web;

import com.mailpilot.identity.config.IdentityProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Server-rendered sign-in page (reference flow; plan 9.1). */
@Controller
public class LoginController {

    private final IdentityProperties properties;

    public LoginController(IdentityProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/login")
    public String login(Model model, HttpServletResponse response) {
        // The page carries a CSRF token and may show a sign-in error: never cache it, never leak its URL.
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        model.addAttribute("lockoutAttempts", properties.lockout().maxAttempts());
        model.addAttribute("lockoutMinutes", properties.lockout().duration().toMinutes());
        model.addAttribute("webOrigin", properties.webOrigin());
        return "login";
    }
}
