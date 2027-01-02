package com.bodeul.core.session;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@RestControllerAdvice(assignableTypes = {
        CompanionSessionController.class,
        CompanionRealtimeController.class,
        PatientLocationController.class,
        CompanionSessionArtifactController.class,
        PreviewRouteVideoController.class
})
@Profile({"database", "companion-session-test", "companion-realtime-test"})
class CompanionSessionErrorHandler {

    @ExceptionHandler(CompanionSessionException.class)
    ResponseEntity<ApiError> handleSessionException(CompanionSessionException exception) {
        return error(exception.status(), exception.error(), exception.getMessage());
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            MissingServletRequestPartException.class,
            MultipartException.class,
            MaxUploadSizeExceededException.class
    })
    ResponseEntity<ApiError> handleInvalidRequest(Exception exception) {
        return error(HttpStatus.BAD_REQUEST, "invalid_companion_session_request",
                "동행 요청 형식을 확인해 주세요.");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiError> handleDatabaseFailure(RuntimeException exception) {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "companion_session_database_failure",
                "동행 정보를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }

    private ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
        // 첨부 원본 요청은 이미지와 PDF만 Accept에 넣어도 실패 시에는 JSON 오류를 받는다.
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(code, message));
    }

    private record ApiError(String error, String message) {
    }
}
