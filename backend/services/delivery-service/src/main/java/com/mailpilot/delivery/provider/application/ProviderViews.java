package com.mailpilot.delivery.provider.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the provider APIs return (never entities, never passwords). */
public final class ProviderViews {

    private ProviderViews() {}

    /**
     * @param hasPassword a password is saved (it is never shown)
     * @param lastTestOk null: not tested since its settings last changed
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record ProviderView(
            UUID id,
            String name,
            String kind,
            String host,
            int port,
            String security,
            String region,
            String username,
            boolean hasPassword,
            Integer perSecond,
            Integer perHour,
            Integer perDay,
            boolean enabled,
            boolean isDefault,
            Instant lastTestAt,
            Boolean lastTestOk,
            String lastTestMessage,
            long version) {}

    public record TestResult(boolean ok, String message, Instant testedAt) {}

    /**
     * What someone typed for a provider. {@code password}: null or empty keeps the saved one (when editing);
     * {@code clearPassword} removes it.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record ProviderInput(
            String name,
            String kind,
            String host,
            Integer port,
            String security,
            String region,
            String username,
            String password,
            boolean clearPassword,
            Integer perSecond,
            Integer perHour,
            Integer perDay) {}

    /**
     * A test email: through a provider (null: the default) to at most five addresses. From a sender, or from
     * a typed address when {@code senderId} is null and {@code fromEmail} is given; with neither, from the
     * default sender.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record TestEmailInput(
            UUID providerId,
            UUID senderId,
            String fromEmail,
            String fromName,
            String replyTo,
            List<String> to,
            String subject,
            String html) {}

    public record TestEmailSent(UUID id, String providerName, List<String> to) {}
}
