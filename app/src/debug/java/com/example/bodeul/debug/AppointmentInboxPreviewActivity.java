package com.example.bodeul.debug;

import android.content.Intent;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.AppointmentNotice.Kind;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.notifications.AppointmentInboxActivity;

import java.util.ArrayList;
import java.util.List;

public final class AppointmentInboxPreviewActivity extends AppointmentInboxActivity {
    public static final long VISIT = 1893424200000L;
    public static final String ID = "ad9ac414-52e2-4838-b248-d7a0b23451a1";
    public static final String OTHER_ID = "f68c7923-325d-4c7b-8baa-29d2220855b6";
    public Intent target;
    public String mode;
    public int calls;
    public RepositoryCallback<List<AppointmentNotice>> pending;

    @Override protected void loadUser(RepositoryCallback<User> callback) {
        if (mode == null) mode = getIntent().getStringExtra("mode");
        if ("logged-out".equals(mode)) {
            callback.onError("인증 종료");
            return;
        }
        UserRole role = "manager".equals(mode) ? UserRole.MANAGER
                : "guardian".equals(mode) ? UserRole.GUARDIAN : UserRole.PATIENT;
        callback.onSuccess(new User("synthetic-" + role, role, "합성 계정", "", ""));
    }

    @Override protected void loadNotices(User user, RepositoryCallback<List<AppointmentNotice>> callback) {
        calls++;
        if ("error".equals(mode) && calls == 1) {
            callback.onError("내부 오류는 표시하지 않습니다.");
            return;
        }
        if ("pending".equals(mode)) {
            pending = callback;
            return;
        }
        List<AppointmentNotice> result = new ArrayList<>();
        if (!"empty".equals(mode)) {
            long until = System.currentTimeMillis() + 3600000L;
            long occurred = 1786366800000L;
            for (Kind kind : new Kind[]{Kind.MATCHED, Kind.PREVIEW_DEPOSIT_DUE, Kind.CANCELED,
                    Kind.STARTED, Kind.COMPLETED}) {
                String id = kind == Kind.CANCELED ? OTHER_ID : ID;
                result.add(new AppointmentNotice(id, kind, VISIT, occurred, kind == Kind.PREVIEW_DEPOSIT_DUE ? until : 0));
                occurred -= 86400000L;
            }
        }
        callback.onSuccess(result);
    }

    @Override protected boolean previewEnabled() { return !"release".equals(mode); }
    @Override protected void loadUnread(User user, RepositoryCallback<Integer> callback) {
        callback.onSuccess("unread".equals(mode) ? 2 : 0);
    }
    @Override public void startActivity(Intent intent) { target = intent; }
}
