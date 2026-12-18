package com.mailpilot.common.storage;

/** A file could not be stored or read. */
public class StorageException extends RuntimeException {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }

    /** The content is bigger than the configured limit; nothing was kept. */
    public static class TooLarge extends StorageException {

        private final long limitBytes;

        public TooLarge(long limitBytes) {
            super("File is larger than the limit of " + limitBytes + " bytes");
            this.limitBytes = limitBytes;
        }

        public long limitBytes() {
            return limitBytes;
        }
    }
}
