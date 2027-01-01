package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.os.SystemClock;
import android.view.View;
import android.widget.Chronometer;
import android.widget.ImageButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.VoiceDraft;

final class ManagerVoicePanel {
    private final Activity activity;
    private final View panel;
    private final RadioGroup modes;
    private final ImageButton record;
    private final Chronometer timer;
    private final TextView status;
    private final TextView action;
    private final View discard;
    private boolean captureStep;
    private boolean manual;
    private boolean available;

    ManagerVoicePanel(Activity activity, Runnable recordClick, Runnable next, Runnable discardClick) {
        this.activity = activity;
        panel = activity.findViewById(R.id.voicePanel);
        modes = activity.findViewById(R.id.voiceModes);
        record = panel.findViewById(R.id.voiceRecord);
        timer = panel.findViewById(R.id.voiceTime);
        status = panel.findViewById(R.id.voiceStatus);
        action = panel.findViewById(R.id.voiceAction);
        discard = panel.findViewById(R.id.voiceDiscard);
        modes.setOnCheckedChangeListener((group, id) -> {
            manual = id == R.id.voiceManualMode;
            updateVisibility();
        });
        record.setOnClickListener(v -> recordClick.run());
        action.setOnClickListener(v -> next.run());
        discard.setOnClickListener(v -> discardClick.run());
    }

    void bind(boolean capture, String request) {
        captureStep = capture;
        modes.setVisibility(capture ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.guideManualOnly).setVisibility(capture ? View.GONE : View.VISIBLE);
        ((TextView) activity.findViewById(R.id.guideConsultationHelper)).setText(
                capture ? R.string.voice_helper : R.string.final_guide_consultation_helper);
        panel.findViewById(R.id.voiceQuestions).setVisibility(capture ? View.VISIBLE : View.GONE);
        TextView questions = panel.findViewById(R.id.voiceRequest);
        questions.setText(request == null || request.trim().isEmpty()
                ? activity.getString(R.string.voice_no_questions) : request);
        if (capture) modes.check(R.id.voiceRecordMode);
        updateVisibility();
    }

    void manual(boolean enabled) {
        if (captureStep) modes.check(enabled ? R.id.voiceManualMode : R.id.voiceRecordMode);
    }

    void hide() {
        available = false;
        timer.stop();
        timer.setVisibility(View.GONE);
        bind(false, "");
    }

    private void updateVisibility() {
        panel.setVisibility(available && (!captureStep || !manual) ? View.VISIBLE : View.GONE);
        int manualVisibility = !captureStep || manual ? View.VISIBLE : View.GONE;
        activity.findViewById(R.id.guideManualFields).setVisibility(manualVisibility);
        ManagerGuideAnswers.showQuestionList(activity.findViewById(android.R.id.content));
        activity.findViewById(R.id.guideManualGuardianFields).setVisibility(manualVisibility);
    }

    void render(boolean recording, boolean pending, boolean busy, boolean enabled,
                VoiceDraft draft, boolean applied, String error) {
        boolean retry = !error.isEmpty();
        boolean ready = draft != null && draft.status == VoiceDraft.Status.READY;
        boolean canRecord = captureStep && !pending && draft == null && !retry;
        available = captureStep || draft != null || pending || retry;
        updateVisibility();
        activity.findViewById(R.id.voiceManualMode).setEnabled(!recording);
        record.setVisibility(recording || (canRecord && !busy) ? View.VISIBLE : View.GONE);
        record.setEnabled(recording || enabled);
        record.setContentDescription(activity.getString(recording ? R.string.voice_stop : R.string.voice_start));
        record.setImageResource(recording ? R.drawable.bg_voice_stop : R.drawable.ic_figma_consultation_microphone);
        if (recording && timer.getVisibility() != View.VISIBLE) {
            timer.setBase(SystemClock.elapsedRealtime());
            timer.setVisibility(View.VISIBLE);
            timer.start();
        } else if (!recording) {
            timer.stop();
            timer.setVisibility(View.GONE);
        }
        int message = R.string.voice_ready;
        if (recording) message = R.string.voice_recording;
        else if (busy) message = pending ? R.string.voice_uploading : R.string.voice_loading;
        else if (pending) message = R.string.voice_pending;
        else if (draft != null) {
            message = switch (draft.status) {
                case UPLOADING -> R.string.voice_missing;
                case QUEUED -> R.string.voice_queued;
                case PROCESSING -> R.string.voice_analyzing;
                case READY -> applied ? R.string.voice_review_applied : R.string.voice_review_ready;
                case FAILED -> R.string.voice_failed;
                default -> R.string.voice_expired;
            };
        }
        status.setText(retry ? error : activity.getString(message));
        boolean offerRetry = pending && captureStep;
        action.setText(offerRetry ? R.string.voice_retry : ready && !retry
                ? R.string.voice_review : R.string.voice_refresh);
        action.setVisibility(!busy && !recording && (offerRetry || retry || ready
                || (draft != null && draft.analyzing())) ? View.VISIBLE : View.GONE);
        action.setEnabled(enabled);
        discard.setVisibility(!busy && !recording && (draft != null || pending) ? View.VISIBLE : View.GONE);
        discard.setEnabled(enabled);
    }
}
