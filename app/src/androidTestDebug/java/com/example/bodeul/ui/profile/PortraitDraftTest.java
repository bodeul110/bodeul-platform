package com.example.bodeul.ui.profile;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.data.ProfileThumbnail;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PortraitDraftTest {
    @Test public void thumbnailIsBoundedAndRejectsOriginals() throws Exception {
        Bitmap source = Bitmap.createBitmap(980, 300, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.GREEN);
        byte[] encoded = ProfileThumbnail.encode(source);
        assertTrue(encoded.length <= ProfileThumbnail.MAX_BYTES);
        Bitmap copy = ProfileThumbnail.decode(encoded);
        assertNotNull(copy);
        assertEquals(200, copy.getWidth());
        assertEquals(200, copy.getHeight());
        assertTrue(Color.green(copy.getPixel(10, 10)) > 240);
        ByteArrayOutputStream original = new ByteArrayOutputStream();
        assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 80, original));
        assertNull(ProfileThumbnail.decode(original.toByteArray()));
        assertNull(ProfileThumbnail.decode(new byte[ProfileThumbnail.MAX_BYTES + 1]));
        assertNull(ProfileThumbnail.decode(new byte[]{1,2,3}));
    }

    @Test public void clearingAccessRemovesTheDraft() {
        Application app = ApplicationProvider.getApplicationContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            PortraitDraft draft = new PortraitDraft(app);
            draft.replace(new byte[]{1});
            assertTrue(draft.edited);
            draft.clear();
            assertNull(draft.photo);
            assertFalse(draft.edited);
            assertFalse(draft.busy);
            draft.onCleared();
        });
    }
}
