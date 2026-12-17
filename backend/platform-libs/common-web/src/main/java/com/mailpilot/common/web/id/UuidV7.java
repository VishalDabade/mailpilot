package com.mailpilot.common.web.id;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * UUID version 7 (RFC 9562): 48-bit Unix-millisecond timestamp + random bits. Time-ordered, so
 * inserts append to the end of InnoDB's clustered index instead of splitting pages (ADR 0007).
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {}

    private static long lastMillis = -1;
    private static long lastCounter;

    /**
     * Strictly increasing within this process (RFC 9562, method 1): within one millisecond the 12-bit
     * counter goes up by one instead of being random, so records made one after another always sort
     * in that order, even in the same millisecond.
     */
    public static synchronized UUID generate() {
        long now = System.currentTimeMillis();
        long counter;
        if (now > lastMillis) {
            counter = RANDOM.nextInt(1 << 11); // the lower half, leaving room to count up
        } else {
            now = lastMillis;
            counter = lastCounter + 1;
            if (counter > 0xFFF) { // 2,048+ ids in one millisecond: borrow the next one
                now++;
                counter = 0;
            }
        }
        lastMillis = now;
        lastCounter = counter;
        return build(now, counter);
    }

    static UUID at(long epochMillis) {
        return build(epochMillis, RANDOM.nextInt(1 << 12));
    }

    private static UUID build(long epochMillis, long counter) {
        long msb = (epochMillis & 0xFFFF_FFFF_FFFFL) << 16 | 0x7000L | counter;
        long lsb = RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }

    /** The creation time encoded in a v7 UUID. */
    public static Instant timestampOf(UUID uuid) {
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("Not a version 7 UUID: " + uuid);
        }
        return Instant.ofEpochMilli(uuid.getMostSignificantBits() >>> 16);
    }
}
