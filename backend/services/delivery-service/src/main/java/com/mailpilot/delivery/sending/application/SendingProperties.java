package com.mailpilot.delivery.sending.application;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code mailpilot.delivery.sending.*}
 *
 * @param enabled run the sending worker (tests switch it off and call it directly)
 * @param batch the most emails sent in one go (one SMTP connection)
 * @param lease how long a worker keeps a send and its messages reserved
 * @param retryDelays the waits before trying a temporarily refused email again; then it is given up
 * @param unsubscribeBaseUrl where unsubscribe links start (the gateway serves {@code /unsubscribe/**})
 * @param progressEvery how often progress is reported while sending
 */
@ConfigurationProperties("mailpilot.delivery.sending")
public record SendingProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("50") int batch,
        @DefaultValue("2m") Duration lease,
        @DefaultValue({"1m", "5m", "30m", "2h"}) List<Duration> retryDelays,
        @DefaultValue("http://localhost:5173") String unsubscribeBaseUrl,
        @DefaultValue("5s") Duration progressEvery) {}
