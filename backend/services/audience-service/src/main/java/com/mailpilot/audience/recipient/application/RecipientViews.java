package com.mailpilot.audience.recipient.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the recipient picker takes and returns. */
public final class RecipientViews {

    private RecipientViews() {}

    /**
     * Who should receive: the contacts of some lists, groups and segments, less those of others.
     *
     * @param lists lists to send to
     * @param groups groups to send to (active ones)
     * @param excludeLists lists whose contacts never receive, even when also in a chosen list or group
     * @param excludeGroups groups whose contacts never receive
     * @param segments segments to send to
     * @param excludeSegments segments whose contacts never receive
     */
    public record Selection(
            List<UUID> lists,
            List<UUID> groups,
            List<UUID> excludeLists,
            List<UUID> excludeGroups,
            List<UUID> segments,
            List<UUID> excludeSegments) {

        public Selection {
            lists = lists == null ? List.of() : List.copyOf(lists);
            groups = groups == null ? List.of() : List.copyOf(groups);
            excludeLists = excludeLists == null ? List.of() : List.copyOf(excludeLists);
            excludeGroups = excludeGroups == null ? List.of() : List.copyOf(excludeGroups);
            segments = segments == null ? List.of() : List.copyOf(segments);
            excludeSegments = excludeSegments == null ? List.of() : List.copyOf(excludeSegments);
        }
    }

    /** A chosen or excluded list, group or segment (kind LIST, GROUP or SEGMENT), with how many live contacts it has. */
    public record Chosen(UUID id, String kind, String name, long contacts) {}

    /**
     * How the number of recipients comes about.
     *
     * @param memberships contacts of the chosen lists and groups, counted once per list or group
     * @param duplicates of those, the extra times a contact is in more than one
     * @param unique different contacts in the chosen lists and groups
     * @param excluded of those, the ones in an excluded list or group
     * @param notSubscribed of the rest, how many per status other than SUBSCRIBED (never sent to)
     * @param eligible who will receive: subscribed, not excluded, each once
     */
    public record RecipientCount(
            List<Chosen> chosen,
            List<Chosen> excludedFrom,
            long memberships,
            long duplicates,
            long unique,
            long excluded,
            Map<String, Long> notSubscribed,
            long eligible) {}

    /** One contact who will receive. */
    public record Recipient(
            UUID id, String email, String firstName, String lastName, String company, String ownerName) {}
}
