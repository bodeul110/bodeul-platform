package com.example.bodeul.ui.common;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.LayoutRes;

public final class DialogContent {
    private DialogContent() {}

    public static View inflate(LayoutInflater inflater, @LayoutRes int layout) {
        // 바텀시트와 알림 창은 본문을 나중에 부착하므로 같은 종류의 부모로 XML 배치 속성만 읽는다.
        return inflater.inflate(layout, new FrameLayout(inflater.getContext()), false);
    }
}
