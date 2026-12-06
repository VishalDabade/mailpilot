package com.mailpilot.common.events.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.EventDispatcher;
import com.mailpilot.common.events.EventTransport;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

/** Signed HTTP event transport and receiver, on only with {@code mailpilot.events.http.enabled=true}. */
@AutoConfiguration(beforeName = "com.mailpilot.common.events.EventsAutoConfiguration")
@ConditionalOnProperty(name = "mailpilot.events.http.enabled", havingValue = "true")
@EnableConfigurationProperties(HttpEventsProperties.class)
public class HttpEventsAutoConfiguration {

    @Bean
    @ConditionalOnExpression("'${mailpilot.messaging.enabled:false}' != 'true'")
    EventTransport httpEventTransport(HttpEventsProperties properties, ObjectMapper json, ObjectProvider<Clock> clock) {
        RestClient http = RestClient.builder()
                .requestFactory(ClientHttpRequestFactoryBuilder.detect()
                        .build(ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(properties.connectTimeout())
                                .withReadTimeout(properties.readTimeout())))
                .build();
        return new HttpEventTransport(
                properties.source(), properties.subscriptions(), http, json, clock.getIfAvailable(Clock::systemUTC));
    }

    /** Accepts pushes only from senders listed in {@code mailpilot.events.http.receiver}. */
    @Bean
    InboundEventController inboundEventController(
            HttpEventsProperties properties,
            EventDispatcher dispatcher,
            ObjectMapper json,
            ObjectProvider<Clock> clock) {
        return new InboundEventController(properties, dispatcher, json, clock.getIfAvailable(Clock::systemUTC));
    }
}
