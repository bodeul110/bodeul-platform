package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static org.hamcrest.Matchers.not;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.booking.*;
import com.example.bodeul.ui.common.AppointmentProgressComposer;
import com.example.bodeul.ui.report.GuardianReportActivity;
import com.example.bodeul.ui.report.FinalReportActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

/** 실제 계정·서버·지도 앱을 호출하지 않고 상세 표시와 기존 동작을 검증한다. */
@RunWith(AndroidJUnit4.class)
public class BookingStatusFigmaTest {
    private static final String LONG_NOTE = "천천히 또박또박 안내해 주세요. 병원 정문 안내 데스크 오른쪽 의자에서 만납니다. "
            + "진료 설명은 잘 들릴 수 있도록 한 문장씩 전달하고, 처방 내용을 확인해 주세요. ".repeat(10)
            + "마지막 전달사항까지 빠짐없이 표시합니다.";
    private Fixture fixture;

    @Before public void setUp() {
        fixture = new Fixture();
        BookingStatusPreviewActivity.testAuth = fixture.auth;
        BookingStatusPreviewActivity.testBooking = fixture.booking;
    }
    @After public void tearDown() {
        BookingStatusPreviewActivity.testAuth = null;
        BookingStatusPreviewActivity.testBooking = null;
        // 앞선 오류 안내 토스트가 다음 화면 캡처에 남지 않게 한다.
        android.os.SystemClock.sleep(2200);
    }

    @Test public void instructionsSubmitDisplayedVersionOnceAndKeepOtherFields() {
        fixture.detail = editableDetail("PREVIEW_MATCHING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            openInstructions();
            onView(withId(R.id.cardInstructionsQuestions)).check(matches(not(isDisplayed())));
            onView(withId(R.id.cardInstructionsEmergency)).check(matches(not(isDisplayed())));
            onView(withId(R.id.editInstructionsMedical)).perform(click());
            onView(withId(R.id.inputInstructionsCondition)).perform(replaceText("  "), closeSoftKeyboard());
            onView(withId(R.id.applyInstructionsMedical)).perform(click());
            assertNull(fixture.sent);
            onView(withId(R.id.inputInstructionsCondition)).perform(replaceText("수정한 건강 정보"), closeSoftKeyboard());
            scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
            onView(withId(R.id.applyInstructionsMedical)).perform(click());
            assertEquals(new BookingInstructions(23, "수정한 건강 정보", "합성 복약 정보", "합성 전달사항"), fixture.sent);
            onView(withId(R.id.applyInstructionsMedical)).check(matches(not(isEnabled())));
            scenario.onActivity(a -> {
                fixture.detail.getAppointmentRequest().setServerVersion(24);
                fixture.saved.onSuccess(null);
                assertEquals(2, fixture.observers.size());
                assertEquals(1, fixture.instructionWrites);
            });
            onView(withId(R.id.closeInstructions)).check(doesNotExist());
        }
    }

    private static BookingCareDetails sampleCare() {
        return new BookingCareDetails("FEMALE", 60, 160, 55,
                List.of("첫 질문", "둘째 질문"), "01000000000");
    }

    @Test public void instructionsOnlyShowCareToPatientInPreviewAndOnlyBeforeMatchCanEdit() {
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = editableDetail("PENDING");
        fixture.detail.getAppointmentRequest().setCareDetails(sampleCare());
        try (var scenario = launch()) {
            onView(withId(R.id.buttonOpenInstructions)).check(matches(not(isDisplayed())));
            scenario.onActivity(a -> {
                String participant = allText(a.findViewById(R.id.bookingStatusParticipantContainer));
                assertFalse(participant.contains("60세"));
                assertFalse(participant.contains("160cm"));
            });
            fixture.user = user(UserRole.PATIENT);
            fixture.detail = detail(AppointmentStatus.MATCHED, "AUTHORIZED", false);
            fixture.detail.getAppointmentRequest().setCareDetails(sampleCare());
            scenario.recreate();
            scenario.onActivity(a -> {
                String participant = allText(a.findViewById(R.id.bookingStatusParticipantContainer));
                assertEquals(BuildConfig.CARE_DETAILS_PREVIEW, participant.contains("여성 60세"));
                assertEquals(BuildConfig.CARE_DETAILS_PREVIEW, participant.contains("160cm 55kg"));
            });
            openInstructions();
            if (BuildConfig.CARE_DETAILS_PREVIEW) {
                onView(withId(R.id.readInstructionsQuestions)).check(matches(withText("1. 첫 질문\n2. 둘째 질문")));
                onView(withId(R.id.readInstructionsEmergency)).check(matches(withText("010-0000-0000")));
            } else {
                onView(withId(R.id.cardInstructionsQuestions)).check(matches(not(isDisplayed())));
                onView(withId(R.id.cardInstructionsEmergency)).check(matches(not(isDisplayed())));
            }
            onView(withId(R.id.editInstructionsQuestions)).check(matches(not(isDisplayed())));
            onView(withId(R.id.editInstructionsEmergency)).check(matches(not(isDisplayed())));
            assertNull(fixture.sent);
        }
    }

