package com.example.bodeul.data.coreapi;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.bodeul.data.QualificationReview.Status;
import com.example.bodeul.data.QualificationSamples.Kind;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import static com.example.bodeul.data.coreapi.CoreApiManagerProfileClient.qualificationBody;
import static com.example.bodeul.data.coreapi.CoreApiManagerProfileClient.reviews;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QualificationReviewPixelsTest {
    private static JSONObject saved(String pixels, String status) throws JSONException {
        JSONObject item = new JSONObject().put("kind", "CARE").put("version", 1)
                .put("status", status).put("image", pixels).put("updatedAt", "2027-01-01T00:00:00+09:00");
        return new JSONObject().put("items", new JSONArray().put(item));
    }

    @Test public void landscapeAndPortraitAreContainedInWhiteSquareWithoutMetadata() throws Exception {
        for (boolean landscape : new boolean[]{true, false}) {
            Bitmap sample = Bitmap.createBitmap(landscape ? 180 : 90, landscape ? 90 : 180, Bitmap.Config.ARGB_8888);
            sample.eraseColor(Color.RED);
            JSONObject request = qualificationBody(Kind.CARE, 0, sample);
            assertEquals(3, request.length());
            assertEquals(0, request.getLong("version"));
            assertFalse(request.has("status"));
            String pixels = request.getString("image");
            assertEquals(43692, pixels.length());
            assertEquals(32768, Base64.decode(pixels, Base64.NO_WRAP).length);
            var row = reviews(saved(pixels, "PENDING"), request).get(0);
            assertEquals(Status.PENDING, row.status());
            Bitmap thumb = row.image();
            assertNotNull(thumb);
            assertEquals(128, thumb.getWidth());
            assertEquals(128, thumb.getHeight());
            assertEquals(Bitmap.Config.RGB_565, thumb.getConfig());
            assertEquals(Color.RED, thumb.getPixel(64, 64));
            assertEquals(landscape ? Color.WHITE : Color.RED, thumb.getPixel(64, 10));
            assertEquals(landscape ? Color.RED : Color.WHITE, thumb.getPixel(10, 64));
        }
    }

    @Test public void acceptsReviewResultsOnlyFromReadAndRejectsDamagedOrSubstitutedPixels() throws Exception {
        Bitmap sample = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        sample.eraseColor(Color.BLUE);
        JSONObject request = qualificationBody(Kind.CARE, 0, sample);
        String pixels = request.getString("image");
        for (String status : new String[]{"APPROVED", "REJECTED"}) {
            var response = saved(pixels, status);
            assertEquals(Status.valueOf(status), reviews(response, null).get(0).status());
            assertThrows(JSONException.class, () -> reviews(response, request));
        }
        sample.eraseColor(Color.RED);
        String other = qualificationBody(Kind.CARE, 0, sample).getString("image");
        assertThrows(JSONException.class, () -> reviews(saved(other, "PENDING"), request));
        assertThrows(JSONException.class, () -> reviews(saved(pixels.substring(1), "PENDING"), null));
        assertThrows(JSONException.class, () -> reviews(saved("?" + pixels.substring(1), "PENDING"), null));
        assertThrows(JSONException.class, () -> reviews(saved(pixels, "REMOVED"), null));
    }
}
