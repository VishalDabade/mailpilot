package com.mailpilot.delivery.bounce.application;

import java.util.UUID;

/** Events of T-01. */
public final class BounceEvents {

    /** An address should get no more email: audience-service puts it on its suppression list. */
    public static final String SUPPRESS_REQUESTED = "delivery.address.suppress-requested.v1";

    private BounceEvents() {}

    /**
     * @param reason HARD_BOUNCE or COMPLAINT (audience-service's suppression reasons)
     * @param bounceId the bounce or complaint that caused it
     */
    public record SuppressRequested(String email, String reason, String note, UUID bounceId) {}
}
