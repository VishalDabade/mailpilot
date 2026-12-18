package com.mailpilot.common.storage;

/**
 * A file that was stored.
 *
 * @param key where it is, to save in the owning table
 * @param sizeBytes its size
 * @param sha256 hex SHA-256 of its content, to detect duplicates and corruption
 */
public record StoredFile(String key, long sizeBytes, String sha256) {}
