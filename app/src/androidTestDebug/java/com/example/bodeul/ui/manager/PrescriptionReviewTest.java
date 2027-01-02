package com.example.bodeul.ui.manager;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;
import android.content.Context;
import android.widget.EditText;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.bodeul.R;
import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.CoreApiEvidenceReader;
import com.example.bodeul.debug.ManagerGuidePreviewActivity;
import com.example.bodeul.debug.WindowSettled;
import com.example.bodeul.domain.model.CompanionSessionArtifact;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PrescriptionReviewTest {
    private final AtomicReference<RepositoryCallback<CoreApiEvidenceReader.Image>> pending = new AtomicReference<>();
    private ManagerPrescriptionReview review;

    private ActivityScenario<ManagerGuidePreviewActivity> open() {
        org.junit.Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        Context app = ApplicationProvider.getApplicationContext();
        var screen = ActivityScenario.<ManagerGuidePreviewActivity>launch(
                ManagerGuidePreviewActivity.createIntent(app, "MEDICATION_CONFIRMATION"));
        WindowSettled.await();
        screen.onActivity(a -> {
            var model = new ViewModelProvider(a).get(ManagerGuideViewModel.class);
            var dashboard = model.getUiState().getValue().dashboard;
            var session = dashboard.getSession();
            session.applyCompletionState(session.getCareEndedAtMillis(), session.getManagerJournal(),
                    session.getReportGenerationStatus(), session.getReportGenerationAttempts(),
                    session.getReportGenerationLastError(), session.getReportGenerationUpdatedAtMillis(),
                    Collections.singletonList(new CompanionSessionArtifact("sample",
                            CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE, "sample.jpg", "image/jpeg", 5000L, 1L)));
            EditText note = a.findViewById(R.id.inputGuideMedicationGuidanceNote);
            note.setText("기존 약국 메모");
            review = new ManagerPrescriptionReview(a.findViewById(android.R.id.content), note,
                    model::currentManagerId, (id, photo, page, callback) -> {
                assertEquals(session.getRealtimeSessionId(), id);
                assertEquals("sample", photo.getId());
                assertEquals(0, page);
                pending.set(callback);
            });
            review.bind(dashboard);
            review.setEnabled(true);
        });
        onView(withId(R.id.buttonGuideReadPrescription)).perform(scrollTo(), click());
        assertNotNull(pending.get());
        return screen;
    }

    @Test public void candidateRequiresReviewThenExplicitSave() {
        try (var screen = open()) {
            screen.onActivity(a -> pending.get().onSuccess(new CoreApiEvidenceReader.Image(
                    DocumentOcrSmokeTest.render("신규 처방 약", "연습약 20mg", "합계 2000원"), 1)));
            WindowSettled.await();
            DocumentOcrSmokeTest.awaitCandidate(R.id.prescriptionReviewText, KoreanDocumentReader.available() ? "연습약 20mg" : "");
            onView(withId(R.id.prescriptionReviewText)).inRoot(isDialog())
                    .check(matches(withText(KoreanDocumentReader.available() ? "연습약 20mg" : "")));
            enterAndConfirm(screen);
        }
    }

    @Test public void manualEntryDoesNotWaitForRecognition() {
        try (var screen = open()) {
            screen.onActivity(a -> pending.get().onSuccess(new CoreApiEvidenceReader.Image(
                    DocumentOcrSmokeTest.render("합성 자료"), 1)));
            WindowSettled.await();
            enterAndConfirm(screen);
        }
    }

    private void enterAndConfirm(ActivityScenario<ManagerGuidePreviewActivity> screen) {
        onView(withId(R.id.prescriptionReviewText)).inRoot(isDialog())
                .perform(scrollTo(), replaceText("검수약 10mg"), closeSoftKeyboard());
        screen.onActivity(a -> assertEquals("기존 약국 메모",
                ((EditText) a.findViewById(R.id.inputGuideMedicationGuidanceNote)).getText().toString()));
        onView(withId(R.id.prescriptionReviewApply)).inRoot(isDialog()).perform(scrollTo(), click());
        WindowSettled.await();
        String confirmed = "기존 약국 메모\n[처방 확인] 검수약 10mg";
        onView(withId(R.id.inputGuideMedicationGuidanceNote)).check(matches(withText(confirmed)));
        onView(withId(R.id.buttonGuideMedicationSaveGuidanceNote)).perform(scrollTo(), click());
        WindowSettled.await();
        screen.onActivity(a -> assertEquals(confirmed, new ViewModelProvider(a).get(ManagerGuideViewModel.class)
                .getUiState().getValue().dashboard.getSession().getMedicationNote()));
        screen.recreate();
        WindowSettled.await();
        onView(withId(R.id.inputGuideMedicationGuidanceNote)).check(matches(withText(confirmed)));
    }

    @Test public void changingSessionWhileLoadingDiscardsLatePhotoAndLeavesManualNoteAlone() {
        try (var screen = open()) {
            screen.onActivity(a -> {
                review.bind(null);
                var old = DocumentOcrSmokeTest.render("연습약 20mg");
                pending.get().onSuccess(new CoreApiEvidenceReader.Image(old, 1));
                assertTrue(old.isRecycled());
            });
            onView(withId(R.id.inputGuideMedicationGuidanceNote)).check(matches(withText("기존 약국 메모")));
        }
    }
}
