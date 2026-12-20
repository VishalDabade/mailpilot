package com.mailpilot.delivery.tracking.infrastructure;

import com.mailpilot.delivery.tracking.application.GeoIp;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a MaxMind DB file (the open .mmdb format of GeoLite2 City and DB-IP City Lite) without a library:
 * the search tree finds the address, the data section gives {@code country.iso_code} and
 * {@code city.names.en}. The file is mapped into memory, not read onto the heap. Thread-safe.
 */
public final class MmdbGeoIp implements GeoIp {

    private static final byte[] METADATA_START = {
        (byte) 0xAB, (byte) 0xCD, (byte) 0xEF, 'M', 'a', 'x', 'M', 'i', 'n', 'd', '.', 'c', 'o', 'm'
    };

    private final ByteBuffer db;
    private final long nodeCount;
    private final int recordSize;
    private final int ipVersion;
    private final long treeSize;
    private final long dataStart;
    private final long ipv4Start;

    private MmdbGeoIp(ByteBuffer db) {
        this.db = db;
        int meta = metadataStart(db);
        Map<?, ?> m = (Map<?, ?>) new Decoder(meta).decode(meta).value;
        this.nodeCount = ((Number) m.get("node_count")).longValue();
        this.recordSize = ((Number) m.get("record_size")).intValue();
        this.ipVersion = ((Number) m.get("ip_version")).intValue();
        if (recordSize != 24 && recordSize != 28 && recordSize != 32) {
            throw new IllegalArgumentException("Unsupported record size " + recordSize);
        }
        this.treeSize = recordSize * 2L / 8 * nodeCount;
        this.dataStart = treeSize + 16;
        long node = 0;
        if (ipVersion == 6) {
            for (int i = 0; i < 96 && node < nodeCount; i++) {
                node = record(node, 0);
            }
        }
        this.ipv4Start = node;
    }

