package com.mailpilot.identity.account.api;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

/**
 * The MailPilot sign-in page (server-rendered, like the set-password page, so passwords never pass through
 * the web app or the gateway). It replaces Spring Security's generated page; the form contract is the
 * same: {@code POST /login} with {@code username} (the email) and {@code password}, CSRF-protected,
 * failures back to {@code /login?error} (LoginConfig).
 */
@Controller
public class LoginPageController {

    @GetMapping("/login")
    public ModelAndView login(HttpServletResponse response) {
        response.setHeader("Cache-Control", CacheControl.noStore().getHeaderValue());
        response.setHeader("Referrer-Policy", "no-referrer");
        return new ModelAndView("login");
    }
}
