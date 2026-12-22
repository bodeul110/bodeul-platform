package com.example.bodeul.domain.model;

import static org.junit.Assert.*;

import org.junit.Test;

public class BookingPlaceTest {
    private final BookingHospitalSelection center = new BookingHospitalSelection("병원", "내과", 37.5, 127);

    @Test public void checksActualDistanceRatherThanRoundedKilometers() {
        BookingPlace near = new BookingPlace(center, "역", "도로 1", 37.54496, 127, 5000);
        BookingPlace far = new BookingPlace(center, "역", "도로 2", 37.54498, 127, 5000);
        assertTrue(near.selectable);
        assertFalse(far.selectable);
        assertEquals("역 (도로 1)", near.label());
        assertEquals("도로 1", new BookingPlace(center, "도로 1", "도로 1", 37.5, 127, 5000).label());
    }

    @Test public void rejectsUnverifiedCoordinatesAndInvalidRange() {
        assertFalse(BookingPlace.hasCenter(null));
        assertFalse(BookingPlace.hasCenter(new BookingHospitalSelection("수기", "내과")));
        assertThrows(IllegalArgumentException.class, () -> new BookingPlace(center, "역", "", 37.5, Double.NaN, 5000));
        assertThrows(IllegalArgumentException.class, () -> new BookingPlace(center, "역", "", 37.5, 127, 5001));
    }
}
