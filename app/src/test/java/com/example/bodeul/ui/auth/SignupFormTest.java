package com.example.bodeul.ui.auth;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.SignupTerm;
import java.util.EnumSet;
import org.junit.Test;

public class SignupFormTest {
    @Test public void acceptsOnlyDomesticMobileNumbers() {
        assertEquals("01000000000", SignupForm.phone("010-0000-0000"));
        assertEquals("01000000000", SignupForm.phone("+82 10 0000 0000"));
        for (String value : new String[]{"0212345678", "0101234", "010123456789", "010D00000000"}) {
            assertEquals("", SignupForm.phone(value));
        }
    }

    @Test public void codeIsExactlySixDigitsIncludingLeadingZero() {
        assertTrue(SignupForm.validCode("000123"));
        for (String value : new String[]{"", "1234", "1234567", "12345 ", "12345a"}) {
            assertFalse(SignupForm.validCode(value));
        }
    }

    @Test public void timerDoesNotExtendOrUnderflow() {
        long start = 1_234_567L;
        long deadline = start + SignupForm.CODE_LIFETIME;
        assertEquals("03:00", SignupForm.remaining(deadline, start));
        assertEquals("02:49", SignupForm.remaining(deadline, start + 11_000));
        assertEquals("00:01", SignupForm.remaining(deadline, deadline - 1));
        assertEquals("00:00", SignupForm.remaining(deadline, deadline));
        assertEquals("00:00", SignupForm.remaining(deadline, deadline + 60_000));
        assertEquals(30, SignupForm.secondsLeft(start + SignupForm.RETRY_DELAY, start));
    }

    @Test public void eightCharactersForNewSignupOnly() {
        assertFalse(SignupForm.validPassword("1234567"));
        assertFalse(SignupForm.validPassword("        "));
        assertTrue(SignupForm.validPassword("12345678"));
    }

    @Test public void optionalChoicesNeverReplaceRequiredConsent() {
        EnumSet<SignupTerm> required = EnumSet.of(SignupTerm.PRIVACY, SignupTerm.SERVICE,
                SignupTerm.SENSITIVE, SignupTerm.LOCATION);
        assertTrue(SignupTerm.requiredAccepted(required));
        for (SignupTerm item : required) {
            EnumSet<SignupTerm> other = EnumSet.allOf(SignupTerm.class);
            other.remove(item);
            assertFalse(SignupTerm.requiredAccepted(other));
        }
    }
}
