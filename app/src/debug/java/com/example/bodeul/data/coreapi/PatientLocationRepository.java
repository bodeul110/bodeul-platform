package com.example.bodeul.data.coreapi;

import android.content.Context;
import android.location.Location;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.RepositoryCallback;

import org.json.JSONObject;
import java.util.UUID;

/** 개발 DB의 환자 공유 경로만 사용한다. 기존 매니저 위치나 채팅으로 대체하지 않는다. */
public final class PatientLocationRepository {
    public record State(boolean sharing, String shareId, Double latitude, Double longitude,
                        long capturedAt, long expiresAt) {}

    private final CoreApiAuthenticatedClient api;
    private final String account;
    private final String path;

    public PatientLocationRepository(Context context, String account, String session) {
        if (!BuildConfig.INTEGRATED_PREVIEW) throw new IllegalStateException();
        this.account = account;
        api = new CoreApiAuthenticatedClient(context);
        path = "/api/companion-sessions/" + UUID.fromString(session) + "/patient-location";
    }

    public void read(RepositoryCallback<State> callback) {
        request("GET", "", null, null, callback);
    }

    public void start(RepositoryCallback<State> callback) {
        request("POST", "/consent", null, null, callback);
    }

    public void send(String shareId, Location point, RepositoryCallback<State> callback) {
        request("POST", "", shareId, point, callback);
    }

    public void stop(RepositoryCallback<State> callback) {
        request("DELETE", "", null, null, callback);
    }

    private void request(String method, String suffix, String id, Location point, RepositoryCallback<State> cb) {
        api.executeForAccount(account, (token, check) -> {
            JSONObject body = null;
            if (point != null) {
                body = new JSONObject().put("shareId", id)
                        .put("latitude", point.getLatitude()).put("longitude", point.getLongitude())
                        .put("capturedAt", CoreApiCompanionSessionClient.formatInstantMillis(point.getTime()));
            } else if (!suffix.isEmpty()) {
                body = new JSONObject().put("consent", true);
            }
            JSONObject data;
            try {
                data = api.requestJson(method, path + suffix, body, token, check);
            } catch (CoreApiAuthenticatedClient.ApiException conflict) {
                if (point == null || conflict.getStatusCode() != 409) throw conflict;
                // 중단 직후 다시 시작하면 이전 공유의 1분 제한이 남는다. 새 동의가 유지된 경우만 대기한다.
                data = api.requestJson("GET", path, null, token, check);
                if (!data.getBoolean("sharing") || !data.getString("shareId").equals(id)
                        || !data.isNull("capturedAt") || !data.isNull("latitude") || !data.isNull("longitude")) {
                    throw conflict;
                }
            }
            return new State(data.getBoolean("sharing"), data.isNull("shareId") ? "" : data.getString("shareId"),
                    data.isNull("latitude") ? null : data.getDouble("latitude"),
                    data.isNull("longitude") ? null : data.getDouble("longitude"),
                    CoreApiCompanionSessionClient.parseInstantMillis(data.optString("capturedAt", "")),
                    CoreApiCompanionSessionClient.parseInstantMillis(data.optString("expiresAt", "")));
        }, cb, "위치 공유 상태를 확인할 수 없습니다.", "환자 위치 공유");
    }
}
