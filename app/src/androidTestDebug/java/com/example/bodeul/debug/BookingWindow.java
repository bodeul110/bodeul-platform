package com.example.bodeul.debug;

import androidx.test.platform.app.InstrumentationRegistry;

import java.util.concurrent.TimeoutException;

final class BookingWindow {
    private BookingWindow() {}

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
