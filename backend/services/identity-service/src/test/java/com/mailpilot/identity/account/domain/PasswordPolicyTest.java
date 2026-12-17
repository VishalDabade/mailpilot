package com.mailpilot.identity.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    private static final String EMAIL = "alice.martin@example.com";
    private static final String NAME = "Alice Martin";

    @Test
    void aLongUnrelatedPasswordIsAccepted() {
        assertThat(PasswordPolicy.violations("orange kettle river", EMAIL, NAME))
                .isEmpty();
    }

    @Test
    void needsTwelveCharacters() {
        assertThat(PasswordPolicy.violations("Short-pass1", EMAIL, NAME))
                .containsExactly("Use at least 12 characters.");
        assertThat(PasswordPolicy.violations("Twelve-chars", EMAIL, NAME)).isEmpty();
    }

    @Test
    void atMostSeventyTwoBytesBecauseBcryptIgnoresTheRest() {
        assertThat(PasswordPolicy.violations("ab".repeat(37), EMAIL, NAME)).contains("Use at most 72 characters.");
    }

    @Test
    void refusesCommonAndRepetitivePasswords() {
        assertThat(PasswordPolicy.violations("Password1234", EMAIL, NAME))
                .contains("This password is too easy to guess.");
        assertThat(PasswordPolicy.violations("aaaaaaaaaaaaaaa", EMAIL, NAME))
                .contains("This password is too easy to guess.");
    }

    @Test
    void refusesTheEmailOrName() {
        assertThat(PasswordPolicy.violations(EMAIL, EMAIL, NAME))
                .contains("Do not use your email address or name in the password.");
        assertThat(PasswordPolicy.violations("martin-is-great!", EMAIL, NAME))
                .contains("Do not use your email address or name in the password.");
    }

    @Test
    void anEmptyPasswordGetsOneMessage() {
        assertThat(PasswordPolicy.violations("", EMAIL, NAME)).containsExactly("Enter a password.");
    }
}
