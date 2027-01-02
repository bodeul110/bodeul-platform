package com.example.bodeul.data;

import android.content.ContextWrapper;
import android.graphics.Bitmap;

import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.ManagerSignupDrafts.Kind;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class ManagerSignupRetentionTest {
    @Test public void expiredOrFutureDatedSamplesAreUnreadableAndPurgedWithoutTouchingOtherFiles() throws Exception {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        var app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var directory = new File(app.getCacheDir(), "signup-lifetime-" + UUID.randomUUID());
        assertTrue(directory.mkdir());
        var isolated = new ContextWrapper(app) {
            @Override public File getNoBackupFilesDir() { return directory; }
        };
        var unrelated = new File(directory, "keep");
        String uid = "signup-retention-test";
        var image = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
        try {
            assertTrue(unrelated.createNewFile());
            assertTrue(ManagerSignupDrafts.save(isolated, uid, image, image));
            var samples = directory.listFiles(file -> !file.equals(unrelated));
            assertNotNull(samples);
            assertEquals(2, samples.length);
            long now = System.currentTimeMillis();
            assertTrue(samples[0].setLastModified(now - TimeUnit.HOURS.toMillis(24)));
            assertTrue(samples[1].setLastModified(now + TimeUnit.HOURS.toMillis(1)));
            for (Kind kind : new Kind[]{Kind.PORTRAIT, Kind.PROOF}) {
                assertFalse(ManagerSignupDrafts.available(isolated, uid, kind));
                assertThrows(IOException.class, () -> ManagerSignupDrafts.read(isolated, uid, kind));
            }
            ManagerSignupDrafts.cleanExpired(isolated);
            assertTrue(unrelated.isFile());
            for (File file : samples) assertFalse(file.exists());
        } finally {
            image.recycle();
            for (Kind kind : Kind.values()) ManagerSignupDrafts.remove(isolated, uid, kind);
            unrelated.delete();
            directory.delete();
        }
    }
}
