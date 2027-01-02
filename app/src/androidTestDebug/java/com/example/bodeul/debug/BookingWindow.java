package com.example.bodeul.debug;

import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import java.util.concurrent.TimeoutException;

final class BookingWindow {
    private BookingWindow() {}

    // 복귀 전 마지막 접근성 이벤트가 오래됐으면 waitForIdle만으로는 첫 프레임 직후에 탭할 수 있다.
    static void awaitInputReady(ActivityScenario<?> scenario, int buttonId) {
        long deadline = SystemClock.uptimeMillis() + 5000L;
        long focusedSince = 0L;
        boolean[] ready = {false};
        while (SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity(a -> {
                View button = a.findViewById(buttonId);
                ready[0] = button.hasWindowFocus() && button.isShown() && button.isEnabled() && button.isLaidOut();
            });
            long now = SystemClock.uptimeMillis();
            if (!ready[0]) focusedSince = 0L;
            else if (focusedSince == 0L) focusedSince = now;
            else if (now - focusedSince >= 450L) return;
            SystemClock.sleep(32);
        }
        throw new AssertionError("화면 복귀 후 버튼이 입력 가능한 상태로 유지되지 않았습니다: " + buttonId);
    }

    // Android 7에서 화면을 다시 만들면 이전 입력란의 키보드가 하단 버튼보다 늦게 나타난다.
    static void dismissRestoredKeyboard(ActivityScenario<?> scenario, int buttonId) {
        awaitInputReady(scenario, buttonId);
        androidx.test.espresso.Espresso.closeSoftKeyboard();
        awaitIdle();
    }

    // 기기 애니메이션을 끄지 않고, 전환 도중 이전 창이 탭을 받는 것을 막는다.
    static void awaitIdle() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        try {
            instrumentation.getUiAutomation().waitForIdle(350, 5000);
        } catch (TimeoutException error) {
            throw new AssertionError(error);
        }
    }
}
