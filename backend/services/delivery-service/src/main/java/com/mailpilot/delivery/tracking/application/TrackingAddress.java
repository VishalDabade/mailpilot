package com.mailpilot.delivery.tracking.application;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Whether an address open and click links start at can be reached by contacts on the internet (T-05),
 * judged from the address alone: localhost, names without a dot, local names and private or loopback IP
 * addresses cannot. A public name that points at a private address is not found here.
 */
public final class TrackingAddress {

    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    private TrackingAddress() {}

    public static boolean isPublic(String url) {
        String host;
        try {
            URI uri = URI.create(url == null ? "" : url.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return false;
            }
            host = uri.getHost();
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (host == null || host.isBlank()) {
            return false;
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") || host.contains(":")) {
            return publicIp(host.replace("[", "").replace("]", ""));
        }
        if (IPV4.matcher(host).matches()) {
            return publicIp(host);
        }
        return host.contains(".")
                && !host.equals("localhost")
                && !host.endsWith(".localhost")
                && !host.endsWith(".local")
                && !host.endsWith(".internal")
                && !host.endsWith(".lan")
                && !host.endsWith(".home.arpa");
    }

    /** An IP literal (never looked up in DNS). */
    private static boolean publicIp(String literal) {
        try {
            InetAddress a = InetAddress.getByName(literal);
            return !(a.isLoopbackAddress()
                    || a.isSiteLocalAddress()
                    || a.isLinkLocalAddress()
                    || a.isAnyLocalAddress()
                    || a.isMulticastAddress()
                    || literal.startsWith("fc")
                    || literal.startsWith("fd"));
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
