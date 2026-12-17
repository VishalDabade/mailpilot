package com.mailpilot.identity;

import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * A browser for MockMvc: keeps the cookies the service sets (the Spring Session cookie), because
 * sessions live in PostgreSQL and are found by cookie, not by MockMvc's in-memory session.
 */
final class TestBrowser {

    private final MockMvc mvc;
    private final Map<String, Cookie> cookies = new LinkedHashMap<>();

    TestBrowser(MockMvc mvc) {
        this.mvc = mvc;
    }

    MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
        if (!cookies.isEmpty()) {
            request.cookie(cookies.values().toArray(Cookie[]::new));
        }
        MvcResult result = mvc.perform(request).andReturn();
        for (Cookie c : result.getResponse().getCookies()) {
            if (c.getMaxAge() == 0 || c.getValue() == null || c.getValue().isEmpty()) {
                cookies.remove(c.getName());
            } else {
                cookies.put(c.getName(), c);
            }
        }
        return result;
    }

    boolean hasSession() {
        return cookies.containsKey(IdentityIntegrationTest.SESSION_COOKIE);
    }
}
