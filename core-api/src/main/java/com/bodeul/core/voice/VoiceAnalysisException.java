package com.bodeul.core.voice;

import org.springframework.http.HttpStatus;

final class VoiceAnalysisException extends RuntimeException {

    private final HttpStatus status;
    private final String error;

    private VoiceAnalysisException(HttpStatus status, String error, String message) {
        super(message);
        this.status = status;
        this.error = error;
    }

    static VoiceAnalysisException invalidRequest(String message) {
        return new VoiceAnalysisException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "invalid_voice_analysis_request",
                message);
    }

    static VoiceAnalysisException jobNotFound() {
        return new VoiceAnalysisException(
                HttpStatus.NOT_FOUND,
                "voice_analysis_job_not_found",
                "그런 분석 일감이 없습니다.");
    }

    static VoiceAnalysisException jobNotOwned() {
        return new VoiceAnalysisException(
                HttpStatus.CONFLICT,
                "voice_analysis_job_not_owned",
                "이 일감은 더 이상 이 작업기의 것이 아닙니다.");
    }

    static VoiceAnalysisException storageUnavailable() {
        return new VoiceAnalysisException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "voice_recording_storage_unavailable",
                "녹음 저장소를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }

    static VoiceAnalysisException invalidDraftRequest(String message) {
        return new VoiceAnalysisException(
                HttpStatus.BAD_REQUEST,
                "invalid_voice_report_draft_request",
                message);
    }

    static VoiceAnalysisException managerRequired() {
        return new VoiceAnalysisException(
                HttpStatus.FORBIDDEN,
                "voice_report_draft_manager_required",
                "배정된 매니저만 진료 녹음으로 리포트 초안을 만들 수 있습니다.");
    }

    static VoiceAnalysisException draftPermissionDenied() {
        return new VoiceAnalysisException(
                HttpStatus.FORBIDDEN,
                "voice_report_draft_permission_denied",
                "이 동행의 리포트 초안을 보거나 바꿀 권한이 없습니다.");
    }

    static VoiceAnalysisException sessionNotFound() {
        return new VoiceAnalysisException(
                HttpStatus.NOT_FOUND,
                "voice_report_draft_session_not_found",
                "동행 세션 정보를 찾을 수 없습니다.");
    }

    static VoiceAnalysisException draftNotFound() {
        return new VoiceAnalysisException(
                HttpStatus.NOT_FOUND,
                "voice_report_draft_not_found",
                "리포트 초안을 찾을 수 없습니다.");
    }

    static VoiceAnalysisException draftStateConflict(String message) {
        return new VoiceAnalysisException(
                HttpStatus.CONFLICT,
                "voice_report_draft_state_conflict",
                message);
    }

    static VoiceAnalysisException recordingNotUploaded() {
        return new VoiceAnalysisException(
                HttpStatus.CONFLICT,
                "voice_recording_not_uploaded",
                "녹음이 아직 올라오지 않았습니다. 올리기를 마친 뒤 다시 시도해 주세요.");
    }

    static VoiceAnalysisException draftLimitExceeded() {
        return new VoiceAnalysisException(
                HttpStatus.TOO_MANY_REQUESTS,
                "voice_report_draft_limit_exceeded",
                "이 동행에서 하루에 만들 수 있는 리포트 초안 수를 넘었습니다.");
    }

    HttpStatus status() {
        return status;
    }

    String error() {
        return error;
    }
}
