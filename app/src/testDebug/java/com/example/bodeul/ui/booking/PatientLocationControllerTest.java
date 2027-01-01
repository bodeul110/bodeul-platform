package com.example.bodeul.ui.booking;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PatientLocationControllerTest {
    @Test public void fastGuardianClockTreatsPointAsExpired() {
        assertEquals(0, PatientLocationController.expiryDelayMs(100_000, 101_000));
        assertEquals(0, PatientLocationController.expiryDelayMs(100_000, 100_000));
    }

    @Test public void displayNeverExtendsBeyondTwoMinutes() {
        assertEquals(5_000, PatientLocationController.expiryDelayMs(105_000, 100_000));
        assertEquals(120_000, PatientLocationController.expiryDelayMs(300_000, 100_000));
    }
}