    @Test public void instructionsEditQuestionsTrimsAndRemovesBlanksWithoutChangingPhoneOrMedicalNotes() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.detail = editableDetail("PREVIEW_MATCHING");
        fixture.detail.getAppointmentRequest().setCareDetails(sampleCare());
        try (var scenario = launch()) {
            openInstructions();
            onView(withId(R.id.editInstructionsQuestions)).perform(scrollTo(), click());
            onView(withId(R.id.inputInstructionsQuestion1)).perform(replaceText("가".repeat(101)), closeSoftKeyboard());
            onView(withId(R.id.applyInstructionsQuestions)).perform(scrollTo(), click());
            assertNull(fixture.sent);
            onView(withId(R.id.inputInstructionsQuestion1)).perform(scrollTo(), replaceText("   "), closeSoftKeyboard());
            onView(withId(R.id.inputInstructionsQuestion4)).perform(scrollTo(), replaceText("  새 질문  "), closeSoftKeyboard());
            scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
            onView(withId(R.id.applyInstructionsQuestions)).perform(scrollTo(), click());
            assertEquals(new BookingInstructions(23, "합성 건강 정보", "합성 복약 정보", "합성 전달사항",
                    sampleCare().withInstructions(List.of("둘째 질문", "새 질문"), "01000000000")), fixture.sent);
            assertEquals(1, fixture.instructionWrites);
        }
    }

    @Test public void instructionsEditPhoneValidatesAndKeepsCanceledQuestionsOutOfWrite() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        fixture.detail = editableDetail("PENDING");
        fixture.detail.getAppointmentRequest().setCareDetails(sampleCare());
        try (var scenario = launch()) {
            openInstructions();
            onView(withId(R.id.editInstructionsQuestions)).perform(scrollTo(), click());
            onView(withId(R.id.inputInstructionsQuestion1)).perform(replaceText("취소할 질문"), closeSoftKeyboard());
            onView(withId(R.id.cancelInstructionsQuestions)).perform(scrollTo(), click());
            onView(withId(R.id.editInstructionsEmergency)).perform(scrollTo(), click());
            WindowSettled.await();
            onView(withId(R.id.inputInstructionsEmergency)).perform(scrollTo(), replaceText("123456789"), closeSoftKeyboard());
            onView(withId(R.id.applyInstructionsEmergency)).perform(scrollTo(), click());
            assertNull(fixture.sent);
            onView(withId(R.id.inputInstructionsEmergency)).perform(scrollTo(), replaceText("010-0000-0001"), closeSoftKeyboard());
            onView(withId(R.id.applyInstructionsEmergency)).perform(scrollTo(), click());
            assertEquals(new BookingInstructions(23, "합성 건강 정보", "합성 복약 정보", "합성 전달사항",
                    sampleCare().withInstructions(sampleCare().questions(), "01000000001")), fixture.sent);
            assertEquals(1, fixture.instructionWrites);
        }
    }

    @Test public void instructionsNotesCancelAndConflictNeverRetryWithNewerVersion() {
        fixture.detail = editableDetail("PENDING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            openInstructions();
            onView(withId(R.id.editInstructionsNotes)).perform(click());
            onView(withId(R.id.inputInstructionsNotes)).perform(replaceText("임시"), closeSoftKeyboard());
            onView(withId(R.id.cancelInstructionsNotes)).perform(click());
            onView(withId(R.id.readInstructionsNotes)).check(matches(withText("합성 전달사항")));
            assertNull(fixture.sent);
            onView(withId(R.id.editInstructionsNotes)).perform(click());
            onView(withId(R.id.inputInstructionsNotes)).perform(replaceText("첫째 줄\n둘째 줄"), closeSoftKeyboard());
            onView(withId(R.id.applyInstructionsNotes)).perform(click());
            assertEquals(new BookingInstructions(23, "합성 건강 정보", "합성 복약 정보", "첫째 줄\n둘째 줄"), fixture.sent);
            scenario.onActivity(a -> {
                fixture.detail = detail(AppointmentStatus.MATCHED, "AUTHORIZED", false);
                fixture.saved.onError("합성 충돌");
                assertEquals(2, fixture.observers.size());
                assertEquals(1, fixture.instructionWrites);
            });
            openInstructions();
            onView(withId(R.id.editInstructionsNotes)).check(matches(not(isDisplayed())));
        }
    }

    @Test public void instructionsDismissOnNewVersionRefreshFailureAndRecreation() {
        fixture.detail = editableDetail("PENDING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            openInstructions();
            onView(withId(R.id.editInstructionsMedical)).perform(click());
            onView(withId(R.id.inputInstructionsMedication)).perform(closeSoftKeyboard(), scrollTo(),
                    replaceText("복원 금지"), closeSoftKeyboard());
            scenario.recreate();
            onView(withId(R.id.inputInstructionsMedication)).check(doesNotExist());
            openInstructions();
            onView(withId(R.id.editInstructionsMedical)).perform(click());
            onView(withId(R.id.inputInstructionsMedication)).check(matches(withText("합성 복약 정보")));
            scenario.onActivity(a -> {
                fixture.detail.getAppointmentRequest().setServerVersion(24);
                fixture.latest().onSuccess(fixture.detail);
            });
            onView(withId(R.id.closeInstructions)).check(doesNotExist());
            openInstructions();
            scenario.onActivity(a -> fixture.latest().onError("합성 오류"));
            onView(withId(R.id.closeInstructions)).check(doesNotExist());
            onView(withId(R.id.buttonOpenInstructions)).check(matches(not(isDisplayed())));
            assertEquals(0, fixture.instructionWrites);
        }
    }

    @Test public void instructionsReadOnlyForGuardianExpiredMatchedLegacyAndDeposit() {
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = editableDetail("PENDING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonOpenInstructions, false);
                assertVisible(a, R.id.bookingInstructionsSummary, false);
            });
            fixture.user = user(UserRole.PATIENT);
            scenario.recreate();
            for (String status : new String[]{"PREVIEW_DEPOSIT_DUE", "PREVIEW_MATCHING", "AWAITING_DEPOSIT"}) {
                fixture.detail = editableDetail(status);
                fixture.detail.getAppointmentRequest().setPreviewPayment("2020-01-01T01:30:00Z", 23);
                scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
                assertInstructionsReadOnly();
            }
            fixture.detail = editableDetail("PENDING");
            fixture.detail.getAppointmentRequest().setServerVersion(-1);
            scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
            assertInstructionsReadOnly();
            fixture.detail = detail(AppointmentStatus.IN_PROGRESS, "AUTHORIZED", true);
            scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
            openInstructions();
            onView(withId(R.id.readInstructionsNotes)).check(matches(withText(LONG_NOTE)));
            onView(withId(R.id.editInstructionsMedical)).check(matches(not(isDisplayed())));
            assertEquals(0, fixture.instructionWrites);
        }
    }

    private static AppointmentRequestDetail editableDetail(String payment) {
        AppointmentRequestDetail detail = detail(AppointmentStatus.REQUESTED, payment, false, true);
        detail.getAppointmentRequest().setServerVersion(23);
        detail.getAppointmentRequest().setPreviewPayment("2098-02-28T01:00:00Z", 23);
        return detail;
    }

    private static void openInstructions() {
        BookingWindow.awaitIdle();
        onView(withId(R.id.buttonOpenInstructions)).perform(scrollTo(), click());
        onView(withId(R.id.closeInstructions)).inRoot(isDialog()).check(matches(isDisplayed()));
    }

    private static void assertInstructionsReadOnly() {
        openInstructions();
        onView(withId(R.id.readInstructionsNotes)).check(matches(withText("합성 전달사항")));
        onView(withId(R.id.editInstructionsMedical)).check(matches(not(isDisplayed())));
        onView(withId(R.id.editInstructionsNotes)).check(matches(not(isDisplayed())));
        onView(withId(R.id.closeInstructions)).perform(click());
    }

    @Test public void allStatusesKeepActualDataAndRoleSpecificActions() {
        for (AppointmentStatus status : AppointmentStatus.values()) {
            fixture.detail = detail(status, "PENDING", false);
            try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
                scenario.onActivity(a -> {
                    assertEquals("합성 검증 병원", text(a, R.id.textBookingStatusHeroTitle));
                    assertEquals("내과", text(a, R.id.textBookingStatusHeroBody));
                    assertEquals("예약번호 TEST-ONLY", text(a, R.id.textBookingStatusReference));
                    assertVisible(a, R.id.buttonBookingStatusEdit, status == AppointmentStatus.REQUESTED);
                    assertVisible(a, R.id.bookingStatusManager, status != AppointmentStatus.REQUESTED);
                    assertVisible(a, R.id.buttonBookingStatusSecondary, status != AppointmentStatus.CANCELED
                            && status != AppointmentStatus.IN_PROGRESS);
                    assertContains(a.findViewById(R.id.bookingStatusSummaryContainer), "2028. 02. 29");
                    assertContains(a.findViewById(R.id.bookingStatusSummaryContainer), "오전 10:17");
                    assertContains(a.findViewById(R.id.bookingStatusParticipantContainer), "합성 환자");
                    assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "40,000원");
                    assertTextFits(a.findViewById(R.id.bookingStatusRoot));
                });
                capture("status-" + status.name().toLowerCase());
            }
        }
    }
    @Test public void timelineEntryNeedsSessionAndPassesOnlySelectedRequest() {
        for (AppointmentStatus status : Arrays.asList(AppointmentStatus.REQUESTED,AppointmentStatus.IN_PROGRESS)) {
            fixture.detail = detail(status,"PENDING",false);
            try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
                scenario.onActivity(a -> {
                    a.findViewById(R.id.buttonBookingStatusProgress).performClick();
                    View link = a.findViewById(R.id.buttonBookingStatusTimeline);
                    assertEquals(status == AppointmentStatus.IN_PROGRESS ? View.VISIBLE : View.GONE,link.getVisibility());
                    if (status == AppointmentStatus.IN_PROGRESS) {
                        link.performClick();
                        assertRoute(a,com.example.bodeul.ui.booking.ClientProgressActivity.class,"requestId");
                        assertEquals(1,a.lastStartedIntent.getExtras().size());
                    }
                });
            }
        }
    }

    @Test public void depositUsesServerStateAndMovesPaymentAheadOfPatient() {
        fixture.detail = detail(AppointmentStatus.MATCHED, "AWAITING_DEPOSIT", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertEquals("입금대기", text(a, R.id.textBookingStatusHeroBadge));
                LinearLayout information = a.findViewById(R.id.bookingStatusInformation);
                assertTrue(information.indexOfChild(a.findViewById(R.id.bookingStatusPaymentSection))
                        < information.indexOfChild(a.findViewById(R.id.bookingStatusPatientSection)));
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), a.getString(R.string.booking_payment_status_awaiting_deposit));
                assertFalse(allText(a.findViewById(R.id.bookingStatusContentContainer)).contains("123-456"));
                assertFalse(allText(a.findViewById(R.id.bookingStatusContentContainer)).contains("3시간"));
            });
            capture("status-deposit");
        }
        for (AppointmentStatus status : new AppointmentStatus[]{AppointmentStatus.IN_PROGRESS,
                AppointmentStatus.COMPLETED, AppointmentStatus.CANCELED}) {
            assertFalse(model(detail(status, "AWAITING_DEPOSIT", false)).isAwaitingDeposit());
        }
        for (BookingPaymentStatus payment : BookingPaymentStatus.values()) {
            assertEquals(payment == BookingPaymentStatus.AWAITING_DEPOSIT || payment == BookingPaymentStatus.PREVIEW_DEPOSIT_DUE,
                    model(detail(AppointmentStatus.REQUESTED, payment.name(), false)).isAwaitingDeposit());
        }
    }

    @Test public void previewDepositUsesShownVersionAndRefreshesOnlyAfterConfirmation() {
        fixture.preview = true;
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
        fixture.detail.getAppointmentRequest().setPreviewPayment("2028-02-28T02:30:00.123456Z", 7);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEquals("입금대기", text(a, R.id.textBookingStatusHeroBadge));
                assertEquals("입금 정보", text(a, R.id.textBookingStatusPaymentTitle));
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "40,000원");
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "28.02.28 (월) 11:30");
                assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
                assertVisible(a, R.id.buttonBookingStatusEdit, false);
                assertVisible(a, R.id.buttonBookingStatusSecondary, true);
                assertTextFits(a.findViewById(R.id.bookingStatusRoot));
            });
            capture("preview-deposit");
            onView(withId(R.id.buttonBookingStatusPreviewDeposit)).perform(scrollTo(), click());
            capture("preview-deposit-confirm");
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertEquals(0, fixture.deposits);
            onView(withId(R.id.buttonBookingStatusPreviewDeposit)).perform(scrollTo(), click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            assertEquals(1, fixture.deposits);
            scenario.recreate();
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "모의 입금 확인 완료");
                assertTextFits(a.findViewById(R.id.bookingStatusRoot));
            });
        }
    }

    @Test public void failedRefreshDismissesDepositAndWaitsForSuccessfulObservation() {
        fixture.preview = true;
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
        fixture.detail.getAppointmentRequest().setPreviewPayment("2028-02-28T02:30:00Z", 7);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusPreviewDeposit)).perform(scrollTo(), click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                fixture.latest().onError("합성 일시 조회 실패");
                assertVisible(a, R.id.bookingStatusContentContainer, true);
                assertVisible(a, R.id.buttonBookingStatusRetry, true);
                assertFalse(a.findViewById(R.id.buttonBookingStatusPreviewDeposit).isEnabled());
                assertFalse(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                a.findViewById(R.id.buttonBookingStatusPreviewDeposit).performClick();
            });
            onView(withId(android.R.id.button1)).check(doesNotExist());
            assertEquals(0, fixture.deposits);
            scenario.onActivity(a -> {
                fixture.latest().onSuccess(fixture.detail);
                assertVisible(a, R.id.buttonBookingStatusRetry, false);
                assertTrue(a.findViewById(R.id.buttonBookingStatusPreviewDeposit).isEnabled());
                assertTrue(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
            });
            onView(withId(android.R.id.button1)).check(doesNotExist());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonBookingStatusPreviewDeposit)).perform(scrollTo(), click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            assertEquals(1, fixture.deposits);
        }
    }

    @Test public void malformedDeadlineBlocksConfirmationAndExpiryClosesTheOpenDialog() {
        fixture.preview = true;
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
        fixture.detail.getAppointmentRequest().setPreviewPayment("invalid", 7);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "기한을 다시 확인");
                fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
                fixture.detail.getAppointmentRequest().setPreviewPayment("2028-02-28T02:30:00Z", 7);
                fixture.latest().onSuccess(fixture.detail);
            });
            onView(withId(R.id.buttonBookingStatusPreviewDeposit)).perform(scrollTo(), click());
            scenario.onActivity(a -> fixture.latest().onSuccess(fixture.detail));
            onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                fixture.detail = detail(AppointmentStatus.CANCELED, "PREVIEW_EXPIRED", false);
                fixture.latest().onSuccess(fixture.detail);
            });
            onView(withId(R.id.textBookingStatusHeroBadge)).perform(scrollTo()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "기한 만료");
            });
            assertEquals(0, fixture.deposits);
        }
    }

    @Test public void ordinaryBuildAndGuardianCannotConfirmPreviewDeposit() {
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertVisible(a, R.id.textBookingStatusDepositReadOnly, true);
                assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
            });
            fixture.user = user(UserRole.GUARDIAN);
            fixture.preview = true;
            scenario.recreate();
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertVisible(a, R.id.bookingStatusPreviewAccount, false);
                assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
            });
        }
    }

    @Test public void guardianHasNoEditCancelDepositOrConsentButKeepsReport() {
        fixture.user = user(UserRole.GUARDIAN);
        for (AppointmentStatus status : AppointmentStatus.values()) {
            fixture.detail = detail(status, "AWAITING_DEPOSIT", false);
            try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
                scenario.onActivity(a -> {
                    assertVisible(a, R.id.buttonBookingStatusEdit, false);
                    assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
                    assertVisible(a, R.id.buttonBookingStatusGuardianSharingConsent, false);
                    if (status == AppointmentStatus.REQUESTED || status == AppointmentStatus.MATCHED) {
                        assertVisible(a, R.id.buttonBookingStatusSecondary, false);
                    } else if (status == AppointmentStatus.IN_PROGRESS || status == AppointmentStatus.COMPLETED) {
                        a.findViewById(R.id.buttonBookingStatusSecondary).performClick();
                        assertEquals(status == AppointmentStatus.COMPLETED
                                        ? FinalReportActivity.class.getName() : GuardianReportActivity.class.getName(),
                                a.lastStartedIntent.getComponent().getClassName());
                        if (status == AppointmentStatus.COMPLETED) assertRoute(a, FinalReportActivity.class, "requestId");
                    }
                });
            }
        }
        assertEquals(0, fixture.cancelCalls);
    }

    @Test public void editAndExistingAuxiliaryRoutesUseSameSavedRequest() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusEdit)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertRoute(a, BookingActivity.class, "editRequestId"));
            onView(withId(R.id.buttonBookingStatusBankTransferPayment)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertRoute(a, BankTransferPaymentActivity.class, "appointmentRequestId"));
            onView(withId(R.id.buttonBookingStatusGuardianSharingConsent)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertRoute(a, GuardianSharingConsentActivity.class, "appointmentRequestId"));
        }
    }

    @Test public void mapUsesHospitalCoordinatesAndHandlesMissingMapApp() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusMap)).perform(scrollTo(), click());
            onView(withId(R.id.textMatchHospital)).inRoot(isDialog()).check(matches(withText("합성 검증 병원")));
            scenario.onActivity(a -> assertNull(a.lastStartedIntent));
            onView(withId(R.id.layoutMatchMapCard)).perform(click());
            scenario.onActivity(a -> {
                assertEquals(Intent.ACTION_VIEW, a.lastStartedIntent.getAction());
                assertEquals("geo:0,0?q=37.5,127.1(합성 검증 병원)", android.net.Uri.decode(a.lastStartedIntent.getDataString()));
                a.lastStartedIntent = null;
                a.mapUnavailable = true;
            });
            onView(withId(R.id.layoutMatchMapCard)).perform(click());
            scenario.onActivity(a -> {
                assertNull(a.lastStartedIntent);
                assertFalse(a.isFinishing());
            });
            onView(withId(R.id.buttonMatchClose)).perform(click());
            onView(withId(R.id.layoutMatchMapCard)).check(doesNotExist());
        }
    }

    @Test public void mapClosesOnChangedHospitalAndRevokedSharing() {
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = detail(AppointmentStatus.MATCHED, "AUTHORIZED", true);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusMap)).perform(scrollTo(), click());
            onView(withId(R.id.textMatchHospital)).inRoot(isDialog())
                    .check(matches(withText(fixture.detail.getAppointmentRequest().getHospitalName())));
            onView(withId(R.id.textMatchTime)).check(matches(isDisplayed()));
            scenario.onActivity(a -> fixture.latest().onSuccess(detail(AppointmentStatus.MATCHED, "AUTHORIZED", false)));
            onView(withId(R.id.layoutMatchMapCard)).check(doesNotExist());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonBookingStatusMap)).perform(scrollTo(), click());
            onView(withId(R.id.textMatchHospital)).inRoot(isDialog()).check(matches(withText("합성 검증 병원")));
            scenario.onActivity(a -> fixture.latest().onError("공유가 철회되었습니다."));
            onView(withId(R.id.layoutMatchMapCard)).check(doesNotExist());
            scenario.onActivity(a -> {
                assertNull(a.lastStartedIntent);
                assertVisible(a, R.id.bookingStatusContentContainer, false);
            });
        }
    }

    @Test public void mapWithoutCoordinatesDoesNotGuessAPinOrOpenAnotherApp() {
        AppointmentRequest request = new AppointmentRequest("synthetic-request", "PATIENT", "",
                "직접 입력한 병원", "내과", "기존 일정 표기", "만남 장소", "임의 메모", AppointmentStatus.REQUESTED, "");
        fixture.detail = new AppointmentRequestDetail(request, null, null, null, null, null, null);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusMap)).perform(scrollTo(), click());
            onView(withId(R.id.textMatchMapState)).inRoot(isDialog()).check(matches(withText(R.string.match_map_unknown)));
            onView(withId(R.id.buttonMatchClose)).perform(click());
            scenario.onActivity(a -> assertNull(a.lastStartedIntent));
            onView(withId(R.id.buttonBookingStatusMap)).perform(scrollTo(), click());
            onView(withId(R.id.layoutMatchMapCard)).perform(click());
            scenario.onActivity(a -> assertEquals("geo:0,0?q=직접 입력한 병원",
                    android.net.Uri.decode(a.lastStartedIntent.getDataString())));
            scenario.recreate();
            onView(withId(R.id.layoutMatchMapCard)).check(doesNotExist());
        }
    }

    private static void choosePersonalReason() {
        onView(withId(R.id.cancelReasonPlan)).perform(scrollTo(), click());
        onView(withId(R.id.reviewBookingCancel)).perform(click());
    }

    @Test public void matchedMeetingOnSecondDayHidesCancelButKeepsPrimaryAndPendingCancellation() {
        String meeting = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(2) + " 23:59";
        fixture.detail = detailAt(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false, false, meeting);
        try (var scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusSecondary, false);
                assertVisible(a, R.id.buttonBookingStatusPrimary, true);
                fixture.detail = detailAt(AppointmentStatus.REQUESTED, "PREVIEW_MATCHING", false, false, meeting);
                fixture.latest().onSuccess(fixture.detail);
                assertVisible(a, R.id.buttonBookingStatusSecondary, true);
            });
        }
    }

    @Test public void cancelDialogKeepDoesNotWrite() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withText(R.string.booking_cancel_dialog_keep)).perform(click());
            scenario.onActivity(a -> assertEquals("매칭중", text(a, R.id.textBookingStatusHeroBadge)));
            assertEquals(0, fixture.cancelCalls);
        }
    }

    @Test public void failedRefreshDismissesCancelAndManualRetryRejectsStaleObserver() {
        fixture.detail = editableDetail("PREVIEW_MATCHING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withId(R.id.cancelDialogBody)).inRoot(isDialog()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                fixture.latest().onError("합성 일시 조회 실패");
                assertFalse(a.findViewById(R.id.buttonBookingStatusEdit).isEnabled());
                assertFalse(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                assertFalse(a.findViewById(R.id.buttonOpenInstructions).isEnabled());
                a.findViewById(R.id.buttonBookingStatusSecondary).performClick();
                a.findViewById(R.id.buttonBookingStatusEdit).performClick();
                assertNull(a.lastStartedIntent);
            });
            onView(withId(R.id.cancelDialogBody)).check(doesNotExist());
            BookingWindow.awaitIdle();
            scenario.onActivity(a -> {
                fixture.failDetail = true;
                assertVisible(a, R.id.buttonBookingStatusRetry, true);
                a.findViewById(R.id.buttonBookingStatusRetry).performClick();
                assertEquals(2, fixture.observers.size());
                fixture.observers.get(0).onSuccess(fixture.detail);
                assertVisible(a, R.id.buttonBookingStatusRetry, true);
                assertFalse(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                fixture.failDetail = false;
            });
            onView(withId(R.id.buttonBookingStatusRetry)).perform(click());
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusRetry, false);
                assertTrue(a.findViewById(R.id.buttonBookingStatusEdit).isEnabled());
                assertTrue(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                assertTrue(a.findViewById(R.id.buttonOpenInstructions).isEnabled());
            });
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withText(R.string.booking_cancel_dialog_keep)).perform(click());
            assertEquals(0, fixture.cancelCalls);
        }
    }

    @Test public void cancellationDetectsReassignmentWhileDialogOpenAndDoesNotUseNewVersion() {
        fixture.detail = editableDetail("PREVIEW_MATCHING");
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withId(R.id.cancelDialogTitle)).check(matches(withText(R.string.booking_cancel_match_title)));
            scenario.onActivity(a -> {
                fixture.detail = detail(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false);
                fixture.detail.getAppointmentRequest().setServerVersion(24);
                fixture.latest().onSuccess(fixture.detail);
            });
            onView(withId(R.id.cancelDialogBody)).check(doesNotExist());
            assertEquals(0, fixture.cancelCalls);
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).inRoot(isDialog()).check(matches(not(isEnabled())));
            onView(withId(R.id.cancelReasonPlan)).perform(scrollTo(), click());
            scenario.onActivity(a -> {
                fixture.detail.getAppointmentRequest().setServerVersion(25);
                fixture.latest().onSuccess(fixture.detail);
            });
            onView(withId(R.id.reviewBookingCancel)).check(doesNotExist());
            assertEquals(0, fixture.cancelCalls);
        }
    }

    @Test public void otherReasonCountsCodePointsAndClearsOnSwitchAndBackground() {
        fixture.detail = detail(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonOther)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonNote)).perform(scrollTo(), replaceText("   "), closeSoftKeyboard());
            onView(withId(R.id.reviewBookingCancel)).check(matches(not(isEnabled())));
            String pair = new String(Character.toChars(0x20000));
            String boundary = new String(new char[99]).replace('\0', '가') + pair;
            onView(withId(R.id.cancelReasonNote)).perform(scrollTo(), replaceText(boundary + "나"), closeSoftKeyboard());
            onView(withId(R.id.cancelReasonNote)).check(matches(withText(boundary)));
            onView(withId(R.id.cancelReasonCount)).check(matches(withText("100/100")));
            onView(withId(R.id.cancelReasonHealth)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonOther)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonNote)).check(matches(withText("")));
            onView(withId(R.id.cancelReasonNote)).perform(scrollTo(), replaceText("합성 메모"), closeSoftKeyboard());
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withId(R.id.cancelDialogBody)).check(matches(withText(org.hamcrest.Matchers.containsString("합성 메모"))));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withId(R.id.cancelDialogBody)).check(doesNotExist());
            BookingWindow.awaitIdle();
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).inRoot(isDialog()).check(matches(not(isEnabled())));
            onView(withId(R.id.closeCancelReasons)).perform(click());
            assertEquals(0, fixture.cancelCalls);
        }
    }

    @Test public void awaitingDepositKeepsMatchingPopupAndOnlyConfirmsDisplayedVersion() {
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_DEPOSIT_DUE", false);
        fixture.detail.getAppointmentRequest().setPreviewPayment("2099-12-27T02:30:00Z", 7);
        fixture.detail.getAppointmentRequest().setServerVersion(11);
        fixture.preview = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withId(R.id.cancelDialogTitle)).check(matches(withText(R.string.booking_cancel_match_title)));
            onView(withId(android.R.id.button1)).perform(scrollTo(), click());
            assertEquals(1, fixture.cancelCalls);
            assertEquals("PERSONAL", fixture.canceled.reasonCode());
            assertEquals("", fixture.canceled.memo());
            assertEquals(11, fixture.canceled.version());
            assertEquals(0, fixture.deposits);
        }
    }

    @Test public void confirmedCancelCallsRepositoryOnceAndRendersReturnedState() {
        fixture.detail = detail(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonTransit)).perform(scrollTo(), click());
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withText(R.string.booking_cancel_dialog_confirm)).perform(scrollTo(), click());
            scenario.onActivity(a -> {
                assertEquals("취소", text(a, R.id.textBookingStatusHeroBadge));
                assertVisible(a, R.id.buttonBookingStatusSecondary, false);
                assertVisible(a, R.id.buttonBookingStatusEdit, false);
                assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), a.getString(R.string.booking_cancel_reason_transit));
            });
            assertEquals(1, fixture.cancelCalls);
            assertEquals("TRANSPORT", fixture.canceled.reasonCode());
        }
    }

    @Test public void otherReasonAndTimeComeFromSavedDetailAndAreNotShownToGuardian() {
        fixture.detail = editableDetail("PREVIEW_MATCHING");
        try (var scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonOther)).perform(scrollTo(), click());
            onView(withId(R.id.cancelReasonNote)).perform(scrollTo(), replaceText("  합성 사유  "), closeSoftKeyboard());
            onView(withId(R.id.reviewBookingCancel)).perform(click());
            onView(withId(android.R.id.button1)).perform(scrollTo(), click());
            assertEquals(1, fixture.cancelCalls);
            assertEquals("OTHER", fixture.canceled.reasonCode());
            assertEquals("합성 사유", fixture.canceled.memo());
            scenario.recreate();
            scenario.onActivity(a -> {
                assertEquals("결제 취소 정보", text(a, R.id.textBookingStatusPaymentTitle));
                View lines = a.findViewById(R.id.bookingStatusPaymentContainer);
                assertContains(lines, "합성 사유");
                assertContains(lines, "오전 10:31");
            });
            fixture.user = user(UserRole.GUARDIAN);
            scenario.recreate();
            scenario.onActivity(a -> assertFalse(allText(a.findViewById(R.id.bookingStatusRoot)).contains("합성 사유")));
        }
    }

    @Test public void paidPreviewRefundAppearsOnlyOnFinalCancellation() {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        fixture.detail = detail(AppointmentStatus.MATCHED, "PREVIEW_CARD_SIMULATED", false);
        fixture.preview = true;
        try (var scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo(), click());
            choosePersonalReason();
            onView(withId(R.id.cancelDialogBody)).check(matches(withText(
                    org.hamcrest.Matchers.containsString("40,000원 전액이 모의 환불"))));
            onView(withId(android.R.id.button1)).perform(scrollTo(), click());
            assertEquals(1, fixture.cancelCalls);
            scenario.recreate();
            scenario.onActivity(a -> {
                View lines = a.findViewById(R.id.bookingStatusPaymentContainer);
                assertContains(lines, a.getString(R.string.preview_refund_title));
                assertContains(lines, a.getString(R.string.preview_refund_value, "40,000원"));
            });
        }
    }

    @Test public void paidTransferStaysPaidThroughReleaseAndSecondAcceptance() {
        String paid = "PREVIEW_DEPOSIT_SIMULATED";
        fixture.preview = true;
        fixture.detail = detail(AppointmentStatus.MATCHED, paid, false);
        try (var scenario = launch()) {
            var released = detail(AppointmentStatus.REQUESTED, paid, false, true);
            var request = detail(AppointmentStatus.MATCHED, paid, false).getAppointmentRequest();
            request.assignManager("MANAGER-B");
            User second = new User("MANAGER-B", UserRole.MANAGER, "새 담당", "", "");
            var assigned = new AppointmentRequestDetail(request, user(UserRole.PATIENT), user(UserRole.GUARDIAN),
                    second, null, null, null);
            for (var state : new AppointmentRequestDetail[]{released, assigned}) {
                scenario.onActivity(a -> {
                    fixture.detail = state;
                    fixture.latest().onSuccess(state);
                });
                scenario.onActivity(a -> {
                    assertEquals(state == released ? "매칭중" : "진행전", text(a, R.id.textBookingStatusHeroBadge));
                    assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                    assertVisible(a, R.id.buttonBookingStatusBankTransferPayment, false);
                    assertContains(a.findViewById(R.id.bookingStatusPaymentContainer), "모의 입금 확인 완료");
                    assertFalse(allText(a.findViewById(R.id.bookingStatusRoot)).contains("합성 담당"));
                    assertEquals(0, fixture.deposits);
                });
            }
        }
    }

    @Test public void managerReleaseShowsCategoryButNotTheirMemoUntilReassigned() {
        fixture.detail = detail(AppointmentStatus.REQUESTED, "PREVIEW_CARD_SIMULATED", false, true);
        fixture.detail.getAppointmentRequest().setCancellation(new AppointmentCancellation(
                UserRole.MANAGER, "OTHER", "비공개 상세 사유", "2028-02-28T01:31:00.123456Z"));
        try (var scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.bookingStatusReleaseSection, true);
                assertContains(a.findViewById(R.id.bookingStatusReleaseContainer), "기타 사유");
                assertContains(a.findViewById(R.id.bookingStatusReleaseContainer), "오전 10:31");
                assertFalse(allText(a.findViewById(R.id.bookingStatusRoot)).contains("비공개 상세 사유"));
                assertEquals("매칭중", text(a, R.id.textBookingStatusHeroBadge));
                assertVisible(a, R.id.buttonBookingStatusEdit, false);
                assertVisible(a, R.id.buttonBookingStatusSecondary, true);
                assertVisible(a, R.id.buttonBookingStatusPreviewDeposit, false);
                assertFalse(allText(a.findViewById(R.id.bookingStatusPaymentContainer))
                        .contains(a.getString(R.string.match_payment_waiting_until)));
                assertFalse(allText(a.findViewById(R.id.bookingStatusPaymentContainer))
                        .contains(a.getString(R.string.preview_refund_title)));
                fixture.detail = detail(AppointmentStatus.MATCHED, "PREVIEW_CARD_SIMULATED", false);
                fixture.latest().onSuccess(fixture.detail);
                assertVisible(a, R.id.bookingStatusReleaseSection, false);
                assertFalse(allText(a.findViewById(R.id.bookingStatusReleaseContainer)).contains("기타 사유"));
            });
        }
    }

    @Test public void publicManagerFromBookingAndReviewKeepsScoresAndHidesPrivateActions() {
        fixture.profileEnabled = true;
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (var scenario = launch()) {
            onView(withId(R.id.buttonBookingManagerDetail)).perform(scrollTo(), click());
            onView(withId(R.id.publicManagerName)).check(matches(withText("합성 담당 매니저")));
            onView(withId(R.id.publicManagerJoined)).check(matches(withText("26.05.03 가입")));
            onView(withId(R.id.publicManagerEdit)).check(matches(not(isDisplayed())));
            onView(withId(R.id.publicManagerHistory)).check(matches(not(isDisplayed())));
            onView(withId(R.id.publicManagerBody)).check((view, error) -> assertTextFits(view));
            capture("public-manager");
            onView(withId(R.id.publicManagerTemperatureInfo)).perform(click());
            onView(withText(R.string.public_manager_temperature_title)).check(matches(isDisplayed()));
            capture("public-temperature");
            onView(withId(R.id.publicTemperatureConfirm)).perform(click());
            onView(withId(R.id.closePublicManager)).perform(click());
            WindowSettled.await();
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            giveStars();
            onView(withId(R.id.reviewManager)).perform(scrollTo(), click());
            onView(withId(R.id.publicManagerName)).check(matches(withText("합성 담당 매니저")));
            onView(withId(R.id.closePublicManager)).perform(click());
            onView(withId(R.id.confirmBookingReview)).check(matches(isEnabled()));
            assertEquals(2, fixture.profileReads);
        }
    }

    @Test public void publicManagerGuardianDoesNotReuseContactAndStopsOnConsentFailure() {
        fixture.profileEnabled = true;
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = detail(AppointmentStatus.IN_PROGRESS, "AUTHORIZED", false);
        try (var scenario = launch()) {
            onView(withId(R.id.buttonBookingManagerDetail)).perform(scrollTo(), click());
            onView(withId(R.id.publicManagerName)).check(matches(withText(R.string.booking_status_line_manager)));
            onView(withId(R.id.publicManagerJoined)).check(matches(not(isDisplayed())));
            onView(withId(R.id.publicManagerBody)).check((view, error) -> assertFalse(allText(view).contains("합성 담당")));
            capture("public-guardian");
            onView(withId(R.id.publicManagerTemperatureInfo)).perform(click());
            scenario.onActivity(a -> fixture.latest().onError("동의 변경"));
            onView(withId(R.id.publicTemperatureConfirm)).check(doesNotExist());
            onView(withId(R.id.publicManagerBody)).check(doesNotExist());
        }
    }

    @Test public void publicManagerRetryAndLateResponseAfterCancellationAreSafe() {
        fixture.profileEnabled = true;
        try (var scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingManagerDetail, false);
                a.findViewById(R.id.buttonBookingManagerDetail).performClick();
                assertEquals(0, fixture.profileReads);
                fixture.latest().onSuccess(detail(AppointmentStatus.MATCHED, "AWAITING_DEPOSIT", false));
                assertVisible(a, R.id.buttonBookingManagerDetail, false);
                fixture.latest().onSuccess(detail(AppointmentStatus.MATCHED, "AUTHORIZED", false));
                fixture.delayProfile = true;
            });
            onView(withId(R.id.buttonBookingManagerDetail)).perform(scrollTo(), click());
            scenario.onActivity(a -> fixture.profileResponse.onError("합성 오류"));
            onView(withId(R.id.retryPublicManager)).perform(click());
            assertEquals(2, fixture.profileReads);
            scenario.onActivity(a -> {
                fixture.latest().onSuccess(detail(AppointmentStatus.CANCELED, "CANCELED", false));
                fixture.profileResponse.onSuccess(fixture.managerProfile());
                assertVisible(a, R.id.buttonBookingManagerDetail, false);
            });
            onView(withId(R.id.publicManagerBody)).check(doesNotExist());
        }
    }

    @Test public void reviewNeedsAllThreeScoresAndRestoresThemAfterSave() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            onView(withId(R.id.reviewSheet)).check((view, error) -> assertTextFits(view));
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertSafe(view));
            onView(withContentDescription("소통 만족도 2점")).check((view, error) -> {
                android.content.res.Configuration config = view.getResources().getConfiguration();
                if (config.screenHeightDp >= 790 && config.fontScale <= 1f && config.screenWidthDp >= 375) {
                    assertSafe(view);
                }
            });
            capture("review-empty");
            onView(withId(R.id.reviewManager)).perform(click());
            onView(withId(R.id.closeReviewManager)).perform(click());
            giveStars();
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertTrue(view.isEnabled()));
            capture("review-selected");
            onView(withId(R.id.confirmBookingReview)).perform(click());
            scenario.onActivity(a -> {
                assertEquals(1, fixture.starCalls);
                assertEquals("완료", text(a, R.id.buttonBookingReview));
                assertEquals("친절도 4점 · 전문성 5점 · 소통 만족도 2점", text(a, R.id.textReviewScores));
                assertEquals(new AppointmentReviewStars(4, 5, 2), fixture.record.getReviewStars());
                fixture.followUps.get(0).onSuccess(AppointmentFollowUpRecord.empty("synthetic-request"));
                assertEquals("완료", text(a, R.id.buttonBookingReview));
            });
            scenario.recreate();
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            for (String score : Arrays.asList("친절도 4점", "전문성 5점", "소통 만족도 2점")) {
                onView(withContentDescription(score)).check((view, error) -> assertTrue(view.isSelected()));
            }
            onView(withId(R.id.closeReviewSheet)).perform(click());
            assertEquals(1, fixture.starCalls);
        }
    }

    private void giveStars() {
        onView(withContentDescription("친절도 4점")).perform(scrollTo(), click());
        onView(withContentDescription("전문성 5점")).perform(scrollTo(), click());
        onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
        onView(withContentDescription("소통 만족도 2점")).perform(scrollTo(), click());
    }

    @Test public void legacyReviewDoesNotPreselectStarsAndRotationKeepsDraft() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", true);
        fixture.record = new AppointmentFollowUpRecord("synthetic-request", AppointmentFollowUpReviewRating.GOOD,
                100L, null, "", 0L, null, 0L, null, 7L);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = ActivityScenario.launch(
                BookingStatusActivity.createReviewIntent(context(), "synthetic-request")
                        .setClass(context(), BookingStatusPreviewActivity.class))) {
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
            onView(withContentDescription("친절도 4점")).perform(scrollTo(), click());
            scenario.recreate();
            onView(withContentDescription("친절도 4점")).inRoot(isDialog())
                    .check((view, error) -> assertTrue(view.isSelected()));
            onView(withContentDescription("전문성 4점")).check((view, error) -> assertFalse(view.isSelected()));
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
            onView(withId(R.id.closeReviewSheet)).perform(click());
            assertEquals(0, fixture.starCalls);
        }
    }

    @Test public void failedReadOrWriteCannotMarkStarsComplete() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        fixture.failFollowUp = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> assertEquals("다시 불러오기", text(a, R.id.buttonBookingReview)));
            fixture.failFollowUp = false;
            fixture.failSave = true;
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            giveStars();
            onView(withId(R.id.confirmBookingReview)).perform(click());
            onView(withId(R.id.confirmBookingReview)).check((view, error) ->
                    assertEquals("다시 불러오기", ((TextView) view).getText().toString()));
            onView(withId(R.id.confirmBookingReview)).perform(click());
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
            onView(withId(R.id.closeReviewSheet)).perform(click());
            scenario.onActivity(a -> assertEquals("별점 남기기", text(a, R.id.buttonBookingReview)));
            assertEquals(1, fixture.starCalls);
        }
    }

    @Test public void guardianCannotSeeOrReopenPatientStars() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            onView(withContentDescription("친절도 4점")).perform(scrollTo(), click());
            scenario.moveToState(Lifecycle.State.CREATED);
            fixture.user = user(UserRole.GUARDIAN);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> assertVisible(a, R.id.bookingReviewSummary, false));
            onView(withId(R.id.buttonBookingStatusFinalReport)).perform(scrollTo());
            assertEquals(0, fixture.starCalls);
        }
    }

    @Test public void lateWriteAfterLeavingCannotRestoreThePreviousAccount() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        fixture.delaySave = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingReview)).perform(scrollTo(), click());
            giveStars();
            onView(withId(R.id.confirmBookingReview)).perform(click());
            onView(withId(R.id.confirmBookingReview)).check((view, error) -> assertFalse(view.isEnabled()));
            scenario.moveToState(Lifecycle.State.CREATED);
            fixture.user = user(UserRole.GUARDIAN);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                fixture.delayed.onSuccess(fixture.record.withReviewStars(new AppointmentReviewStars(4, 5, 2), 1));
                assertVisible(a, R.id.bookingReviewSummary, false);
            });
            assertEquals(1, fixture.starCalls);
        }
    }

    @Test public void completionPreservesReportFollowUpAndHistory() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            onView(withId(R.id.buttonBookingStatusFinalReport)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertRoute(a, FinalReportActivity.class, "requestId"));
            onView(withId(R.id.buttonBookingStatusReport)).perform(scrollTo(), click());
            scenario.onActivity(a -> {
                assertContains(a.findViewById(R.id.bookingStatusReportContainer), "합성 진료 요약");
                assertContains(a.findViewById(R.id.bookingStatusReportContainer), "합성 진료 기록");
            });
            onView(withId(R.id.buttonBookingStatusPrimary)).perform(scrollTo(), click());
            scenario.onActivity(a -> assertRoute(a, BookingFollowUpActivity.class, "requestId"));
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo());
            scenario.onActivity(a -> {
                a.findViewById(R.id.buttonBookingStatusSecondary).performClick();
                assertEquals(ClientBookingHistoryActivity.class.getName(), a.lastStartedIntent.getComponent().getClassName());
                assertTrue(a.isFinishing());
            });
        }
    }

    @Test public void disclosuresSurviveRecreationAndServerRefresh() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                for (int id : new int[]{R.id.buttonBookingStatusManager, R.id.buttonBookingStatusNote,
                        R.id.buttonBookingStatusProgress, R.id.buttonBookingStatusReport}) a.findViewById(id).performClick();
                fixture.latest().onSuccess(fixture.detail);
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                for (int id : new int[]{R.id.textBookingStatusManagerContact, R.id.textBookingStatusNote,
                        R.id.bookingStatusProgressDetails, R.id.bookingStatusReportContainer}) assertVisible(a, id, true);
                assertEquals(a.getString(R.string.final_booking_status_collapse),
                        ViewCompat.getStateDescription(a.findViewById(R.id.buttonBookingStatusNote)));
                a.findViewById(R.id.buttonBookingStatusNote).performClick();
                assertVisible(a, R.id.textBookingStatusNote, false);
            });
        }
    }

    @Test public void stoppedAndRecreatedScreenIgnoresOldObserver() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            RepositoryCallback<AppointmentRequestDetail> old = fixture.latest();
            scenario.recreate();
            scenario.onActivity(a -> {
                old.onSuccess(detail(AppointmentStatus.CANCELED, "CANCELED", false));
                assertEquals("매칭중", text(a, R.id.textBookingStatusHeroBadge));
                assertTrue(fixture.unsubscribeCalls >= 1);
                fixture.latest().onSuccess(detail(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false));
                assertEquals("진행전", text(a, R.id.textBookingStatusHeroBadge));
            });
        }
    }

    @Test public void lateCompletedFollowUpCannotReplaceNewerRequestState() {
        fixture.delayFollowUp = true;
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fixture.latest().onSuccess(detail(AppointmentStatus.CANCELED, "REFUNDED", false));
                fixture.followUps.get(0).onSuccess(AppointmentFollowUpRecord.empty("synthetic-request"));
                assertEquals("취소", text(a, R.id.textBookingStatusHeroBadge));
                assertVisible(a, R.id.cardBookingStatusReport, false);
            });
        }
    }

    @Test public void initialErrorHidesActionsAndRetryRecovers() {
        fixture.failDetail = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.bookingStatusContentContainer, false);
                assertVisible(a, R.id.bookingStatusStatePanel, true);
                fixture.failDetail = false;
                a.findViewById(R.id.buttonStatePanelPrimary).performClick();
                assertVisible(a, R.id.bookingStatusStatePanel, false);
                assertVisible(a, R.id.bookingStatusContentContainer, true);
            });
        }
    }

    @Test public void guardianLosesOnlyReportAfterNarrowingAndAllContentAfterDenial() {
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                AppointmentRequestDetail d = fixture.detail;
                assertVisible(a, R.id.buttonBookingStatusFinalReport, true);
                assertContains(a.findViewById(R.id.bookingStatusReportContainer), "합성 진료 요약");
                fixture.latest().onSuccess(new AppointmentRequestDetail(d.getAppointmentRequest(),
                        d.getPatient(), d.getGuardian(), d.getManager(), d.getSession(), null, d.getHospitalGuide()));
                assertVisible(a, R.id.bookingStatusContentContainer, true);
                assertVisible(a, R.id.cardBookingStatusReport, false);
                assertVisible(a, R.id.buttonBookingStatusFinalReport, false);
                assertVisible(a, R.id.buttonBookingStatusSecondary, false);
                assertFalse(allText(a.findViewById(R.id.bookingStatusReportContainer)).contains("합성 진료 요약"));
                assertTrue(fixture.followUps.isEmpty());
                a.findViewById(R.id.buttonBookingStatusFinalReport).performClick();
                assertNull(a.lastStartedIntent);
                fixture.latest().onSuccess(d);
                assertVisible(a, R.id.buttonBookingStatusFinalReport, true);
                fixture.latest().onError("공유가 철회되었습니다.");
                assertVisible(a, R.id.bookingStatusContentContainer, false);
                assertVisible(a, R.id.bookingStatusStatePanel, true);
                assertEquals("", allText(a.findViewById(R.id.bookingStatusReportContainer)));
                a.findViewById(R.id.buttonBookingStatusFinalReport).performClick();
                assertNull(a.lastStartedIntent);
            });
        }
    }

    @Test public void guardianMustRefreshAfterReturningFromBackground() {
        fixture.user = user(UserRole.GUARDIAN);
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            RepositoryCallback<AppointmentRequestDetail> previous = fixture.latest();
            scenario.moveToState(Lifecycle.State.CREATED);
            fixture.failDetail = true;
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                previous.onSuccess(fixture.detail);
                assertVisible(a, R.id.bookingStatusContentContainer, false);
                assertVisible(a, R.id.bookingStatusStatePanel, true);
                assertEquals("", allText(a.findViewById(R.id.bookingStatusReportContainer)));
            });
        }
    }

    @Test public void refreshErrorKeepsLastRenderedData() {
        fixture.profileEnabled = true;
        fixture.detail = detail(AppointmentStatus.MATCHED, "DEPOSIT_CONFIRMED", false);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fixture.latest().onError("합성 일시 조회 실패");
                assertVisible(a, R.id.bookingStatusContentContainer, true);
                assertVisible(a, R.id.bookingStatusStatePanel, false);
                assertEquals("진행전", text(a, R.id.textBookingStatusHeroBadge));
                assertFalse(a.findViewById(R.id.buttonBookingManagerDetail).isEnabled());
                fixture.latest().onSuccess(fixture.detail);
                assertTrue(a.findViewById(R.id.buttonBookingManagerDetail).isEnabled());
            });
        }
    }

    @Test public void lateFollowUpCannotUnlockActionsAfterFailedRefresh() {
        fixture.delayFollowUp = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fixture.latest().onSuccess(detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false));
                fixture.latest().onError("합성 일시 조회 실패");
                fixture.followUps.get(0).onSuccess(null);
                assertVisible(a, R.id.buttonBookingStatusRetry, true);
                assertFalse(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                assertEquals("매칭중", text(a, R.id.textBookingStatusHeroBadge));
            });
        }
    }

    @Test public void authFailureAndWrongRoleNeverShowRequest() {
        fixture.failAuth = true;
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> assertVisible(a, R.id.bookingStatusContentContainer, false));
            assertTrue(fixture.observers.isEmpty());
        }
        fixture.failAuth = false;
        fixture.user = user(UserRole.MANAGER);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> assertVisible(a, R.id.bookingStatusContentContainer, false));
            assertTrue(fixture.observers.isEmpty());
        }
    }

    @Test public void accountChangeAndDeniedRefreshNeverReusePreviousContent() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.moveToState(Lifecycle.State.CREATED);
            fixture.user = user(UserRole.GUARDIAN);
            fixture.failDetail = true;
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                assertVisible(a, R.id.bookingStatusContentContainer, false);
                assertVisible(a, R.id.bookingStatusStatePanel, true);
                a.findViewById(R.id.buttonBookingStatusEdit).performClick();
                assertNull(a.lastStartedIntent);
            });
        }
    }

    @Test public void delayedFollowUpDisablesOldActionsUntilLatestDetailIsBound() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                fixture.delayFollowUp = true;
                fixture.latest().onSuccess(detail(AppointmentStatus.COMPLETED, "AUTHORIZED", false));
                assertFalse(a.findViewById(R.id.buttonBookingStatusEdit).isEnabled());
                assertFalse(a.findViewById(R.id.buttonBookingStatusSecondary).isEnabled());
                a.findViewById(R.id.buttonBookingStatusEdit).performClick();
                assertNull(a.lastStartedIntent);
                fixture.followUps.get(0).onSuccess(AppointmentFollowUpRecord.empty("synthetic-request"));
                assertVisible(a, R.id.buttonBookingStatusEdit, false);
                assertEquals("완료", text(a, R.id.textBookingStatusHeroBadge));
            });
        }
    }

    @Test public void missingIdShowsErrorWithoutSubscribing() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = ActivityScenario.launch(
                new Intent(context(), BookingStatusPreviewActivity.class))) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.bookingStatusStatePanel, true);
                assertVisible(a, R.id.bookingStatusContentContainer, false);
            });
            assertTrue(fixture.observers.isEmpty());
        }
    }

    @Test public void missingAndLegacyFieldsAreNotReplacedByDesignExamples() {
        AppointmentRequest request = new AppointmentRequest("synthetic-request", "PATIENT", "",
                "", "", "기존 일정 표기", "", "", AppointmentStatus.REQUESTED, "");
        fixture.detail = new AppointmentRequestDetail(request, null, null, null, null, null, null);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertVisible(a, R.id.buttonBookingStatusMap, false);
                assertVisible(a, R.id.textBookingStatusReference, false);
                assertVisible(a, R.id.bookingStatusManager, false);
                assertEquals(a.getString(R.string.booking_completion_hospital_pending), text(a, R.id.textBookingStatusHeroTitle));
                assertContains(a.findViewById(R.id.bookingStatusSummaryContainer), "기존 일정 표기");
                a.findViewById(R.id.buttonBookingStatusNote).performClick();
                assertEquals(a.getString(R.string.final_booking_status_note_empty), text(a, R.id.textBookingStatusNote));
                String contents = allText(a.findViewById(R.id.bookingStatusContentContainer));
                assertFalse(contents.contains("김현숙"));
                assertFalse(contents.contains("155cm"));
                assertFalse(contents.contains("대학로"));
            });
        }
    }

    @Test public void longTextAndExpandedContentFitAndLastActionIsReachable() {
        fixture.detail = detail(AppointmentStatus.COMPLETED, "AUTHORIZED", true);
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                a.findViewById(R.id.buttonBookingStatusManager).performClick();
                a.findViewById(R.id.buttonBookingStatusNote).performClick();
                a.findViewById(R.id.buttonBookingStatusProgress).performClick();
                a.findViewById(R.id.buttonBookingStatusReport).performClick();
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> assertTextFits(a.findViewById(R.id.bookingStatusRoot)));
            capture("status-long-top");
            onView(withId(R.id.textBookingStatusNote)).perform(scrollTo());
            scenario.onActivity(a -> {
                TextView note = a.findViewById(R.id.textBookingStatusNote);
                assertEquals(LONG_NOTE, note.getText().toString());
                note.requestRectangleOnScreen(new Rect(0, note.getHeight() - note.getLineHeight(),
                        note.getWidth(), note.getHeight()), true);
                Rect visible = new Rect();
                assertTrue(note.getLocalVisibleRect(visible));
                assertTrue(visible.bottom >= note.getHeight() - note.getPaddingBottom());
            });
            capture("status-long-note");
            onView(withId(R.id.buttonBookingStatusSecondary)).perform(scrollTo());
            scenario.onActivity(a -> {
                assertSafe(a.findViewById(R.id.buttonBookingStatusSecondary));
                TextView primary = a.findViewById(R.id.buttonBookingStatusPrimary);
                assertTrue(ColorUtils.calculateContrast(primary.getCurrentTextColor(),
                        a.getColor(R.color.final_brand_primary)) >= 4.5);
            });
            capture("status-long-bottom");
        }
    }

    @Test public void systemInsetsDoNotAccumulateAfterRecreation() {
        try (ActivityScenario<BookingStatusPreviewActivity> scenario = launch()) {
            for (int i = 0; i < 2; i++) {
                scenario.onActivity(a -> {
                    View root = a.findViewById(R.id.bookingStatusRoot);
                    WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
                    assertNotNull(insets);
                    assertEquals(insets.getInsets(WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()).top, root.getPaddingTop());
                    assertEquals(insets.getInsets(WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()).bottom, root.getPaddingBottom());
                    assertSafe(a.findViewById(R.id.buttonBackBookingStatus));
                    ViewCompat.requestApplyInsets(root);
                });
                scenario.recreate();
            }
        }
    }

    private ActivityScenario<BookingStatusPreviewActivity> launch() {
        return ActivityScenario.launch(new Intent(context(), BookingStatusPreviewActivity.class)
                .putExtra("requestId", "synthetic-request"));
    }
    private BookingStatusScreenModel model(AppointmentRequestDetail detail) {
        return new BookingStatusCoordinator(context(), new BookingPresentationFormatter(context()),
                new AppointmentProgressComposer(context())).createScreenModel(fixture.user, detail, false, null);
    }
    private static void assertRoute(BookingStatusPreviewActivity a, Class<?> type, String idKey) {
        assertEquals(type.getName(), a.lastStartedIntent.getComponent().getClassName());
        assertEquals("synthetic-request", a.lastStartedIntent.getStringExtra(idKey));
    }
    private static void assertVisible(BookingStatusPreviewActivity a, int id, boolean visible) {
        assertEquals(a.getResources().getResourceEntryName(id), visible ? View.VISIBLE : View.GONE, a.findViewById(id).getVisibility());
    }
    private static String text(BookingStatusPreviewActivity a, int id) { return ((TextView)a.findViewById(id)).getText().toString(); }
    private static String allText(View view) {
        StringBuilder value = new StringBuilder();
        if (view instanceof TextView) value.append(((TextView)view).getText()).append('\n');
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) value.append(allText(((ViewGroup)view).getChildAt(i)));
        return value.toString();
    }
    private static void assertContains(View view, String value) { assertTrue(allText(view), allText(view).contains(value)); }
    private static void assertTextFits(View view) {
        if (view.getVisibility() == View.GONE) return;
        if (view instanceof TextView) {
            TextView text = (TextView)view;
            Layout layout = text.getLayout();
            if (layout != null && text.length() > 0) {
                for (int i = 0; i < layout.getLineCount(); i++) {
                    assertEquals("텍스트 생략: " + text.getText(), 0, layout.getEllipsisCount(i));
                    assertTrue("가로 잘림: " + text.getText(), layout.getLineMax(i) <= layout.getWidth() + 1);
                }
                if (text.getId() == R.id.textBookingStatusLineLabel
                        && (text.getText().toString().equals("환자 성함")
                        || text.getText().toString().equals("건강 메모")
                        || text.getText().toString().equals("복약 메모"))) {
                    assertEquals("짧은 항목명 줄바꿈: " + text.getText(), 1, layout.getLineCount());
                }
                assertTrue("세로 잘림: " + text.getText(), layout.getHeight()
                        <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom() + 1);
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) assertTextFits(((ViewGroup)view).getChildAt(i));
    }
    private static void assertSafe(View view) {
        Rect rect = new Rect();
        assertTrue(view.getGlobalVisibleRect(rect));
        assertEquals(view.getHeight(), rect.height());
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
        assertNotNull(insets);
        assertTrue(rect.top >= insets.getInsets(WindowInsetsCompat.Type.systemBars()).top);
        assertTrue(rect.bottom <= view.getRootView().getHeight() - insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
    }
    private static Context context() { return InstrumentationRegistry.getInstrumentation().getTargetContext(); }
    private static User user(UserRole role) { return new User(role.name(), role, "합성 " + (role == UserRole.PATIENT ? "환자" : "보호자"), "synthetic@example.invalid", "01000000000"); }
    private static AppointmentRequestDetail detail(AppointmentStatus status, String payment, boolean longText) {
        return detail(status, payment, longText, false);
    }
    private static AppointmentRequestDetail detail(AppointmentStatus status, String payment, boolean longText, boolean editable) {
        return detailAt(status, payment, longText, editable, editable ? "2098-03-01 10:17" : "2028-02-29 10:17");
    }
    private static AppointmentRequestDetail detailAt(AppointmentStatus status, String payment, boolean longText,
                                                      boolean editable, String meeting) {
        AppointmentRequest request = new AppointmentRequest("synthetic-request", "PATIENT", "GUARDIAN",
                longText ? "합성 검증용 이름이 긴 대학병원 본관 재활의학센터" : "합성 검증 병원", "내과", 37.5, 127.1,
                meeting, longText ? LONG_NOTE : "병원 정문 안내 데스크", longText ? LONG_NOTE : "합성 전달사항",
                status, editable ? "" : "MANAGER", "합성 환자", "01000000000", "synthetic@example.invalid", "합성 보호자", "01000000001", "guardian@example.invalid",
                "합성 건강 정보", "합성 복약 정보", "INDEPENDENT", "ONE_WAY", "ANY", "BANK_TRANSFER", "NONE",
                40000, 0, 0, 40000, payment, "synthetic-approval", "2028-02-28 11:30", "합성 검증");
        request.setPublicCode("TEST-ONLY");
        User manager = status == AppointmentStatus.REQUESTED ? null
                : new User("MANAGER", UserRole.MANAGER, longText ? "합성 검증용 이름이 긴 매니저" : "합성 담당", "manager@example.invalid", "01000000002");
        CompanionSession session = status == AppointmentStatus.IN_PROGRESS || status == AppointmentStatus.COMPLETED
                ? new CompanionSession("synthetic-session", request.getId(), "MANAGER", 2,
                status == AppointmentStatus.COMPLETED ? SessionStatus.COMPLETED : SessionStatus.WAITING,
                "합성 진행 안내", "합성 위치 안내", "합성 현장 메모", "합성 복약 안내", "합성 약국 안내", false) : null;
        SessionReport report = status == AppointmentStatus.COMPLETED ? new SessionReport("synthetic-report", "synthetic-session",
                "합성 진료 요약", "합성 진료 기록", "합성 복약 기록", "합성 약", "변경 없음", "식후 복용", MedicationComparisonDecision.MATCHED, "확인", "2028-03-10") : null;
        return new AppointmentRequestDetail(request, user(UserRole.PATIENT), user(UserRole.GUARDIAN), manager, session, report, null);
    }
    static void capture(String name) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        android.os.SystemClock.sleep(400);
        Bitmap bitmap = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        File dir = new File(context().getExternalFilesDir(null), "booking-status-figma");
        assertTrue(dir.exists() || dir.mkdirs());
        try (FileOutputStream stream = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } catch (Exception error) { throw new AssertionError(error); }
        finally { bitmap.recycle(); }
    }

    private static final class Fixture {
        User user = user(UserRole.PATIENT);
        AppointmentRequestDetail detail = detail(AppointmentStatus.REQUESTED, "PENDING", false);
        boolean failAuth, failDetail, delayFollowUp, preview;
        boolean profileEnabled, delayProfile;
        int profileReads;
        RepositoryCallback<ManagerPublicProfile> profileResponse;
        ManagerPublicProfile managerProfile() {
            boolean guardian = user.getRole() == UserRole.GUARDIAN;
            return new ManagerPublicProfile(guardian ? "" : "합성 담당", guardian ? "" : "2026-05-03",
                    "", "도착부터 귀가까지 세심하게 동행하겠습니다.", List.of("병원 동행 매니저"), 36.5, null, 0);
        }
        int deposits, instructionWrites;
        RepositoryCallback<Void> saved;
        BookingInstructions sent;
        int cancelCalls, unsubscribeCalls, starCalls;
        BookingCancellation canceled;
        boolean failFollowUp, failSave, delaySave;
        AppointmentFollowUpRecord record = AppointmentFollowUpRecord.empty("synthetic-request");
        RepositoryCallback<AppointmentFollowUpRecord> delayed;
        final List<RepositoryCallback<AppointmentRequestDetail>> observers = new ArrayList<>();
        final List<RepositoryCallback<AppointmentFollowUpRecord>> followUps = new ArrayList<>();
        final AuthRepository auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(), new Class<?>[]{AuthRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getCurrentUser")) {
                        RepositoryCallback<User> callback = (RepositoryCallback<User>) args[0];
                        if (failAuth) callback.onError("합성 인증 실패"); else callback.onSuccess(user);
                        return null;
                    }
                    if (method.getName().equals("isFirebaseBacked")) return false;
                    throw new AssertionError("예상하지 못한 인증 호출: " + method.getName());
                });
        final BookingRepository booking = (BookingRepository) Proxy.newProxyInstance(BookingRepository.class.getClassLoader(), new Class<?>[]{BookingRepository.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isFirebaseBacked": return false;
                        case "isMatchPaymentPreviewEnabled": return preview;
                        case "isManagerProfileEnabled": return profileEnabled;
                        case "getManagerProfile": {
                            assertEquals(user, args[0]);
                            assertEquals("synthetic-request", args[1]);
                            profileReads++;
                            profileResponse = (RepositoryCallback<ManagerPublicProfile>) args[2];
                            if (!delayProfile) profileResponse.onSuccess(managerProfile());
                            return null;
                        }
                        case "updateInstructions": {
                            assertEquals(user, args[0]);
                            assertEquals("synthetic-request", args[1]);
                            instructionWrites++;
                            sent = (BookingInstructions) args[2];
                            saved = (RepositoryCallback<Void>) args[3];
                            return null;
                        }
                        case "confirmPreviewDeposit": {
                            assertEquals(UserRole.PATIENT, ((User) args[0]).getRole());
                            assertEquals(7, ((AppointmentRequest) args[1]).getPreviewPaymentVersion());
                            deposits++;
                            detail = detail(AppointmentStatus.MATCHED, "PREVIEW_DEPOSIT_SIMULATED", false);
                            ((RepositoryCallback<Void>) args[2]).onSuccess(null);
                            return null;
                        }
                        case "observeAppointmentRequestDetail": {
                            assertEquals("synthetic-request", args[1]);
                            RepositoryCallback<AppointmentRequestDetail> callback = (RepositoryCallback<AppointmentRequestDetail>) args[2];
                            observers.add(callback);
                            if (failDetail) callback.onError("합성 조회 실패"); else callback.onSuccess(detail);
                            return (Runnable) () -> unsubscribeCalls++;
                        }
                        case "getAppointmentFollowUp": {
                            RepositoryCallback<AppointmentFollowUpRecord> callback = (RepositoryCallback<AppointmentFollowUpRecord>) args[2];
                            followUps.add(callback);
                            if (failFollowUp) callback.onError("조회 실패");
                            else if (!delayFollowUp) callback.onSuccess(record);
                            return null;
                        }
                        case "saveAppointmentReviewStars": {
                            starCalls++;
                            assertEquals(UserRole.PATIENT, ((User) args[0]).getRole());
                            assertEquals("synthetic-request", args[1]);
                            assertEquals(record.getVersion(), ((Long) args[2]).longValue());
                            RepositoryCallback<AppointmentFollowUpRecord> callback = (RepositoryCallback<AppointmentFollowUpRecord>) args[4];
                            if (delaySave) delayed = callback;
                            else if (failSave) callback.onError("서버 오류");
                            else {
                                record = record.withReviewStars((AppointmentReviewStars) args[3], record.getVersion() + 1);
                                callback.onSuccess(record);
                            }
                            return null;
                        }
                        case "cancelAppointmentRequest": {
                            cancelCalls++;
                            assertEquals(UserRole.PATIENT, ((User) args[0]).getRole());
                            canceled = (BookingCancellation) args[1];
                            assertTrue(canceled.matches(user, detail.getAppointmentRequest()));
                            boolean simulated = com.example.bodeul.domain.model.BookingPaymentStatus
                                    .fromValue(canceled.payment()).isSimulatedPaid();
                            detail = detail(AppointmentStatus.CANCELED, simulated ? canceled.payment() : "REFUNDED", false);
                            detail.getAppointmentRequest().setCancellation(new AppointmentCancellation(UserRole.PATIENT,
                                    canceled.reasonCode(), canceled.memo(), "2028-02-28T01:31:00.123456Z"));
                            ((RepositoryCallback<AppointmentRequest>) args[2]).onSuccess(detail.getAppointmentRequest());
                            return null;
                        }
                        default: throw new AssertionError("예상하지 못한 예약 호출: " + method.getName());
                    }
                });
        RepositoryCallback<AppointmentRequestDetail> latest() { return observers.get(observers.size() - 1); }
    }
}
