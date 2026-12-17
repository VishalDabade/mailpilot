package com.mailpilot.gateway.ratelimit;

import reactor.core.publisher.Mono;

/** Counts requests per caller in fixed time windows. */
public interface RateLimitStore {

    /** Records one request for {@code key} and says whether it is within the limit. */
    Mono<Decision> consume(String key);

    /**
     * @param allowed whether the request may proceed
     * @param limit requests allowed per window
     * @param remaining requests left in the current window
     * @param retryAfterSeconds seconds until the window resets (meaningful when not allowed)
     */
    record Decision(boolean allowed, int limit, int remaining, long retryAfterSeconds) {}
}
