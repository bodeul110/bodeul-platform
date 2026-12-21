package com.example.bodeul.ui.manager;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.ConsultationRecorder;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.VoiceDraftRepository;
import com.example.bodeul.data.VoiceRecordingStore;
import com.example.bodeul.data.coreapi.CoreApiVoiceDraftRepository;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.VoiceDraft;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class ManagerGuideVoiceController {
    private final AppCompatActivity activity;
    private final ManagerVoicePanel panel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<String> permission;
    private final Runnable rememberJournal;
    private final Runnable poll = this::refresh;
    private final Runnable limit = this::stopAndSend;
    private Runnable unsubscribe;
    private AlertDialog dialog;
    private String step = "";
    private String uid = "";
    private UUID session;
    private VoiceDraftRepository api;
    private VoiceDraftRepository permissionRequest;
    private VoiceRecordingStore store;
    private ConsultationRecorder recorder;
    private VoiceDraft draft;
    private boolean busy;
    private boolean enabled;
    private boolean applied;
    private String error = "";

    ManagerGuideVoiceController(AppCompatActivity activity, Runnable rememberJournal) {
        this.activity = activity;
        this.rememberJournal = rememberJournal;
        panel = new ManagerVoicePanel(activity, this::toggleRecording, this::action, this::discard);
        permission = activity.registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                granted -> {
                    VoiceDraftRepository requested = permissionRequest;
                    permissionRequest = null;
                    if (!current(requested)) return;
                    if (granted) start();
                    else toast(R.string.voice_denied);
                });
    }

    void bind(ManagerDashboard dashboard, String account, String code, boolean editable) {
        if (dashboard == null || dashboard.getSession() == null || account.isEmpty()
                || ("CONSULTATION_SUPPORT".equals(code)
                        && !code.equals(dashboard.getSession().getCurrentStepCode()))
                || !("CONSULTATION_SUPPORT".equals(code) || "CONSULTATION_SUMMARY".equals(code)
                || "MANAGER_JOURNAL".equals(code))) {
            clear();
            return;
        }
        UUID next;
        try {
            next = UUID.fromString(dashboard.getSession().getRealtimeSessionId());
        } catch (IllegalArgumentException | NullPointerException missingCoreId) {
            clear();
            return;
        }
        enabled = editable;
        if (next.equals(session) && uid.equals(account) && step.equals(code)) {
            render();
            return;
        }
        clear();
        CoreApiVoiceDraftRepository repository = new CoreApiVoiceDraftRepository(activity, account, next);
        if (!repository.active()) return;
        uid = account;
        session = next;
        step = code;
        api = repository;
        unsubscribe = repository.onAccountChanged(() -> {
            if (api == repository) clear();
        });
        store = new VoiceRecordingStore(activity.getNoBackupFilesDir(), uid, session);
        recorder = new ConsultationRecorder(store);
        panel.bind(captureStep(), dashboard.getAppointmentRequest() == null
                ? "" : dashboard.getAppointmentRequest().getSpecialNotes());
        refresh();
    }

    void disable() {
        enabled = false;
        if (api != null) render();
    }

    void clear() {
        handler.removeCallbacks(poll);
        handler.removeCallbacks(limit);
        if (dialog != null) dialog.dismiss();
        dialog = null;
        if (unsubscribe != null) unsubscribe.run();
        unsubscribe = null;
        if (recorder != null && recorder.active()) {
            try {
                if (api.active()) recorder.stop();
                else recorder.cancel();
            } catch (IOException | RuntimeException failure) {
                toast(R.string.voice_record_failed);
            }
        }
        recorder = null;
        session = null;
        api = null;
        uid = "";
        step = "";
        draft = null;
        applied = false;
        busy = false;
        error = "";
        panel.hide();
    }

    boolean blocksAdvance() {
        if (api == null || !captureStep() || (!recorder.active() && store.pending() == null)) return false;
        panel.manual(false);
        toast(R.string.voice_finish_first);
        return true;
    }

    private boolean captureStep() {
        return "CONSULTATION_SUPPORT".equals(step);
    }

    private boolean current(VoiceDraftRepository expected) {
        return api != null && api == expected && api.active()
                && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void toggleRecording() {
        if (!current(api) || !captureStep()) return;
        if (recorder.active()) {
            stopAndSend();
            return;
        }
        if (busy || !enabled || draft != null || store.pending() != null || permissionRequest != null) return;
        VoiceDraftRepository scope = api;
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.voice_consent_title)
                .setMessage(R.string.voice_consent_body)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.voice_consent_accept, (ignored, which) -> {
                    if (!current(scope) || !enabled) return;
                    if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED) {
                        start();
                    } else {
                        permissionRequest = scope;
                        permission.launch(Manifest.permission.RECORD_AUDIO);
                    }
                }).show();
    }

    private void start() {
        if (!enabled || !captureStep() || busy || draft != null || !current(api)) return;
        try {
            recorder.start(() -> {
                recorder.cancel();
                handler.removeCallbacks(limit);
                toast(R.string.voice_record_failed);
                render();
            });
            handler.postDelayed(limit, TimeUnit.MINUTES.toMillis(30));
        } catch (IOException | RuntimeException failure) {
            toast(R.string.voice_record_failed);
        }
        render();
    }

    private void stopAndSend() {
        if (!current(api) || !recorder.active()) return;
        handler.removeCallbacks(limit);
        try {
            send(recorder.stop());
        } catch (IOException | RuntimeException failure) {
            toast(R.string.voice_record_failed);
            render();
        }
    }

    private void send(VoiceRecordingStore.Pending pending) {
        request(callback -> api.upload(pending, callback), this::update);
    }

    private void refresh() {
        if (current(api) && !busy && !recorder.active()) request(api::latest, this::update);
    }

    private void update(VoiceDraft value) {
        if (draft == null || value == null || !draft.id.equals(value.id)) applied = false;
        draft = value == null || value.closed() ? null : value;
        if (draft != null && draft.analyzing()) handler.postDelayed(poll, 10_000);
    }

    private void action() {
        if (!enabled || busy || !current(api)) return;
        VoiceRecordingStore.Pending pending = store.pending();
        if (captureStep() && pending != null) {
            send(pending);
        } else if (error.isEmpty() && draft != null && draft.status == VoiceDraft.Status.READY) {
            VoiceDraftRepository scope = api;
            UUID id = draft.id;
            request(callback -> api.review(id, callback), detail -> {
                if (detail.status != VoiceDraft.Status.READY) {
                    update(detail);
                    toast(R.string.voice_expired);
                    return;
                }
                dialog = new VoiceDraftReview(activity, detail, step).show(
                        () -> current(scope) && enabled && !busy && draft != null && id.equals(draft.id),
                        () -> {
                            applied = true;
                            if ("MANAGER_JOURNAL".equals(step)) rememberJournal.run();
                            panel.manual(true);
                            render();
                        });
            });
        } else {
            refresh();
        }
    }

    private void discard() {
        if (!current(api) || !enabled || busy) return;
        VoiceDraftRepository scope = api;
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.voice_discard)
                .setMessage(R.string.voice_discard_body)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.voice_discard, (ignored, which) -> {
                    if (!current(scope) || busy || !enabled) return;
                    VoiceRecordingStore.Pending pending = store.pending();
                    if (pending != null && pending.audio.exists() && !pending.audio.delete()) {
                        toast(R.string.voice_discard_failed);
                        return;
                    }
                    if (draft == null) refresh();
                    else request(callback -> api.discard(draft.id, callback), value -> refresh());
                }).show();
    }

    void reportSaved() {
        if (!current(api) || !applied || draft == null || !"MANAGER_JOURNAL".equals(step)) return;
        // 확정 저장 실패 시 재시도가 가능하도록 원문 파기는 리포트 저장 성공 뒤에만 요청한다.
        api.confirm(draft.id, new RepositoryCallback<>() {
            @Override public void onSuccess(VoiceDraft result) { }
            @Override public void onError(String message) {
                Toast.makeText(activity.getApplicationContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void request(Consumer<RepositoryCallback<VoiceDraft>> call, Consumer<VoiceDraft> success) {
        VoiceDraftRepository scope = api;
        handler.removeCallbacks(poll);
        busy = true;
        error = "";
        render();
        call.accept(new RepositoryCallback<>() {
            @Override public void onSuccess(VoiceDraft value) {
                if (!current(scope)) return;
                busy = false;
                success.accept(value);
                render();
            }

            @Override public void onError(String message) {
                if (!current(scope)) return;
                busy = false;
                error = message;
                render();
            }
        });
    }

    private void render() {
        panel.render(recorder.active(), store.pending() != null, busy, enabled, draft, applied, error);
    }

    private void toast(int message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }
}
