package com.mailpilot.identity.session.application;

/** A readable device name from a user agent, e.g. "Chrome on Windows" (same rules as the web app). */
final class DeviceNames {

    private DeviceNames() {}

    static String of(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Unknown device";
        }
        String browser = userAgent.contains("Edg/")
                ? "Edge"
                : userAgent.contains("OPR/")
                        ? "Opera"
                        : userAgent.contains("Firefox/")
                                ? "Firefox"
                                : userAgent.contains("Chrome/")
                                        ? "Chrome"
                                        : userAgent.contains("Safari/") ? "Safari" : "Browser";
        String os = userAgent.contains("Windows")
                ? "Windows"
                : userAgent.contains("Android")
                        ? "Android"
                        : userAgent.contains("iPhone") || userAgent.contains("iPad")
                                ? "iOS"
                                : userAgent.contains("Mac OS X")
                                        ? "macOS"
                                        : userAgent.contains("Linux") ? "Linux" : "unknown system";
        return browser + " on " + os;
    }
}
