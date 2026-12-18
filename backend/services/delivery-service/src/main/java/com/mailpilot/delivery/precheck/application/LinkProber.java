package com.mailpilot.delivery.precheck.application;

import java.net.URI;

/** Opens a web address the way a contact's browser or inbox would, to see whether it works (D-05). */
public interface LinkProber {

    enum Outcome {
        /** It opened (after any redirects). */
        OK,
        /** The site says it does not exist: 404 or 410. */
        BROKEN,
        /** The site refused the check (401, 403, 429…); it may still open in a browser. */
        REFUSED,
        /** The site had an error (5xx) or the secure connection failed. */
        ERROR,
        /** No answer in time, or the connection was refused. */
        NO_ANSWER,
        /** The site's name does not exist. */
        UNKNOWN_HOST,
        /** A private or local address, which contacts cannot open (and which is never opened). */
        PRIVATE,
        /** An image address that does not give an image. */
        NOT_IMAGE
    }

    /**
     * @param status the last HTTP status, 0 without one
     * @param bytes the size the site gave, -1 when unknown
     */
    record Probe(Outcome outcome, int status, String contentType, long bytes) {

        public static Probe of(Outcome o) {
            return new Probe(o, 0, null, -1);
        }
    }

    Probe probe(URI uri, boolean image);
}
