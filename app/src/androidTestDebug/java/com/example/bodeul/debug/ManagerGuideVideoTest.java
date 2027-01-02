package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.action.ViewActions.swipeLeft;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

import android.content.Context;
import android.os.SystemClock;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.VideoView;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.guide.RouteVideoDelivery;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;
import com.example.bodeul.ui.manager.ManagerGuideViewModel;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/** 서버 호출 없이 미리보기 활동과 기기의 실제 미디어 디코더를 함께 검사한다. */
@RunWith(AndroidJUnit4.class)
public class ManagerGuideVideoTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final File directory = new File(context.getNoBackupFilesDir(), "route-review/v1");
    private final List<File> created = new ArrayList<>();

    private ActivityScenario<ManagerGuidePreviewActivity> launch() {
        return ActivityScenario.launch(ManagerGuidePreviewActivity.createIntent(context, "HOSPITAL_ROUTE"));
    }

    private void requireEmptyDirectory() {
        Assume.assumeFalse("통합 검수본은 APK 영상을 사용합니다.", com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Assume.assumeFalse("이미 설치한 검수본은 변경하지 않습니다.",
                new File(directory, "clinic.mp4").exists() || new File(directory, "entrance.mp4").exists());
    }

    private void install(String name, boolean valid) throws IOException {
        File file = new File(directory, name);
        assertTrue(file.createNewFile());
        created.add(file);
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!valid) {
                out.write(new byte[]{1, 2, 3, 4});
                return;
            }
            try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext()
                    .getAssets().open("guide-test-pattern.mp4")) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            }
        }
    }

    @After public void cleanup() {
        ManagerGuidePreviewActivity.testDelivery = null;
        for (File file : created) assertTrue(file.delete());
    }

    private void await(String state, BooleanSupplier ready) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        do {
            if (ready.getAsBoolean()) return;
            SystemClock.sleep(90);
        } while (SystemClock.uptimeMillis() < deadline);
        fail(state);
    }

    private void assertStep(ActivityScenario<ManagerGuidePreviewActivity> scenario, String step) {
        scenario.onActivity(activity -> {
            var state = new ViewModelProvider(activity).get(ManagerGuideViewModel.class).getUiState().getValue();
            assertEquals(step, state.dashboard.getSession().getCurrentStepCode());
        });
    }

    private void card(int text) {
        onView(withId(R.id.guideVideoList)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
        onView(withText(text)).perform(scrollTo());
        onView(withText(text)).perform(click());
    }

    private void waitForPlayback() {
        await("영상을 재생하지 못했습니다.", () -> {
            boolean[] playing = {false};
            onView(withId(R.id.guideVideoSurface)).check((view, error) -> {
                if (error != null) throw error;
                VideoView video = (VideoView) view;
                playing[0] = video.isPlaying() && video.getCurrentPosition() > 120;
            });
            return playing[0];
        });
    }

    private int progress() {
        int[] result = {0};
        onView(withId(R.id.guideVideoSeek)).check((view, error) -> {
            if (error != null) throw error;
            result[0] = ((SeekBar) view).getProgress();
        });
        return result[0];
    }

    private void checkStoppedAt(int target) {
        await("재생 위치가 복원되지 않았습니다.", () -> Math.abs(progress() - target) < 650);
        onView(withId(R.id.guideVideoToggle)).check(matches(withContentDescription(R.string.guide_video_play)));
        onView(withId(R.id.guideVideoSurface)).check((view, error) -> {
            if (error != null) throw error;
            assertFalse(((VideoView) view).isPlaying());
        });
    }

    @Test public void timelineOpensDirectionsWithoutCompletingTheStep() {
        var intent = ManagerGuidePreviewActivity.createIntent(context, "HOSPITAL_ROUTE")
                .putExtra(ManagerGuidePreviewActivity.EXTRA_START_TIMELINE, true);
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = ActivityScenario.launch(intent)) {
            onView(withText(context.getString(R.string.guide_route_timeline_destination,
                    "서울대학교병원", "신경과") + "\n" + context.getString(R.string.guide_route_timeline_hint)))
                    .check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            var open = allOf(withId(R.id.buttonFinalGuideOpenStep), withEffectiveVisibility(Visibility.VISIBLE));
            onView(open).check(matches(withText(R.string.final_guide_hospital_done))).perform(scrollTo(), click());
            onView(withId(R.id.guideVideoControls)).check(doesNotExist());
            onView(withId(R.id.buttonFinalGuideBack)).perform(click());
            assertStep(scenario, "HOSPITAL_ROUTE");
            onView(open).perform(scrollTo(), click());
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).perform(scrollTo(), click());
            assertStep(scenario, "RECEPTION_QUEUE");
            onView(open).check(matches(withText(R.string.final_guide_reception_send))).perform(scrollTo(), click());
            onView(withId(R.id.managerGuideReceptionContent)).check(matches(isDisplayed()));
            assertStep(scenario, "RECEPTION_QUEUE");
        }
    }

    @Test public void missingVideo_keepsMapAndExplicitConfirmation() {
        requireEmptyDirectory();
        try (var scenario = launch()) {
            onView(withId(R.id.guideVideoList)).check(matches(not(isDisplayed())));
            onView(withId(R.id.textGuideVideoGuidanceBody)).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withId(R.id.cardGuideMap)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalCancel)).perform(scrollTo(), click());
            assertStep(scenario, "HOSPITAL_ROUTE");
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).perform(scrollTo(), click());
            assertStep(scenario, "RECEPTION_QUEUE");
        }
    }

    @Test public void unreadableVideo_offersRetryAndDirections() throws IOException {
        requireEmptyDirectory();
        install("entrance.mp4", false);
        try (var scenario = launch()) {
            onView(withText(R.string.guide_video_path_clinic)).check(doesNotExist());
            card(R.string.guide_video_path_entrance);
            for (int retry = 0; retry < 2; retry++) {
                await("재생 실패 안내가 없습니다.", () -> {
                    boolean[] shown = {false};
                    onView(withId(R.id.guideVideoError)).check((view, error) ->
                            shown[0] = error == null && view.isShown());
                    return shown[0];
                });
                if (retry == 0) onView(withId(R.id.guideVideoRetry)).perform(scrollTo(), click());
            }
            onView(withId(R.id.guideVideoFallback)).perform(scrollTo(), click());
            onView(withId(R.id.textGuideVideoGuidanceTitle)).check(matches(isDisplayed()));
            onView(withId(R.id.buttonAdvanceGuide)).check(matches(isEnabled()));
            assertStep(scenario, "HOSPITAL_ROUTE");
        }
    }

    private final class Network implements RouteVideoDelivery, RouteVideoDelivery.Album {
        int lookups;
        int requests;
        boolean failIndex;
        boolean waitForPermission;
        BooleanSupplier live;
        RepositoryCallback<Clip> pending;
        final File file;

        Network() throws IOException {
            file = File.createTempFile("guide-test-", ".mp4", context.getCacheDir());
            created.add(file);
            try (var in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("guide-test-pattern.mp4");
                    var out = new FileOutputStream(file)) {
                byte[] bytes = new byte[8192];
                for (int n; (n = in.read(bytes)) != -1;) out.write(bytes, 0, n);
            }
        }
        @Override public void lookup(Request request, RepositoryCallback<Album> callback) {
            lookups++;
            assertEquals("00000000-0000-4000-8000-000000000628", request.session());
            assertEquals("sample", request.id());
            assertEquals("v1", request.version());
            if (failIndex) callback.onError("검수 종료");
            else callback.onSuccess(this);
        }
        @Override public String fingerprint() { return "test-pattern"; }
        @Override public void request(Segment segment, BooleanSupplier active, java.util.function.IntConsumer progress,
                RepositoryCallback<Clip> callback) {
            assertEquals(Segment.CLINIC, segment);
            requests++;
            progress.accept(40);
            if (waitForPermission) {
                live = active;
                pending = callback;
            } else if (requests == 1) callback.onError("전송 중단");
            else callback.onSuccess(clip());
        }
        Clip clip() {
            return new Clip(Segment.CLINIC, file, file.length(), file.lastModified(), 17L);
        }
    }

    @Test public void remoteClipRetriesOnlyOnTapAndKeepsTheArrivalStep() throws IOException {
        var network = new Network();
        ManagerGuidePreviewActivity.testDelivery = network;
        try (var scenario = launch()) {
            WindowSettled.await();
            assertEquals(0, network.requests);
            card(R.string.guide_video_segment_clinic);
            onView(withId(R.id.guideVideoNetworkStatus)).check(matches(withText(R.string.guide_video_network_error)));
            assertEquals(1, network.requests);
            onView(withId(R.id.guideVideoNetworkRetry)).perform(scrollTo(), click());
            waitForPlayback();
            assertEquals(2, network.lookups);
            assertEquals(2, network.requests);
            onView(withId(R.id.guideVideoClose)).perform(click());
            assertStep(scenario, "HOSPITAL_ROUTE");
        }
    }

    @Test public void lateRemoteClipIsIgnoredAfterPermissionLoss() throws IOException {
        var network = new Network();
        network.waitForPermission = true;
        ManagerGuidePreviewActivity.testDelivery = network;
        try (var scenario = launch()) {
            WindowSettled.await();
            card(R.string.guide_video_segment_clinic);
            assertTrue(network.live.getAsBoolean());
            revokeAccess(scenario);
            assertFalse(network.live.getAsBoolean());
            scenario.onActivity(a -> network.pending.onSuccess(network.clip()));
            onView(withId(R.id.guideVideoSurface)).check(doesNotExist());
            onView(withId(R.id.guideVideoList)).check(matches(not(isDisplayed())));
        }
    }

    @Test public void registeredButUnavailableRouteNeverShowsBundledClips() throws IOException {
        var network = new Network();
        network.failIndex = true;
        ManagerGuidePreviewActivity.testDelivery = network;
        try (var scenario = launch()) {
            WindowSettled.await();
            onView(withId(R.id.guideVideoList)).check(matches(not(isDisplayed())));
            onView(withId(R.id.guideVideoNetworkRetry)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)));
            assertEquals(0, network.requests);
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).check(matches(isDisplayed()));
            pressBack();
            assertStep(scenario, "HOSPITAL_ROUTE");
        }
    }

    private void revokeAccess(ActivityScenario<ManagerGuidePreviewActivity> scenario) {
        scenario.onActivity(activity -> {
            var model = new ViewModelProvider(activity).get(ManagerGuideViewModel.class);
            var state = (MutableLiveData<ManagerGuideViewModel.UiState>) model.getUiState();
            state.setValue(ManagerGuideViewModel.UiState.panel(
                    ManagerGuideViewModel.StatePanelType.PERMISSION, null));
        });
    }

    @Test public void arrivalConfirmation_closesOnLossOfAccess() {
        try (var scenario = launch()) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).check(matches(isDisplayed()));
            scenario.onActivity(activity -> {
                var model = new ViewModelProvider(activity).get(ManagerGuideViewModel.class);
                var state = (MutableLiveData<ManagerGuideViewModel.UiState>) model.getUiState();
                state.setValue(state.getValue());
            });
            onView(withId(R.id.guideArrivalConfirm)).check(matches(isDisplayed()));
            revokeAccess(scenario);
            onView(withId(R.id.guideArrivalConfirm)).check(doesNotExist());
            onView(withId(R.id.buttonAdvanceGuide)).check(matches(not(isDisplayed())));
        }
    }

    @Test public void arrivalConfirmation_doesNotFollowTheNextStep() {
        try (var scenario = launch()) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).check(matches(isDisplayed()));
            // 확인창을 띄워 둔 동안 다른 곳에서 같은 동행의 다음 단계로 넘어간 경우다.
            scenario.onActivity(activity -> new ViewModelProvider(activity)
                    .get(ManagerGuideViewModel.class).advanceStep());
            assertStep(scenario, "RECEPTION_QUEUE");
            onView(withId(R.id.guideArrivalConfirm)).check(doesNotExist());
        }
    }

    @Test public void arrivalConfirmation_doesNotSurviveLeavingTheGuide() throws TimeoutException {
        try (var scenario = launch()) {
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).check(matches(isDisplayed()));
            leaveAndReturn(scenario);
            onView(withId(R.id.guideArrivalConfirm)).check(doesNotExist());
            onView(withId(R.id.buttonAdvanceGuide)).check(matches(isEnabled()));
            assertStep(scenario, "HOSPITAL_ROUTE");
        }
    }

    @Test public void lossOfAccess_dismissesPlayerAndClearsThePreview() throws IOException {
        requireEmptyDirectory();
        install("clinic.mp4", true);
        try (var scenario = launch()) {
            card(R.string.guide_video_path_clinic);
            waitForPlayback();
            revokeAccess(scenario);
            onView(withId(R.id.guideVideoControls)).check(doesNotExist());
            onView(withId(R.id.guideVideoList)).check(matches(not(isDisplayed())));
            scenario.onActivity(activity -> assertEquals(0,
                    activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE));
        }
    }

    private void leaveAndReturn(ActivityScenario<ManagerGuidePreviewActivity> scenario) throws TimeoutException {
        // 일부 기기에서 moveToState의 테스트용 빈 창이 입력을 가져가므로 실제 화면을 왕복한다.
        scenario.onActivity(activity -> activity.startActivity(
                ManagerGuidePreviewSelectorActivity.createIntent(activity, false)));
        await("가이드가 중단되지 않았습니다.", () -> scenario.getState() == Lifecycle.State.CREATED);
        onView(withId(R.id.listManagerGuidePreviewSteps)).check(matches(isDisplayed()));
        pressBack();
        await("가이드에 복귀하지 않았습니다.", () -> scenario.getState() == Lifecycle.State.RESUMED);
        awaitRestoredWindow();
    }

    // 복귀 애니메이션 중에도 RESUMED가 먼저 전달된다. 새 창이 입력을 받을 때까지 기다린다.
    private void awaitRestoredWindow() throws TimeoutException {
        InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(450, 5000);
    }

    @Test public void bothSegments_playOnTap_allowSeekAndRestorePaused() throws IOException, TimeoutException {
        boolean originals = com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW
                || "true".equals(InstrumentationRegistry.getArguments().getString("routeReview"));
        if (!originals) {
            requireEmptyDirectory();
            install("clinic.mp4", true);
            install("entrance.mp4", true);
        }
        try (var scenario = launch()) {
            onView(withId(R.id.guideVideoControls)).check(doesNotExist());
            scenario.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.guideVideoList);
                assertTrue("영상 목록이 없습니다.", list.isShown());
                assertNotEquals(0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
                assertEquals(2, list.getAdapter().getItemCount());
            });
            await("미리보기 그림이 없습니다.", () -> {
                boolean[] loaded = {false};
                scenario.onActivity(activity -> {
                    ImageView poster = activity.findViewById(R.id.guideVideoPoster);
                    loaded[0] = poster != null && poster.getDrawable() != null;
                });
                return loaded[0];
            });
            card(R.string.guide_video_path_clinic);
            waitForPlayback();
            onView(withId(R.id.guideVideoDuration)).check(matches(withText(originals ? "00:57" : "00:05")));
            onView(withId(R.id.guideVideoControls)).perform(click());
            onView(withId(R.id.guideVideoSeek)).perform(click());
            int middle = originals ? 28866 : 2500;
            checkStoppedAt(middle);
            scenario.recreate();
            awaitRestoredWindow();
            onView(withId(R.id.guideVideoClose)).check(matches(isDisplayed()));
            checkStoppedAt(middle);
            onView(withId(R.id.guideVideoToggle)).perform(click());
            waitForPlayback();
            leaveAndReturn(scenario);
            onView(withId(R.id.guideVideoClose)).check(matches(isDisplayed()));
            checkStoppedAt(middle + 500);
            onView(withId(R.id.guideVideoClose)).perform(click());
            onView(withId(R.id.guideVideoControls)).check(doesNotExist());
            assertStep(scenario, "HOSPITAL_ROUTE");
            onView(withText(R.string.guide_video_path_clinic)).perform(scrollTo(), swipeLeft());
            await("다음 구간이 보이지 않습니다.", () -> {
                boolean[] idle = {false};
                scenario.onActivity(activity -> {
                    RecyclerView list = activity.findViewById(R.id.guideVideoList);
                    idle[0] = list.getScrollState() == RecyclerView.SCROLL_STATE_IDLE
                            && !list.canScrollHorizontally(1);
                });
                return idle[0];
            });
            card(R.string.guide_video_path_entrance);
            waitForPlayback();
            onView(withId(R.id.guideVideoDuration)).check(matches(withText(originals ? "04:58" : "00:05")));
            onView(withId(R.id.guideVideoSeek)).perform(click());
            await("두 번째 구간 탐색에 실패했습니다.", () -> {
                boolean[] moved = {false};
                onView(withId(R.id.guideVideoSurface)).check((view, error) -> {
                    if (error != null) throw error;
                    VideoView video = (VideoView) view;
                    moved[0] = video.isPlaying() && video.getCurrentPosition() >= (originals ? 148000 : 2300);
                });
                return moved[0];
            });
            if (!originals) {
                await("영상 종료 후 다시 보기가 없습니다.", () -> {
                    boolean[] ended = {false};
                    onView(withId(R.id.guideVideoToggle)).check((view, error) -> ended[0] = error == null
                            && context.getString(R.string.guide_video_replay).equals(view.getContentDescription()));
                    return ended[0];
                });
                onView(withId(R.id.guideVideoToggle)).perform(click());
                waitForPlayback();
            }
            pressBack();
            onView(withId(R.id.guideVideoControls)).check(doesNotExist());
            assertStep(scenario, "HOSPITAL_ROUTE");
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalCancel)).perform(scrollTo(), click());
            assertStep(scenario, "HOSPITAL_ROUTE");
            onView(withId(R.id.buttonAdvanceGuide)).perform(click());
            onView(withId(R.id.guideArrivalConfirm)).perform(scrollTo(), click());
            assertStep(scenario, "RECEPTION_QUEUE");
            scenario.onActivity(activity -> assertEquals(0,
                    activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE));
        }
    }
}
