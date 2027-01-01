package com.example.bodeul.debug;

import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.MockBodeulRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.mock.MockAuthRepository;
import com.example.bodeul.data.mock.MockBookingRepository;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.booking.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** 동기식 Mock이 숨기는 선택기 복귀·저장 중 화면 재생성 경쟁 조건을 검증한다. */
@RunWith(AndroidJUnit4.class)
public class BookingLifecycleTest {
    private Fixture fixture;

    @Before public void setUp() {
        fixture = new Fixture();
        BookingLifecyclePreviewActivity.testAuth = fixture.auth;
        BookingLifecyclePreviewActivity.testBooking = fixture.booking;
        BookingLifecyclePreviewActivity.selectionRequestCode = -1;
    }

    @After public void tearDown() {
        BookingLifecyclePreviewActivity.testAuth = null;
        BookingLifecyclePreviewActivity.testBooking = null;
    }

    @Test public void patientHistoryFillsBasicsOnlyAndPreservesManagerPreference() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.matchPreview = true;
        try (var scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                fixture.previousCare = new AppointmentRequest("prior", "synthetic-patient", "", "이전 병원",
                        "이전 진료과", "2026-01-01 10:00", "이전 장소", "", AppointmentStatus.REQUESTED, "",
                        "합성 환자", "01000000000", "", "", "", "", "", "", "INDEPENDENT", "ONE_WAY",
                        "ANY", "BANK_TRANSFER", "NONE", 40000, 0, 0, 40000, "PREVIEW_MATCHING", "", "", "");
                fixture.previousCare.setCareDetails(new BookingCareDetails("MALE", 76, 168, 64,
                        List.of("이전 진료 질문"), "01000000001"));
                a.findViewById(R.id.carePatientHistory).performClick();
            });
            onView(withId(R.id.bookingPatientHistoryAge)).inRoot(isDialog()).check(matches(withText("76세")));
            onView(withId(R.id.bookingPatientHistoryBack)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals("", text(a, R.id.careAge));
                a.findViewById(R.id.carePatientHistory).performClick();
            });
            onView(withId(R.id.bookingPatientHistoryItem)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                assertEquals(3, fixture.careReads);
                assertEquals("76", text(a, R.id.careAge));
                assertEquals("168", text(a, R.id.careHeight));
                assertEquals("64", text(a, R.id.careWeight));
                assertEquals("", text(a, R.id.careEmergency));
                assertEquals(0, ((ViewGroup) a.findViewById(R.id.careQuestions)).getChildCount());
                assertEquals("합성 보호자", text(a, R.id.inputBookingLinkedName));
                assertFalse(form(a).validateStep(BookingStep.VISIT));
                a.findViewById(R.id.careNo).performClick();
                set(a, R.id.careEmergency, "01000000002");
                a.findViewById(R.id.buttonBookingPaymentBankTransfer).performClick();
                a.findViewById(R.id.buttonBookingManagerGenderFemale).performClick();
                assertTrue(form(a).validateStep(BookingStep.PAYMENT));
                assertEquals("MALE", form(a).buildDraft().getCareDetails().sex());
                assertEquals(BookingManagerGenderPreference.FEMALE, form(a).buildDraft().getManagerGenderPreference());
                a.findViewById(R.id.buttonBookingManagerGenderMale).performClick();
                assertEquals(BookingManagerGenderPreference.MALE, form(a).buildDraft().getManagerGenderPreference());
                assertEquals(0, fixture.saveCalls);
            });
        }
    }

    @Test public void carePreviewSendsOnlyCheckedMatchingFieldsAndClearsOnSuccess() {
        fixture.matchPreview = true;
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                if (!BuildConfig.CARE_DETAILS_PREVIEW) {
                    assertEquals(View.GONE, a.findViewById(R.id.carePatient).getVisibility());
                    assertNull(form(a).buildDraft().getCareDetails());
                    return;
                }
                fillCare(a);
                ViewGroup rows = a.findViewById(R.id.careQuestions);
                for (int i = 0; i < 4; i++) {
                    a.findViewById(R.id.careAddQuestion).performClick();
                    ((TextView) rows.getChildAt(i).findViewById(R.id.careQuestionText)).setText(" 질문 " + i + " ");
                }
                assertFalse(a.findViewById(R.id.careAddQuestion).isEnabled());
                rows.getChildAt(1).findViewById(R.id.careQuestionRemove).performClick();
                assertEquals("2.", ((TextView) rows.getChildAt(1).findViewById(R.id.careQuestionNumber)).getText().toString());
                assertTrue(a.findViewById(R.id.careAddQuestion).isEnabled());
                for (int i = 0; i < 3; i++) a.findViewById(R.id.buttonBookingNext).performClick();
                a.findViewById(R.id.buttonBookingPaymentEasyPay).performClick();
                assertNull(form(a).buildDraft().getCareDetails());
                assertTrue(text(a, R.id.textBookingPaymentHelper).contains(a.getString(R.string.booking_care_payment_excluded)));
                a.findViewById(R.id.buttonBookingPaymentCard).performClick();
                a.findViewById(R.id.buttonSubmitBooking).performClick();
                a.approvePayment();
                assertEquals(1, fixture.saveCalls);
                assertEquals(new BookingCareDetails("FEMALE", 50, 155, 48,
                        java.util.Arrays.asList("질문 0", "질문 2", "질문 3"), "01000000000"), fixture.sent.getCareDetails());
                fixture.finishSave();
                assertEquals("", text(a, R.id.careEmergency));
                assertEquals(0, rows.getChildCount());
            });
        }
    }

    @Test public void carePreviewBlocksInvalidNumbersMissingQuestionsAndGuardianship() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.matchPreview = true;
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                assertFalse(form(a).validateStep(BookingStep.PARTICIPANT));
                fillCare(a);
                set(a, R.id.careAge, "121");
                set(a, R.id.careHeight, "29");
                set(a, R.id.careWeight, "351");
                assertFalse(form(a).validateStep(BookingStep.PARTICIPANT));
                assertEquals(View.VISIBLE, a.findViewById(R.id.careWeightError).getVisibility());
                fillCare(a);
                a.findViewById(R.id.buttonBookingNext).performClick();
                a.findViewById(R.id.careYes).performClick();
                assertFalse(form(a).validateStep(BookingStep.VISIT));
                assertNull(form(a).buildDraft());
                a.findViewById(R.id.buttonBookingPaymentEasyPay).performClick();
                assertNull(form(a).buildDraft());
            });
            BookingWindow.awaitIdle();
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.careConfirm))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
                    .perform(androidx.test.espresso.action.ViewActions.click());
            BookingWindow.awaitIdle();
            scenario.onActivity(a -> {
                assertNull(form(a).buildDraft());
                a.findViewById(R.id.careNo).performClick();
                a.findViewById(R.id.buttonBookingPaymentCard).performClick();
                a.findViewById(R.id.buttonBookingNext).performClick();
                set(a, R.id.careEmergency, "123456789");
                assertFalse(form(a).validateStep(BookingStep.HEALTH));
                set(a, R.id.careEmergency, "01000000000");
                a.findViewById(R.id.careAddQuestion).performClick();
                set(a, R.id.careQuestionText, "  ");
                assertNull(form(a).buildDraft());
                set(a, R.id.careQuestionText, new String(new char[101]).replace('\0', '가'));
                assertFalse(form(a).validateStep(BookingStep.HEALTH));
                a.findViewById(R.id.careQuestionRemove).performClick();
                assertTrue(form(a).buildDraft().getCareDetails().questions().isEmpty());
            });
        }
    }

    @Test public void carePreviewKeepsInputsInMemoryForSamePatientOnlyAndSkipsEdits() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.matchPreview = true;
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                fillCare(a);
                a.findViewById(R.id.careAddQuestion).performClick();
                set(a, R.id.careQuestionText, "재방문 일정은?");
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEquals("50", text(a, R.id.careAge));
                assertEquals("재방문 일정은?", text(a, R.id.careQuestionText));
                assertFalse(form(a).validateStep(BookingStep.VISIT));
                a.findViewById(R.id.careNo).performClick();
                assertTrue(form(a).buildDraft().getCareDetails().valid());
            });
            fixture.signInGuardian();
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEquals(View.GONE, a.findViewById(R.id.carePatient).getVisibility());
                assertEquals("", text(a, R.id.careEmergency));
                assertNull(a.findViewById(R.id.careQuestionText));
            });
        }
        fixture.signIn(UserRole.PATIENT, R.string.demo_account_patient_email);
        fixture.data.getAppointmentRequestDetail("request-1").getAppointmentRequest().setStatus(AppointmentStatus.REQUESTED);
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launchEdit()) {
            scenario.onActivity(a -> {
                assertEquals(View.GONE, a.findViewById(R.id.careGuardianship).getVisibility());
                assertEquals(View.GONE, a.findViewById(R.id.careHealth).getVisibility());
            });
        }
    }

    @Test public void careControlsRemainReachableAndQuestionLabelsKeepTheirFullText() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.matchPreview = true;
        try (var scenario = launch()) {
            scenario.onActivity(a -> {
                fill(a);
                fillCare(a);
            });
            BookingWindow.awaitIdle();
            scenario.onActivity(a -> {
                assertCareTextFits(a.findViewById(R.id.carePatient));
                a.findViewById(R.id.buttonBookingNext).performClick();
            });
            BookingWindow.awaitIdle();
            scenario.onActivity(a -> {
                assertCareTextFits(a.findViewById(R.id.careGuardianship));
                a.findViewById(R.id.buttonBookingNext).performClick();
                a.findViewById(R.id.careAddQuestion).performClick();
                set(a, R.id.careQuestionText, "다음 일주일 동안 특별히 주의해야 할 생활 습관이 있나요?");
            });
            BookingWindow.awaitIdle();
            scenario.onActivity(a -> assertCareTextFits(a.findViewById(R.id.careHealth)));
        }
    }

    private static void assertCareTextFits(View view) {
        assertTrue(view.isShown());
        assertTrue(view.getWidth() > 0 && view.getHeight() > 0);
        if (view instanceof TextView text && text.getLayout() != null) {
            assertTrue(text.getLayout().getHeight() <= text.getHeight()
                    - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom() + 2);
            for (int i = 0; i < text.getLineCount(); i++) assertEquals(0, text.getLayout().getEllipsisCount(i));
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() == View.VISIBLE) assertCareTextFits(child);
            }
        }
    }

    private static void fillCare(BookingLifecyclePreviewActivity a) {
        a.findViewById(R.id.careFemale).performClick();
        set(a, R.id.careAge, "50");
        set(a, R.id.careHeight, "155");
        set(a, R.id.careWeight, "48");
        a.findViewById(R.id.careNo).performClick();
        set(a, R.id.careEmergency, "010-0000-0000");
    }

    @Test public void selectorResultWinsOverRestoredFormAfterDelayedDashboard() {
        for (String kind : new String[]{"hospital", "appointment", "health", "location"}) {
            try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
                prepareSelector(scenario, kind);
                fixture.delayDashboard = true;
                scenario.recreate();
                scenario.onActivity(activity -> {
                    returnSelection(activity, kind);
                    fixture.flushDashboard();
                    assertSelection(activity, kind);
                    assertEquals("합성 보호자", text(activity, R.id.inputBookingLinkedName));
                });
                fixture.delayDashboard = false;
            }
        }
    }

    @Test public void inFlightCreateSurvivesRecreationAndCompletesOnlyOnNewScreen() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            BookingLifecyclePreviewActivity[] old = new BookingLifecyclePreviewActivity[1];
            scenario.onActivity(activity -> {
                fillAndSubmit(activity);
                old[0] = activity;
                assertEquals(1, fixture.saveCalls);
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertFalse("저장 응답 전에는 제출 버튼이 잠겨야 합니다.", activity.findViewById(R.id.buttonSubmitBooking).isEnabled());
                activity.findViewById(R.id.buttonSubmitBooking).performClick();
                assertEquals(0, activity.paymentLaunchCount);
                assertEquals(1, fixture.saveCalls);
                fixture.finishSave();
                assertEquals(1, activity.completionCount);
                assertEquals(0, old[0].completionCount);
            });
            scenario.recreate();
            scenario.onActivity(activity -> assertEquals(0, activity.completionCount));
        }
    }

    @Test public void pendingSelectionSurvivesSecondRecreationBeforeDashboard() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            prepareSelector(scenario, "hospital");
            fixture.delayDashboard = true;
            scenario.recreate();
            scenario.onActivity(activity -> returnSelection(activity, "hospital"));
            scenario.recreate();
            scenario.onActivity(activity -> {
                fixture.flushDashboard();
                assertSelection(activity, "hospital");
                assertEquals("합성 보호자", text(activity, R.id.inputBookingLinkedName));
            });
            fixture.delayDashboard = false;
            scenario.recreate();
            scenario.onActivity(activity -> assertSelection(activity, "hospital"));
        }
    }

    @Test public void selectionAfterDashboardRestorationIsAppliedOnce() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            prepareSelector(scenario, "appointment");
            scenario.recreate();
            scenario.onActivity(activity -> {
                returnSelection(activity, "appointment");
                assertSelection(activity, "appointment");
                form(activity).applyAppointmentAt("2026-12-22 14:30", "2026-12-22 14:40");
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertEquals("2026-12-22 14:30", form(activity).saveInputState().getString("appointment"));
                assertEquals("2026-12-22 14:40", form(activity).saveInputState().getString("hospitalAt"));
            });
        }
    }

    @Test public void cancelledSelectionKeepsPreviousInput() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            prepareSelector(scenario, "hospital");
            fixture.delayDashboard = true;
            scenario.recreate();
            scenario.onActivity(activity -> {
                activity.getActivityResultRegistry().dispatchResult(BookingLifecyclePreviewActivity.selectionRequestCode,
                        Activity.RESULT_CANCELED, null);
                fixture.flushDashboard();
                assertEquals("기존 병원", form(activity).getHospitalSelection().getHospitalName());
                assertEquals("old-point", form(activity).getMeetingLocationSelection().getPointId());
            });
        }
    }

    @Test public void selectorResultIsDiscardedAfterAccountChanges() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            prepareSelector(scenario, "health");
            fixture.signInGuardian();
            fixture.delayDashboard = true;
            scenario.recreate();
            scenario.onActivity(activity -> {
                returnSelection(activity, "health");
                fixture.flushDashboard();
                assertNotEquals("새 건강 정보", form(activity).getHealthProfileSelection().getPatientConditionSummary());
                assertNotEquals("합성 보호자", text(activity, R.id.inputBookingLinkedName));
                assertEquals(UserRole.GUARDIAN, ((User) field(activity, "currentUser")).getRole());
            });
        }
    }

    @Test public void selectorResultIsDiscardedWhenEditedRequestBecomesUneditable() {
        fixture.data.getAppointmentRequestDetail("request-1").getAppointmentRequest().setStatus(AppointmentStatus.REQUESTED);
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launchEdit()) {
            prepareSelector(scenario, "hospital");
            fixture.data.getAppointmentRequestDetail("request-1").getAppointmentRequest().setStatus(AppointmentStatus.CANCELED);
            fixture.delayDashboard = true;
            scenario.recreate();
            scenario.onActivity(activity -> {
                returnSelection(activity, "hospital");
                fixture.flushDashboard();
                assertNull(field(activity, "editingRequest"));
                assertEquals(android.view.View.VISIBLE, activity.findViewById(R.id.bookingHistoryPanel).getVisibility());
                assertNotEquals("새 병원", form(activity).getHospitalSelection().getHospitalName());
            });
        }
    }

    @Test public void inFlightUpdateSurvivesRecreation() {
        fixture.data.getAppointmentRequestDetail("request-1").getAppointmentRequest().setStatus(AppointmentStatus.REQUESTED);
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launchEdit()) {
            scenario.onActivity(BookingLifecycleTest::fillAndSubmit);
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertFalse(activity.findViewById(R.id.buttonSubmitBooking).isEnabled());
                assertEquals(1, fixture.saveCalls);
                assertEquals("updateAppointmentRequest", fixture.lastSaveMethod);
                fixture.finishSave();
                assertEquals(1, activity.completionCount);
                assertTrue(activity.completedUpdate);
            });
        }
    }

    @Test public void saveFailureAfterRecreationUnlocksWithoutReplaying() {
        fixture.failSave = true;
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(BookingLifecycleTest::fillAndSubmit);
            scenario.recreate();
            scenario.onActivity(activity -> {
                fixture.finishSave();
                assertEquals(0, activity.completionCount);
                assertEquals(1, fixture.saveCalls);
                assertTrue(activity.findViewById(R.id.buttonSubmitBooking).isEnabled());
                assertEquals("합성 보호자", text(activity, R.id.inputBookingLinkedName));
                assertEquals("기존 병원", form(activity).getHospitalSelection().getHospitalName());
                activity.findViewById(R.id.buttonSubmitBooking).performClick();
                assertEquals(1, activity.paymentLaunchCount);
                assertEquals(1, fixture.saveCalls);
            });
        }
    }

    @Test public void completionWaitsForNewScreenDashboard() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(BookingLifecycleTest::fillAndSubmit);
            fixture.delayDashboard = true;
            scenario.recreate();
            scenario.onActivity(activity -> {
                fixture.finishSave();
                assertEquals(0, activity.completionCount);
                assertFalse(activity.findViewById(R.id.buttonSubmitBooking).isEnabled());
                fixture.flushDashboard();
                assertEquals(1, activity.completionCount);
                fixture.flushDashboard();
                assertEquals(1, activity.completionCount);
            });
        }
    }

    @Test public void stoppedScreenDoesNotConsumeCompletionBeforeAccountRecheck() {
        try (ActivityScenario<BookingLifecyclePreviewActivity> scenario = launch()) {
            scenario.onActivity(BookingLifecycleTest::fillAndSubmit);
            scenario.moveToState(Lifecycle.State.CREATED);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                fixture.finishSave();
                fixture.signInGuardian();
            });
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(activity -> {
                assertEquals(0, activity.completionCount);
                assertEquals(UserRole.GUARDIAN, ((User) field(activity, "currentUser")).getRole());
                assertFalse(((BookingSubmissionViewModel) field(activity, "submission")).isBusy());
                assertNotEquals("합성 보호자", text(activity, R.id.inputBookingLinkedName));
            });
        }
    }

    private ActivityScenario<BookingLifecyclePreviewActivity> launch() {
        return ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                BookingLifecyclePreviewActivity.class));
    }

    private ActivityScenario<BookingLifecyclePreviewActivity> launchEdit() {
        return ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                BookingLifecyclePreviewActivity.class).putExtra("editRequestId", "request-1"));
    }

    private void prepareSelector(ActivityScenario<BookingLifecyclePreviewActivity> scenario, String kind) {
        scenario.onActivity(activity -> {
            fill(activity);
            activity.findViewById(R.id.buttonBookingNext).performClick();
            int selector = "hospital".equals(kind) ? R.id.buttonBookingSelectHospital
                    : "appointment".equals(kind) ? R.id.buttonBookingAppointmentSummary
                    : "health".equals(kind) ? R.id.buttonBookingHealthProfile : R.id.buttonBookingSelectMeetingPlace;
            activity.findViewById(selector).performClick();
            assertNotEquals(-1, BookingLifecyclePreviewActivity.selectionRequestCode);
        });
    }

    private static void returnSelection(BookingLifecyclePreviewActivity activity, String kind) {
        Intent data = new Intent();
        switch (kind) {
            case "hospital": data.putExtra("initialHospital", "새 병원").putExtra("initialDepartment", "외과")
                    .putExtra("hospitalLatitude", 37.6).putExtra("hospitalLongitude", 127.1); break;
            case "appointment":
                data.putExtra("selectedAppointmentAt", "2026-12-21 11:30");
                data.putExtra("hospitalAppointmentAt", "2026-12-21 11:55");
                break;
            case "health": data.putExtra("patientConditionSummary", "새 건강 정보").putExtra("medicationSummary", "새 복약 정보")
                    .putExtra("specialNotes", "새 전달 사항").putExtra("mobilitySupport", "WHEELCHAIR"); break;
            default: data.putExtra("pointId", "new-point").putExtra("meetingPlace", "새 만남 장소");
        }
        assertTrue(activity.getActivityResultRegistry().dispatchResult(
                BookingLifecyclePreviewActivity.selectionRequestCode, Activity.RESULT_OK, data));
    }

    private static void assertSelection(BookingLifecyclePreviewActivity activity, String kind) {
        BookingFormBinder form = form(activity);
        switch (kind) {
            case "hospital":
                assertEquals("새 병원", form.getHospitalSelection().getHospitalName());
                assertEquals(37.6, form.getHospitalSelection().getHospitalLatitude(), 0.00001);
                assertEquals("", form.getMeetingLocationSelection().getPointId());
                break;
            case "appointment":
                assertEquals("2026-12-21 11:30", form.saveInputState().getString("appointment"));
                assertEquals("2026-12-21 11:55", form.saveInputState().getString("hospitalAt"));
                break;
            case "health":
                assertEquals("새 건강 정보", form.getHealthProfileSelection().getPatientConditionSummary());
                assertEquals("새 복약 정보", form.getHealthProfileSelection().getMedicationSummary());
                assertEquals("새 전달 사항", form.getHealthProfileSelection().getSpecialNotes());
                break;
            default: assertEquals("new-point", form.getMeetingLocationSelection().getPointId());
                assertEquals("새 만남 장소", form.getMeetingLocationSelection().getMeetingPlace());
        }
    }

    private static void fill(BookingLifecyclePreviewActivity activity) {
        activity.findViewById(R.id.buttonBookingSelf).performClick();
        set(activity, R.id.inputBookingLinkedName, "합성 보호자");
        set(activity, R.id.inputBookingLinkedPhone, "010-0000-0002");
        set(activity, R.id.inputBookingLinkedEmail, "guardian@example.com");
        set(activity, R.id.inputBookingHealthSummary, "기존 건강 정보");
        form(activity).applyHospitalSelection(new BookingHospitalSelection("기존 병원", "내과", 37.5, 127.0));
        form(activity).applyAppointmentAt("2026-12-20 10:30", "2026-12-20 11:10");
        form(activity).applyMeetingLocationSelection(new BookingMeetingLocationSelection("old-point", "기존 만남 장소"));
    }

    private static void fillAndSubmit(BookingLifecyclePreviewActivity activity) {
        fill(activity);
        for (int i = 0; i < 3; i++) activity.findViewById(R.id.buttonBookingNext).performClick();
        activity.findViewById(R.id.buttonBookingPaymentCard).performClick();
        assertNotNull("전송 전 유효한 초안을 준비해야 합니다.", form(activity).buildDraft());
        activity.findViewById(R.id.buttonSubmitBooking).performClick();
        assertNotNull(field(activity, "pendingSubmissionDraft"));
        activity.approvePayment();
        assertTrue(((BookingSubmissionViewModel) field(activity, "submission")).isBusy());
    }

    private static Object field(BookingActivity activity, String name) {
        try {
            java.lang.reflect.Field field = BookingActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static BookingFormBinder form(BookingActivity activity) { return (BookingFormBinder) field(activity, "formBinder"); }
    private static void set(BookingActivity activity, int id, String value) { ((TextView) activity.findViewById(id)).setText(value); }
    private static String text(BookingActivity activity, int id) { return ((TextView) activity.findViewById(id)).getText().toString(); }

    private static final class Fixture {
        final MockBodeulRepository data = new MockBodeulRepository();
        final MockAuthRepository auth = new MockAuthRepository(data);
        final BookingRepository delegate = new MockBookingRepository(data);
        final List<Runnable> dashboards = new ArrayList<>();
        final List<Runnable> saves = new ArrayList<>();
        boolean delayDashboard;
        boolean failSave;
        boolean matchPreview;
        AppointmentRequest previousCare;
        int careReads;
        BookingRequestDraft sent;
        int saveCalls;
        String lastSaveMethod;
        final BookingRepository booking = (BookingRepository) Proxy.newProxyInstance(
                BookingRepository.class.getClassLoader(), new Class<?>[]{BookingRepository.class}, (proxy, method, args) -> {
                    if ("isMatchPaymentPreviewEnabled".equals(method.getName())) return matchPreview;
                    if (previousCare != null && "getMyAppointmentRequests".equals(method.getName())) {
                        callback(args[1]).onSuccess(List.of(previousCare));
                        return null;
                    }
                    if ("getOwnCareSource".equals(method.getName())) {
                        assertEquals(previousCare.getId(), args[1]);
                        careReads++;
                        callback(args[2]).onSuccess(previousCare);
                        return null;
                    }
                    if ("createAppointmentRequest".equals(method.getName())) sent = (BookingRequestDraft) args[1];
                    if ("getMyAppointmentRequests".equals(method.getName()) && delayDashboard) {
                        dashboards.add(() -> delegate.getMyAppointmentRequests((User) args[0], callback(args[1])));
                        return null;
                    }
                    if ("createAppointmentRequest".equals(method.getName()) || "updateAppointmentRequest".equals(method.getName())) {
                        saveCalls++;
                        lastSaveMethod = method.getName();
                        RepositoryCallback<AppointmentRequest> callback = callback(args[args.length - 1]);
                        if (failSave) {
                            saves.add(() -> callback.onError("테스트용 저장 실패"));
                            return null;
                        }
                        args[args.length - 1] = new RepositoryCallback<AppointmentRequest>() {
                            @Override public void onSuccess(AppointmentRequest request) { saves.add(() -> callback.onSuccess(request)); }
                            @Override public void onError(String message) { saves.add(() -> callback.onError(message)); }
                        };
                    }
                    return method.invoke(delegate, args);
                });

        Fixture() {
            signIn(UserRole.PATIENT, R.string.demo_account_patient_email);
        }
        void signInGuardian() { signIn(UserRole.GUARDIAN, R.string.demo_account_guardian_email); }
        void signIn(UserRole role, int emailRes) {
            android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            auth.signIn(context.getString(emailRes), context.getString(R.string.demo_account_password),
                    role, new RepositoryCallback<User>() {
                        @Override public void onSuccess(User user) { }
                        @Override public void onError(String message) { throw new AssertionError(message); }
                    });
        }
        void flushDashboard() {
            List<Runnable> pending = new ArrayList<>(dashboards);
            dashboards.clear();
            pending.forEach(Runnable::run);
        }
        void finishSave() { assertEquals(1, saves.size()); saves.remove(0).run(); }
        @SuppressWarnings("unchecked") private static <T> RepositoryCallback<T> callback(Object value) { return (RepositoryCallback<T>) value; }
    }
}
