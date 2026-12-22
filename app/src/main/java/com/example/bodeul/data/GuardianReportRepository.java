package com.example.bodeul.data;

import com.example.bodeul.domain.model.GuardianReportDashboard;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.User;

/**
 * 보호자가 진행 현황과 최종 리포트를 조회할 때 사용하는 저장소 계약이다.
 */
public interface GuardianReportRepository {
    // 현재 로그인한 보호자 기준으로 요청, 세션, 리포트를 한 번에 조회한다.
    void getGuardianDashboard(User currentUser, RepositoryCallback<GuardianReportDashboard> callback);

    // 단건 조회가 없는 저장소에서만 기존 목록을 사용한다.
    default void getGuardianEntry(User user, String requestId, RepositoryCallback<GuardianReportEntry> callback) {
        getGuardianDashboard(user, new RepositoryCallback<GuardianReportDashboard>() {
            @Override public void onSuccess(GuardianReportDashboard dashboard) {
                if (dashboard != null) {
                    for (GuardianReportEntry entry : dashboard.getEntries()) {
                        if (entry != null && requestId.equals(entry.getAppointmentRequest().getId())) {
                            callback.onSuccess(entry);
                            return;
                        }
                    }
                }
                callback.onError("이 동행의 최종 리포트를 조회할 수 없습니다.");
            }
            @Override public void onError(String message) { callback.onError(message); }
        });
    }

    // 화면에서 데모 모드 안내를 분기할 때 사용한다.
    boolean isFirebaseBacked();
}
