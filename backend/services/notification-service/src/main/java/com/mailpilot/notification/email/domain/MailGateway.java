package com.mailpilot.notification.email.domain;

/** Hands one email to a mail transport; throws when it was not accepted (the sender retries). */
public interface MailGateway {

    void send(OutgoingEmail email) throws Exception;
}
