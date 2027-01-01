package com.example.bodeul.ui.manager;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaPlayer;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.activity.ComponentDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;

import java.util.Locale;

/** 별도 Activity를 시작하지 않아 재생 자체가 동행이나 위치 공유를 중단하지 않는다. */
final class ManagerGuideVideoPlayer extends ComponentDialog {
    private final Clip clip;
    private final VideoView video;
    private final ImageButton toggle;
    private final SeekBar seek;
    private final TextView elapsed;
    private final TextView duration;
    private final View controls, timeline, loading, error;
    private final Runnable timeout = this::showError;
    private final Runnable tick = this::updateProgress;
    private final Runnable hidePause;
    private MediaPlayer player;
    private boolean playing, completed, scrubbing, resumeAfterSeek, failed, playWhenReady;
    private int position;

    ManagerGuideVideoPlayer(Context context, Clip clip, int position, Runnable fallback) {
        super(context, R.style.Theme_Bodeul_FinalAuth);
        this.clip = clip;
        this.position = position;
        setContentView(R.layout.dialog_guide_video);
        video = findViewById(R.id.guideVideoSurface);
        controls = findViewById(R.id.guideVideoControls);
        toggle = findViewById(R.id.guideVideoToggle);
        timeline = findViewById(R.id.guideVideoTimeline);
        seek = findViewById(R.id.guideVideoSeek);
        elapsed = findViewById(R.id.guideVideoElapsed);
        duration = findViewById(R.id.guideVideoDuration);
        loading = findViewById(R.id.guideVideoLoading);
        error = findViewById(R.id.guideVideoError);
        hidePause = () -> {
            if (playing && !toggle.isFocused()) toggle.setVisibility(View.INVISIBLE);
        };
        ViewCompat.setOnApplyWindowInsetsListener(controls, (v, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        findViewById(R.id.guideVideoClose).setOnClickListener(v -> dismiss());
        findViewById(R.id.guideVideoRetry).setOnClickListener(v -> prepare(true));
        findViewById(R.id.guideVideoFallback).setOnClickListener(v -> {
            dismiss();
            fallback.run();
        });
        controls.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        controls.setOnClickListener(v -> togglePlayback());
        toggle.setOnClickListener(v -> togglePlayback());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {
                boolean wasPlaying = playing;
                pause();
                resumeAfterSeek = wasPlaying;
                scrubbing = true;
            }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                elapsed.setText(time(value));
                if (!scrubbing) seekTo(value);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                seekTo(bar.getProgress());
                if (resumeAfterSeek) play();
            }
        });
    }

    void open(boolean userRequestedPlay) {
        show();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            var bars = WindowCompat.getInsetsController(window, window.getDecorView());
            bars.setAppearanceLightStatusBars(false);
            bars.setAppearanceLightNavigationBars(false);
        }
        prepare(userRequestedPlay);
    }

    private void prepare(boolean userRequestedPlay) {
        playWhenReady = userRequestedPlay;
        failed = false;
        completed = false;
        loading.setVisibility(View.VISIBLE);
        error.setVisibility(View.GONE);
        video.setVisibility(View.VISIBLE);
        video.setOnErrorListener((mp, what, extra) -> {
            showError();
            return true;
        });
        video.setOnPreparedListener(mp -> {
            if (!isShowing() || failed) return;
            controls.removeCallbacks(timeout);
            if (mp.getDuration() <= 0 || mp.getVideoWidth() == 0 || mp.getVideoHeight() == 0) {
                showError();
                return;
            }
            player = mp;
            loading.setVisibility(View.GONE);
            timeline.setVisibility(View.VISIBLE);
            seek.setMax(mp.getDuration());
            duration.setText(time(seek.getMax()));
            seekTo(position >= seek.getMax() ? 0 : position);
            if (playWhenReady) play();
            else showToggle();
        });
        video.setOnCompletionListener(mp -> {
            if (mp != player || failed) return;
            playing = false;
            completed = true;
            position = 0;
            controls.removeCallbacks(tick);
            display(seek.getMax());
            showToggle();
        });
        controls.postDelayed(timeout, 12_000);
        try {
            if (!clip.available()) {
                showError();
                return;
            }
            video.setVideoPath(clip.file().getAbsolutePath());
        } catch (RuntimeException unavailable) {
            showError();
        }
    }

    private void togglePlayback() {
        if (player == null || scrubbing) return;
        if (playing) pause();
        else play();
    }

    private void play() {
        if (player == null) return;
        if (completed) seekTo(0);
        video.start();
        playing = true;
        showToggle();
        controls.removeCallbacks(tick);
        controls.postDelayed(tick, 200);
    }

    void pause() {
        playWhenReady = false;
        resumeAfterSeek = false;
        if (!playing) return;
        position = position();
        video.pause();
        playing = false;
        controls.removeCallbacks(tick);
        showToggle();
    }

    private void showToggle() {
        toggle.removeCallbacks(hidePause);
        toggle.setImageResource(playing ? R.drawable.ic_guide_video_pause : R.drawable.ic_guide_video_play);
        toggle.setContentDescription(getContext().getString(playing ? R.string.guide_video_pause
                : completed ? R.string.guide_video_replay : R.string.guide_video_play));
        toggle.setVisibility(View.VISIBLE);
        AccessibilityManager accessibility = getContext().getSystemService(AccessibilityManager.class);
        if (playing && (accessibility == null || !accessibility.isTouchExplorationEnabled())) {
            toggle.postDelayed(hidePause, 2500);
        }
    }

    private void seekTo(int millis) {
        if (player == null) return;
        completed = false;
        position = Math.max(0, Math.min(millis, seek.getMax() - 1));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
        } else {
            video.seekTo(position);
        }
        display(position);
        showToggle();
    }

    private void updateProgress() {
        if (!playing || scrubbing || player == null) return;
        position = position();
        display(position);
        controls.postDelayed(tick, 250);
    }

    private void display(int millis) {
        seek.setProgress(millis);
        String next = time(millis);
        if (!next.contentEquals(elapsed.getText())) elapsed.setText(next);
    }

    private static String time(int millis) {
        return String.format(Locale.ROOT, "%02d:%02d", millis / 60000, millis / 1000 % 60);
    }

    int position() {
        if (scrubbing) return seek.getProgress();
        int current = playing ? video.getCurrentPosition() : -1;
        return current >= 0 ? current : position;
    }

    private void showError() {
        if (!isShowing() || failed) return;
        failed = true;
        release();
        loading.setVisibility(View.GONE);
        timeline.setVisibility(View.GONE);
        toggle.setVisibility(View.GONE);
        video.setVisibility(View.GONE);
        error.setVisibility(View.VISIBLE);
    }

    private void release() {
        controls.removeCallbacks(timeout);
        controls.removeCallbacks(tick);
        toggle.removeCallbacks(hidePause);
        playing = false;
        scrubbing = false;
        player = null;
        video.setOnPreparedListener(null);
        video.setOnCompletionListener(null);
        video.setOnErrorListener(null);
        video.suspend();
    }

    @Override protected void onStop() {
        position = position();
        release();
        super.onStop();
    }
}
