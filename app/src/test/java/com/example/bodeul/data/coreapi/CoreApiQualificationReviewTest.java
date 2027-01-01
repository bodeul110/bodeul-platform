package com.example.bodeul.data.coreapi;

import com.example.bodeul.data.QualificationReview.Status;
import com.example.bodeul.data.QualificationSamples.Kind;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static com.example.bodeul.data.coreapi.CoreApiManagerProfileClient.qualificationBody;
import static com.example.bodeul.data.coreapi.CoreApiManagerProfileClient.reviews;
import static org.junit.Assert.*;

public class CoreApiQualificationReviewTest {
    private static JSONObject removed() throws JSONException {
        return new JSONObject().put("kind", "PRIVATE").put("version", 3L).put("status", "REMOVED")
                .put("image", "").put("updatedAt", "2026-12-25T16:02:44.123456Z");
    }

    private static JSONObject result(JSONObject... rows) throws JSONException {
        JSONArray items = new JSONArray();
        for (JSONObject row : rows) items.put(row);
        return new JSONObject().put("items", items);
    }

    @Test public void removalCarriesOnlyKindPreviousVersionAndEmptyImage() throws Exception {
        JSONObject request = qualificationBody(Kind.PRIVATE, 2, null);
        assertEquals(3, request.length());
        assertEquals("PRIVATE", request.getString("kind"));
        assertEquals(2, request.getLong("version"));
        assertEquals("", request.getString("image"));
        var rows = reviews(result(removed()), request);
        var review = rows.get(0);
        assertEquals(Kind.PRIVATE, review.kind());
        assertEquals(Status.REMOVED, review.status());
        assertEquals(3, review.version());
        assertNull(review.image());
        assertEquals("2026-12-25T16:02:44.123456Z", review.updatedAt());
        assertFalse(review.toString().contains(review.updatedAt()));
        assertThrows(UnsupportedOperationException.class, rows::clear);
        assertThrows(JSONException.class, () -> qualificationBody(null, 2, null));
        assertThrows(JSONException.class, () -> qualificationBody(Kind.CARE, 0, null));
        assertThrows(JSONException.class, () -> qualificationBody(Kind.CARE, -1, null));
        assertThrows(JSONException.class, () -> qualificationBody(Kind.CARE, Long.MAX_VALUE, null));
    }

    @Test public void staleSkippedAndDifferentChangesAreNotConfirmed() throws Exception {
        JSONObject request = qualificationBody(Kind.PRIVATE, 2, null);
        assertTrue(reviews(result(), null).isEmpty());
        assertThrows(JSONException.class, () -> reviews(result(), request));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("kind", "CARE")), request));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("version", 2)), request));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("version", 4)), request));
    }

    @Test public void invalidRowsRejectWholeList() throws Exception {
        assertThrows(JSONException.class, () -> reviews(result(removed(), removed()), null));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("kind", "OTHER")), null));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("status", "UNKNOWN")), null));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("status", "PENDING")), null));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("image", "leftover")), null));
        assertThrows(JSONException.class, () -> reviews(result(removed().put("status", "APPROVED")
                .put("image", "https://example.invalid/a")), null));
        for (Object wrong : new Object[]{0, -1, "1", 1.0, JSONObject.NULL}) {
            assertThrows(JSONException.class, () -> reviews(result(removed().put("version", wrong)), null));
        }
        for (String wrong : new String[]{"", "2026-02-29T12:30:05Z", "2026-02-01T12:30:05", "2026-02-01T12:30:05Z!"}) {
            assertThrows(JSONException.class, () -> reviews(result(removed().put("updatedAt", wrong)), null));
        }
    }
}
