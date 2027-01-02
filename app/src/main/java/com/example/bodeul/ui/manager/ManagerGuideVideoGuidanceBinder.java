package com.example.bodeul.ui.manager;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.example.bodeul.BodeulApplication;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.data.guide.HospitalRouteVideoSource;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;
import com.example.bodeul.data.guide.RouteVideoDelivery;

import java.util.Collections;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 영상과 글·지도를 함께 제공하되 재생 상태는 현재 매니저와 동행 단계에만 묶는다. */
final class ManagerGuideVideoGuidanceBinder implements DefaultLifecycleObserver {
    private static final String STATE = "guide.video";
    private static final String KEY = "route.v2";
    private static final String OPEN = "open";
    private static final String INDEX = "index";
    private final AppCompatActivity owner;
    private final RecyclerView list;
    private final LinearLayoutManager layout;
    private final View container;
    private final TextView title, body;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Bundle playback;
    private final ManagerRouteDownload download;
    private static final String CONTENT = "route.content";
    private List<Clip> clips = Collections.emptyList();
    private ManagerGuideVideoPlayer player;
    private boolean details, resumed, securedForPosters;
    private boolean preparingClips;
    private Runnable refreshAfterPreparation;

    ManagerGuideVideoGuidanceBinder(AppCompatActivity owner, Bundle saved, RouteVideoDelivery service) {
        download = service == null ? null : new ManagerRouteDownload(owner, service,
                this::remoteReady, this::playVerified);
        this.owner = owner;
        Bundle previous = saved == null ? null : saved.getBundle(STATE);
        playback = previous == null ? new Bundle() : new Bundle(previous);
        container = owner.findViewById(R.id.layoutGuideVideoGuidance);
        title = owner.findViewById(R.id.textGuideVideoGuidanceTitle);
        body = owner.findViewById(R.id.textGuideVideoGuidanceBody);
        list = owner.findViewById(R.id.guideVideoList);
        layout = new LinearLayoutManager(owner, RecyclerView.HORIZONTAL, false);
        list.setLayoutManager(layout);
        new PagerSnapHelper().attachToRecyclerView(list);
        owner.getLifecycle().addObserver(this);
        if (BuildConfig.INTEGRATED_PREVIEW && owner.getApplication() instanceof BodeulApplication app) {
            preparingClips = !Boolean.TRUE.equals(app.routeClipsPrepared().getValue());
            if (preparingClips) app.routeClipsPrepared().observe(owner, ready -> {
                preparingClips = false;
                Runnable refresh = refreshAfterPreparation;
                refreshAfterPreparation = null;
                if (refresh != null) refresh.run();
            });
        }
    }

