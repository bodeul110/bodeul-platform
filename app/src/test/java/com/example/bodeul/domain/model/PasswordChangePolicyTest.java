package com.example.bodeul.domain.model;

import static com.example.bodeul.domain.model.PasswordChangePolicy.Result.*;
import static com.example.bodeul.domain.model.PasswordChangePolicy.validate;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PasswordChangePolicyTest {
    @Test public void requiresAllInputs() {
        assertEquals(INCOMPLETE, validate("", "abcdefgh", "abcdefgh"));
        assertEquals(INCOMPLETE, validate("old", null, null));
        assertEquals(INCOMPLETE, validate("old", "abcdefgh", ""));
    }

    @Test public void minimumOnlyAppliesToNewPassword() {
        assertEquals(TOO_SHORT, validate("old", "abcdefg", "abcdefg"));
        assertEquals(TOO_SHORT, validate("old", "123456𝄞", "123456𝄞"));
        assertEquals(VALID, validate("old", "1234567𝄞", "1234567𝄞"));
        assertEquals(VALID, validate("old", "12345678", "12345678"));
    }

    @Test public void neverSilentlyTrimsOrAltersThePassword() {
        assertEquals(EDGE_SPACE, validate("old", " 12345678", " 12345678"));
        assertEquals(EDGE_SPACE, validate("old", "12345678 ", "12345678 "));
        assertEquals(VALID, validate("old", "abcd efg", "abcd efg"));
        assertEquals(MISMATCH, validate("old", "abcdefgh", "abcdefgh "));
    }

    @Test public void rejectsReuseAndCaseMismatch() {
        assertEquals(SAME, validate("abcdefgh", "abcdefgh", "abcdefgh"));
        assertEquals(MISMATCH, validate("old", "abcdefgh", "Abcdefgh"));
    }
}
