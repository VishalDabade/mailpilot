package com.mailpilot.delivery.tracking.infrastructure;

import com.mailpilot.delivery.tracking.application.GeoIp;
import com.mailpilot.delivery.tracking.application.TrackingProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The GeoIP database file, when one is set up and readable; otherwise no location is recorded. */
@Configuration
class GeoIpConfig {

    private static final Logger LOG = LoggerFactory.getLogger(GeoIpConfig.class);

    @Bean
    GeoIp geoIp(TrackingProperties props) {
        String file = props.geoipFile();
        if (file == null || file.isBlank()) {
            LOG.info("No GeoIP file set (mailpilot.delivery.tracking.geoip-file): opens and clicks get no location");
            return GeoIp.NONE;
        }
        Path path = Path.of(file.trim());
        if (!Files.isReadable(path)) {
            LOG.warn("GeoIP file {} cannot be read: opens and clicks get no location", path);
            return GeoIp.NONE;
        }
        try {
            MmdbGeoIp db = MmdbGeoIp.open(path);
            LOG.info("GeoIP file {} is used for the location of opens and clicks", path);
            return db;
        } catch (Exception e) {
            LOG.warn(
                    "GeoIP file {} is not a MaxMind DB file ({}): opens and clicks get no location",
                    path,
                    e.getMessage());
            return GeoIp.NONE;
        }
    }
}
