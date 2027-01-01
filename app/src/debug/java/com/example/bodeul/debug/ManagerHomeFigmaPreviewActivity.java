package com.example.bodeul.debug;

import android.content.Intent;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.data.MockBodeulRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.mock.MockAuthRepository;
import com.example.bodeul.data.mock.MockManagerRepository;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.manager.ManagerActivity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/** 운영 레이아웃과 이동 요청을 합성 데이터만으로 검사한다. 실제 인증·DB에는 연결하지 않는다. */
public class ManagerHomeFigmaPreviewActivity extends ManagerActivity {
    public Intent lastNavigation;
    public boolean signedOut;
    public boolean retrySucceeds;
    public boolean authFailure;
    public boolean patientRole;
    public boolean profileFailure;
    public int appointmentLoads;
    public int saves;
    public String savedNote;
    public RepositoryCallback<List<AppointmentRequest>> pendingAppointments;
    public RepositoryCallback<ManagerHomeProfile> pendingSave;
    public User user;
    public int matchSubmissions;
    public int matchDetailLoads;
    public int instructionLoads;
    public Runnable deliverInstructions;
    public int offerLoads;
    public String filterSex;
    public Integer filterMinAge;
    public Integer filterMaxAge;
    public RepositoryCallback<ManagerMatchOffer.Result> pendingClaim;
    public RepositoryCallback<List<ManagerMatchOffer>> pendingOffers;
    private ManagerMatchOffer confirmed;

    public static List<ManagerMatchOffer> offers() {
        List<ManagerMatchOffer> items = new ArrayList<>();
        String[] hospitals = {"서울대학교병원", "고려대학교 안암병원", "강북삼성병원", "성바오로 병원",
                "아주 길게 표시되는 이름의 검증용 대학병원 부속 진료센터", "가천대학교병원"};
        for (int i = 0; i < hospitals.length; i++) {
            String clock = String.format(Locale.ROOT, " %02d:", 13 + i);
            items.add(new ManagerMatchOffer(new UUID(42, i + 1), i, hospitals[i], today() + clock + "00",
                    i == 1 ? "" : today() + clock + "30"));
        }
        return items;
    }

    private AppointmentRequest matchedRequest() {
        AppointmentRequest request = new AppointmentRequest(confirmed.getId().toString(), "synthetic-patient", "",
                confirmed.getHospital(), "신경과", confirmed.getMeetingAt(), "합성 만남 장소", "검증용 전달사항",
                AppointmentStatus.MATCHED, "synthetic-manager", "합성환자", "010-0000-0000", "", "", "", "");
        request.setHospitalAppointmentAt(confirmed.getHospitalAt());
        return request;
    }

    private String mode() { return getIntent().getStringExtra("scenario"); }

    public int hospitalSearches;

    @Override protected void searchMatchHospital(String hospital, KakaoLocalPlaceSearchClient.KeywordCallback callback) {
        hospitalSearches++;
        if ("추가검증병원9".equals(hospital) && !retrySucceeds) {
            callback.onError("합성 지역 검색 오류");
            return;
        }
        String address = switch (hospital) {
            case "서울대학교병원" -> "서울 종로구 검증로 1";
            case "고려대학교 안암병원" -> "서울 성북구 검증로 2";
            case "강북삼성병원" -> "서울 종로구 검증로 3";
            case "가천대학교병원" -> "인천 남동구 검증로 5";
            case "추가검증병원9" -> "서울 종로구 검증로 9";
            default -> "";
        };
        callback.onSuccess(address.isEmpty() || "match-map-missing".equals(mode()) ? Collections.emptyList()
                : Collections.singletonList(new KakaoPlaceCoordinate(hospital, 37.5, 127.0, address)));
    }

    @Override protected AuthRepository provideAuthRepository() {
        return new MockAuthRepository(new MockBodeulRepository()) {
            @Override public void getCurrentUser(RepositoryCallback<User> callback) {
                if (authFailure || "auth-error".equals(mode())) { callback.onError("합성 인증 오류"); return; }
                String name = "long-name".equals(mode()) ? "아주긴이름을사용하는합성검증매니저" : "합성";
                user = new User("synthetic-manager", patientRole || "wrong-role".equals(mode()) ? UserRole.PATIENT : UserRole.MANAGER,
                        name, "manager@example.invalid", "01000000000");
                callback.onSuccess(user);
            }
            @Override public void signOut() { signedOut = true; }
        };
    }

