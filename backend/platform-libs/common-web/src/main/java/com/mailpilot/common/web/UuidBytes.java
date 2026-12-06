package com.mailpilot.common.web;

import java.nio.ByteBuffer;
import java.util.UUID;

/** UUID ↔ {@code BINARY(16)} for hand-written SQL. Same byte order Hibernate uses (most significant first). */
public final class UuidBytes {

    private UuidBytes() {}

    public static byte[] toBytes(UUID id) {
        if (id == null) {
            return null;
        }
        return ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array();
    }

    public static UUID fromBytes(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        if (bytes.length != 16) {
            throw new IllegalArgumentException("A UUID needs 16 bytes, got " + bytes.length);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}
