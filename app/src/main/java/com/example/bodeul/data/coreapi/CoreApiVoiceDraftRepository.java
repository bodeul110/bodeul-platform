package com.example.bodeul.data.coreapi;

import android.content.Context;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.VoiceDraftRepository;
import com.example.bodeul.data.VoiceRecordingStore;
import com.example.bodeul.domain.model.VoiceDraft;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CoreApiVoiceDraftRepository implements VoiceDraftRepository {
    // 녹음 전송이 길어져도 동행 진행·메모 저장 요청을 막지 않는다.
    private static final ExecutorService TRANSFERS = Executors.newSingleThreadExecutor();
    private final CoreApiAuthenticatedClient client;
    private final String uid;
    private final UUID session;
    private final String base;

    public CoreApiVoiceDraftRepository(Context context, String uid, UUID session) {
        client = new CoreApiAuthenticatedClient(context, TRANSFERS, 8 * 1024 * 1024);
        this.uid = uid;
        this.session = session;
        base = "/api/companion-sessions/" + session + "/voice-report-drafts";
    }

    public Runnable onAccountChanged(Runnable onChange) {
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseAuth.AuthStateListener listener = ignored -> {
            if (!active()) onChange.run();
        };
        auth.addAuthStateListener(listener);
        return () -> auth.removeAuthStateListener(listener);
    }

    private static String currentUid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    @Override public boolean active() {
        return !uid.isEmpty() && uid.equals(currentUid());
    }

    @Override public void latest(RepositoryCallback<VoiceDraft> callback) {
        execute((token, appCheck) -> {
            JSONArray items = client.requestJson("GET", base, null, token, appCheck).getJSONArray("drafts");
            for (int i = 0; i < items.length(); i++) {
                VoiceDraft draft = VoiceDraftJson.parse(items.getJSONObject(i), session);
                if (!draft.closed()) return draft;
            }
            return null;
        }, callback);
    }

    @Override public void upload(VoiceRecordingStore.Pending recording, RepositoryCallback<VoiceDraft> callback) {
        execute((token, appCheck) -> {
            JSONObject body = new JSONObject()
                    .put("clientRequestId", recording.requestId.toString())
                    .put("contentType", "audio/mp4")
                    .put("sizeBytes", recording.audio.length());
            JSONObject created = client.requestJson("POST", base, body, token, appCheck);
            VoiceDraft draft = VoiceDraftJson.parse(created.getJSONObject("draft"), session);
            if (draft.status == VoiceDraft.Status.UPLOADING) {
                if (!active()) throw new IOException();
                VoiceRecordingUpload.put(created.getJSONObject("upload"), session, draft.id,
                        recording.audio, this::active);
                if (!active()) throw new IOException();
                draft = request(draft.id, "/queue", token, appCheck);
            }
            if (draft.status == VoiceDraft.Status.UPLOADING) throw new IOException();
            recording.audio.delete();
            return draft.closed() ? null : draft;
        }, callback);
    }

    @Override public void review(UUID id, RepositoryCallback<VoiceDraft> callback) {
        execute((token, appCheck) -> request(id, "", token, appCheck), callback);
    }

    @Override public void discard(UUID id, RepositoryCallback<VoiceDraft> callback) {
        execute((token, appCheck) -> request(id, "/discard", token, appCheck), callback);
    }

    @Override public void confirm(UUID id, RepositoryCallback<VoiceDraft> callback) {
        execute((token, appCheck) -> request(id, "/confirm", token, appCheck), callback);
    }

    private VoiceDraft request(UUID id, String action, String token, String appCheck) throws Exception {
        JSONObject row = client.requestJson(action.isEmpty() ? "GET" : "POST",
                base + "/" + id + action, null, token, appCheck);
        VoiceDraft draft = VoiceDraftJson.parse(row, session);
        if (!id.equals(draft.id)) throw new IOException();
        return draft;
    }

    private void execute(CoreApiAuthenticatedClient.Operation<VoiceDraft> operation,
                         RepositoryCallback<VoiceDraft> callback) {
        client.executeForAccount(uid, (token, appCheck) -> {
            if (!active()) throw new IOException();
            return operation.run(token, appCheck);
        }, callback, "음성 기록을 처리하지 못했습니다. 다시 시도해 주세요.", "진료 음성 API");
    }
}
