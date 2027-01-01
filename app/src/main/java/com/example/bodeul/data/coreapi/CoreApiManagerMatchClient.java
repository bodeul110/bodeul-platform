package com.example.bodeul.data.coreapi;

import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.ManagerMatchOffer.Result;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

/** 기존 배정 목록과 분리하고, 서버가 확정한 예약과 세션이 모두 있어야 성공으로 처리한다. */
final class CoreApiManagerMatchClient {
    private static final String PATH = "/api/appointments/manager-matches";
    private final CoreApiAuthenticatedClient http;

    CoreApiManagerMatchClient(CoreApiAuthenticatedClient http) {
        this.http = http;
    }

    void offers(String uid, RepositoryCallback<List<ManagerMatchOffer>> callback) {
        offers(uid, null, null, null, callback);
    }

    void offers(String uid, String sex, Integer minAge, Integer maxAge,
                RepositoryCallback<List<ManagerMatchOffer>> callback) {
        http.executeForAccount(uid, (token, check) -> {
            try {
                return parseOffers(http.requestJson("GET", offersPath(sex, minAge, maxAge), null, token, check));
            } catch (CoreApiAuthenticatedClient.ApiException error) {
                if (approvalRequired(error)) {
                    throw new CoreApiAuthenticatedClient.ApiException(403, ManagerRepository.MESSAGE_MATCH_APPROVAL);
                }
                throw error;
            }
        }, callback, "매칭 가능한 일정을 불러오지 못했습니다.", "매칭 일정");
    }

    static String offersPath(String sex, Integer minAge, Integer maxAge) throws JSONException {
        if (sex == null && minAge == null && maxAge == null) return PATH;
        if ((sex != null && !"FEMALE".equals(sex) && !"MALE".equals(sex))
                || (minAge != null && (minAge < 10 || minAge > 80 || minAge % 10 != 0))
                || (maxAge != null && (maxAge < 9 || maxAge > 79 || maxAge % 10 != 9))
                || (minAge != null && maxAge != null && minAge > maxAge)) {
            throw new JSONException("성별과 나이 조건을 확인해 주세요.");
        }
        // 구형 서버가 쿼리 조건을 무시하고 전체 목록을 반환하지 않도록 별도 경로를 쓴다.
        StringBuilder query = new StringBuilder(PATH).append("/filtered?");
        if (sex != null) query.append("sex=").append(sex).append('&');
        if (minAge != null) query.append("minAge=").append(minAge).append('&');
        if (maxAge != null) query.append("maxAge=").append(maxAge).append('&');
        return query.substring(0, query.length() - 1);
    }

    void claim(String uid, ManagerMatchOffer offer, RepositoryCallback<Result> callback) {
        http.executeForAccount(uid, (token, check) -> {
            try {
                JSONObject receipt = http.requestJson("POST", PATH + "/" + offer.getId(),
                        claimBody(offer), token, check);
                return parseReceipt(offer, receipt);
            } catch (CoreApiAuthenticatedClient.ApiException e) {
                return rejection(e);
            }
        }, callback, "매칭 결과를 확인하지 못했습니다.", "직접 매칭");
    }

    static JSONObject claimBody(ManagerMatchOffer offer) throws JSONException {
        return new JSONObject().put("version", offer.getVersion());
    }

    void release(String uid, String coreId, long version, String reasonCode, String memo,
                 RepositoryCallback<Void> callback) {
        http.executeForAccount(uid, (token, check) -> {
            UUID expected = UUID.fromString(coreId);
            if (!expected.toString().equalsIgnoreCase(coreId)) throw new JSONException("예약 식별자를 확인해 주세요.");
            JSONObject receipt = http.requestJson("POST", PATH + "/" + expected + "/release",
                    CoreApiAppointmentClient.reasonBody(version, reasonCode, memo), token, check);
            verifyRelease(expected, receipt);
            return null;
        }, callback, "매칭 취소 결과를 확인하지 못했습니다.", "매칭 취소");
    }

    static void verifyRelease(UUID expected, JSONObject receipt) throws JSONException {
        if (!expected.equals(id(receipt, "appointmentId")) || !"REQUESTED".equals(receipt.get("status"))) {
            throw new JSONException("재매칭 요청을 확인하지 못했습니다.");
        }
    }

    private static boolean approvalRequired(CoreApiAuthenticatedClient.ApiException error) {
        return error.getStatusCode() == 403 && "matching_forbidden".equals(error.getErrorCode());
    }

    static Result rejection(CoreApiAuthenticatedClient.ApiException error) throws CoreApiAuthenticatedClient.ApiException {
        if (approvalRequired(error)) return Result.FORBIDDEN;
        if (error.getStatusCode() == 409) {
            switch (error.getErrorCode()) {
                case "match_taken": return Result.TAKEN;
                case "appointment_version_conflict": return Result.CHANGED;
                case "match_unavailable": return Result.UNAVAILABLE;
            }
        }
        throw error;
    }

    static Result parseReceipt(ManagerMatchOffer offer, JSONObject receipt) throws JSONException {
        if (!offer.getId().equals(id(receipt, "appointmentId"))) throw new JSONException("예약이 일치하지 않습니다.");
        if (receipt.has("depositPending")) {
            if (!Boolean.TRUE.equals(receipt.opt("depositPending")) || !receipt.has("sessionId")
                    || !receipt.isNull("sessionId")) throw new JSONException("입금 대기 응답이 올바르지 않습니다.");
            return Result.DEPOSIT_PENDING;
        }
        id(receipt, "sessionId");
        return Result.CONFIRMED;
    }

    static List<ManagerMatchOffer> parseOffers(JSONObject response) throws JSONException {
        JSONArray array = response.getJSONArray("offers");
        List<ManagerMatchOffer> items = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject json = array.getJSONObject(i);
            UUID id = id(json, "id");
            Object version = json.get("version");
            if (!seen.add(id) || !(version instanceof Integer || version instanceof Long) || json.getLong("version") < 0)
                throw new JSONException("예약 버전이나 식별자를 확인하지 못했습니다.");
            String meeting = time(json, "appointmentAt");
            String hospitalTime = json.isNull("hospitalAppointmentAt") ? "" : time(json, "hospitalAppointmentAt");
            items.add(new ManagerMatchOffer(id, json.getLong("version"), text(json, "hospitalName"), meeting, hospitalTime));
        }
        return items;
    }

    private static String text(JSONObject object, String key) throws JSONException {
        if (object.get(key) instanceof String value && !value.trim().isEmpty()) return value.trim();
        throw new JSONException("매칭 일정에 필요한 값이 없습니다.");
    }

    private static UUID id(JSONObject object, String key) throws JSONException {
        String value = text(object, key);
        try {
            UUID uuid = UUID.fromString(value);
            if (uuid.toString().equalsIgnoreCase(value)) return uuid;
        } catch (IllegalArgumentException ignored) {
            // 짧거나 잘못된 식별자를 사용해 다른 예약을 요청하지 않는다.
        }
        throw new JSONException("매칭 식별자가 올바르지 않습니다.");
    }

    private static String time(JSONObject object, String key) throws JSONException {
        String value = text(object, key);
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        format.setLenient(false);
        ParsePosition pos = new ParsePosition(0);
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}") || format.parse(value, pos) == null
                || pos.getIndex() != value.length())
            throw new JSONException("매칭 시각이 올바르지 않습니다.");
        return value;
    }
}
