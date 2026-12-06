package com.mailpilot.notification.email.domain;

/** A rendered platform email ready for a {@link MailGateway}. */
public record OutgoingEmail(String to, String subject, String text, String html) {}
