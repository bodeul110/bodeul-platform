package com.example.bodeul.debug;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.ui.chat.CompanionChatActivity;
import com.example.bodeul.ui.manager.ManagerAssignmentActivity;
import com.example.bodeul.ui.manager.ManagerGuideActivity;
import com.example.bodeul.ui.report.FinalReportActivity;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ManagerAssignmentTest {
    private ActivityScenario<ManagerAssignmentPreviewActivity> launch(String mode) {
        return launch(mode, "selected");
    }

    private ActivityScenario<ManagerAssignmentPreviewActivity> launch(String mode, String requestId) {
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = ManagerAssignmentActivity.createIntent(context, requestId)
                .setClass(context, ManagerAssignmentPreviewActivity.class).putExtra("scenario", mode);
        return ActivityScenario.launch(intent);
    }

    private static void target(Intent intent, Class<?> screen) {
        assertNotNull(intent);
        assertEquals(screen.getName(), intent.getComponent().getClassName());
        assertEquals("selected", intent.getStringExtra("requestId"));
    }

    @Test public void careIsReadOnlyAndOnlyLoadedWhenOpeningCurrentAssignmentNotes() {
        try (var scenario = launch("care")) {
            scenario.onActivity(a -> assertEquals(0, a.instructionLoads));
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
            onView(withId(R.id.layoutMatchNotes)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                LinearLayout cards = (LinearLayout) view;
                assertEquals(BuildConfig.CARE_DETAILS_PREVIEW ? 4 : 2, cards.getChildCount());
                if (BuildConfig.CARE_DETAILS_PREVIEW) {
                    TextView questions = cards.getChildAt(1).findViewById(R.id.textMatchValue);
                    TextView number = cards.getChildAt(3).findViewById(R.id.textMatchValue);
                    assertEquals("1. 검증용 질문\n2. 추가 질문", questions.getText().toString());
                    assertEquals("010-0000-0000", number.getText().toString());
                }
            });
            onView(withId(R.id.editInstructionsQuestions)).inRoot(isDialog()).check(doesNotExist());
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(BuildConfig.CARE_DETAILS_PREVIEW ? 1 : 0, a.instructionLoads));
        }
    }

    @Test public void careLoadFailureNeverFallsBackToListAndDelayedDetailCannotReopenAfterStop() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = launch("care-error")) {
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
            onView(withText(R.string.instructions_unavailable)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(R.id.layoutMatchNotes)).inRoot(isDialog()).check(doesNotExist());
        }
        try (var scenario = launch("care-pending")) {
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchNotes)).check(matches(not(isEnabled())));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> {
                a.patient = true;
                a.pendingInstructions.onSuccess(ManagerAssignmentPreviewActivity.instructions("care"));
            });
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.settingsDetailState)).check(matches(hasDescendant(withText(R.string.assignment_missing))));
            onView(withId(R.id.layoutMatchNotes)).check(doesNotExist());
        }
    }

    @Test public void activeAppointmentShowsItsOwnFieldsNotesAndDestinations() {
        for (String mode : new String[]{"ready", "ongoing"}) {
            try (var scenario = launch(mode)) {
                onView(withId(R.id.textMatchTime)).check(matches(withText("서울 종로구 검증로 1")));
                onView(withId(R.id.layoutMatchPatient)).check(matches(hasDescendant(withText("합성환자"))));
                onView(withId(R.id.layoutMatchMeeting)).check(matches(hasDescendant(withText("혜화역 1번 출구"))));
                onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
                onView(withText(containsString("검증용 전달사항"))).inRoot(isDialog())
                        .perform(scrollTo()).check(matches(isDisplayed()));
                onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
                BookingWindow.awaitInputReady(scenario, R.id.buttonAssignmentChat);
                onView(withId(R.id.buttonAssignmentChat)).perform(click());
                scenario.onActivity(a -> target(a.navigation, CompanionChatActivity.class));
                onView(withId(R.id.buttonAssignmentPrimary)).check(matches(withText("ready".equals(mode)
                        ? R.string.manager_schedule_start : R.string.manager_schedule_resume))).perform(click());
                scenario.onActivity(a -> {
                    target(a.navigation, ManagerGuideActivity.class);
                    assertTrue((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                    TextView button = a.findViewById(R.id.buttonAssignmentPrimary);
                    assertTrue(button.getWidth() > 0 && button.getHeight() <= button.getRootView().getHeight());
                    assertEquals(0, button.getLayout().getEllipsisCount(0));
                    View image = a.findViewById(R.id.imageMatchHospital);
                    assertEquals(image.getWidth(), image.getHeight());
                    LinearLayout patient = a.findViewById(R.id.layoutMatchPatient);
                    TextView number = patient.getChildAt(1).findViewById(R.id.textMatchValue);
                    assertEquals(1, number.getLineCount());
                });
            }
        }
    }

    @Test public void endedOrCanceledNeverInflatesPatientDataOrChatEvenWhenSupplied() {
        for (String mode : new String[]{"ended", "done", "canceled", "retry"}) {
            try (var scenario = launch(mode)) {
                onView(withId(R.id.settingsDetailRoot)).check(matches(not(hasDescendant(withText("합성환자")))));
                onView(withId(R.id.settingsDetailRoot)).check(matches(not(hasDescendant(withText("혜화역 1번 출구")))));
                onView(withId(R.id.buttonMatchNotes)).check(matches(withEffectiveVisibility(Visibility.GONE)));
                onView(withId(R.id.buttonAssignmentRelease)).check(matches(withEffectiveVisibility(Visibility.GONE)));
                onView(withId(R.id.buttonAssignmentChat)).check(matches(not(isDisplayed())));
                if ("canceled".equals(mode)) {
                    onView(withId(R.id.layoutMatchMeeting)).check(matches(hasDescendant(withText(R.string.assignment_canceled_done))));
                    onView(withId(R.id.assignmentStatus)).check(matches(withText(R.string.assignment_patient_canceled)));
                    onView(withId(R.id.layoutMatchMeeting)).check(matches(hasDescendant(withText(R.string.booking_cancel_reason_other))));
                    onView(withId(R.id.layoutMatchMeeting)).check(matches(hasDescendant(withText(containsString("10:30")))));
                    onView(withText("상대방 비공개 사유")).check(doesNotExist());
                    onView(withId(R.id.buttonAssignmentPrimary)).check(matches(not(isDisplayed())));
                    continue;
                }
                int label = switch (mode) {
                    case "done" -> R.string.assignment_journal;
                    case "retry" -> R.string.manager_schedule_report_retry;
                    default -> R.string.manager_schedule_journal;
                };
                onView(withId(R.id.buttonAssignmentPrimary)).check(matches(withText(label))).perform(click());
                scenario.onActivity(a -> target(a.navigation, "done".equals(mode)
                        ? FinalReportActivity.class : ManagerGuideActivity.class));
            }
        }
    }

    @Test public void confirmedManagerReleaseHidesPatientAndSendsTheDisplayedVersionOnce() {
        try (var scenario = launch("release")) {
            if (BuildConfig.CARE_DETAILS_PREVIEW) {
                onView(withId(R.id.layoutMatchPatient)).check(matches(hasDescendant(withText(containsString("57세")))));
                onView(withId(R.id.layoutMatchPatient)).check(matches(hasDescendant(withText(containsString("170cm")))));
            }
            onView(withId(R.id.buttonAssignmentRelease)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).check(matches(not(isEnabled())));
            onView(withId(R.id.cancelReasonPlan)).check(matches(withText(R.string.booking_cancel_manager_plan)))
                    .perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertEquals(0, a.releaseCount));
            onView(withId(R.id.buttonAssignmentRelease)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonOther)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).check(matches(not(isEnabled())));
            onView(withId(R.id.cancelReasonNote)).perform(scrollTo(), replaceText("  검증용 취소 사유  "));
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(1, a.releaseCount);
                assertEquals("OTHER", a.releaseReason);
                assertEquals("검증용 취소 사유", a.releaseMemo);
                assertNull(a.findViewById(R.id.buttonAssignmentChat));
                assertNull(a.findViewById(R.id.buttonAssignmentRelease));
                assertNull(a.findViewById(R.id.layoutMatchPatient));
                a.pendingRelease.onSuccess(null);
                assertTrue(a.isFinishing());
            });
        }
    }

    @Test public void releaseConflictRechecksAssignmentAndCannotRestoreOldAccess() {
        try (var scenario = launch("release")) {
            onView(withId(R.id.buttonAssignmentRelease)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonHealth)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals("HEALTH", a.releaseReason);
                assertEquals("", a.releaseMemo);
                a.getIntent().putExtra("scenario", "removed");
                a.pendingRelease.onError("배정 변경");
                assertEquals(2, a.loads);
            });
            onView(withId(R.id.settingsDetailState)).check(matches(hasDescendant(withText(R.string.assignment_missing))));
            onView(withId(R.id.layoutMatchPatient)).check(doesNotExist());
            onView(withId(R.id.buttonAssignmentPrimary)).check(doesNotExist());
        }
    }

    @Test public void unassignedAmbiguousOrUnverifiedAppointmentsFailClosed() {
        for (String mode : new String[]{"patient", "removed", "duplicate", "new", "unknown", "unavailable"}) {
            try (var scenario = launch(mode)) {
                scenario.onActivity(a -> {
                    assertEquals("patient".equals(mode) ? 0 : 1, a.loads);
                    assertNull(a.findViewById(R.id.assignmentHospital));
                    assertNull(a.findViewById(R.id.buttonAssignmentPrimary));
                    assertEquals(View.VISIBLE, a.findViewById(R.id.settingsDetailState).getVisibility());
                    assertNull(a.navigation);
                });
            }
        }
    }

    @Test public void migratedNoticeRequiresAnExactKnownAliasAndUsesTheRowForActions() {
        try (var scenario = launch("mapped", AppointmentInboxPreviewActivity.ID)) {
            onView(withId(R.id.buttonAssignmentPrimary)).check(matches(withText(R.string.manager_schedule_resume)));
            onView(withId(R.id.buttonAssignmentChat)).perform(click());
            scenario.onActivity(a -> target(a.navigation, CompanionChatActivity.class));
        }
        try (var scenario = launch("mapped", AppointmentInboxPreviewActivity.OTHER_ID)) {
            onView(withId(R.id.settingsDetailState)).check(matches(hasDescendant(withText(R.string.assignment_missing))));
            onView(withId(R.id.layoutMatchPatient)).check(doesNotExist());
        }
    }

    @Test public void removedAssignmentCannotReopenFromAnotherReservationAfterReturn() {
        try (var scenario = launch("ongoing")) {
            onView(withId(R.id.buttonAssignmentChat)).check(matches(isDisplayed()));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> a.getIntent().putExtra("scenario", "removed"));
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.settingsDetailState)).check(matches(hasDescendant(withText(R.string.assignment_missing))));
            onView(withId(R.id.buttonAssignmentChat)).check(doesNotExist());
            onView(withId(R.id.layoutMatchPatient)).check(doesNotExist());
        }
    }

    @Test public void refreshRevalidatesRoleAndStopDropsPrivateViews() {
        try (var scenario = launch("failed")) {
            onView(withId(R.id.buttonStatePanelPrimary)).perform(scrollTo(), click());
            onView(withId(R.id.buttonMatchNotes)).perform(scrollTo(), click());
            scenario.onActivity(a -> { assertEquals(2, a.loads); a.patient = true; });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> {
                assertEquals(0, ((LinearLayout) a.findViewById(R.id.settingsDetailContent)).getChildCount());
                assertNull(a.findViewById(R.id.buttonAssignmentChat));
            });
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.settingsDetailState)).check(matches(hasDescendant(withText(R.string.assignment_missing))));
        }
    }

    @Test public void delayedScheduleCannotPopulateStoppedScreen() {
        try (var scenario = launch("pending")) {
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> {
                a.pending.onSuccess(ManagerAssignmentPreviewActivity.schedule("ongoing"));
                assertNull(a.findViewById(R.id.layoutMatchPatient));
                assertNull(a.findViewById(R.id.buttonAssignmentPrimary));
            });
        }
    }

    @Test public void unknownHospitalHasNoInventedMapOrAddress() {
        try (var scenario = launch("no-map")) {
            onView(withId(R.id.textMatchTime)).check(matches(withText(R.string.match_address_missing)));
            onView(withId(R.id.buttonMatchLocation)).perform(scrollTo(), click());
            onView(withText(R.string.match_map_unknown)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(R.id.buttonMatchClose)).inRoot(isDialog()).perform(click());
            scenario.recreate();
            onView(withId(R.id.layoutMatchPatient)).check(matches(hasDescendant(withText("합성환자"))));
        }
    }
}
