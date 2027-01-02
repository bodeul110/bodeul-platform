package com.example.bodeul.debug;

import androidx.annotation.Nullable;

import com.example.bodeul.data.MockBodeulRepository;
import com.example.bodeul.data.CompanionSessionArtifactUploadPolicy;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.mock.MockManagerRepository;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.CompanionSessionArtifact;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.MedicationComparisonDecision;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** 서버 쓰기 없이 최신 13단계와 운영 7단계 화면의 로컬 상태 변경을 제공한다. */
final class ManagerGuidePreviewRepository extends MockManagerRepository {
    static final String MANAGER_ID = "manager-1";

    private final PreviewDataRepository dataRepository;
    private final List<GuideStep> previewSteps;
    // 화면 복원 시 대시보드와 최종 확인 조회의 응답 순서를 제어한다.
    Consumer<Runnable> dispatchDashboard = Runnable::run;
    Consumer<RepositoryCallback<AppointmentRequest>> questionResponse;

    ManagerGuidePreviewRepository(String initialStepCode) {
        this(initialStepCode, false);
    }

    ManagerGuidePreviewRepository(String initialStepCode, boolean seedPaymentEvidence) {
        this(initialStepCode, seedPaymentEvidence, false);
    }

    ManagerGuidePreviewRepository(
            String initialStepCode,
            boolean seedPaymentEvidence,
            boolean legacyMode
    ) {
        this(initialStepCode, seedPaymentEvidence, legacyMode, false);
    }

    ManagerGuidePreviewRepository(
            String initialStepCode, boolean seedPaymentEvidence, boolean legacyMode, boolean beforeFirstStep
    ) {
        this(new PreviewDataRepository(stepsFor(legacyMode, beforeFirstStep ? initialStepCode : null)),
                initialStepCode, seedPaymentEvidence, beforeFirstStep);
    }

    private ManagerGuidePreviewRepository(
            PreviewDataRepository dataRepository,
            String initialStepCode,
            boolean seedPaymentEvidence,
            boolean beforeFirstStep
    ) {
        super(dataRepository);
        this.dataRepository = dataRepository;
        this.previewSteps = dataRepository.previewGuide.getSteps();
        GuideStep initialStep = resolveStep(previewSteps, initialStepCode);
        CompanionSession session = requirePreviewSession();
        if (ManagerGuidePreviewActivity.testDelivery != null) {
            session.setRealtimeSessionId("00000000-0000-4000-8000-000000000628");
        }
        session.setCurrentStepOrder(beforeFirstStep ? 0 : initialStep.getOrder());
        applyPreviewProgress(session);
        if ("PRE_CONSULTATION".equals(initialStepCode) || "CONSULTATION_SUPPORT".equals(initialStepCode)) {
            dataRepository.getManagerDashboard(MANAGER_ID).getAppointmentRequest().setStatus(AppointmentStatus.IN_PROGRESS);
        }
        if (seedPaymentEvidence) {
            seedPaymentEvidence(session);
        }
    }

    MockBodeulRepository dataRepository() {
        return dataRepository;
    }

    @Override
    public void getAssignedInstructions(String uid, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        AppointmentRequest detail = dataRepository.getManagerDashboard(MANAGER_ID).getAppointmentRequest();
        if (!MANAGER_ID.equals(uid) || !detail.getId().equals(requestId)) {
            callback.onError("현재 담당한 예약이 아닙니다.");
        } else if (questionResponse != null) {
            questionResponse.accept(callback);
        } else {
            detail.setCareDetails(new BookingCareDetails("FEMALE", 64, 161, 60,
                    java.util.Arrays.asList("복용량이 변경되었나요?", "다음 내원 추천일은 언제인가요?"), "01000000000"));
            callback.onSuccess(detail);
        }
    }

    @Override
    public void getManagerDashboard(
            String managerUserId,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        dispatchDashboard.accept(() -> super.getManagerDashboard(managerUserId, withPreviewProgress(callback)));
    }

    @Override
    public void advanceCurrentStep(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        super.advanceCurrentStep(
                managerUserId,
                expectedSessionId,
                expectedStepCode,
                withPreviewProgress(callback));
    }

    @Override
    public void updatePreConsultationConfirmed(
            String managerUserId,
            boolean preConsultationConfirmed,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        super.updatePreConsultationConfirmed(
                managerUserId,
                preConsultationConfirmed,
                withPreviewProgress(callback));
    }

    @Override
    public void submitSessionReport(
            String managerUserId,
            String summary,
            String treatmentNotes,
            String medicationNotes,
            String medicationName,
            String medicationChangeSummary,
            String medicationScheduleNote,
            MedicationComparisonDecision medicationComparisonDecision,
            String medicationComparisonNote,
            String nextVisitAt,
            RepositoryCallback<SessionReport> callback
    ) {
        if (!MANAGER_ID.equals(managerUserId)) {
            callback.onError("미리보기 매니저 세션을 찾지 못했습니다.");
            return;
        }
        CompanionSession session = requirePreviewSession();
        SessionReport report = new SessionReport(
                "debug-preview-report",
                session.getId(),
                summary,
                treatmentNotes,
                medicationNotes,
                medicationName,
                medicationChangeSummary,
                medicationScheduleNote,
                medicationComparisonDecision,
                medicationComparisonNote,
                nextVisitAt);
        session.setStatus(SessionStatus.COMPLETED);
        session.applyServerGuideProgress(
                session.getCurrentStepCode(),
                true,
                false,
                "SESSION_TERMINAL");
        callback.onSuccess(report);
    }

