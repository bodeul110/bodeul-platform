package com.example.bodeul.data.coreapi;

import android.content.Context;

import com.example.bodeul.R;
import com.example.bodeul.data.ReportExportAccess;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.firebase.FirebaseSupport;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONObject;

/** Firebase UID와 예약 소유자의 Core 사용자 ID는 서로 다른 식별자다. */
public final class CoreApiReportExportAccess implements ReportExportAccess {
    private final Context context;
    private final FirebaseAuth auth;

    public CoreApiReportExportAccess(Context context) {
        this.context = context.getApplicationContext();
        auth = FirebaseSupport.isConfigured(this.context) ? FirebaseAuth.getInstance() : null;
    }

    @Override public boolean isCurrent(String uid) {
        FirebaseUser current = auth == null ? null : auth.getCurrentUser();
        return current != null && current.getUid().equals(uid);
    }

    @Override public Runnable watchAccount(String uid, Runnable onChange) {
        if (auth == null) throw new IllegalStateException("로그인이 필요합니다.");
        FirebaseAuth.AuthStateListener listener = state -> {
            if (!isCurrent(uid)) onChange.run();
        };
        auth.addAuthStateListener(listener);
        return () -> auth.removeAuthStateListener(listener);
    }

    @Override public void verifyPatient(String uid, String patientId, RepositoryCallback<Boolean> callback) {
        if (!isCurrent(uid)) {
            callback.onSuccess(false);
            return;
        }
        CoreApiAuthenticatedClient client = new CoreApiAuthenticatedClient(context);
        client.executeForAccount(uid, (token, appCheck) -> {
            JSONObject me = client.requestJson("GET", "/api/auth/me", null, token, appCheck);
            return ownsReport(patientId, me);
        }, callback, context.getString(R.string.final_report_export_access_error), "환자 리포트 소유자 확인");
    }

    static boolean ownsReport(String patientId, JSONObject me) {
        return patientId != null && !patientId.trim().isEmpty()
                && "PATIENT".equals(me.opt("role")) && patientId.equals(me.opt("userId"));
    }
}
