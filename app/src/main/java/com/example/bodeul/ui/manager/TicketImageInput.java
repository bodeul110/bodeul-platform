package com.example.bodeul.ui.manager;

import android.graphics.Bitmap;
import android.net.Uri;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import com.example.bodeul.data.SignupImageReader;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 촬영 경로·사진·인식 원문을 화면 복원 상태나 서버에 전달하지 않는다. */
final class TicketImageInput {
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private final ManagerGuideActivity activity;
    private final ActivityResultLauncher<Uri> camera;
    private final ActivityResultLauncher<String[]> gallery;
    private final File directory;
    private File capture;
    private TaskCompletionSource<Bitmap> pending;

    TicketImageInput(ManagerGuideActivity owner) {
        activity = owner;
        directory = new File(owner.getCacheDir(), "ticket-capture");
        camera = owner.registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
            if (capture != null) accept(success ? output(capture) : null);
        });
        gallery = owner.registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::accept);
        owner.getLifecycle().addObserver((LifecycleEventObserver) (source, event) -> {
            if (event == Lifecycle.Event.ON_DESTROY) {
                finish(pending, null);
                discard(capture);
            }
        });
        IO.execute(() -> {
            File[] files = directory.listFiles();
            long expiry = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1);
            if (files != null) for (File file : files) {
                if (file.getName().startsWith("slip-") && file.lastModified() < expiry) discard(file);
            }
        });
    }

    Task<Bitmap> begin(boolean takePhoto) {
        if (pending != null) return Tasks.forResult(null);
        var result = new TaskCompletionSource<Bitmap>();
        pending = result;
        try {
            if (takePhoto) {
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
                capture = File.createTempFile("slip-", ".jpg", directory);
                camera.launch(output(capture));
            } else {
                gallery.launch(new String[]{"image/jpeg", "image/png"});
            }
        } catch (IOException | RuntimeException unavailable) {
            discard(capture);
            capture = null;
            finish(result, null);
        }
        return result.getTask();
    }

    private Uri output(File file) {
        return FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", file);
    }

    private void accept(Uri uri) {
        var result = pending;
        File file = capture;
        capture = null;
        if (uri == null || result == null) {
            discard(file);
            finish(result, null);
            return;
        }
        var resolver = activity.getContentResolver();
        Tasks.call(IO, () -> {
            try {
                return SignupImageReader.readTicket(resolver, uri);
            } finally {
                discard(file);
            }
        }).addOnCompleteListener(read -> {
            Bitmap bitmap = read.isSuccessful() ? read.getResult() : null;
            if (bitmap == null || result != pending) {
                if (bitmap != null) bitmap.recycle();
                finish(result, null);
                return;
            }
            finish(result, bitmap);
        });
    }

    private void finish(TaskCompletionSource<Bitmap> source, Bitmap ticket) {
        if (source == null || pending != source) return;
        pending = null;
        source.trySetResult(ticket);
    }

    private static void discard(File file) {
        if (file != null && file.isFile()) file.delete();
    }
}