    void bind(ManagerGuideScreenModel screen, ManagerDashboard dashboard) {
        ManagerGuideFocusModel focus = screen.getFocusModel();
        if (!focus.isVideoGuidanceVisible()) {
            hide(false);
            return;
        }
        bindHospital(dashboard, screen);
        var session = dashboard.getSession();
        var guide = dashboard.getHospitalGuide();
        var step = ManagerGuideFocusResolver.resolve(guide.getSteps(), session);
        // 설치 직후 두 영상이 준비될 때까지 글 안내를 유지하고, 마지막으로 표시한 단계만 갱신한다.
        refreshAfterPreparation = preparingClips ? () -> {
            bind(screen, dashboard);
            showDetails(details);
        } : null;
        boolean authorized = ManagerGuideVideoGuidancePolicy.canReview(dashboard, step);
        if (download != null && authorized && step.hasCompleteVideoGuidanceMetadata()) {
            refreshAfterPreparation = null;
            byte[] version = ManagerGuideVideoGuidancePolicy.resumeKey(dashboard, step, Collections.emptyList());
            if (!Arrays.equals(version, playback.getByteArray(KEY))) {
                closePlayer(false);
                playback.clear();
                download.clear();
                playback.putByteArray(KEY, version);
            }
            clips = Collections.emptyList();
            // 이관된 동행의 화면 식별자와 Core API의 세션 UUID는 다를 수 있다.
            download.bind(new RouteVideoDelivery.Request(session.getRealtimeSessionId(), step.getVideoAssetId(),
                    step.getVideoAssetVersion()));
            container.setVisibility(View.VISIBLE);
            title.setText(R.string.guide_video_directions);
            body.setText(step.getVideoFallbackText());
            return;
        }
        if (download != null && download.bound()) {
            closePlayer(false);
            playback.clear();
            download.clear();
        }
        List<Clip> next = !preparingClips && authorized
                ? HospitalRouteVideoSource.find(owner, step) : Collections.emptyList();
        // 준비 중인 빈 목록으로 저장된 영상 버전을 덮어쓰면 재생 위치를 잃는다.
        byte[] version = next.isEmpty() ? null : ManagerGuideVideoGuidancePolicy.resumeKey(dashboard, step, next);
        if (!authorized || (!preparingClips && (version == null || !Arrays.equals(version, playback.getByteArray(KEY))))) {
            closePlayer(false);
            playback.clear();
            if (version != null) playback.putByteArray(KEY, version);
        }
        if (!next.equals(clips)) {
            clips = next;
            list.setAdapter(clips.isEmpty() ? null : new ManagerGuideVideoAdapter(clips, worker,
                    clip -> open(clip, true)));
            if (!clips.isEmpty()) layout.scrollToPositionWithOffset(
                    Math.max(0, Math.min(playback.getInt(INDEX), clips.size() - 1)), 0);
        }
        list.setVisibility(clips.isEmpty() ? View.GONE : View.VISIBLE);
        container.setVisibility(View.VISIBLE);
        if (clips.isEmpty()) {
            title.setText(focus.getVideoGuidanceTitle());
            body.setText(focus.getVideoGuidanceBody());
        } else {
            title.setText(R.string.guide_video_directions);
            StringBuilder text = new StringBuilder();
            for (int i = clips.size() - 1; i >= 0; i--) {
                if (text.length() != 0) text.append('\n');
                int directions = switch (clips.get(i).segment()) {
                    case CLINIC -> R.string.guide_video_directions_clinic;
                    case ENTRANCE -> R.string.guide_video_directions_entrance;
                };
                text.append(owner.getString(directions));
            }
            body.setText(text);
        }
    }

    private void bindHospital(ManagerDashboard dashboard, ManagerGuideScreenModel screen) {
        String hospital = dashboard.getAppointmentRequest().getHospitalName();
        String department = screen.getMeetingDepartment();
        boolean main = ManagerGuideVideoGuidancePolicy.isMainHospital(hospital);
        ImageView image = owner.findViewById(R.id.guideHospitalImage);
        int resource = main ? R.drawable.bodeul_final_history_hospital
                : HospitalThumbnail.resource(hospital);
        image.setImageResource(resource);
        image.setScaleType(resource == R.drawable.ic_map_marker_hospital
                ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.CENTER_CROP);
        image.setClipToOutline(true);
        TextView name = owner.findViewById(R.id.guideHospitalName);
        TextView place = owner.findViewById(R.id.guideHospitalPlace);
        name.setText(hospital == null || hospital.trim().isEmpty() ? department
                : owner.getString(R.string.guide_route_destination, hospital, department));
        place.setText(ManagerGuideVideoGuidancePolicy.matchesRoute(hospital, department)
                ? owner.getString(R.string.guide_route_snuh_address)
                : owner.getString(R.string.guide_route_meeting, screen.getMeetingPlace()));
    }

    void showDetails(boolean visible) {
        details = visible;
        protectPosters(visible && (!clips.isEmpty() || (download != null && download.bound())));
        if (download != null) download.visible(visible && resumed);
        if (!visible) closePlayer(false);
        else restorePlayer();
    }

    private void protectPosters(boolean visible) {
        var window = owner.getWindow();
        int secure = WindowManager.LayoutParams.FLAG_SECURE;
        if (visible && (window.getAttributes().flags & secure) == 0) {
            window.addFlags(secure);
            securedForPosters = true;
        } else if (!visible && securedForPosters) {
            window.clearFlags(secure);
            securedForPosters = false;
        }
    }

