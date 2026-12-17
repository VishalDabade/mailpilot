package com.mailpilot.campaign.campaign.domain;

import java.util.List;
import java.util.UUID;

/** Who a campaign goes to: audience-service lists, groups and segments, and the ones left out. */
public record Audience(
        List<UUID> lists,
        List<UUID> groups,
        List<UUID> segments,
        List<UUID> excludeLists,
        List<UUID> excludeGroups,
        List<UUID> excludeSegments) {

    public static final Audience NONE = new Audience(List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

    public Audience {
        lists = lists == null ? List.of() : List.copyOf(lists);
        groups = groups == null ? List.of() : List.copyOf(groups);
        segments = segments == null ? List.of() : List.copyOf(segments);
        excludeLists = excludeLists == null ? List.of() : List.copyOf(excludeLists);
        excludeGroups = excludeGroups == null ? List.of() : List.copyOf(excludeGroups);
        excludeSegments = excludeSegments == null ? List.of() : List.copyOf(excludeSegments);
    }

    /** At least one list, group or segment to send to. */
    public boolean chosen() {
        return !lists.isEmpty() || !groups.isEmpty() || !segments.isEmpty();
    }
}
