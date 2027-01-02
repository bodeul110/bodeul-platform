package com.example.bodeul.ui.manager;

import androidx.annotation.Nullable;

import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.UserRole;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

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
                && session.getCareEndedAtMillis() == 0L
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

    /** 화면 복원용 비교값이다. 권한을 대신하지 않으며 환자나 매니저의 식별자를 그대로 저장하지 않는다. */
    static byte[] resumeKey(ManagerDashboard dashboard, GuideStep step, List<Clip> clips) {
        var session = dashboard.getSession();
        var guide = dashboard.getHospitalGuide();
        StringBuilder key = new StringBuilder();
        append(key, session.getManagerUserId(), session.getId(), session.getRealtimeSessionId(),
                session.getAppointmentRequestId(),
                guide.getId(), guide.getRevision(), step.getCode(), step.getOrder(),
                step.getVideoAssetId(), step.getVideoAssetVersion());
        for (Clip clip : clips) {
            append(key, clip.segment(), clip.size(), clip.modified(), clip.checksum());
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("재생 위치를 확인할 수 없습니다.", unavailable);
        }
    }

    private static void append(StringBuilder key, Object... parts) {
        for (Object part : parts) {
            String value = part == null ? "" : part.toString();
            key.append(value.length()).append(':').append(value);
        }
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
