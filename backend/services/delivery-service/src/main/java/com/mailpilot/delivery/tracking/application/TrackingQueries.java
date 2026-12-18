package com.mailpilot.delivery.tracking.application;

import com.mailpilot.delivery.sending.application.SendingQueries;
import com.mailpilot.delivery.sending.domain.SendJob;
import com.mailpilot.delivery.sending.domain.SendJobRepository;
import com.mailpilot.delivery.tracking.domain.TrackEventRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opens and clicks of a campaign's send (T-02), for the campaign page. */
@Service
public class TrackingQueries {

    /** A share of people: a name and how many. */
    public record Count(String name, long people) {}

    /** One link of the email: people who clicked it and all clicks. */
    public record LinkView(int number, String url, long people, long clicks) {}

    /**
     * @param opened people who opened it (a click counts as an open)
     * @param machineOpens image loads by machines (Apple Mail Privacy Protection, scanners), not counted
     * @param machineClicks link checks by security scanners and other programs, not counted
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public record EngagementView(
            boolean trackOpens,
            boolean trackClicks,
            long sent,
            long opened,
            long opens,
            long clicked,
            long clicks,
            long machineOpens,
            long machineClicks,
            List<LinkView> links,
            List<Count> devices,
            List<Count> browsers,
            List<Count> countries) {}

    private final SendingQueries sending;
    private final SendJobRepository jobs;
    private final TrackEventRepository events;

    public TrackingQueries(SendingQueries sending, SendJobRepository jobs, TrackEventRepository events) {
        this.sending = sending;
        this.jobs = jobs;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public EngagementView engagement(UUID campaignId) {
        UUID jobId = sending.visibleJobId(campaignId);
        SendJob job = jobs.findById(jobId).orElseThrow();
        Object[] t = events.totals(jobId).get(0);
        long machineOpens = 0;
        long machineClicks = 0;
        for (Object[] r : events.machineCounts(jobId)) {
            if ("OPEN".equals(r[0])) {
                machineOpens = n(r[1]);
            } else {
                machineClicks = n(r[1]);
            }
        }
        return new EngagementView(
                job.isTrackOpens(),
                job.isTrackClicks(),
                sending.sentCount(jobId),
                n(t[0]),
                n(t[1]),
                n(t[2]),
                n(t[3]),
                machineOpens,
                machineClicks,
                events.links(jobId).stream()
                        .map(r -> new LinkView(((Number) r[0]).intValue(), (String) r[1], n(r[2]), n(r[3])))
                        .toList(),
                counts(events.devices(jobId)),
                counts(events.browsers(jobId)),
                counts(events.countries(jobId)));
    }

    private static List<Count> counts(List<Object[]> rows) {
        return rows.stream().map(r -> new Count((String) r[0], n(r[1]))).toList();
    }

    private static long n(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }
}
