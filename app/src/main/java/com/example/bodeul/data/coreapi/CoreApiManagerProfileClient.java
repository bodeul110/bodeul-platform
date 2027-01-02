package com.example.bodeul.data.coreapi;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Base64;
import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.QualificationReview;
import com.example.bodeul.data.QualificationReview.Status;
import com.example.bodeul.data.QualificationSamples.Kind;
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
import java.nio.ByteBuffer;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class CoreApiManagerProfileClient {
    private static final String OWN_PATH = "/api/appointments/manager-matches/profile";
    private static final String QUALIFICATIONS = "/api/appointments/manager-matches/qualifications";
    private static final int SIDE = 128;
    private static final int PIXEL_BYTES = SIDE * SIDE * 2;
    private final CoreApiAuthenticatedClient http;

    CoreApiManagerProfileClient(CoreApiAuthenticatedClient http) {
        this.http = http;
    }

    static boolean enabled() {
        return BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW && BuildConfig.CARE_DETAILS_PREVIEW;
    }

    void getQualificationReviews(String uid, RepositoryCallback<List<QualificationReview>> callback) {
        http.executeForAccount(uid, (token, check) -> reviews(
                http.requestJson("GET", QUALIFICATIONS, null, token, check), null),
                callback, "선택 증빙을 불러오지 못했습니다.", "본인 선택 증빙 조회");
    }

    void submitQualificationReview(String uid, Kind kind, long version, @Nullable Bitmap image, boolean publishOnApproval,
                                   RepositoryCallback<List<QualificationReview>> callback) {
        http.executeForAccount(uid, (token, check) -> {
            JSONObject body = qualificationBody(kind, version, image);
            if (publishOnApproval && image != null) body.put("publishOnApproval", true);
            try {
                return reviews(http.requestJson("POST", QUALIFICATIONS, body, token, check), body);
            } catch (CoreApiAuthenticatedClient.ApiException error) {
                if (error.getStatusCode() == 409) {
                    throw new CoreApiAuthenticatedClient.ApiException(409, "선택 증빙이 변경되었습니다. 다시 조회해 주세요.");
                }
                throw error;
            }
        }, callback, "선택 증빙의 저장 결과를 확인하지 못했습니다. 다시 조회해 주세요.", "본인 선택 증빙 변경");
    }

    static JSONObject qualificationBody(Kind kind, long version, @Nullable Bitmap image) throws JSONException {
        if (kind == null || version < 0 || version == Long.MAX_VALUE || (version == 0 && image == null)) {
            throw new JSONException("선택 증빙 종류와 버전을 확인해 주세요.");
        }
        return new JSONObject().put("kind", kind.name()).put("version", version)
                .put("image", image == null ? "" : encodeProof(image));
    }

    // 공개 사진처럼 중앙을 잘라내지 않는다. 원본 파일·촬영 정보 없이 흰 여백을 채운 픽셀만 전송한다.
    private static String encodeProof(Bitmap source) throws JSONException {
        if (source.isRecycled()) throw new JSONException("선택 증빙 이미지를 다시 선택해 주세요.");
        if (android.os.Build.VERSION.SDK_INT >= 26 && source.getConfig() == Bitmap.Config.HARDWARE) {
            source = source.copy(Bitmap.Config.ARGB_8888, false);
            if (source == null) throw new JSONException("선택 증빙 이미지를 열 수 없습니다.");
        }
        float scale = (float) SIDE / Math.max(source.getWidth(), source.getHeight());
        int width = Math.max(1, Math.round(source.getWidth() * scale));
        int height = Math.max(1, Math.round(source.getHeight() * scale));
        int left = (SIDE - width) / 2;
        int top = (SIDE - height) / 2;
        Bitmap thumb = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(thumb);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(source, null, new Rect(left, top, left + width, top + height),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteBuffer bytes = ByteBuffer.allocate(PIXEL_BYTES);
        thumb.copyPixelsToBuffer(bytes);
        return Base64.encodeToString(bytes.array(), Base64.NO_WRAP);
    }

    private static Bitmap decodeProof(String image) throws JSONException {
        if (image.length() != (PIXEL_BYTES + 2) / 3 * 4) throw new JSONException("선택 증빙 크기를 확인해 주세요.");
        byte[] pixels;
        try {
            pixels = Base64.decode(image, Base64.NO_WRAP);
        } catch (IllegalArgumentException invalid) {
            throw new JSONException("선택 증빙 형식을 확인해 주세요.");
        }
        if (pixels.length != PIXEL_BYTES || !image.equals(Base64.encodeToString(pixels, Base64.NO_WRAP))) {
            throw new JSONException("선택 증빙 픽셀을 확인해 주세요.");
        }
        Bitmap thumb = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
        thumb.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
        return thumb;
    }

    static List<QualificationReview> reviews(JSONObject response, @Nullable JSONObject submitted) throws JSONException {
        JSONArray items = response.getJSONArray("items");
        if (items.length() > Kind.values().length) throw new JSONException("선택 증빙 개수가 올바르지 않습니다.");
        EnumSet<Kind> seen = EnumSet.noneOf(Kind.class);
        List<QualificationReview> result = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            Kind kind;
            Status status;
            try {
                kind = Kind.valueOf(item.getString("kind"));
                status = Status.valueOf(item.getString("status"));
            } catch (IllegalArgumentException invalid) {
                throw new JSONException("선택 증빙 종류와 심사 상태를 확인해 주세요.");
            }
            if (!seen.add(kind) || !(item.get("version") instanceof Integer || item.get("version") instanceof Long)
                    || item.getLong("version") < 1 || !(item.get("image") instanceof String image)
                    || image.isEmpty() != (status == Status.REMOVED)
                    || !(item.get("updatedAt") instanceof String time)
                    || !time.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?(Z|[+-][0-9]{2}:[0-9]{2})")
                    || CoreApiCompanionSessionClient.parseInstantMillis(time) <= 0) {
                throw new JSONException("선택 증빙 내역을 확인해 주세요.");
            }
            long version = item.getLong("version");
            if (submitted != null && kind.name().equals(submitted.getString("kind"))
                    && (version != submitted.getLong("version") + 1 || !image.equals(submitted.getString("image"))
                    || (status != Status.REMOVED && status != Status.PENDING))) {
                throw new JSONException("선택 증빙의 저장 결과가 요청과 다릅니다.");
            }
            result.add(new QualificationReview(kind, status, version,
                    status == Status.REMOVED ? null : decodeProof(image), time));
        }
        if (submitted != null && !seen.contains(Kind.valueOf(submitted.getString("kind")))) {
            throw new JSONException("변경된 선택 증빙이 없습니다.");
        }
        return Collections.unmodifiableList(result);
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
        save(uid, introduction, version, null, callback);
    }

    void save(String uid, String introduction, long version, String pixels, RepositoryCallback<ManagerPublicProfile> callback) {
        http.executeForAccount(uid, (token, check) -> {
            JSONObject body = editBody(introduction, version);
            if (pixels != null) {
                if (!pixels.isEmpty() && com.example.bodeul.data.ManagerPortrait.decode(pixels) == null) {
                    throw new JSONException("사진 형식을 확인해 주세요.");
                }
                body.put("portrait", pixels);
            }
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
            if (pixels != null && !pixels.equals(saved.portrait())) throw new JSONException("사진 변경을 확인할 수 없습니다.");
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
        // URL과 비공개 회원 사진은 보지 않고, 공개한 고정 크기 픽셀만 사용한다.
        String pixels = json.optString("portrait", "");
        if (pixels.length() != 8364) pixels = "";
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
        return new ManagerPublicProfile(name, joined, "", intro, badges, value.doubleValue(), count, version, pixels);
    }

    private static String string(JSONObject json, String key) throws JSONException {
        if (json.get(key) instanceof String text) return text.trim();
        throw new JSONException("프로필 응답의 형식이 올바르지 않습니다.");
    }
}
