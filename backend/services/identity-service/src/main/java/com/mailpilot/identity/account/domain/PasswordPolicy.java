package com.mailpilot.identity.account.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Rules for passwords people choose (reference policy, plan 3.1). Length matters more than symbols:
 * at least 10 characters with a letter and a digit, not the email or name, not a well-known weak
 * password, and at most 72 bytes because bcrypt ignores anything longer.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_BYTES = 72;

    private static final Set<String> WEAK = Set.of(
            "password",
            "password1",
            "password123",
            "1234567890",
            "qwertyuiop",
            "welcome123",
            "admin12345",
            "letmein123",
            "iloveyou12",
            "abc1234567",
            "changeme12",
            "p@ssw0rd12",
            "mailpilot1",
            "mailpilot123");

    private PasswordPolicy() {}

    /** What is wrong, in words for the person; empty when the password is acceptable. */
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
        if (password.chars().noneMatch(Character::isLetter) || password.chars().noneMatch(Character::isDigit)) {
            problems.add("Include at least one letter and one digit.");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (WEAK.contains(lower) || lower.chars().distinct().count() <= 2) {
            problems.add("This password is too easy to guess.");
        }
        if (containsPersonalInfo(lower, email, name)) {
            problems.add("Do not use your email address or name in the password.");
        }
        return problems;
    }

    private static boolean containsPersonalInfo(String lowerPassword, String email, String name) {
        if (email != null) {
            String local = email.toLowerCase(Locale.ROOT).split("@", 2)[0];
            if (local.length() >= 4 && lowerPassword.contains(local)) {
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
