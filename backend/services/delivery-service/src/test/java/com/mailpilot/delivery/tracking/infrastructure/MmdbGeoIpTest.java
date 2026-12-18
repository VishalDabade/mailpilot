package com.mailpilot.delivery.tracking.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.tracking.application.GeoIp.Location;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The MaxMind DB reader against a tiny database built here in the file format. */
class MmdbGeoIpTest {

    @Test
    void findsCountryAndCityOfAnAddressInTheDatabase() throws Exception {
        for (int recordSize : new int[] {24, 28, 32}) {
            MmdbGeoIp db = MmdbGeoIp.of(database(4, recordSize));
            assertThat(db.locate(InetAddress.getByName("81.2.69.160")))
                    .as("record size " + recordSize)
                    .contains(new Location("GB", "London"));
            assertThat(db.locate(InetAddress.getByName("81.2.70.1"))).isEmpty();
            assertThat(db.locate(InetAddress.getByName("10.1.2.3")))
                    .as("private")
                    .isEmpty();
        }
    }

    @Test
    void readsIpv4AddressesInAnIpv6Database() throws Exception {
        MmdbGeoIp db = MmdbGeoIp.of(database(6, 24));
        assertThat(db.locate(InetAddress.getByName("81.2.69.7"))).contains(new Location("GB", "London"));
        assertThat(db.locate(InetAddress.getByName("8.8.8.8"))).isEmpty();
    }

    /** One network, 81.2.69.0/24 (in a v6 tree, under 96 zero bits), pointing at a London record. */
    private static byte[] database(int ipVersion, int recordSize) throws Exception {
        int prefix = 24 + (ipVersion == 6 ? 96 : 0);
        byte[] network = new byte[ipVersion == 6 ? 16 : 4];
        byte[] v4 = InetAddress.getByName("81.2.69.0").getAddress();
        System.arraycopy(v4, 0, network, network.length - 4, 4);
        int nodes = prefix;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        // {"city": {"names": {"en": "London"}}, "country": {"iso_code": "GB"}}
        map(data, 2);
        string(data, "city");
        map(data, 1);
        string(data, "names");
        map(data, 1);
        string(data, "en");
        string(data, "London");
        string(data, "country");
        map(data, 1);
        string(data, "iso_code");
        string(data, "GB");

        ByteArrayOutputStream tree = new ByteArrayOutputStream();
        long dataPointer = nodes + 16; // the record at offset 0 of the data section
        for (int i = 0; i < nodes; i++) {
            int bit = (network[i >> 3] >> (7 - (i & 7))) & 1;
            long next = i + 1 < nodes ? i + 1 : dataPointer;
            long left = bit == 0 ? next : nodes;
            long right = bit == 1 ? next : nodes;
            node(tree, recordSize, left, right);
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(tree.toByteArray());
        file.write(new byte[16]);
        file.write(data.toByteArray());
        file.write(new byte[] {(byte) 0xAB, (byte) 0xCD, (byte) 0xEF});
        file.write("MaxMind.com".getBytes(StandardCharsets.US_ASCII));
        map(file, 3);
        string(file, "node_count");
        uint32(file, nodes);
        string(file, "record_size");
        uint16(file, recordSize);
        string(file, "ip_version");
        uint16(file, ipVersion);
        return file.toByteArray();
    }

    private static void node(ByteArrayOutputStream out, int size, long left, long right) {
        switch (size) {
            case 24 -> {
                bytes(out, left, 3);
                bytes(out, right, 3);
            }
            case 28 -> {
                bytes(out, left & 0xFFFFFF, 3);
                out.write((int) (((left >> 24) & 0x0F) << 4 | ((right >> 24) & 0x0F)));
                bytes(out, right & 0xFFFFFF, 3);
            }
            default -> {
                bytes(out, left, 4);
                bytes(out, right, 4);
            }
        }
    }

    private static void bytes(ByteArrayOutputStream out, long v, int n) {
        for (int i = n - 1; i >= 0; i--) {
            out.write((int) (v >> (8 * i)) & 0xFF);
        }
    }

    private static void map(ByteArrayOutputStream out, int size) {
        out.write(7 << 5 | size);
    }

    private static void string(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.write(2 << 5 | b.length);
        out.writeBytes(b);
    }

    private static void uint16(ByteArrayOutputStream out, int v) {
        out.write(5 << 5 | 2);
        bytes(out, v, 2);
    }

    private static void uint32(ByteArrayOutputStream out, long v) {
        out.write(6 << 5 | 4);
        bytes(out, v, 4);
    }
}