    private RepositoryCallback<ManagerDashboard> withPreviewProgress(
            RepositoryCallback<ManagerDashboard> callback
    ) {
        return new RepositoryCallback<ManagerDashboard>() {
            @Override
            public void onSuccess(ManagerDashboard result) {
                applyPreviewProgress(result.getSession());
                callback.onSuccess(result);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        };
    }

    private CompanionSession requirePreviewSession() {
        List<CompanionSession> sessions = dataRepository.getManagerSessions(MANAGER_ID);
        if (sessions.isEmpty()) {
            throw new IllegalStateException("debug 가이드 미리보기 세션을 찾지 못했습니다.");
        }
        return sessions.get(0);
    }

    private void seedPaymentEvidence(CompanionSession session) {
        session.applyCompletionState(
                session.getCareEndedAtMillis(),
                session.getManagerJournal(),
                session.getReportGenerationStatus(),
                session.getReportGenerationAttempts(),
                session.getReportGenerationLastError(),
                session.getReportGenerationUpdatedAtMillis(),
                Collections.singletonList(new CompanionSessionArtifact(
                        "debug-payment-artifact",
                        CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE,
                        "receipt.pdf",
                        "application/pdf",
                        2L * 1024L * 1024L,
                        1L)));
    }

    private void applyPreviewProgress(CompanionSession session) {
        if (session.getCurrentStepOrder() == 0) {
            session.setStatus(SessionStatus.READY);
            session.applyServerGuideProgress("", true, true, "");
            return;
        }
        GuideStep currentStep = findByOrder(previewSteps, session.getCurrentStepOrder());
        if (currentStep == null) {
            currentStep = previewSteps.get(0);
            session.setCurrentStepOrder(currentStep.getOrder());
        }
        session.setCurrentStepCode(currentStep.getCode());
        session.setStatus(statusFor(currentStep.getOrder()));
        if ("PRE_CONSULTATION".equals(currentStep.getCode())
                && !session.isPreConsultationConfirmed()) {
            session.applyServerGuideProgress(
                    currentStep.getCode(),
                    true,
                    false,
                    "STEP_INPUT_REQUIRED");
        } else if (currentStep.getOrder() == previewSteps.size()) {
            session.applyServerGuideProgress(
                    currentStep.getCode(),
                    true,
                    false,
                    previewSteps.size() == 7
                            ? "LAST_STEP_REACHED"
                            : "CARE_ENDED_PENDING_COMPLETION");
        } else {
            session.applyServerGuideProgress(currentStep.getCode(), true, true, "");
        }
    }

    private SessionStatus statusFor(int stepOrder) {
        if (stepOrder <= 1) {
            return SessionStatus.MEETING;
        }
        if (stepOrder == 2) {
            return SessionStatus.WAITING;
        }
        if (stepOrder <= 4) {
            return SessionStatus.IN_TREATMENT;
        }
        if (stepOrder <= 12) {
            return SessionStatus.PAYMENT;
        }
        return SessionStatus.CARE_ENDED;
    }

    private static List<GuideStep> stepsFor(boolean legacyMode, @Nullable String firstCode) {
        List<GuideStep> steps = legacyMode
                ? ManagerGuideLegacyPreviewCatalog.steps()
                : ManagerGuidePreviewCatalog.steps();
        if (!legacyMode && ManagerGuidePreviewActivity.testDelivery != null) {
            steps = new ArrayList<>(steps);
            GuideStep route = steps.get(1);
            steps.set(1, new GuideStep(route.getCode(), route.getOrder(), route.getTitle(), route.getDescription(),
                    "sample", "v1", "글과 지도를 확인하세요."));
        }
        if (firstCode == null || steps.get(0).getCode().equals(firstCode)) return steps;
        List<GuideStep> fromFirst = new ArrayList<>();
        for (GuideStep step : steps) {
            if (fromFirst.isEmpty() && !step.getCode().equals(firstCode)) continue;
            fromFirst.add(new GuideStep(step.getCode(), fromFirst.size() + 1,
                    step.getTitle(), step.getDescription(), step.getVideoAssetId(),
                    step.getVideoAssetVersion(), step.getVideoFallbackText()));
        }
        return fromFirst.isEmpty() ? steps : fromFirst;
    }

    private static GuideStep resolveStep(List<GuideStep> steps, String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim();
        for (GuideStep step : steps) {
            if (step.getCode().equals(code)) {
                return step;
            }
        }
        return steps.get(0);
    }

    @Nullable
    private static GuideStep findByOrder(List<GuideStep> steps, int order) {
        for (GuideStep step : steps) {
            if (step.getOrder() == order) {
                return step;
            }
        }
        return null;
    }

    private static final class PreviewDataRepository extends MockBodeulRepository {
        private static final String HOSPITAL_NAME = "서울대학교병원";
        private static final String DEPARTMENT_NAME = "신경과";

        private final HospitalGuide previewGuide;

        PreviewDataRepository(List<GuideStep> steps) {
            previewGuide = new HospitalGuide(
                    "debug-guide-preview",
                    1L,
                    HOSPITAL_NAME,
                    DEPARTMENT_NAME,
                    steps);
        }

        @Override
        public synchronized HospitalGuide getHospitalGuide(
                String hospitalName,
                String departmentName
        ) {
            if (previewGuide != null
                    && HOSPITAL_NAME.equals(hospitalName)
                    && DEPARTMENT_NAME.equals(departmentName)) {
                return previewGuide;
            }
            return super.getHospitalGuide(hospitalName, departmentName);
        }
    }
}
