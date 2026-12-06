package com.mailpilot.platform.provisioning.application;

import java.text.Normalizer;
import java.util.Locale;

/** URL-safe lower-case slug of a display name. */
final class WorkspaceSlug {

    private WorkspaceSlug() {}

    static String of(String name) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        String slug =
                ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return slug.isEmpty() ? "company" : slug;
    }
}
