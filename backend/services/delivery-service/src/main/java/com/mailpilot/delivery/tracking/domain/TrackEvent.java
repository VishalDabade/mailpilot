package com.mailpilot.delivery.tracking.domain;

import com.mailpilot.common.web.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One open or click (T-02). Written once, never changed. */
@Entity
@Table(name = "track_event")
public class TrackEvent {

    public static final String OPEN = "OPEN";
    public static final String CLICK = "CLICK";

    /** Which email: message, send, campaign and contact. */
    public record Of(UUID messageId, UUID jobId, UUID campaignId, UUID contactId) {}

    /** What it came from. */
    public record From(boolean machine, String device, String os, String browser, String country, String city) {}

    @Id
    private UUID id;

    @Column(nullable = false, length = 10, updatable = false)
    private String kind;

    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "contact_id", updatable = false)
    private UUID contactId;

    @Column(name = "link_idx", updatable = false)
    private Integer linkIdx;

    @Column(columnDefinition = "text", updatable = false)
    private String url;

    @Column(nullable = false, updatable = false)
    private boolean machine;

    @Column(length = 20, updatable = false)
    private String device;

    @Column(length = 40, updatable = false)
    private String os;

    @Column(length = 40, updatable = false)
    private String browser;

    @Column(length = 2, updatable = false)
    private String country;

    @Column(length = 100, updatable = false)
    private String city;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected TrackEvent() {}

    public static TrackEvent open(Of of, From from, Instant at) {
        return of(OPEN, of, null, null, from, at);
    }

    public static TrackEvent click(Of of, int link, String url, From from, Instant at) {
        return of(CLICK, of, link, url, from, at);
    }

    private static TrackEvent of(String kind, Of of, Integer link, String url, From from, Instant at) {
        TrackEvent e = new TrackEvent();
        e.id = UuidV7.generate();
        e.kind = kind;
        e.messageId = of.messageId();
        e.jobId = of.jobId();
        e.campaignId = of.campaignId();
        e.contactId = of.contactId();
        e.linkIdx = link;
        e.url = url;
        e.machine = from.machine();
        e.device = cut(from.device(), 20);
        e.os = cut(from.os(), 40);
        e.browser = cut(from.browser(), 40);
        e.country = from.country() == null || from.country().length() != 2 ? null : from.country();
        e.city = cut(from.city(), 100);
        e.occurredAt = at;
        return e;
    }

    private static String cut(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }

    public UUID getId() {
        return id;
    }

    public String getKind() {
        return kind;
    }

    public boolean isMachine() {
        return machine;
    }
}
