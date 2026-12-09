package com.example.bodeul.debug;

import android.Manifest;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.ui.manager.ManagerGuideActivity;
import com.example.bodeul.ui.manager.ManagerGuideViewModel;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** 격리 에뮬레이터에서만 실행한다. 예약은 합성이며 권한 창·위치 서비스·토스트는 실제 Android 경로다. */
@RunWith(AndroidJUnit4.class)
public class ManagerGuideLocationDeviceTest {
    @Test public void checkingLocationKeepsMeetingStepAfterReturning() throws Exception {
        String mode = InstrumentationRegistry.getArguments().getString("guideLocationCase", "");
        assumeTrue("위치 QA 실행 인자가 필요합니다.", !mode.isEmpty());
        assertEquals("격리된 Android 14 에뮬레이터에서만 실행하세요.", "ranchu", Build.HARDWARE);
        assertEquals(34, Build.VERSION.SDK_INT);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        UiAutomation ui = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        Intent intent = ManagerGuidePreviewActivity.createIntent(context, "MEETING_CONFIRMATION")
                .putExtra(ManagerGuidePreviewActivity.EXTRA_DEVICE_MAP, true);
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = ActivityScenario.launch(intent)) {
            awaitMap(scenario);
            String[] initialId = new String[1];
            scenario.onActivity(activity -> initialId[0] = meetingSession(activity).getId());
            Runnable tap = () -> onView(withId(R.id.buttonGuideShowCurrentLocation)).perform(scrollTo(), click());
            LocationManager locations = context.getSystemService(LocationManager.class);
            int message;
            Runnable action;
            switch (mode) {
                case "denied":
                    assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION));
                    tap.run();
                    AccessibilityNodeInfo deny = permissionButton(ui, "permission_deny_button");
                    action = () -> assertTrue(deny.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                    message = R.string.guide_current_location_permission_denied;
                    break;
                case "disabled":
                    assertFalse(locations.isLocationEnabled());
                    action = tap;
                    message = R.string.guide_current_location_service_disabled;
                    break;
                case "timeout":
                    assertTrue(locations.isProviderEnabled(LocationManager.GPS_PROVIDER));
                    action = tap;
                    message = R.string.guide_current_location_timeout;
                    break;
                case "approximate":
                    assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION));
                    tap.run();
                    assertTrue(permissionButton(ui, "permission_location_accuracy_radio_coarse")
                            .performAction(AccessibilityNodeInfo.ACTION_CLICK));
                    AccessibilityNodeInfo allow = permissionButton(ui, "permission_allow_foreground_only_button");
                    action = () -> assertTrue(allow.performAction(AccessibilityNodeInfo.ACTION_CLICK));
                    message = R.string.guide_approximate_location_displayed;
                    break;
                case "precise":
                    action = tap;
                    message = R.string.guide_current_location_displayed;
                    break;
                default:
                    throw new AssertionError("알 수 없는 위치 QA 조건: " + mode);
            }
            String expected = context.getString(message);
            ui.executeAndWaitForEvent(action, event ->
                    event.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
                            && event.getText().stream().anyMatch(expected::contentEquals), 18_000L);
            onView(withId(R.id.buttonGuideShowCurrentLocation)).check(matches(isEnabled()));
            if ("approximate".equals(mode)) {
                assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION));
                assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION));
            }
            boolean showsMarker = "approximate".equals(mode) || "precise".equals(mode);
            scenario.onActivity(activity -> {
                assertEquals(showsMarker, hasMapObject(activity, "currentLocationMarker"));
                assertEquals(initialId[0], meetingSession(activity).getId());
            });
            scenario.moveToState(Lifecycle.State.CREATED).moveToState(Lifecycle.State.RESUMED);
            scenario.recreate();
            scenario.onActivity(activity -> assertEquals(initialId[0], meetingSession(activity).getId()));
        }
    }

    private static CompanionSession meetingSession(ManagerGuideActivity activity) {
        ManagerGuideViewModel vm = new ViewModelProvider(activity).get(ManagerGuideViewModel.class);
        CompanionSession session = vm.getUiState().getValue().dashboard.getSession();
        assertEquals(1, session.getCurrentStepOrder());
        assertEquals("MEETING_CONFIRMATION", session.getCurrentStepCode());
        assertFalse(session.isLiveLocationSharingActive());
        return session;
    }

    private static AccessibilityNodeInfo permissionButton(UiAutomation ui, String id) {
        long until = SystemClock.elapsedRealtime() + 5_000L;
        do {
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            if (root != null && String.valueOf(root.getPackageName()).endsWith(".permissioncontroller")) {
                for (String prefix : new String[]{root.getPackageName().toString(), "com.android.permissioncontroller"}) {
                    List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByViewId(prefix + ":id/" + id);
                    if (!matches.isEmpty()) return matches.get(0);
                }
            }
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < until);
        throw new AssertionError("시스템 위치 권한 창이 표시되지 않았습니다: " + id);
    }

    private static boolean hasMapObject(ManagerGuideActivity activity, String name) {
        try {
            Field field = ManagerGuideActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity) != null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void awaitMap(ActivityScenario<ManagerGuidePreviewActivity> scenario) {
        AtomicBoolean ready = new AtomicBoolean();
        long until = SystemClock.elapsedRealtime() + 20_000L;
        do {
            scenario.onActivity(activity -> ready.set(hasMapObject(activity, "kakaoMap")));
            if (ready.get()) return;
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < until);
        throw new AssertionError("카카오 지도 초기화가 완료되지 않았습니다.");
    }
}
