package com.example.bodeul.ui.booking;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.BookingManagerGenderPreference;
import com.example.bodeul.domain.model.BookingPaymentMethod;

import org.junit.Test;

public class BookingMatchEligibilityTest {
    @Test public void previewPaymentsOnlySupportAnyGenderInNewRequests() {
        for (BookingPaymentMethod method : new BookingPaymentMethod[]{
                BookingPaymentMethod.CARD, BookingPaymentMethod.BANK_TRANSFER}) {
            assertTrue(BookingMatchEligibility.supportsPreference(true, null, method, BookingManagerGenderPreference.ANY));
            assertFalse(BookingMatchEligibility.supportsPreference(true, null, method, BookingManagerGenderPreference.FEMALE));
            assertFalse(BookingMatchEligibility.supportsPreference(true, null, method, BookingManagerGenderPreference.MALE));
        }
    }

    @Test public void ordinaryBookingsPreserveManagerPreferences() {
        for (BookingPaymentMethod method : BookingPaymentMethod.values()) {
            assertTrue(BookingMatchEligibility.supportsPreference(false, null, method, BookingManagerGenderPreference.MALE));
        }
        assertTrue(BookingMatchEligibility.supportsPreference(true, null,
                BookingPaymentMethod.ON_SITE, BookingManagerGenderPreference.FEMALE));
    }
}
