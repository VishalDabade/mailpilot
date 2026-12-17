package com.mailpilot.audience;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Contacts, custom fields and tags; later lists, groups, import and export (module.md 4 to 6). */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AudienceServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AudienceServiceApplication.class, args);
    }
}
