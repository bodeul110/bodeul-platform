package com.example.bodeul.data.coreapi;

import android.content.Context;
import com.example.bodeul.R;
import com.example.bodeul.data.MemberChoicesRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.MemberChoices;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

public final class CoreApiMemberChoices implements MemberChoicesRepository {
    private static final String PATH = "/api/account/preview-choices";
    private final CoreApiAuthenticatedClient client;
    private final Context context;

    public CoreApiMemberChoices(Context context) {
        this.context = context.getApplicationContext();
        client = new CoreApiAuthenticatedClient(this.context);
    }

    public void load(String uid, RepositoryCallback<MemberChoices> callback) {
        client.executeForAccount(uid, (token, proof) -> parse(client.requestJson("GET", PATH, null, token, proof)),
                callback, context.getString(R.string.preview_choice_retry), "계정 선택 조회");
    }

    public void change(String uid, MemberChoices current, MemberChoices.Field field,
                       RepositoryCallback<MemberChoices> callback) {
        client.executeForAccount(uid, (token, proof) -> {
            boolean enabled = !current.enabled(field);
            var body = new JSONObject().put("revision", current.revision())
                    .put("field", field.name().toLowerCase(Locale.ROOT)).put("enabled", enabled);
            MemberChoices saved = parse(client.requestJson("PUT", PATH, body, token, proof));
            if (saved.revision() <= current.revision() || saved.enabled(field) != enabled)
                throw new JSONException("다른 선택 내역이 반환되었습니다.");
            return saved;
        }, callback, context.getString(R.string.preview_choice_failed), "계정 선택 변경");
    }

    public void inspect(String uid, RepositoryCallback<Impact> callback) {
        client.executeForAccount(uid, (token, proof) -> impact(client.requestJson(
                "GET", "/api/account/deletion-readiness", null, token, proof)), callback,
                context.getString(R.string.preview_withdraw_error), "계정 이용 현황");
    }

    static MemberChoices parse(JSONObject value) throws JSONException {
        Object version = value.get("revision");
        if (!(version instanceof Long || version instanceof Integer)) throw new JSONException("버전 오류");
        return new MemberChoices(value.getLong("revision"), flag(value,"collection"),
                flag(value,"promotions"), flag(value,"withdrawalRequested"));
    }

    static Impact impact(JSONObject value) throws JSONException {
        if (!flag(value, "readOnly") || flag(value, "deletionExecuted")
                || !"NOT_EVALUATED".equals(value.getString("decision"))) throw new JSONException("조회 결과 오류");
        JSONArray signals = value.getJSONArray("observationCodes");
        boolean active = false;
        for (int i = 0; i < signals.length(); i++) {
            if (signals.getString(i).startsWith("ACTIVE_")) active = true;
        }
        return new Impact(active, !flag(value, "complete") || value.getJSONArray("blockerCodes").length() != 0);
    }

    private static boolean flag(JSONObject value, String key) throws JSONException {
        if (value.get(key) instanceof Boolean result) return result;
        throw new JSONException("선택 값 오류");
    }
}
