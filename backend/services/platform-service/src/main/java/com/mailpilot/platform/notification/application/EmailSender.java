package com.mailpilot.platform.notification.application;

import com.mailpilot.platform.notification.application.NotificationViews.OutgoingEmail;

/** Hands an email to the mail server (SMTP in infrastructure). Throws when the server refuses it. */
public interface EmailSender {

    void send(OutgoingEmail email) throws Exception;
}
