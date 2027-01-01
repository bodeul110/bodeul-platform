package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.TextView;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.ui.common.BookingCareText;

/** 문진·진료 단계에서만 기존 배정 조회를 사용한다. 질문을 일지나 보호자 전송문에 복사하지 않는다. */
final class ManagerGuideQuestions {
    private final View preparation;
    private final View consultation;
    private final ManagerGuideViewModel viewModel;
    private final ManagerGuideAnswers answers;
    private Scope current;
    private ManagerDashboard lastDashboard;
    private View panel;

    ManagerGuideQuestions(View root, ManagerGuideViewModel viewModel) {
        preparation = root.findViewById(R.id.guidePreparationQuestions);
        consultation = root.findViewById(R.id.guideConsultationQuestions);
        answers = new ManagerGuideAnswers(root);
        this.viewModel = viewModel;
    }

    void bind(String uid, ManagerDashboard dashboard, String step) {
        View next = "PRE_CONSULTATION".equals(step) ? preparation
                : "CONSULTATION_SUPPORT".equals(step) ? consultation : null;
        Scope scope = BuildConfig.CARE_DETAILS_PREVIEW && next != null ? Scope.from(uid, dashboard) : null;
        if (scope == null) {
            clear();
            return;
        }
        if (panel == next && scope.equals(current) && dashboard == lastDashboard) return;
        clear();
        lastDashboard = dashboard;
        panel = next;
        current = scope;
        load(scope);
    }

    void clear() {
        answers.clear();
        current = null;
        lastDashboard = null;
        if (panel == null) return;
        panel.setVisibility(View.GONE);
        ((TextView) panel.findViewById(R.id.guideQuestionList)).setText(null);
        panel.findViewById(R.id.guideRetryQuestions).setOnClickListener(null);
        panel = null;
    }

    private void load(Scope scope) {
        TextView questions = panel.findViewById(R.id.guideQuestionList);
        View retry = panel.findViewById(R.id.guideRetryQuestions);
        panel.setVisibility(View.VISIBLE);
        questions.setText(R.string.guide_loading_questions);
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(null);
        viewModel.getAssignedInstructions(scope.uid(), scope.requestId(), new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest detail) {
                // 같은 예약을 재진입해도 중단 전 요청과 지금 요청은 다른 객체다.
                if (current != scope) return;
                if (!scope.uid().equals(viewModel.currentManagerId()) || !scope.matches(detail)) {
                    onError(null);
                    return;
                }
                var care = detail.getCareDetails();
                if (care == null || care.questions().isEmpty()) {
                    questions.setText(null);
                    panel.setVisibility(View.GONE);
                    return;
                }
                questions.setText(BookingCareText.questions(questions, care));
                if (panel == consultation) answers.bind(care.questions());
            }

            @Override public void onError(String ignored) {
                if (current != scope) return;
                questions.setText(R.string.guide_questions_error);
                retry.setVisibility(View.VISIBLE);
                retry.setOnClickListener(v -> {
                    if (current == scope) load(scope);
                });
            }
        });
    }

    // 로그인 UID와 DB의 담당자 ID는 서로 다른 식별자다.
    private record Scope(String uid, String sessionId, String requestId, String managerId) {
        static Scope from(String uid, ManagerDashboard dashboard) {
            if (uid == null || uid.isEmpty() || dashboard == null) return null;
            CompanionSession session = dashboard.getSession();
            if (session == null || session.getId() == null || session.getId().isEmpty()
                    || session.getAppointmentRequestId() == null || session.getAppointmentRequestId().isEmpty()
                    || session.getManagerUserId() == null || session.getManagerUserId().isEmpty()
                    || session.getStatus() == null || session.getStatus() == SessionStatus.READY
                    || session.getStatus() == SessionStatus.CARE_ENDED || session.getStatus() == SessionStatus.CANCELED
                    || session.getStatus() == SessionStatus.COMPLETED || session.getCareEndedAtMillis() > 0) return null;
            Scope result = new Scope(uid, session.getId(), session.getAppointmentRequestId(), session.getManagerUserId());
            return result.matches(dashboard.getAppointmentRequest()) ? result : null;
        }

        boolean matches(AppointmentRequest detail) {
            return detail != null && requestId.equals(detail.getId()) && managerId.equals(detail.getManagerUserId())
                    && detail.getStatus() == AppointmentStatus.IN_PROGRESS;
        }
    }
}
