package com.example.bodeul.ui.manager;

import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.SessionStatus;

/**
 * 서버 진행 판정을 우선하고, 이전 데이터 경로에서만 로컬 단계 수를 보조 기준으로 사용한다.
 */
final class ManagerGuideProgressPolicy {
    enum State {
        ADVANCE,
        COMPLETED,
        LAST_STEP,
        REPORT_RETRY,
        GUIDE_NOT_READY,
        CONTRACT_MISMATCH,
        INPUT_REQUIRED,
        BLOCKED
    }

    private ManagerGuideProgressPolicy() {
    }

    static boolean isAwaitingStart(CompanionSession session) {
        return session.getStatus() == SessionStatus.READY && session.getCurrentStepOrder() == 0;
    }

    // 아직 진행 중인 단계가 없으므로 첫 화면의 입력 조건을 시작 조건으로 쓰지 않는다.
    static boolean canStart(CompanionSession session) {
        return isAwaitingStart(session) && session.getCurrentStepCode().isEmpty()
                && session.hasServerAdvanceDecision() && session.isServerAdvanceAllowed();
    }

    static Decision resolve(CompanionSession session, int totalSteps) {
        return resolve(session, totalSteps, session.getCurrentStepCode());
    }

    static Decision resolve(CompanionSession session, int totalSteps, String focusStepCode) {
        if (session.hasServerAdvanceDecision()) {
            if (session.isServerAdvanceAllowed()) {
                if (requiresPreConsultationConfirmation(session, focusStepCode)) {
                    return new Decision(false, State.INPUT_REQUIRED);
                }
                return new Decision(true, State.ADVANCE);
            }
            switch (session.getAdvanceBlockedReason()) {
                case "SESSION_TERMINAL":
                    return new Decision(false, State.COMPLETED);
                case "LAST_STEP_REACHED":
                case "CARE_ENDED_PENDING_COMPLETION":
                    return new Decision(false, State.LAST_STEP);
                case "REPORT_RETRY_REQUIRED":
                    return new Decision(false, State.REPORT_RETRY);
                case "GUIDE_NOT_READY":
                    return new Decision(false, State.GUIDE_NOT_READY);
                case "STEP_CONTRACT_MISMATCH":
                    return new Decision(false, State.CONTRACT_MISMATCH);
                case "STEP_INPUT_REQUIRED":
                    return new Decision(false, State.INPUT_REQUIRED);
                default:
                    return new Decision(false, State.BLOCKED);
            }
        }

        if (session.getStatus() == SessionStatus.COMPLETED
                || session.getStatus() == SessionStatus.CANCELED) {
            if (session.getStatus() == SessionStatus.COMPLETED
                    && ("FAILED".equals(session.getReportGenerationStatus())
                    || "PENDING".equals(session.getReportGenerationStatus()))) {
                return new Decision(false, State.REPORT_RETRY);
            }
            return new Decision(false, State.COMPLETED);
        }
        if (totalSteps <= 0) {
            return new Decision(false, State.GUIDE_NOT_READY);
        }
        if (session.getCurrentStepOrder() >= totalSteps) {
            return new Decision(false, State.LAST_STEP);
        }
        if (requiresPreConsultationConfirmation(session, focusStepCode)) {
            return new Decision(false, State.INPUT_REQUIRED);
        }
        return new Decision(true, State.ADVANCE);
    }

    private static boolean requiresPreConsultationConfirmation(
            CompanionSession session,
            String focusStepCode
    ) {
        return "PRE_CONSULTATION".equals(focusStepCode == null ? "" : focusStepCode.trim())
                && !session.isPreConsultationConfirmed();
    }

    static final class Decision {
        private final boolean advanceEnabled;
        private final State state;

        private Decision(boolean advanceEnabled, State state) {
            this.advanceEnabled = advanceEnabled;
            this.state = state;
        }

        boolean isAdvanceEnabled() {
            return advanceEnabled;
        }

        State getState() {
            return state;
        }
    }
}
