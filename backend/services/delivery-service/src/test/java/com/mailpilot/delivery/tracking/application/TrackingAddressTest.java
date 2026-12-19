package com.mailpilot.delivery.tracking.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Which tracking addresses contacts on the internet can reach (T-05). */
class TrackingAddressTest {

    @Test
    void publicNamesAndAddressesOnly() {
        assertThat(TrackingAddress.isPublic("https://track.example.com")).isTrue();
        assertThat(TrackingAddress.isPublic("http://mail.example.org:8080/")).isTrue();
        assertThat(TrackingAddress.isPublic("https://203.0.113.10")).isTrue();
        assertThat(TrackingAddress.isPublic("http://localhost:5173")).isFalse();
        assertThat(TrackingAddress.isPublic("http://127.0.0.1:9080")).isFalse();
        assertThat(TrackingAddress.isPublic("http://192.168.1.20")).isFalse();
        assertThat(TrackingAddress.isPublic("http://10.0.0.5")).isFalse();
        assertThat(TrackingAddress.isPublic("http://[::1]:8080")).isFalse();
        assertThat(TrackingAddress.isPublic("http://intranet")).isFalse();
        assertThat(TrackingAddress.isPublic("http://mailpilot.local")).isFalse();
        assertThat(TrackingAddress.isPublic("ftp://track.example.com")).isFalse();
        assertThat(TrackingAddress.isPublic("not a url")).isFalse();
        assertThat(TrackingAddress.isPublic(null)).isFalse();
    }
}
