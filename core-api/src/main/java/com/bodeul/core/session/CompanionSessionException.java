package com.bodeul.core.session;

import org.springframework.http.HttpStatus;

final class CompanionSessionException extends RuntimeException {

    private final HttpStatus status;
    private final String error;

    private CompanionSessionException(HttpStatus status, String error, String message) {
        super(message);
        this.status = status;
        this.error = error;
    }

    static CompanionSessionException routeVideoUnavailable() {
        return new CompanionSessionException(HttpStatus.SERVICE_UNAVAILABLE,
                "route_video_unavailable", "영상을 불러올 수 없습니다. 글 또는 지도로 길을 확인해 주세요.");
    }

    static CompanionSessionException stepNotesUnavailable() {
        return new CompanionSessionException(HttpStatus.SERVICE_UNAVAILABLE,
                "step_notes_unavailable", "단계별 기록 저장을 준비 중입니다. 잠시 후 다시 시도해 주세요.");
    }

    static CompanionSessionException invalidRequest(String message) {
        return new CompanionSessionException(
                HttpStatus.BAD_REQUEST,
                "invalid_companion_session_request",
                message);
    }

    static CompanionSessionException permissionDenied() {
        return new CompanionSessionException(
                HttpStatus.FORBIDDEN,
                "companion_session_permission_denied",
                "이 동행 세션을 조회하거나 변경할 권한이 없습니다.");
    }

    static CompanionSessionException roleNotSupported() {
        return new CompanionSessionException(
                HttpStatus.FORBIDDEN,
                "companion_session_role_not_supported",
                "환자, 보호자 또는 배정된 매니저 계정으로 접근해 주세요.");
    }

    static CompanionSessionException managerRequired() {
        return new CompanionSessionException(
                HttpStatus.FORBIDDEN,
                "companion_session_manager_required",
                "배정된 매니저만 동행 진행 정보를 변경할 수 있습니다.");
    }

    static CompanionSessionException notFound() {
        return new CompanionSessionException(
                HttpStatus.NOT_FOUND,
                "companion_session_not_found",
                "동행 세션 정보를 찾을 수 없습니다.");
    }

    static CompanionSessionException reportNotFound() {
        return new CompanionSessionException(
                HttpStatus.NOT_FOUND,
                "companion_session_report_not_found",
                "동행 리포트를 찾을 수 없습니다.");
    }

    static CompanionSessionException reportGenerationFailed() {
        return new CompanionSessionException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "companion_session_report_generation_failed",
                "동행 완료는 저장했지만 최종 리포트를 만들지 못했습니다. 다시 시도해 주세요.");
    }

    static CompanionSessionException stateConflict() {
        return new CompanionSessionException(
                HttpStatus.CONFLICT,
                "companion_session_state_conflict",
                "현재 동행 상태에서는 요청한 변경을 적용할 수 없습니다.");
    }

    static CompanionSessionException finalCheckUnavailable() {
        return new CompanionSessionException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "companion_final_check_unavailable",
                "환자 최종 확인을 준비 중입니다. 잠시 후 다시 시도해 주세요.");
    }

    static CompanionSessionException locationSharingDisabled() {
        return new CompanionSessionException(
                HttpStatus.CONFLICT,
                "companion_location_sharing_disabled",
                "현재 환경에서는 위치 공유 기능을 사용할 수 없습니다.");
    }

    static CompanionSessionException idempotencyConflict() {
        return new CompanionSessionException(
                HttpStatus.CONFLICT,
                "companion_message_idempotency_conflict",
                "같은 재시도 식별자에 다른 메시지 내용이 이미 저장되어 있습니다.");
    }

    static CompanionSessionException artifactIdempotencyConflict() {
        return new CompanionSessionException(
                HttpStatus.CONFLICT,
                "companion_session_artifact_idempotency_conflict",
                "같은 재시도 식별자에 다른 동행 첨부가 이미 저장되어 있습니다.");
    }

    static CompanionSessionException chatMessageNotFound() {
        return new CompanionSessionException(
                HttpStatus.NOT_FOUND,
                "companion_chat_message_not_found",
                "동행 채팅 메시지를 찾을 수 없습니다.");
    }

    static CompanionSessionException attachmentNotFound() {
        return new CompanionSessionException(
                HttpStatus.NOT_FOUND,
                "companion_chat_attachment_not_found",
                "첨부 파일을 찾을 수 없거나 보관 기간이 지났습니다.");
    }

    static CompanionSessionException attachmentUnavailable() {
        return new CompanionSessionException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "companion_chat_attachment_unavailable",
                "첨부 파일을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }

    static CompanionSessionException artifactNotFound() {
        return new CompanionSessionException(
                HttpStatus.NOT_FOUND,
                "companion_session_artifact_not_found",
                "동행 첨부 파일을 찾을 수 없습니다.");
    }

    static CompanionSessionException artifactUnavailable() {
        return new CompanionSessionException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "companion_session_artifact_unavailable",
                "동행 첨부 파일을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }

    static CompanionSessionException versionConflict() {
        return new CompanionSessionException(
                HttpStatus.CONFLICT,
                "companion_session_version_conflict",
                "다른 변경이 먼저 반영되었습니다. 최신 동행 정보를 다시 확인해 주세요.");
    }

    HttpStatus status() {
        return status;
    }

    String error() {
        return error;
    }
}
