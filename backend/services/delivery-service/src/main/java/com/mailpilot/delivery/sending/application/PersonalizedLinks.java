package com.mailpilot.delivery.sending.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.delivery.sending.application.SendingEvents.Recipient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;

/**
 * A tracked link's address for one recipient (T-02): its {@code {{variables}}} filled in from the contact's
 * details kept with their email, URL-encoded.
 */
public final class PersonalizedLinks {

    private static final ObjectMapper JSON = new ObjectMapper();

    private PersonalizedLinks() {}

    public static String fill(String url, String recipientJson) {
        if (url == null || !url.contains("{{")) {
            return url;
        }
        Recipient c;
        try {
            c = JSON.readValue(recipientJson, Recipient.class);
        } catch (Exception e) {
            c = null;
        }
        Matcher m = Personalizer.VARIABLE.matcher(url);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = c == null || key.equals(Personalizer.UNSUBSCRIBE) ? "" : Personalizer.value(c, key);
            if (value.isEmpty() && m.group(2) != null) {
                value = m.group(2);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(URLEncoder.encode(value, StandardCharsets.UTF_8)));
        }
        m.appendTail(out);
        return out.toString();
    }
}
