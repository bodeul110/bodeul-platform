package com.example.bodeul.data.coreapi;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.AppointmentFollowUpReviewRating;
import com.example.bodeul.domain.model.AppointmentReviewStars;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

public class CoreApiFollowUpClientTest {
    @Test public void scorePayloadOnlyIncludesTheSeenVersionAndThreeIntegers() throws Exception {
        var body = CoreApiFollowUpClient.starsBody(7, new AppointmentReviewStars(1, 5, 3));
        assertEquals(4, body.length());
        assertEquals(7L, body.getLong("version"));
        assertEquals(1, body.getInt("kindness"));
        assertEquals(5, body.getInt("professionalism"));
        assertEquals(3, body.getInt("communication"));
    }

    @Test public void ratingsAndVersionRoundTripWithoutCreatingAnOverallRating() throws Exception {
        var record = CoreApiFollowUpClient.parse(new JSONObject("""
                {"version":12,"reviewStars":{"kindness":4,"professionalism":1,"communication":5}}
                """), "legacy-id");
        assertEquals("legacy-id", record.getRequestId());
        assertEquals(12L, record.getVersion());
        assertEquals(new AppointmentReviewStars(4, 1, 5), record.getReviewStars());
        assertNull(record.getReviewRating());
        assertTrue(record.hasAnySavedAction());
    }

    @Test public void legacyOverallRatingNeverSuppliesTheThreeScores() throws Exception {
        var record = CoreApiFollowUpClient.parse(new JSONObject("""
                {"version":1,"reviewRatingCode":"good","reviewSavedAt":"2026-12-21T05:05:12Z"}
                """), "appointment");
        assertEquals(AppointmentFollowUpReviewRating.GOOD, record.getReviewRating());
        assertNull(record.getReviewStars());
        assertTrue(record.hasSavedReview());
    }

    @Test public void malformedResponsesAreNotZeroRatings() {
        for (String value : new String[]{
                "{\"version\":-1}", "{\"version\":0.5}", "{\"version\":1,\"reviewStars\":{}}",
                "{\"version\":1,\"reviewStars\":{\"kindness\":0,\"professionalism\":5,\"communication\":3}}",
                "{\"version\":1,\"reviewStars\":{\"kindness\":2,\"professionalism\":1.1,\"communication\":5}}"}) {
            assertThrows(JSONException.class, () -> CoreApiFollowUpClient.parse(new JSONObject(value), "appointment"));
        }
        assertThrows(IllegalArgumentException.class, () -> new AppointmentReviewStars(3, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> new AppointmentReviewStars(3, 6, 1));
    }
}
