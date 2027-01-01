package com.example.bodeul.debug;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.bodeul.data.ManagerPortrait;
import com.example.bodeul.data.QualificationSamples;
import com.example.bodeul.data.QualificationSamples.Kind;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ManagerPortraitPreviewTest {
    private static Bitmap sample(int color) {
        Bitmap image = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888);
        image.eraseColor(color);
        return image;
    }

    @Test public void publicPortraitIsFixedSizeAndOnlyAcceptsCanonicalPixels() {
        String encoded = ManagerPortrait.encode(sample(Color.RED));
        assertEquals(8364, encoded.length());
        Bitmap thumbnail = ManagerPortrait.decode(encoded);
        assertNotNull(thumbnail);
        assertEquals(56, thumbnail.getWidth());
        assertEquals(56, thumbnail.getHeight());
        assertEquals(Color.RED, thumbnail.getPixel(28, 28));
        assertNull(ManagerPortrait.decode("https://example.test/image.jpg"));
        assertNull(ManagerPortrait.decode(encoded.substring(1)));
        assertNull(ManagerPortrait.decode(encoded.substring(0, 8363) + "?"));
        assertNull(ManagerPortrait.decode(""));
    }

    @Test public void supplementalImagesStaySeparateAndLateSelectionCannotCrossAccounts() throws Exception {
        var context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String account = "sample-" + java.util.UUID.randomUUID();
        try {
            QualificationSamples owner = QualificationSamples.forOwner(account);
            Bitmap first = sample(Color.RED), second = sample(Color.BLUE), third = sample(Color.GREEN);
            owner.set(context, Kind.CARE, first);
            owner.set(context, Kind.PRIVATE, second);
            owner.set(context, Kind.DEMENTIA, third);
            assertSame(first, QualificationSamples.forOwner(account).get(Kind.CARE));
            owner.set(context, Kind.CARE, sample(Color.WHITE));
            owner.set(context, Kind.PRIVATE, null);
            assertNotSame(first, owner.get(Kind.CARE));
            assertNull(owner.get(Kind.PRIVATE));
            assertSame(third, owner.get(Kind.DEMENTIA));
            var other = QualificationSamples.forOwner(account + "-other");
            other.load(context);
            owner.set(context, Kind.CARE, first);
            for (Kind k : Kind.values()) {
                assertNull(owner.get(k));
                assertNull(other.get(k));
            }
            QualificationSamples.clear();
            var restored = QualificationSamples.forOwner(account);
            restored.load(context);
            assertEquals(Color.WHITE, restored.get(Kind.CARE).getPixel(1, 1));
            assertNull(restored.get(Kind.PRIVATE));
            assertEquals(Color.GREEN, restored.get(Kind.DEMENTIA).getPixel(1, 1));
            restored.set(context, Kind.CARE, null);
            restored.set(context, Kind.DEMENTIA, null);
            QualificationSamples.clear();
            var cleared = QualificationSamples.forOwner(account);
            cleared.load(context);
            for (Kind k : Kind.values()) assertNull(cleared.get(k));
        } finally {
            var cleanup = QualificationSamples.forOwner(account);
            for (Kind k : Kind.values()) cleanup.set(context, k, null);
            QualificationSamples.clear();
        }
    }
}
