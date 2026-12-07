package com.mailpilot.platform.subscription.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * At startup, announces the plan of companies that never had it announced, so other services (identity's
 * users limit, the plan in access tokens, the gateway's feature check) know every company's plan.
 * Runs after the local demo seed.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class EntitlementsBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EntitlementsBackfill.class);

    private final EntitlementsPublisher publisher;

    public EntitlementsBackfill(EntitlementsPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void run(ApplicationArguments args) {
        int announced = publisher.publishUnannounced();
        if (announced > 0) {
            log.info("Announced the plan of {} companies that had never been announced", announced);
        }
    }
}
