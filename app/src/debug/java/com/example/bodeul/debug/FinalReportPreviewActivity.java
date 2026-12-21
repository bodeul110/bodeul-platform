package com.example.bodeul.debug;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.FinalReportRepository;
import com.example.bodeul.data.ReportExportAccess;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.ui.report.FinalReportActivity;

/** 테스트가 주입한 메모리 저장소만 사용하며 실제 인증·서버에는 연결하지 않는다. */
public final class FinalReportPreviewActivity extends FinalReportActivity {
    static AuthRepository testAuth;
    static FinalReportRepository testReports;
    static ReportExportAccess testAccess;

    @Override protected ReportExportAccess provideExportAccess() {
        if (testAccess != null) return testAccess;
        return new ReportExportAccess() {
            @Override public boolean isCurrent(String uid) { return false; }
            @Override public Runnable watchAccount(String uid, Runnable onChange) {
                throw new AssertionError("로그인 없이 공유할 수 없습니다.");
            }
            @Override public void verifyPatient(String uid, String patientId, RepositoryCallback<Boolean> callback) {
                callback.onSuccess(false);
            }
        };
    }

    @Override protected AuthRepository provideAuthRepository() {
        if (testAuth == null) throw new IllegalStateException("테스트 인증 저장소가 필요합니다.");
        return testAuth;
    }

    @Override protected FinalReportRepository provideFinalReportRepository() {
        if (testReports == null) throw new IllegalStateException("테스트 리포트 저장소가 필요합니다.");
        return testReports;
    }
}
