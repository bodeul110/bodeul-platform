package com.example.bodeul.ui.manager;

import androidx.annotation.Nullable;

import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.UserRole;

/**
 * 단계 안내 표시와 지점·진료과가 지정된 검수용 동선의 범위를 구분한다.
 */
final class ManagerGuideVideoGuidancePolicy {
    enum State {
        HIDDEN,
        FALLBACK_ONLY,
        ASSET_REGISTERED
    }

    static final class Result {
        private final State state;
        private final String fallbackText;

        private Result(State state, String fallbackText) {
            this.state = state;
            this.fallbackText = fallbackText;
        }

        State getState() {
            return state;
        }

        String getFallbackText() {
            return fallbackText;
        }

        boolean isVisible() {
            return state != State.HIDDEN;
        }

        boolean hasRegisteredAsset() {
            return state == State.ASSET_REGISTERED;
        }
    }

    private ManagerGuideVideoGuidancePolicy() {
    }

    static boolean isMainHospital(@Nullable String hospital) {
        String name = compact(hospital);
        return name.equals("서울대학교병원") || name.equals("서울대병원")
                || name.equals("서울대학교병원본관") || name.equals("서울대병원본관");
    }

    static boolean matchesRoute(String hospital, String department) {
        return isMainHospital(hospital) && compact(department).equals("신경과");
    }

    static boolean canReview(ManagerDashboard dashboard, @Nullable GuideStep step) {
        var session = dashboard.getSession();
        var request = dashboard.getAppointmentRequest();
        var guide = dashboard.getHospitalGuide();
        return step != null && request != null && guide != null && session != null
                && ManagerGuideStepRegistry.isHospitalRoute(step.getCode())
                && step.getCode().equals(session.getCurrentStepCode())
                && step.getOrder() == session.getCurrentStepOrder()
                && (session.getStatus() == SessionStatus.MEETING || session.getStatus() == SessionStatus.WAITING)
                && !compact(session.getId()).isEmpty()
                && !compact(session.getManagerUserId()).isEmpty()
                && dashboard.getManager() != null
                && dashboard.getManager().getRole() == UserRole.MANAGER
                && session.getManagerUserId().equals(dashboard.getManager().getId())
                && session.getManagerUserId().equals(request.getManagerUserId())
                && !compact(request.getId()).isEmpty()
                && request.getId().equals(session.getAppointmentRequestId())
                && (request.getStatus() == AppointmentStatus.MATCHED
                        || request.getStatus() == AppointmentStatus.IN_PROGRESS)
                && matchesRoute(request.getHospitalName(), request.getDepartmentName())
                && matchesRoute(guide.getHospitalName(), guide.getDepartmentName());
    }

    private static String compact(@Nullable String value) {
        return value == null ? "" : value.trim().replace(" ", "");
    }

    static Result resolve(@Nullable GuideStep step) {
        if (step == null || !ManagerGuideStepRegistry.isHospitalRoute(step.getCode())) {
            return new Result(State.HIDDEN, "");
        }

        return new Result(
                step.hasCompleteVideoGuidanceMetadata()
                        ? State.ASSET_REGISTERED
                        : State.FALLBACK_ONLY,
                step.getVideoFallbackText());
    }
}