    private void remoteReady(String fingerprint) {
        if (!fingerprint.equals(playback.getString(CONTENT))) {
            closePlayer(false);
            playback.remove(Segment.CLINIC.name());
            playback.remove(Segment.ENTRANCE.name());
            playback.remove(INDEX);
            playback.putString(CONTENT, fingerprint);
        }
        layout.scrollToPositionWithOffset(Math.max(0, Math.min(playback.getInt(INDEX), Segment.values().length - 1)), 0);
        restorePlayer();
    }

    private void restorePlayer() {
        if (!details || !resumed || player != null || !playback.containsKey(OPEN)) return;
        if (download != null && download.bound()) {
            for (Segment segment : Segment.values()) {
                if (segment.name().equals(playback.getString(OPEN))) download.load(segment, false);
            }
            return;
        }
        for (Clip clip : clips) {
            if (clip.segment().name().equals(playback.getString(OPEN))) {
                open(clip, false);
                return;
            }
        }
    }

    private void open(Clip clip, boolean start) {
        if (!details || !resumed || player != null || !clips.contains(clip)
                || owner.isFinishing() || owner.isDestroyed()) return;
        playVerified(clip, start);
    }

    private void playVerified(Clip clip, boolean start) {
        if (!details || !resumed || player != null || owner.isFinishing() || owner.isDestroyed()) return;
        if (!clip.available()) {
            playback.clear();
            showDirections();
            return;
        }
        String segment = clip.segment().name();
        playback.putString(OPEN, segment);
        playback.putInt(INDEX, clips.isEmpty() ? clip.segment().ordinal() : clips.indexOf(clip));
        ManagerGuideVideoPlayer dialog = new ManagerGuideVideoPlayer(owner, clip,
                playback.getInt(segment), this::showDirections);
        player = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (player == dialog) {
                playback.putInt(segment, dialog.position());
                playback.remove(OPEN);
                player = null;
            }
        });
        dialog.open(start);
    }

    private void showDirections() {
        container.post(() -> {
            if (!container.isShown()) return;
            ScrollView scroll = owner.findViewById(R.id.finalGuideDetailScroll);
            Rect bounds = new Rect();
            View card = owner.findViewById(R.id.cardGuideLegacyFocus);
            card.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(card, bounds);
            scroll.smoothScrollTo(0, bounds.top);
            title.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
        });
    }

    private void closePlayer(boolean restore) {
        if (player != null) {
            playback.putInt(playback.getString(OPEN), player.position());
            player.setOnDismissListener(null);
            player.dismiss();
            player = null;
        }
        if (!restore) playback.remove(OPEN);
    }

    void hide(boolean loading) {
        refreshAfterPreparation = null;
        details = false;
        closePlayer(loading);
        if (download != null) download.clear();
        if (!loading) playback.clear();
        clips = Collections.emptyList();
        list.setAdapter(null);
        list.setVisibility(View.GONE);
        protectPosters(false);
        container.setVisibility(View.GONE);
        title.setText("");
        body.setText("");
    }

    void save(Bundle outState) {
        if (player != null) playback.putInt(playback.getString(OPEN), player.position());
        int index = layout.findFirstCompletelyVisibleItemPosition();
        if (player == null && index != RecyclerView.NO_POSITION) playback.putInt(INDEX, index);
        outState.putBundle(STATE, new Bundle(playback));
    }

    @Override public void onResume(@NonNull LifecycleOwner owner) {
        resumed = true;
        if (download != null) download.visible(details);
        restorePlayer();
    }

    @Override public void onPause(@NonNull LifecycleOwner owner) {
        resumed = false;
        if (player != null) player.pause();
    }

    @Override public void onStop(@NonNull LifecycleOwner owner) {
        closePlayer(true);
        if (download != null) download.visible(false);
    }

    @Override public void onDestroy(@NonNull LifecycleOwner owner) {
        hide(false);
        worker.shutdownNow();
    }
}