    @Override protected ManagerRepository provideManagerRepository() {
        return new MockManagerRepository(new MockBodeulRepository()) {
            @Override public boolean supportsDirectMatching() { return !"match-legacy".equals(mode()); }
            @Override public boolean supportsAssignmentRelease() { return "match-assignment".equals(mode()); }
            @Override public boolean supportsAppointmentSelection() { return true; }
            @Override public void getManagerSchedule(String uid, RepositoryCallback<ManagerSchedule> callback) {
                getManagerAppointments(uid, new RepositoryCallback<List<AppointmentRequest>>() {
                    @Override public void onSuccess(List<AppointmentRequest> rows) {
                        java.util.Map<String, ManagerSchedule.Action> actions = new java.util.HashMap<>();
                        if ("active".equals(mode())) {
                            actions.put(activeDashboard().getAppointmentRequest().getId(), ManagerSchedule.Action.START);
                            actions.put("ongoing", ManagerSchedule.Action.RESUME);
                        }
                        callback.onSuccess(new ManagerSchedule(rows, actions, "actions-error".equals(mode())));
                    }
                    @Override public void onError(String message) { callback.onError(message); }
                });
            }
            @Override public boolean isManagerProfileEnabled() {
                return "match-filters".equals(mode()) || "match-filter-error".equals(mode())
                        || "match-filter-pages".equals(mode());
            }
            @Override public void getMatchOffers(String uid, String sex, Integer minAge, Integer maxAge,
                                                  RepositoryCallback<List<ManagerMatchOffer>> callback) {
                filterSex = sex;
                filterMinAge = minAge;
                filterMaxAge = maxAge;
                getMatchOffers(uid, callback);
            }
            @Override public void getMatchOffers(String uid, RepositoryCallback<List<ManagerMatchOffer>> callback) {
                offerLoads++;
                if ("match-denied".equals(mode())) { callback.onError(MESSAGE_MATCH_APPROVAL); return; }
                if ("match-pending".equals(mode()) && !retrySucceeds) { pendingOffers = callback; return; }
                if ("match-error".equals(mode()) && !retrySucceeds) { callback.onError("합성 오류"); return; }
                if ("match-filter-error".equals(mode()) && filterSex != null) { callback.onError("합성 오류"); return; }
                List<ManagerMatchOffer> items = offers();
                if ("match-filter-pages".equals(mode()) && filterSex != null) {
                    items.clear();
                    for (int i = 1; i <= 9; i++) {
                        items.add(new ManagerMatchOffer(new UUID(55, i), i, "추가검증병원" + i, today() + " 13:00", ""));
                    }
                } else if (isManagerProfileEnabled()) {
                    // 조건은 서버 역할을 하는 이 합성 저장소에서만 판별한다.
                    int[] ages = {79, 26, 39, 48, 42, 82};
                    for (int i = items.size() - 1; i >= 0; i--) {
                        String sex = i % 2 == 0 ? "FEMALE" : "MALE";
                        if ((filterSex != null && !filterSex.equals(sex))
                                || (filterMinAge != null && ages[i] < filterMinAge)
                                || (filterMaxAge != null && ages[i] > filterMaxAge)) items.remove(i);
                    }
                }
                if (confirmed != null) items.removeIf(item -> item.getId().equals(confirmed.getId()));
                callback.onSuccess("empty".equals(mode()) ? Collections.emptyList() : items);
            }

            @Override public void claimMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<ManagerMatchOffer.Result> callback) {
                matchSubmissions++;
                if ("match-wait".equals(mode())) { pendingClaim = callback; return; }
                if ("match-lost".equals(mode())) { callback.onError("결과 미수신"); return; }
                if ("match-taken".equals(mode())) { callback.onSuccess(ManagerMatchOffer.Result.TAKEN); return; }
                if ("match-changed".equals(mode())) { callback.onSuccess(ManagerMatchOffer.Result.CHANGED); return; }
                confirmed = offer;
                callback.onSuccess(ManagerMatchOffer.Result.CONFIRMED);
            }

            @Override public void getConfirmedMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<AppointmentRequest> callback) {
                matchDetailLoads++;
                if ("match-detail-error".equals(mode()) || confirmed != offer) callback.onError("합성 상세 오류");
                else callback.onSuccess(matchedRequest());
            }

