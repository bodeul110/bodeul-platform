package com.example.bodeul.debug;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.core.content.FileProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.data.ManagerDocumentUploadPolicy;
import com.example.bodeul.data.SignupImageReader;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;

@RunWith(AndroidJUnit4.class)
public class SignupImageReaderTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File file;
    private Uri uri;

    @Before public void setUp() throws IOException {
        File directory = new File(context.getCacheDir(), "companion-chat-attachments");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        file = File.createTempFile("signup-sample-", ".jpg", directory);
        uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
    }

    @After public void cleanup() {
        if (file != null) assertTrue(file.delete());
    }

    private void jpeg() throws IOException {
        Bitmap bmp = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(file)) {
            assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 95, output));
        } finally {
            bmp.recycle();
        }
    }

    @Test public void previewIsReducedAndKeepsAspectRatio() throws IOException {
        jpeg();
        Bitmap preview = SignupImageReader.read(context.getContentResolver(), uri);
        assertTrue(preview.getWidth() <= 768);
        assertEquals(preview.getWidth(), 2 * preview.getHeight());
    }

    @Test public void validHeaderDoesNotOverrideByteLimit() throws IOException {
        jpeg();
        try (RandomAccessFile input = new RandomAccessFile(file, "rw")) {
            input.setLength(ManagerDocumentUploadPolicy.MAX_FILE_SIZE_BYTES + 1);
        }
        reject(uri);
    }

    @Test public void extensionAloneDoesNotCountAsAnImage() throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[]{1, 2, 3});
        }
        reject(uri);
    }

    @Test public void localFileUriIsNotAllowed() throws IOException {
        jpeg();
        reject(Uri.fromFile(file));
    }

    private void reject(Uri candidate) {
        try {
            SignupImageReader.read(context.getContentResolver(), candidate);
            fail("허용되지 않은 이미지가 열렸습니다.");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
