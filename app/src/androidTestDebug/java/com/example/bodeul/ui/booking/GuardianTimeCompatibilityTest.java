package com.example.bodeul.ui.booking;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;

/** 기기 기본 시간대와 관계없이 예약과 공유 동의 모두 한국 시각으로 보인다. */
@RunWith(AndroidJUnit4.class)
public class GuardianTimeCompatibilityTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final GuardianBookingTextFormatter formatter = new GuardianBookingTextFormatter(context);

    @Test public void bookingAndConsentRollOverAtSeoulMidnight() {
        String boundary = "2026-12-31T15:00:00.000001Z";
        assertEquals("2026-12-31 23:59:59", formatter.time(Instant.parse("2026-12-31T14:59:59Z")));
        assertEquals("2027-01-01 00:00:00", formatter.time(Instant.parse(boundary)));
        assertEquals("2027년 1월 1일 오전 12시 0분", formatter.consentExpiry(boundary));
        assertEquals("2027년 1월 1일 오후 1시 5분", formatter.consentExpiry("2027-01-01T13:05:00+09:00"));
    }

    @Test public void missingConsentExpiryUsesFallbackWithoutInventingATime() {
        String unknown = context.getString(R.string.guardian_sharing_consent_expiry_unknown);
        assertEquals(unknown, formatter.consentExpiry(null));
        assertEquals(unknown, formatter.consentExpiry(""));
        assertEquals("미정", formatter.consentExpiry("미정"));
    }
}