    public static MmdbGeoIp open(Path file) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            return new MmdbGeoIp(ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()));
        }
    }

    static MmdbGeoIp of(byte[] bytes) {
        return new MmdbGeoIp(ByteBuffer.wrap(bytes));
    }

    @Override
    public Optional<Location> locate(InetAddress address) {
        if (address == null
                || address.isLoopbackAddress()
                || address.isSiteLocalAddress()
                || address.isLinkLocalAddress()
                || address.isAnyLocalAddress()) {
            return Optional.empty();
        }
        byte[] ip = address.getAddress();
        if (ipVersion == 4 && ip.length == 16) {
            return Optional.empty();
        }
        long node = address instanceof Inet4Address ? ipv4Start : 0;
        int bits = ip.length * 8;
        for (int i = 0; i < bits && node < nodeCount; i++) {
            int bit = (ip[i >> 3] >> (7 - (i & 7))) & 1;
            node = record(node, bit);
        }
        if (node <= nodeCount) {
            return Optional.empty();
        }
        long offset = treeSize + (node - nodeCount);
        try {
            Object v = new Decoder(dataStart).decode(offset).value;
            if (!(v instanceof Map<?, ?> rec)) {
                return Optional.empty();
            }
            String country = text(rec, "country", "iso_code");
            String city = text(rec, "city", "names", "en");
            return country == null ? Optional.empty() : Optional.of(new Location(country, city));
        } catch (RuntimeException damagedRecord) {
            // a damaged record in the GeoIP file means no location, never a lost open or click
            return Optional.empty();
        }
    }

    private static String text(Map<?, ?> m, String... path) {
        Object v = m;
        for (String p : path) {
            if (!(v instanceof Map<?, ?> map)) {
                return null;
            }
            v = map.get(p);
        }
        return v instanceof String s ? s : null;
    }

    private long record(long node, int side) {
        switch (recordSize) {
            case 24: {
                int at = (int) (node * 6 + side * 3);
                return u(at) << 16 | u(at + 1) << 8 | u(at + 2);
            }
            case 28: {
                int at = (int) (node * 7);
                if (side == 0) {
                    return (u(at + 3) & 0xF0) << 20 | u(at) << 16 | u(at + 1) << 8 | u(at + 2);
                }
                return (u(at + 3) & 0x0F) << 24 | u(at + 4) << 16 | u(at + 5) << 8 | u(at + 6);
            }
            default: {
                int at = (int) (node * 8 + side * 4);
                return u(at) << 24 | u(at + 1) << 16 | u(at + 2) << 8 | u(at + 3);
            }
        }
    }

    private long u(long at) {
        return db.get((int) at) & 0xFFL;
    }

    private static int metadataStart(ByteBuffer db) {
        int limit = db.limit();
        int stop = Math.max(0, limit - 128 * 1024);
        for (int i = limit - METADATA_START.length; i >= stop; i--) {
            boolean hit = true;
            for (int j = 0; j < METADATA_START.length; j++) {
                if (db.get(i + j) != METADATA_START[j]) {
                    hit = false;
                    break;
                }
            }
            if (hit) {
                return i + METADATA_START.length;
            }
        }
        throw new IllegalArgumentException("Not a MaxMind DB file");
    }

    private record Read(Object value, long next) {}

    /** Decodes data fields; pointers count from {@code base}. */
    private final class Decoder {

        private final long base;

        Decoder(long base) {
            this.base = base;
        }

        Read decode(long at) {
            int ctrl = (int) u(at);
            long p = at + 1;
            int type = ctrl >>> 5;
            if (type == 1) {
                return pointer(ctrl, p);
            }
            if (type == 0) {
                type = 7 + (int) u(p);
                p += 1;
            }
            long size = ctrl & 0x1F;
            if (size == 29) {
                size = 29 + u(p);
                p += 1;
            } else if (size == 30) {
                size = 285 + (u(p) << 8 | u(p + 1));
                p += 2;
            } else if (size == 31) {
                size = 65_821 + (u(p) << 16 | u(p + 1) << 8 | u(p + 2));
                p += 3;
            }
            switch (type) {
                case 2: {
                    byte[] b = new byte[(int) size];
                    for (int i = 0; i < size; i++) {
                        b[i] = db.get((int) (p + i));
                    }
                    return new Read(new String(b, StandardCharsets.UTF_8), p + size);
                }
                case 3:
                    return new Read(Double.longBitsToDouble(unsigned(p, 8)), p + 8);
                case 15:
                    return new Read(Float.intBitsToFloat((int) unsigned(p, 4)), p + 4);
                case 4:
                    return new Read(null, p + size);
                case 5, 6, 8, 9, 10:
                    return new Read(size > 8 ? 0L : unsigned(p, (int) size), p + size);
                case 14:
                    return new Read(size != 0, p);
                case 7: {
                    Map<String, Object> map = new LinkedHashMap<>();
                    long q = p;
                    for (long i = 0; i < size; i++) {
                        Read k = decode(q);
                        Read v = decode(k.next);
                        map.put(String.valueOf(k.value), v.value);
                        q = v.next;
                    }
                    return new Read(map, q);
                }
                case 11: {
                    List<Object> list = new ArrayList<>();
                    long q = p;
                    for (long i = 0; i < size; i++) {
                        Read v = decode(q);
                        list.add(v.value);
                        q = v.next;
                    }
                    return new Read(list, q);
                }
                default:
                    return new Read(null, p + size);
            }
        }

        /** A pointer: the value it points to, and where reading goes on after the pointer. */
        private Read pointer(int ctrl, long at) {
            int ss = (ctrl >>> 3) & 3;
            long vvv = ctrl & 7;
            long ptr;
            long p = at;
            switch (ss) {
                case 0 -> {
                    ptr = vvv << 8 | u(p);
                    p += 1;
                }
                case 1 -> {
                    ptr = (vvv << 16 | u(p) << 8 | u(p + 1)) + 2048;
                    p += 2;
                }
                case 2 -> {
                    ptr = (vvv << 24 | u(p) << 16 | u(p + 1) << 8 | u(p + 2)) + 526_336;
                    p += 3;
                }
                default -> {
                    ptr = u(p) << 24 | u(p + 1) << 16 | u(p + 2) << 8 | u(p + 3);
                    p += 4;
                }
            }
            return new Read(decode(base + ptr).value, p);
        }

        private long unsigned(long at, int n) {
            long v = 0;
            for (int i = 0; i < n; i++) {
                v = v << 8 | u(at + i);
            }
            return v;
        }
    }
}
