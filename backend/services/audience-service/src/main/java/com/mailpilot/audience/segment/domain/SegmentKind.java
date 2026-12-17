package com.mailpilot.audience.segment.domain;

/** How a segment finds its contacts. */
public enum SegmentKind {
    /** Its rules are worked out each time it is used, so it follows the contacts as they change. */
    DYNAMIC,
    /** It keeps the contacts that matched when its snapshot was last taken. */
    STATIC
}
