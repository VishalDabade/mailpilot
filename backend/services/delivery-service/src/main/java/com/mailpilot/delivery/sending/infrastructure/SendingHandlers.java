package com.mailpilot.delivery.sending.infrastructure;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventHandler;
import com.mailpilot.delivery.sending.application.SendingEvents;
import com.mailpilot.delivery.sending.application.SendingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The three events that set up a send (D-04): the request, the email and the recipients. */
@Configuration
class SendingHandlers {

    @Bean
    EventHandler sendRequestedHandler(SendingService sending) {
        return new EventHandler() {
            @Override
            public String name() {
                return "sending-requested";
            }

            @Override
            public boolean handles(String type) {
                return SendingEvents.SEND_REQUESTED.equals(type);
            }

            @Override
            public void handle(EventEnvelope e) {
                sending.requested(e.dataAs(SendingEvents.SendRequested.class));
            }
        };
    }

    @Bean
    EventHandler emailReadyHandler(SendingService sending) {
        return new EventHandler() {
            @Override
            public String name() {
                return "sending-email";
            }

            @Override
            public boolean handles(String type) {
                return SendingEvents.EMAIL_READY.equals(type);
            }

            @Override
            public void handle(EventEnvelope e) {
                sending.emailReady(e.dataAs(SendingEvents.EmailReady.class));
            }
        };
    }

    @Bean
    EventHandler controlHandler(SendingService sending) {
        return new EventHandler() {
            @Override
            public String name() {
                return "sending-control";
            }

            @Override
            public boolean handles(String type) {
                return SendingEvents.CONTROL.equals(type);
            }

            @Override
            public void handle(EventEnvelope e) {
                sending.control(e.dataAs(SendingEvents.Control.class));
            }
        };
    }

    @Bean
    EventHandler recipientsHandler(SendingService sending) {
        return new EventHandler() {
            @Override
            public String name() {
                return "sending-recipients";
            }

            @Override
            public boolean handles(String type) {
                return SendingEvents.RECIPIENTS.equals(type);
            }

            @Override
            public void handle(EventEnvelope e) {
                sending.recipients(e.dataAs(SendingEvents.Recipients.class));
            }
        };
    }
}
