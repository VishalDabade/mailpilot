package com.mailpilot.identity.account.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Rules for passwords people choose (project_plan.md 9.2). Length matters more than symbols: at least
 * 12 characters, not the email address or name, not a well-known password. At most 72 bytes, because
 * BCrypt ignores anything longer.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;

    /** Common passwords of at least 12 characters (shorter ones already fail the length rule). */
    private static final Set<String> COMMON = Set.of(
            "password1234",
            "password12345",
            "password123456",
            "passwordpassword",
            "123456789012",
            "1234567890123",
            "12345678901234",
            "qwertyuiop12",
            "qwertyuiopasdf",
            "qwerty123456",
            "1q2w3e4r5t6y",
            "iloveyou1234",
            "welcome12345",
            "letmein12345",
            "administrator",
            "changeme1234",
            "abc123456789",
            "abcdefghijkl",
            "mailpilot123",
            "mailpilot1234",
            "p@ssw0rd1234",
            "trustno1trustno1");

    private PasswordPolicy() {}

    /** Returns what is wrong, in words for the person; empty when the password is acceptable. */
    public static List<String> violations(String password, String email, String name) {
        List<String> problems = new ArrayList<>();
        if (password == null || password.isEmpty()) {
            problems.add("Enter a password.");
            return problems;
        }
        if (password.codePointCount(0, password.length()) < MIN_LENGTH) {
            problems.add("Use at least " + MIN_LENGTH + " characters.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            problems.add("Use at most " + MAX_BYTES + " characters.");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || lower.chars().distinct().count() <= 3) {
            problems.add("This password is too easy to guess.");
        }
        if (containsPersonalInfo(lower, email, name)) {
            problems.add("Do not use your email address or name in the password.");
        }
        return problems;
    }

    private static boolean containsPersonalInfo(String lowerPassword, String email, String name) {
        if (email != null) {
            String lowerEmail = email.toLowerCase(Locale.ROOT);
            String local = lowerEmail.split("@", 2)[0];
            if (lowerPassword.equals(lowerEmail) || (local.length() >= 4 && lowerPassword.contains(local))) {
                return true;
            }
        }
        if (name != null) {
            for (String part : name.toLowerCase(Locale.ROOT).split("\\s+")) {
                if (part.length() >= 4 && lowerPassword.contains(part)) {
                    return true;
                }
            }
        }
        return false;
    }
}
