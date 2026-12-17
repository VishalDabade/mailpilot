package com.mailpilot.identity.account.api;

import com.mailpilot.common.security.MailPilotPrincipal;
import com.mailpilot.common.security.MailPilotSecurity;
import com.mailpilot.identity.account.application.AccessViews.Caller;
import java.util.UUID;

/** The signed-in caller of an API (the JWT chain always has one on these endpoints). */
final class Callers {

    private Callers() {}

    static Caller current() {
        MailPilotPrincipal me = MailPilotSecurity.currentUser().orElseThrow();
        return new Caller(me.userId(), me.roles());
    }

    static UUID userId() {
        return MailPilotSecurity.currentUser().orElseThrow().userId();
    }
}