            @Override public void getAssignedInstructions(String uid, String id, RepositoryCallback<AppointmentRequest> callback) {
                instructionLoads++;
                AppointmentRequest request = matchedRequest();
                if (!request.getId().equals(id) || !uid.equals(request.getManagerUserId())) {
                    callback.onError("합성 배정 불일치");
                    return;
                }
                request.setCareDetails(new BookingCareDetails("FEMALE", 42, 165, 60,
                        Collections.singletonList("새로 조회한 질문"), "01000000000"));
                if ("match-notes-wait".equals(mode())) deliverInstructions = () -> callback.onSuccess(request);
                else callback.onSuccess(request);
            }

            @Override public void getManagerAppointments(String uid, RepositoryCallback<List<AppointmentRequest>> callback) {
                appointmentLoads++;
                if (confirmed != null) {
                    List<AppointmentRequest> assigned = requests();
                    assigned.add(matchedRequest());
                    callback.onSuccess(assigned);
                    return;
                }
                if ("loading".equals(mode())) { pendingAppointments = callback; return; }
                if (("error".equals(mode()) || "partial-error".equals(mode())) && !retrySucceeds) {
                    callback.onError("합성 매칭 오류"); return;
                }
                callback.onSuccess("empty".equals(mode()) || "long-name".equals(mode()) || retrySucceeds
                        ? Collections.emptyList() : requests());
            }
            @Override public void getManagerDashboard(String uid, RepositoryCallback<ManagerDashboard> callback) {
                if ("session-error".equals(mode()) && !retrySucceeds) { callback.onError("합성 세션 오류"); return; }
                if ("active".equals(mode()) || "partial-error".equals(mode())) callback.onSuccess(activeDashboard());
                else callback.onError(ManagerRepository.MESSAGE_NO_ACTIVE_SESSION);
            }
            @Override public void getManagerHomeProfile(String uid, RepositoryCallback<ManagerHomeProfile> callback) {
                if (profileFailure || "profile-error".equals(mode())) { callback.onError("합성 프로필 오류"); return; }
                if (mode() != null && mode().startsWith("documents-")) {
                    ManagerDocumentStatus status = switch (mode()) {
                        case "documents-pending" -> ManagerDocumentStatus.PENDING_REVIEW;
                        case "documents-rejected" -> ManagerDocumentStatus.REJECTED;
                        default -> ManagerDocumentStatus.APPROVED;
                    };
                    List<ManagerDocumentFileMetadata> files = "documents-missing".equals(mode()) ? Collections.emptyList()
                            : Collections.singletonList(new ManagerDocumentFileMetadata(
                                    ManagerDocumentFileType.LICENSE, "preview/license.jpg", "license.jpg", "image/jpeg", 1L));
                    callback.onSuccess(new ManagerHomeProfile("합성 서류", "", status, "", 1L, 0L, "", files));
                    return;
                }
                callback.onSuccess(new ManagerHomeProfile("합성 서류", savedNote == null ? "평일 오전 가능" : savedNote));
            }
            @Override public void saveManagerAvailabilitySummary(String uid, String value, RepositoryCallback<ManagerHomeProfile> callback) {
                saves++;
                savedNote = value;
                pendingSave = callback;
                if (!"saving".equals(mode())) callback.onSuccess(new ManagerHomeProfile("합성 서류", value));
            }
        };
    }

    public static ManagerDashboard activeDashboard() {
        MockBodeulRepository source = new MockBodeulRepository();
        for (User manager : source.getUsersByRole(UserRole.MANAGER)) {
            ManagerDashboard result = source.getManagerDashboard(manager.getId());
            if (result != null) return result;
        }
        throw new IllegalStateException("합성 활성 동행이 없습니다.");
    }

    public static List<AppointmentRequest> requests() {
        List<AppointmentRequest> result = new ArrayList<>();
        result.add(request(activeDashboard().getAppointmentRequest().getId(), AppointmentStatus.MATCHED, today() + " 10:30"));
        result.add(request("ongoing", AppointmentStatus.IN_PROGRESS, today() + " 14:30"));
        result.add(request("completed", AppointmentStatus.COMPLETED, "2026-01-01 10:30"));
        result.add(request("canceled", AppointmentStatus.CANCELED, today() + " 16:30"));
        result.add(request("undated", AppointmentStatus.REQUESTED, ""));
        return result;
    }

    private static AppointmentRequest request(String id, AppointmentStatus status, String date) {
        return new AppointmentRequest(id, "synthetic-patient", "", "합성 병원 " + id, "내과", date, "병원 정문", "", status, "synthetic-manager");
    }

    public static String today() {
        SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        formatter.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        return formatter.format(new Date());
    }

    @Override public void startActivity(Intent intent) { lastNavigation = intent; }
}
