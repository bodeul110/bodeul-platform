package com.bodeul.core.voice;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = VoiceAnalysisWorkerController.class)
@Profile({"database", "voice-analysis-test"})
class VoiceAnalysisErrorHandler {

    @ExceptionHandler(VoiceAnalysisException.class)
    ResponseEntity<ApiError> handleVoiceAnalysisException(VoiceAnalysisException exception) {
        return ResponseEntity.status(exception.status())
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(exception.error(), exception.getMessage()));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentNotValidException.class
    })
    ResponseEntity<ApiError> handleInvalidBody(Exception exception) {
        // 작업기와의 약속: 본문의 모양이 틀리면 422 다. 본문 내용은 응답과 로그에 싣지 않는다.
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(
                        "invalid_voice_analysis_request",
                        "요청 본문의 모양을 확인해 주세요."));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> handleUnknownJob(MethodArgumentTypeMismatchException exception) {
        // 일감 번호가 UUID 가 아니면 있을 수 없는 일감이다.
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .cacheControl(CacheControl.noStore())
                .body(new ApiError("voice_analysis_job_not_found", "그런 분석 일감이 없습니다."));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiError> handleDatabaseFailure(RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(
                        "voice_analysis_database_failure",
                        "분석 일감을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }

    private record ApiError(String error, String message) {
    }
}
