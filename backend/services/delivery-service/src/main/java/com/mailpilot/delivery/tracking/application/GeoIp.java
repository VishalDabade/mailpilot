package com.mailpilot.delivery.tracking.application;

import java.net.InetAddress;
import java.util.Optional;

/** Where an address is, roughly (T-02): from a database file on the server, never an outside service. */
public interface GeoIp {

    /** @param country two-letter ISO code; {@code city} may be null */
    record Location(String country, String city) {}

    Optional<Location> locate(InetAddress address);

    /** When no database file is set up: no location is recorded. */
    GeoIp NONE = a -> Optional.empty();
}
