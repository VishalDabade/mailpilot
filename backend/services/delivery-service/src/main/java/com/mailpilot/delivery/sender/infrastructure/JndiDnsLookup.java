package com.mailpilot.delivery.sender.infrastructure;

import com.mailpilot.delivery.sender.application.DnsLookup;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.naming.Context;
import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DNS through the JDK's own DNS client (no extra library). {@code mailpilot.delivery.dns.servers} names the
 * servers to ask (for example 1.1.1.1 8.8.8.8); empty asks the computer's own.
 */
@Component
class JndiDnsLookup implements DnsLookup {

    private static final Pattern QUOTED = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final String providerUrl;
    private final Duration timeout;

    JndiDnsLookup(
            @Value("${mailpilot.delivery.dns.servers:}") String servers,
            @Value("${mailpilot.delivery.dns.timeout:3s}") Duration timeout) {
        StringBuilder url = new StringBuilder();
        for (String s : servers.trim().split("[\\s,]+")) {
            if (!s.isBlank()) {
                url.append(url.isEmpty() ? "" : " ").append("dns://").append(s.trim());
            }
        }
        this.providerUrl = url.isEmpty() ? "dns:" : url.toString();
        this.timeout = timeout;
    }

    @Override
    public List<String> txt(String name) {
        return lookUp(name, "TXT").stream().map(JndiDnsLookup::joined).toList();
    }

    @Override
    public List<String> cname(String name) {
        return lookUp(name, "CNAME");
    }

    private List<String> lookUp(String name, String type) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put(Context.PROVIDER_URL, providerUrl);
        env.put("com.sun.jndi.dns.timeout.initial", String.valueOf(timeout.toMillis()));
        env.put("com.sun.jndi.dns.timeout.retries", "2");
        DirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            Attributes attrs = ctx.getAttributes(name, new String[] {type});
            Attribute txt = attrs.get(type);
            List<String> out = new ArrayList<>();
            if (txt == null) {
                return out;
            }
            NamingEnumeration<?> values = txt.getAll();
            while (values.hasMore()) {
                out.add(String.valueOf(values.next()));
            }
            return out;
        } catch (NameNotFoundException e) {
            return List.of();
        } catch (NamingException e) {
            throw new DnsFailure(e.getExplanation() == null ? e.getClass().getSimpleName() : e.getExplanation(), e);
        } finally {
            if (ctx != null) {
                try {
                    ctx.close();
                } catch (NamingException ignored) {
                    // nothing to do
                }
            }
        }
    }

    /** {@code "v=DKIM1; p=abc" "def"} → {@code v=DKIM1; p=abcdef}; unquoted values stay as they are. */
    static String joined(String raw) {
        String r = raw.trim();
        if (!r.startsWith("\"")) {
            return r;
        }
        StringBuilder sb = new StringBuilder();
        Matcher m = QUOTED.matcher(r);
        while (m.find()) {
            sb.append(m.group(1).replace("\\\"", "\"").replace("\\\\", "\\"));
        }
        return sb.toString();
    }
}
