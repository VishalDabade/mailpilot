package com.mailpilot.delivery.sender.application;

/** The SPF {@code include:} that lets a known email provider send for a domain, by its SMTP host. */
final class SpfIncludes {

    private SpfIncludes() {}

    /** Null when the provider is not known (the person adds its include themselves) or needs none. */
    static String forHost(String host) {
        ProviderGuides.Guide g = ProviderGuides.forHost(host);
        return g == null ? null : g.spfInclude();
    }
}
