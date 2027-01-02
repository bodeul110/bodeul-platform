package com.example.bodeul.debug;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** 별도 테스트 패키지의 결과 브로드캐스트 대신 예약 화면의 실제 결과 계약을 사용한다. */
final class BookingResultScenario<A extends Activity> implements AutoCloseable {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final ActivityScenario<BookingFigmaPreviewActivity> host;
    private final CountDownLatch delivered = new CountDownLatch(1);
    private final Class<A> target;
    private Instrumentation.ActivityResult result;

    static <A extends Activity> BookingResultScenario<A> open(Class<A> target, Intent request) {
        var run = new BookingResultScenario<>(target);
        try {
            run.host.onActivity(caller -> caller.getActivityResultRegistry().register(
                    "booking-selection", new ActivityResultContracts.StartActivityForResult(), response -> {
                        run.result = new Instrumentation.ActivityResult(response.getResultCode(), response.getData());
                        run.delivered.countDown();
                    }).launch(request));
            run.awaitScreen(null);
            return run;
        } catch (RuntimeException | Error failure) {
            run.close();
            throw failure;
        }
    }

    private BookingResultScenario(Class<A> target) {
        this.target = target;
        host = ActivityScenario.launch(BookingFigmaPreviewActivity.class);
    }

    private A current() {
        for (Activity activity : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
            if (target.isInstance(activity)) return target.cast(activity);
        }
        return null;
    }

    private A awaitScreen(A previous) {
        var active = new AtomicReference<A>();
        long end = android.os.SystemClock.uptimeMillis() + 7000;
        do {
            instrumentation.runOnMainSync(() -> active.set(current()));
            if (active.get() != null && active.get() != previous) return active.get();
            android.os.SystemClock.sleep(32);
        } while (android.os.SystemClock.uptimeMillis() < end);
        throw new AssertionError("선택 화면을 열지 못했습니다: " + target.getSimpleName());
    }

    void onActivity(Consumer<A> block) {
        A screen = awaitScreen(null);
        instrumentation.runOnMainSync(() -> block.accept(screen));
    }

    void recreate() {
        A old = awaitScreen(null);
        instrumentation.runOnMainSync(old::recreate);
        awaitScreen(old);
        WindowSettled.await();
    }

    Instrumentation.ActivityResult getResult() {
        try {
            if (delivered.await(7, TimeUnit.SECONDS)) return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
        throw new AssertionError("예약 화면이 선택 결과를 받지 못했습니다: " + target.getSimpleName());
    }

    @Override public void close() {
        try {
            instrumentation.runOnMainSync(() -> {
                A screen = current();
                if (screen != null) screen.finish();
            });
            instrumentation.waitForIdleSync();
        } finally {
            host.close();
        }
    }
}
