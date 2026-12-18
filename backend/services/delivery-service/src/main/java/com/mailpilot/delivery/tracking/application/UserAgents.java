package com.mailpilot.delivery.tracking.application;

import java.util.List;
import java.util.Locale;

/**
 * What an open or click came from (T-02), read from the User-Agent: device, system, browser or email
 * program, and whether it was a machine. Good enough for reports; no outside list or service.
 */
public final class UserAgents {

    /**
     * @param device Desktop, Mobile, Tablet or Unknown
     * @param proxy an email service's image proxy (Gmail, Yahoo): a person opened it, but where and on what
     *     is not known
     * @param machine a program, not a person: link scanners, crawlers, Apple Mail Privacy Protection loading
     *     images ahead
     */
    public record Agent(String device, String os, String browser, boolean proxy, boolean machine) {}

    private static final List<String> MACHINES = List.of(
            "bot",
            "crawler",
            "spider",
            "slurp",
            "scanner",
            "preview",
            "barracuda",
            "proofpoint",
            "mimecast",
            "safelinks",
            "symantec",
            "trendmicro",
            "forcepoint",
            "cisco",
            "headless",
            "phantomjs",
            "python",
            "curl",
            "wget",
            "java/",
            "okhttp",
            "go-http",
            "apache-httpclient",
            "libwww",
            "httpclient",
            "node-fetch",
            "axios");

    private UserAgents() {}

    public static Agent parse(String ua) {
        if (ua == null || ua.isBlank()) {
            return new Agent("Unknown", null, null, false, true);
        }
        String u = ua.toLowerCase(Locale.ROOT);
        if (u.contains("googleimageproxy") || u.contains("ggpht.com")) {
            return new Agent("Unknown", null, "Gmail", true, false);
        }
        if (u.contains("yahoomailproxy")) {
            return new Agent("Unknown", null, "Yahoo Mail", true, false);
        }
        for (String m : MACHINES) {
            if (u.contains(m)) {
                return new Agent("Unknown", null, null, false, true);
            }
        }
        // Apple Mail Privacy Protection loads images with a bare or WebKit-only agent, without a browser
        // name: not a person opening it
        if (u.equals("mozilla/5.0") || (u.contains("applewebkit") && u.endsWith("(khtml, like gecko)"))) {
            return new Agent("Unknown", "Apple", "Apple Mail", true, true);
        }
        return new Agent(device(u), os(u), browser(u), false, false);
    }

    private static String device(String u) {
        if (u.contains("ipad") || (u.contains("android") && !u.contains("mobile")) || u.contains("tablet")) {
            return "Tablet";
        }
        if (u.contains("mobi") || u.contains("iphone") || u.contains("android")) {
            return "Mobile";
        }
        if (u.contains("windows")
                || u.contains("macintosh")
                || u.contains("x11")
                || u.contains("linux")
                || u.contains("cros")) {
            return "Desktop";
        }
        return "Unknown";
    }

    private static String os(String u) {
        if (u.contains("iphone") || u.contains("ipad") || u.contains("ipod")) {
            return "iOS";
        }
        if (u.contains("android")) {
            return "Android";
        }
        if (u.contains("windows")) {
            return "Windows";
        }
        if (u.contains("mac os x") || u.contains("macintosh")) {
            return "macOS";
        }
        if (u.contains("cros")) {
            return "ChromeOS";
        }
        if (u.contains("linux")) {
            return "Linux";
        }
        return null;
    }

    private static String browser(String u) {
        if (u.contains("outlook") || u.contains("microsoft office")) {
            return "Outlook";
        }
        if (u.contains("thunderbird")) {
            return "Thunderbird";
        }
        if (u.contains("edg/") || u.contains("edga/") || u.contains("edgios/")) {
            return "Edge";
        }
        if (u.contains("opr/") || u.contains("opera")) {
            return "Opera";
        }
        if (u.contains("samsungbrowser")) {
            return "Samsung Internet";
        }
        if (u.contains("firefox/") || u.contains("fxios/")) {
            return "Firefox";
        }
        if (u.contains("chrome/") || u.contains("crios/")) {
            return "Chrome";
        }
        if (u.contains("safari/")) {
            return "Safari";
        }
        if (u.contains("applewebkit") && (u.contains("iphone") || u.contains("ipad") || u.contains("mac os x"))) {
            return "Apple Mail";
        }
        return null;
    }
}
