package com.bodeul.core.place;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {PlaceSearchController.class, VisitPlaceController.class})
class PlaceSearchErrorHandler {

    @ExceptionHandler(PlaceSearchException.class)
    ResponseEntity<ApiError> handlePlaceSearchException(PlaceSearchException exception) {
        return ResponseEntity.status(exception.status())
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(exception.error(), exception.getMessage()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ApiError> handleMissingParameter(MissingServletRequestParameterException exception) {
        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(new ApiError(
                        "invalid_place_search_request",
                        "검색어와 검색 범주가 필요합니다."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleInvalidBody() {
        return handlePlaceSearchException(PlaceSearchException.invalidRequest("장소 검색 형식을 다시 확인해 주세요."));
    }

    private record ApiError(String error, String message) {
    }
}
