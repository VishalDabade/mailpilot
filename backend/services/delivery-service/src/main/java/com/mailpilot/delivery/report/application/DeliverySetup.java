package com.mailpilot.delivery.report.application;

import com.mailpilot.delivery.precheck.application.PublicLinksCheck;
import com.mailpilot.delivery.sender.application.SendingRules;
import com.mailpilot.delivery.tracking.application.TrackingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sending side of first-time setup (T-05, module.md section 30), for the dashboard's "Getting started"
 * list: providers, sending domains, senders, test emails and campaigns sent, and whether opens and clicks
 * can be counted.
 */
@Service
public class DeliverySetup {

    /** Where tracking links start, whether contacts can reach it, and the company switches. */
    public record Tracking(String baseUrl, boolean reachable, boolean opens, boolean clicks) {}

    /** Where unsubscribe links start, and whether contacts can reach it. */
    public record Unsubscribe(String baseUrl, boolean reachable) {}

    /**
     * @param providers enabled email providers
     * @param providerTested an enabled provider whose last connection test passed
     * @param domainsVerified sending domains whose checks pass
     * @param domainRequired whether senders need a verified domain (a company choice)
     * @param testEmailsSent test emails a provider accepted
     * @param campaignsSent campaign sends that sent at least one email
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record Status(
            long providers,
            boolean providerTested,
            long domains,
            long domainsVerified,
            boolean domainRequired,
            long senders,
            long testEmailsSent,
            long campaignsSent,
            Tracking tracking,
            Unsubscribe unsubscribe) {}

    private final JdbcTemplate jdbc;
    private final SendingRules rules;
    private final TrackingService tracking;
    private final PublicLinksCheck links;

    public DeliverySetup(JdbcTemplate jdbc, SendingRules rules, TrackingService tracking, PublicLinksCheck links) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.tracking = tracking;
        this.links = links;
    }

    @Transactional(readOnly = true)
    public Status status() {
        return new Status(
                count("select count(*) from email_provider where enabled"),
                count("select count(*) from email_provider where enabled and last_test_ok") > 0,
                count("select count(*) from sending_domain"),
                count("select count(*) from sending_domain where status = 'VERIFIED'"),
                rules.requireVerifiedDomain(),
                count("select count(*) from sender where deleted_at is null"),
                count("select count(*) from test_email where ok"),
                count("select count(*) from send_job j where exists (select 1 from send_message m"
                        + " where m.job_id = j.id and m.sent_at is not null)"),
                new Tracking(tracking.configuredBase(), tracking.reachable(), rules.trackOpens(), rules.trackClicks()),
                new Unsubscribe(links.unsubscribeBase(), links.unsubscribeReachable()));
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}
