package com.example.bodeul.data.coreapi;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.UserRole;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class CoreApiManagerProfileClient {
    private static final String OWN_PATH = "/api/appointments/manager-matches/profile";
    private final CoreApiAuthenticatedClient http;

    CoreApiManagerProfileClient(CoreApiAuthenticatedClient http) {
        this.http = http;
    }

    static boolean enabled() {
        return BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW && BuildConfig.CARE_DETAILS_PREVIEW;
    }

    void getOwn(String uid, RepositoryCallback<ManagerPublicProfile> callback) {
        http.executeForAccount(uid, (token, check) -> {
            try {
                return parse(http.requestJson("GET", OWN_PATH, null, token, check), UserRole.MANAGER);
            } catch (SocketException | SocketTimeoutException | UnknownHostException | EOFException error) {
                // 인증 거부·응답 파싱 오류와 달리 재조회로 복구할 수 있는 통신 장애만 구별한다.
                throw new CoreApiAuthenticatedClient.ApiException(0, ManagerRepository.MESSAGE_PROFILE_CONNECTION_LOST);
            }
        }, callback, "내 프로필을 불러오지 못했습니다.", "내 매니저 프로필");
    }

    void getAssigned(String uid, String coreId, UserRole role, RepositoryCallback<ManagerPublicProfile> callback) {
        http.executeForAccount(uid, (token, check) -> parse(
                http.requestJson("GET", assignedPath(coreId), null, token, check), role),
                callback, "담당 매니저 프로필을 불러오지 못했습니다.", "담당 매니저 프로필");
    }

    void save(String uid, String introduction, long version, RepositoryCallback<ManagerPublicProfile> callback) {
        http.executeForAccount(uid, (token, check) -> {
            JSONObject body = editBody(introduction, version);
            ManagerPublicProfile saved;
            try {
                saved = parse(http.requestJson("POST", OWN_PATH, body, token, check), UserRole.MANAGER);
            } catch (CoreApiAuthenticatedClient.ApiException error) {
                if (error.getStatusCode() == 401 || error.getStatusCode() == 403) {
                    throw new CoreApiAuthenticatedClient.ApiException(error.getStatusCode(),
                            ManagerRepository.MESSAGE_MATCH_APPROVAL);
                }
                if (error.getStatusCode() == 409 && "manager_profile_version_conflict".equals(error.getErrorCode())) {
                    throw new CoreApiAuthenticatedClient.ApiException(409, ManagerRepository.MESSAGE_PROFILE_CHANGED);
                }
                throw error;
            }
            if (saved.version() <= version) throw new JSONException("저장된 프로필 버전을 확인할 수 없습니다.");
            return saved;
        }, callback, "자기소개를 저장하지 못했습니다. 프로필을 다시 확인해 주세요.", "매니저 자기소개 수정");
    }

    static JSONObject editBody(String introduction, long version) throws JSONException {
        if (introduction == null || introduction.codePointCount(0, introduction.length()) > ManagerPublicProfile.MAX_INTRODUCTION_LENGTH
                || introduction.indexOf(0) >= 0 || version < 0) {
            throw new JSONException("자기소개와 프로필 버전을 확인해 주세요.");
        }
        return new JSONObject().put("introduction", introduction.trim()).put("version", version);
    }

    static String assignedPath(String id) throws JSONException {
        try {
            if (id != null && UUID.fromString(id).toString().equalsIgnoreCase(id)) {
                return "/api/appointments/" + id + "/manager-profile";
            }
        } catch (IllegalArgumentException ignored) {
            // 잘못된 예약 주소로 요청하지 않는다.
        }
        throw new JSONException("예약 번호를 확인해 주세요.");
    }

    static ManagerPublicProfile parse(JSONObject json, UserRole viewer) throws JSONException {
        boolean own = viewer == UserRole.MANAGER;
        if (!own && viewer != UserRole.PATIENT && viewer != UserRole.GUARDIAN) {
            throw new JSONException("프로필 조회 권한을 확인해 주세요.");
        }
        String name = viewer == UserRole.GUARDIAN ? "" : string(json, "displayName");
        String intro = string(json, "introduction");
        String joined = json.isNull("joinedOn") ? "" : string(json, "joinedOn");
        if (!joined.isEmpty()) {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            format.setLenient(false);
            if (!joined.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || format.parse(joined, new ParsePosition(0)) == null) {
                throw new JSONException("가입일 형식이 올바르지 않습니다.");
            }
        }
        if (intro.codePointCount(0, intro.length()) > ManagerPublicProfile.MAX_INTRODUCTION_LENGTH
                || !(json.get("temperature") instanceof Number value)
                || !Double.isFinite(value.doubleValue()) || value.doubleValue() < 0 || value.doubleValue() > 99.9) {
            throw new JSONException("매니저 소개 또는 동행온도를 확인해 주세요.");
        }

        JSONArray labels = json.getJSONArray("badges");
        List<String> badges = new ArrayList<>();
        for (int i = 0; i < labels.length(); i++) {
            if (!(labels.get(i) instanceof String badge) || badge.trim().isEmpty()) {
                throw new JSONException("매니저 직무를 확인해 주세요.");
            }
            badges.add(badge.trim());
        }
        // 공개 프로필 사진 저장소가 정해지기 전에는 외부 주소나 증빙 원본을 가져오지 않는다.
        Integer count = null;
        long version = 0;
        if (own) {
            if (!(json.get("completedCount") instanceof Integer completed) || completed < 0
                    || !(json.get("version") instanceof Integer || json.get("version") instanceof Long)
                    || json.getLong("version") < 0) {
                throw new JSONException("본인의 누적 동행 수와 버전을 확인해 주세요.");
            }
            count = completed;
            version = json.getLong("version");
        }
        return new ManagerPublicProfile(name, joined, "", intro, badges, value.doubleValue(), count, version);
    }

    private static String string(JSONObject json, String key) throws JSONException {
        if (json.get(key) instanceof String text) return text.trim();
        throw new JSONException("프로필 응답의 형식이 올바르지 않습니다.");
    }
}
