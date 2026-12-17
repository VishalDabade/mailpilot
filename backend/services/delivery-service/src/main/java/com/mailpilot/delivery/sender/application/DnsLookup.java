package com.mailpilot.delivery.sender.application;

import java.util.List;

/** Reads DNS records. The infrastructure asks real DNS servers; tests use a fake. */
public interface DnsLookup {

    /**
     * The TXT records at a name, each as one string (split strings joined). Empty when the name or its TXT
     * records do not exist.
     *
     * @throws DnsFailure when DNS could not be asked (timeout, server failure)
     */
    List<String> txt(String name);

    /** The CNAME target at a name, if any (DKIM records of some providers are CNAMEs). */
    default List<String> cname(String name) {
        return List.of();
    }

    class DnsFailure extends RuntimeException {
        public DnsFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
