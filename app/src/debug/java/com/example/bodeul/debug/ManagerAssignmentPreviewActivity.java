package com.example.bodeul.debug;

import android.content.Intent;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.MockBodeulRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.data.mock.MockAuthRepository;
import com.example.bodeul.data.mock.MockManagerRepository;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.ManagerSchedule.Action;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.manager.ManagerAssignmentActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 합성 예약만 사용하며 외부 인증과 지도 검색을 호출하지 않는다. */
public class ManagerAssignmentPreviewActivity extends ManagerAssignmentActivity {
    public Intent navigation;
    public RepositoryCallback<ManagerSchedule> pending;
    public RepositoryCallback<AppointmentRequest> pendingInstructions;
    public int instructionLoads;
    public boolean patient;
    public int loads;

    private String scenario() { return getIntent().getStringExtra("scenario"); }

    @Override protected AuthRepository provideAuthRepository() {
        return new MockAuthRepository(new MockBodeulRepository()) {
            @Override public void getCurrentUser(RepositoryCallback<User> callback) {
                UserRole role = patient || "patient".equals(scenario()) ? UserRole.PATIENT : UserRole.MANAGER;
                callback.onSuccess(new User("demo-manager", role, "검증", "manager@example.invalid", "01000000000"));
            }
        };
    }

    @Override protected void searchMatchHospital(String name, KakaoLocalPlaceSearchClient.KeywordCallback callback) {
        if ("no-map".equals(scenario())) callback.onError("합성 위치 오류");
        else callback.onSuccess(List.of(new KakaoPlaceCoordinate(name, 37.5, 127.0, "서울 종로구 검증로 1")));
    }

    @Override protected ManagerRepository provideManagerRepository() {
        return new MockManagerRepository(new MockBodeulRepository()) {
            @Override public boolean isKnownAppointmentAlias(String first, String second) {
                return "mapped".equals(scenario()) && AppointmentInboxPreviewActivity.ID.equals(first)
                        && "selected".equals(second);
            }

            @Override public void getAssignedInstructions(String uid, String id, RepositoryCallback<AppointmentRequest> callback) {
                instructionLoads++;
                if (!"demo-manager".equals(uid) || !"selected".equals(id) || "care-error".equals(scenario())) {
                    callback.onError("합성 조회 오류");
                    return;
                }
                if ("care-pending".equals(scenario())) {
                    pendingInstructions = callback;
                    return;
                }
                callback.onSuccess(instructions(scenario()));
            }

            @Override public void getManagerSchedule(String uid, RepositoryCallback<ManagerSchedule> callback) {
                loads++;
                if ("pending".equals(scenario())) { pending = callback; return; }
                if ("failed".equals(scenario()) && loads == 1) { callback.onError("합성 실패"); return; }
                callback.onSuccess(schedule(scenario()));
            }
        };
    }

    public static AppointmentRequest instructions(String mode) {
        for (AppointmentRequest request : schedule(mode).appointments) {
            if (!"selected".equals(request.getId())) continue;
            if ("care".equals(mode)) {
                request.setCareDetails(new BookingCareDetails("MALE", 57, 170, 65,
                        List.of("검증용 질문", "추가 질문"), "01000000000"));
            }
            return request;
        }
        throw new AssertionError("검증용 매칭이 없습니다.");
    }

    public static ManagerSchedule schedule(String scenario) {
        List<AppointmentRequest> rows = new ArrayList<>(ManagerHomeFigmaPreviewActivity.requests());
        AppointmentStatus status = switch (scenario) {
            case "done", "retry" -> AppointmentStatus.COMPLETED;
            case "canceled" -> AppointmentStatus.CANCELED;
            case "ready" -> AppointmentStatus.MATCHED;
            case "new" -> AppointmentStatus.REQUESTED;
            default -> AppointmentStatus.IN_PROGRESS;
        };
        AppointmentRequest selected = new AppointmentRequest("selected", "demo-patient", "", "서울대학교병원",
                "신경과", "2026-09-14 14:00", "혜화역 1번 출구", "천천히 말씀해 주세요.\n검증용 전달사항",
                status, "demo-manager", "합성환자", "010-0000-0000", "", "", "", "");
        selected.setHospitalAppointmentAt("2026-09-14 14:20");
        if (!"removed".equals(scenario)) rows.add(selected);
        if ("duplicate".equals(scenario)) rows.add(selected);
        Action action = switch (scenario) {
            case "ready" -> Action.START;
            case "ended" -> Action.JOURNAL;
            case "retry" -> Action.REPORT_RETRY;
            case "done", "canceled", "unknown" -> Action.NONE;
            default -> Action.RESUME;
        };
        return new ManagerSchedule(rows, Map.of("selected", action), "unavailable".equals(scenario));
    }

    @Override public void startActivity(Intent intent) { navigation = intent; }
}
