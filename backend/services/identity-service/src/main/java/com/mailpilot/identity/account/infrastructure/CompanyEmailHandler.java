package com.mailpilot.identity.account.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.identity.account.application.CompanyEmail;
import org.springframework.stereotype.Component;

/** Keeps the company's email settings as platform-service sends them (Company Settings). */
@Component
class CompanyEmailHandler implements EventHandler {

    private final CompanyEmail email;

    CompanyEmailHandler(CompanyEmail email) {
        this.email = email;
    }

    @Override
    public String name() {
        return "company-email";
    }

    @Override
    public boolean handles(String eventType) {
        return CompanyEmail.CHANGED.equals(eventType);
    }

    @Override
    public void handle(EventEnvelope event) {
        email.take(event.dataAs(CompanyEmail.Changed.class));
    }
}
