package com.example.bodeul.ui.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.debug.ManagerGuidePreviewActivity;
import com.example.bodeul.domain.model.VoiceDraft;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** 테스트 값만 사용하며 권한 요청, 녹음, 외부 전송은 하지 않는다. */
@RunWith(AndroidJUnit4.class)
public class VoiceDraftReviewTest {
    private static final String STEP = "CONSULTATION_SUPPORT";

    private ActivityScenario<ManagerGuidePreviewActivity> open(String step) {
        return ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation()
                .getTargetContext(), ManagerGuidePreviewActivity.class)
                .putExtra("com.example.bodeul.debug.extra.MANAGER_GUIDE_STEP_CODE", step));
    }

    private VoiceDraft suggestion() {
        return new VoiceDraft(UUID.randomUUID(), VoiceDraft.Status.READY, true, "진료 초안",
                "복약 안내", "약품 예시", "변경 내역", "복약 시간", "다음 방문",
                Collections.singletonList(new VoiceDraft.Evidence("검사 예정", "[00:20] 확인할 근거")),
                Collections.singletonList("합성 대화"));
    }

    @Test
    public void recordingModeAndRetryDoNotReplaceManualNotes() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = open(STEP)) {
            scenario.onActivity(activity -> {
                ManagerVoicePanel panel = new ManagerVoicePanel(activity, () -> {}, () -> {}, () -> {});
                panel.bind(true, "보호자 요청 예시");
                panel.render(false, false, false, true, null, false, "");
                assertTrue(activity.findViewById(R.id.voiceRecord).isShown());
                assertFalse(activity.findViewById(R.id.guideManualFields).isShown());
                assertFalse(activity.findViewById(R.id.guideManualGuardianFields).isShown());
                View questions = activity.findViewById(R.id.guideConsultationQuestions);
                assertEquals(com.example.bodeul.BuildConfig.CARE_DETAILS_PREVIEW, questions.isShown());
                panel.render(true, false, false, true, null, false, "");
                assertFalse(activity.findViewById(R.id.voiceManualMode).isEnabled());
                panel.hide();
                panel.bind(true, "보호자 요청 예시");
                panel.render(false, true, false, true, null, false, "");
                assertEquals(activity.getString(R.string.voice_retry),
                        ((TextView) activity.findViewById(R.id.voiceAction)).getText().toString());
                assertFalse(activity.findViewById(R.id.voiceRecord).isShown());
                activity.findViewById(R.id.voiceManualMode).performClick();
                assertTrue(activity.findViewById(R.id.guideManualFields).isShown());
                assertTrue(activity.findViewById(R.id.guideManualGuardianFields).isShown());
                assertEquals(com.example.bodeul.BuildConfig.CARE_DETAILS_PREVIEW, questions.isShown());
                assertFalse(activity.findViewById(R.id.voicePanel).isShown());
            });
        }
    }

    @Test
    public void managerEditsSuggestionBeforeApplyingAndPreservesGuardianInput() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = open(STEP)) {
            scenario.onActivity(activity -> {
                EditText note = activity.findViewById(R.id.inputGuideConsultationFieldNote);
                EditText guardian = activity.findViewById(R.id.inputGuideConsultationGuardian);
                guardian.setText("직접 작성한 요청");
                note.setText("기존 메모");
                AtomicBoolean applied = new AtomicBoolean();
                AlertDialog dialog = new VoiceDraftReview(activity, suggestion(), STEP)
                        .show(() -> true, () -> applied.set(true));
                LinearLayout fields = dialog.findViewById(R.id.voiceReviewFields);
                EditText edit = (EditText) ((LinearLayout) fields.getChildAt(0)).getChildAt(2);
                assertEquals("기존 메모", edit.getText().toString());
                assertEquals("진료 초안", ((TextView) dialog.findViewById(R.id.voiceFieldSource))
                        .getText().toString());
                assertFalse(dialog.findViewById(R.id.voiceTranscript).isShown());
                TextView quote = dialog.findViewById(R.id.voiceQuote);
                assertEquals(View.GONE, quote.getVisibility());
                dialog.findViewById(R.id.voiceHeadline).performClick();
                assertEquals(View.VISIBLE, quote.getVisibility());
                assertEquals("[00:20] 확인할 근거", quote.getText().toString());
                dialog.findViewById(R.id.voiceToggleTranscript).performClick();
                assertEquals("합성 대화", ((TextView) dialog.findViewById(R.id.voiceTranscript))
                        .getText().toString());
                edit.setText("검토한 메모");
                assertEquals("기존 메모", note.getText().toString());
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(applied.get());
                assertEquals("검토한 메모", note.getText().toString());
                assertEquals("직접 작성한 요청", guardian.getText().toString());
            });
        }
    }

    @Test
    public void changedConsultationSummaryRequiresAnotherReview() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = open("CONSULTATION_SUMMARY")) {
            scenario.onActivity(activity -> {
                EditText target = activity.findViewById(R.id.inputGuideSummaryNote);
                target.setText("");
                AtomicBoolean applied = new AtomicBoolean();
                AlertDialog review = new VoiceDraftReview(activity, suggestion(), "CONSULTATION_SUMMARY")
                        .show(() -> true, () -> applied.set(true));
                target.setText("나중에 도착한 기록");
                review.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertFalse(applied.get());
                assertEquals("나중에 도착한 기록", target.getText().toString());
                review.dismiss();
            });
        }
    }

    @Test
    public void journalIsAppliedOnlyInCurrentSessionAndOnlyAfterConfirmation() {
        try (ActivityScenario<ManagerGuidePreviewActivity> scenario = open("MANAGER_JOURNAL")) {
            scenario.onActivity(activity -> {
                EditText treatment = activity.findViewById(R.id.inputReportTreatment);
                EditText next = activity.findViewById(R.id.inputNextVisit);
                treatment.setText("");
                next.setText("기존 일정");
                AtomicBoolean applied = new AtomicBoolean();
                AlertDialog stale = new VoiceDraftReview(activity, suggestion(), "MANAGER_JOURNAL")
                        .show(() -> false, () -> applied.set(true));
                stale.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertFalse(applied.get());
                assertEquals("", treatment.getText().toString());
                AlertDialog review = new VoiceDraftReview(activity, suggestion(), "MANAGER_JOURNAL")
                        .show(() -> true, () -> applied.set(true));
                review.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(applied.get());
                assertEquals("진료 초안", treatment.getText().toString());
                assertEquals("기존 일정", next.getText().toString());
            });
        }
    }
}
