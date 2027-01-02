package com.example.bodeul.debug;

import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.TimeoutException;

/** 접근성 창 전환이 멈춘 후에만 실제 탭을 한 번 보낸다. 시스템 애니메이션 설정은 바꾸지 않는다. */
public final class WindowSettled {
    private WindowSettled() {}

    public static void await() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        try {
            instrumentation.getUiAutomation().waitForIdle(400, 5000);
        } catch (TimeoutException error) {
            throw new AssertionError("선택 화면이 안정되지 않았습니다.", error);
        }
    }
}
