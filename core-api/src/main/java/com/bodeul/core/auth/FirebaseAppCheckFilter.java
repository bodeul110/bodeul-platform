package com.bodeul.core.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class FirebaseAppCheckFilter extends OncePerRequestFilter {

    static final String APP_CHECK_HEADER = "X-Firebase-AppCheck";
    private static final int MAX_TOKEN_LENGTH = 8192;
    private static final Logger LOGGER = LoggerFactory.getLogger(FirebaseAppCheckFilter.class);

    private final AppCheckTokenVerifier tokenVerifier;
    private final ApiErrorWriter errorWriter;
    private final Mode mode;

    public FirebaseAppCheckFilter(
            AppCheckTokenVerifier tokenVerifier,
            ApiErrorWriter errorWriter,
            @Value("${bodeul.app-check.mode:off}") String configuredMode) {
        this.tokenVerifier = tokenVerifier;
        this.errorWriter = errorWriter;
        this.mode = Mode.from(configuredMode);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        // 분석 작업기 창구에는 사용자 토큰이 아니라 작업기 열쇠가 온다. 그쪽 필터가 맡는다.
        return "/health".equals(path) || path.startsWith("/health/")
                || VoiceWorkerAuthenticationFilter.isWorkerPath(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        // 관찰 모드에서도 위치 등 민감한 경로는 검증을 통과해야 한다.
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        boolean required = path.contains("/voice-report-drafts")
                || path.equals("/api/account/preview-choices")
                || path.equals("/api/account/preview-android-release")
                || path.contains("/patient-location")
                || path.contains("/route-video")
                || path.endsWith("/step-note")
                || path.startsWith("/api/companion-sessions/chat-activity")
                || path.startsWith("/api/places/visit")
                || path.equals("/api/appointments/guardian-booking/drafts/preview-with-care")
                || (path.startsWith("/api/appointments/guardian-booking/drafts/guardians/")
                    && path.endsWith("/preview-approvals"))
                || (path.startsWith("/api/appointments/") && (path.endsWith("/instructions")
                    || path.endsWith("/cancel-with-reason")
                    || path.endsWith("/care-details") || path.endsWith("/manager-profile")
                    || "true".equals(request.getParameter("includeCareDetails"))))
                || path.startsWith("/api/appointments/notifications")
                || path.startsWith("/api/appointments/manager-matches")
                || path.startsWith("/api/appointments/match-payment-preview");
        if ((!required && mode == Mode.OFF) || !hasAuthenticatedUser()) {
            filterChain.doFilter(request, response);
            return;
        }

        VerificationResult result = verify(request);
        if (!required && mode == Mode.OBSERVE) {
            LOGGER.info(
                    "app_check_verdict={} app_id={} path={}",
                    result.verdict().logValue,
                    result.appId() == null ? "-" : result.appId(),
                    request.getServletPath());
            filterChain.doFilter(request, response);
            return;
        }

        switch (result.verdict()) {
            case VALID -> filterChain.doFilter(request, response);
            case MISSING -> errorWriter.write(
                    response,
                    HttpStatus.UNAUTHORIZED.value(),
                    "missing_app_check",
                    "X-Firebase-AppCheck 헤더가 필요합니다.");
            case INVALID -> errorWriter.write(
                    response,
                    HttpStatus.UNAUTHORIZED.value(),
                    "invalid_app_check",
                    "Firebase App Check token 검증에 실패했습니다.");
            case UNAVAILABLE -> errorWriter.write(
                    response,
                    HttpStatus.SERVICE_UNAVAILABLE.value(),
                    "app_check_not_configured",
                    "Firebase App Check token 검증기가 아직 설정되지 않았습니다.");
        }
    }

    // 로그인 전이므로 일반 사용자 필터의 관찰 모드와 관계없이 직접 검증한다.
    public boolean allowsPreviewAndroid(HttpServletRequest request) {
        VerificationResult result = verify(request);
        return result.verdict() == Verdict.VALID && result.appId().startsWith("1:533563500316:android:");
    }

    private VerificationResult verify(HttpServletRequest request) {
        List<String> headers = Collections.list(request.getHeaders(APP_CHECK_HEADER));
        if (headers.isEmpty()) {
            return new VerificationResult(Verdict.MISSING, null);
        }
        if (headers.size() != 1) {
            return new VerificationResult(Verdict.INVALID, null);
        }

        String token = headers.getFirst();
        if (token == null
                || token.isBlank()
                || token.length() > MAX_TOKEN_LENGTH
                || token.chars().anyMatch(Character::isWhitespace)) {
            return new VerificationResult(Verdict.INVALID, null);
        }

        try {
            AppCheckTokenVerifier.VerifiedToken verifiedToken = tokenVerifier.verify(token);
            return new VerificationResult(Verdict.VALID, verifiedToken.appId());
        } catch (AppCheckTokenVerifier.InvalidTokenException exception) {
            return new VerificationResult(Verdict.INVALID, null);
        } catch (AppCheckTokenVerifier.UnavailableException exception) {
            return new VerificationResult(Verdict.UNAVAILABLE, null);
        }
    }

    private boolean hasAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    enum Mode {
        OFF,
        OBSERVE,
        ENFORCE;

        static Mode from(String configuredMode) {
            String normalized = configuredMode == null
                    ? ""
                    : configuredMode.trim().toUpperCase(Locale.ROOT);
            try {
                return Mode.valueOf(normalized);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(
                        "bodeul.app-check.mode는 off, observe, enforce 중 하나여야 합니다.");
            }
        }
    }

    private enum Verdict {
        VALID("valid"),
        MISSING("missing"),
        INVALID("invalid"),
        UNAVAILABLE("unavailable");

        private final String logValue;

        Verdict(String logValue) {
            this.logValue = logValue;
        }
    }

    private record VerificationResult(Verdict verdict, String appId) {
    }
}
