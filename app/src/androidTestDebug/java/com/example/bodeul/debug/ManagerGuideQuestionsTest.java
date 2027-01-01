package com.example.bodeul.debug;

import static org.junit.Assert.*;

import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/** 개발용 가상 예약으로 질문 조회와 화면 수명 경계를 확인한다. */
@RunWith(AndroidJUnit4.class)
public class ManagerGuideQuestionsTest {
    private ActivityScenario<ManagerGuidePreviewActivity> start(String code, boolean timeline) {
        Intent intent = ManagerGuidePreviewActivity.createIntent(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), code)
                .putExtra(ManagerGuidePreviewActivity.EXTRA_START_TIMELINE, timeline);
        return ActivityScenario.launch(intent);
    }

    private static void open(ManagerGuidePreviewActivity activity) {
        android.widget.LinearLayout timeline = activity.findViewById(R.id.finalGuideTimeline);
        for (int i = 0; i < timeline.getChildCount(); i++) {
            View button = timeline.getChildAt(i).findViewById(R.id.buttonFinalGuideOpenStep);
            if (button.isShown()) {
                assertTrue(button.performClick());
                return;
            }
        }
        fail("현재 단계의 상세 버튼이 없습니다.");
    }

    private static void checkQuestions(View panel) {
        assertEquals(BuildConfig.CARE_DETAILS_PREVIEW, panel.isShown());
        TextView list = panel.findViewById(R.id.guideQuestionList);
        assertEquals(BuildConfig.CARE_DETAILS_PREVIEW
                ? "1. 복용량이 변경되었나요?\n2. 다음 내원 추천일은 언제인가요?" : "", list.getText().toString());
        assertFalse(list.isSaveEnabled());
    }

    private static TextView answer(ManagerGuidePreviewActivity activity, int index) {
        android.widget.LinearLayout rows = activity.findViewById(R.id.guideConsultationAnswerRows);
        return rows.getChildAt(index).findViewById(R.id.guideQuestionAnswer);
    }

    @Test public void answersSurviveReentryAndSaveWithoutCopyingQuestionOrSendingGuardianMessage() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = start("CONSULTATION_SUPPORT", true)) {
            AtomicReference<String> guardian = new AtomicReference<>();
            scenario.onActivity(activity -> {
                open(activity);
                TextView note = activity.findViewById(R.id.inputGuideConsultationFieldNote);
                guardian.set(((TextView) activity.findViewById(R.id.inputGuideConsultationGuardian)).getText().toString());
                note.setText("기존 메모");
                assertFalse(answer(activity, 0).isSaveEnabled());
                answer(activity, 0).setText("동일 용량");
                answer(activity, 1).setText("다음 주");
                assertEquals("기존 메모\n[질문 1 답변] 동일 용량\n[질문 2 답변] 다음 주", note.getText().toString());
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertEquals("동일 용량", answer(activity, 0).getText().toString());
                answer(activity, 0).setText("변경 없음");
                activity.findViewById(R.id.buttonGuideConsultationSaveFieldNote).performClick();
                activity.findViewById(R.id.buttonFinalGuideBack).performClick();
                open(activity);
                assertEquals("변경 없음", answer(activity, 0).getText().toString());
                assertEquals("다음 주", answer(activity, 1).getText().toString());
                var model = new androidx.lifecycle.ViewModelProvider(activity)
                        .get(com.example.bodeul.ui.manager.ManagerGuideViewModel.class);
                var session = model.getUiState().getValue().dashboard.getSession();
                assertEquals("기존 메모\n[질문 1 답변] 변경 없음\n[질문 2 답변] 다음 주", session.getFieldPhotoNote());
                assertEquals(guardian.get(), ((TextView) activity.findViewById(R.id.inputGuideConsultationGuardian)).getText().toString());
            });
        }
    }

    @Test public void onlyCurrentDetailReadsQuestionsWithoutCopyingIntoNotes() {
        for (String step : new String[]{"PRE_CONSULTATION", "CONSULTATION_SUPPORT"}) {
            int panelId = step.equals("PRE_CONSULTATION") ? R.id.guidePreparationQuestions
                    : R.id.guideConsultationQuestions;
            try (var scenario = start(step, true)) {
                scenario.onActivity(activity -> {
                    View panel = activity.findViewById(panelId);
                    TextView questions = panel.findViewById(R.id.guideQuestionList);
                    assertEquals(0, questions.length());
                    open(activity);
                    checkQuestions(panel);
                    for (int id : new int[]{R.id.inputGuideConsultationGuardian, R.id.inputGuideConsultationFieldNote}) {
                        assertFalse(((TextView) activity.findViewById(id)).getText().toString().contains("복용량이 변경"));
                    }
                    activity.findViewById(R.id.buttonFinalGuideBack).performClick();
                    assertEquals(0, questions.length());
                    open(activity);
                });
                scenario.recreate();
                scenario.onActivity(activity -> checkQuestions(activity.findViewById(panelId)));
            }
        }
    }

    @Test public void delayedResponseDoesNotRestoreQuestionsAfterExitOrRevocation() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = start("PRE_CONSULTATION", true)) {
            scenario.onActivity(activity -> {
                ManagerGuidePreviewRepository repository = (ManagerGuidePreviewRepository) activity.provideManagerRepository();
                View panel = activity.findViewById(R.id.guidePreparationQuestions);
                TextView questions = panel.findViewById(R.id.guideQuestionList);
                AtomicReference<RepositoryCallback<AppointmentRequest>> pending = new AtomicReference<>();
                repository.questionResponse = pending::set;
                open(activity);
                var previous = pending.get();
                assertNotNull(previous);
                activity.findViewById(R.id.buttonFinalGuideBack).performClick();
                open(activity);
                assertNotSame(previous, pending.get());
                previous.onError("이전 화면의 요청 실패");
                assertEquals(activity.getString(R.string.guide_loading_questions), questions.getText().toString());
                var row = repository.dataRepository().getManagerDashboard(ManagerGuidePreviewRepository.MANAGER_ID)
                        .getAppointmentRequest();
                row.setStatus(AppointmentStatus.CANCELED);
                pending.get().onSuccess(row);
                assertEquals(activity.getString(R.string.guide_questions_error), questions.getText().toString());
                assertTrue(panel.findViewById(R.id.guideRetryQuestions).isShown());
            });
        }
    }

    @Test public void sameStepRefreshRechecksQuestionsAndDiscardsOlderResult() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = start("PRE_CONSULTATION", true)) {
            scenario.onActivity(activity -> {
                var repository = (ManagerGuidePreviewRepository) activity.provideManagerRepository();
                var model = new androidx.lifecycle.ViewModelProvider(activity)
                        .get(com.example.bodeul.ui.manager.ManagerGuideViewModel.class);
                View panel = activity.findViewById(R.id.guidePreparationQuestions);
                TextView questions = panel.findViewById(R.id.guideQuestionList);
                open(activity);
                checkQuestions(panel);
                AtomicReference<RepositoryCallback<AppointmentRequest>> pending = new AtomicReference<>();
                repository.questionResponse = pending::set;
                model.loadDashboard();
                var previous = pending.get();
                assertNotNull(previous);
                assertEquals(activity.getString(R.string.guide_loading_questions), questions.getText().toString());
                model.loadDashboard();
                assertNotSame(previous, pending.get());
                var row = repository.dataRepository().getManagerDashboard(ManagerGuidePreviewRepository.MANAGER_ID)
                        .getAppointmentRequest();
                row.setCareDetails(null);
                pending.get().onSuccess(row);
                previous.onError("이전 화면의 요청 실패");
                assertEquals(View.GONE, panel.getVisibility());
                assertEquals(0, questions.length());
            });
        }
    }

    @Test public void retryRestoresQuestionsAndMissingQuestionsKeepOriginalScreen() {
        org.junit.Assume.assumeTrue(BuildConfig.CARE_DETAILS_PREVIEW);
        try (var scenario = start("CONSULTATION_SUPPORT", true)) {
            scenario.onActivity(activity -> {
                ManagerGuidePreviewRepository repository = (ManagerGuidePreviewRepository) activity.provideManagerRepository();
                View panel = activity.findViewById(R.id.guideConsultationQuestions);
                repository.questionResponse = cb -> cb.onError("검수용 조회 실패");
                open(activity);
                View retry = panel.findViewById(R.id.guideRetryQuestions);
                assertTrue(retry.isShown());
                repository.questionResponse = null;
                retry.performClick();
                checkQuestions(panel);
                activity.findViewById(R.id.buttonFinalGuideBack).performClick();
                repository.questionResponse = cb -> {
                    AppointmentRequest row = repository.dataRepository().getManagerDashboard(
                            ManagerGuidePreviewRepository.MANAGER_ID).getAppointmentRequest();
                    row.setCareDetails(null);
                    cb.onSuccess(row);
                };
                open(activity);
                assertEquals(View.GONE, panel.getVisibility());
                assertEquals(0, ((TextView) panel.findViewById(R.id.guideQuestionList)).length());
            });
        }
    }
}
