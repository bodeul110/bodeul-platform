package com.bodeul.core.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * 분석 작업기 창구만 맡는 인증. 사용자(Firebase) 인증과 섞지 않는다.
 * 이 경로에는 작업기 열쇠만 통하고, 작업기 열쇠는 이 경로 밖에서는 아무 권한도 주지 않는다.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class VoiceWorkerAuthenticationFilter extends OncePerRequestFilter {

    public static final String PATH_PREFIX = "/api/internal/voice-analysis/";
    public static final String ROLE = "VOICE_WORKER";

    private static final String BEARER_PREFIX = "Bearer ";
    private static final int MIN_KEY_LENGTH = 32;

    private final byte[] workerKey;
    private final ApiErrorWriter errorWriter;

    public VoiceWorkerAuthenticationFilter(
            @Value("${bodeul.voice-analysis.worker-key:}") String configuredKey,
            ApiErrorWriter errorWriter) {
        String key = configuredKey == null ? "" : configuredKey.trim();
        // 짧은 열쇠는 설정하지 않은 것으로 본다. 약한 열쇠로 창구가 열리는 일을 막는다.
        this.workerKey = key.length() < MIN_KEY_LENGTH ? null : key.getBytes(StandardCharsets.UTF_8);
        this.errorWriter = errorWriter;
    }

    public static boolean isWorkerPath(HttpServletRequest request) {
        // 서블릿 경로는 서블릿이 어떻게 걸려 있느냐에 따라 비어 있을 수 있다. 앱 안에서의 경로로 판단한다.
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request).startsWith(PATH_PREFIX);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isWorkerPath(request);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (workerKey == null) {
            errorWriter.write(
                    response,
                    HttpStatus.SERVICE_UNAVAILABLE.value(),
                    "voice_analysis_not_configured",
                    "음성 분석 작업기 창구가 아직 설정되지 않았습니다.");
            return;
        }

        List<String> authorizationHeaders = Collections.list(request.getHeaders("Authorization"));
        String presented = authorizationHeaders.size() == 1
                ? extractBearerToken(authorizationHeaders.getFirst())
                : null;
        if (presented == null
                || !MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8), workerKey)) {
            response.setHeader("WWW-Authenticate", "Bearer");
            errorWriter.write(
                    response,
                    HttpStatus.UNAUTHORIZED.value(),
                    "invalid_worker_key",
                    "작업기 열쇠가 없거나 틀립니다.");
            return;
        }

        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                "voice-worker",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + ROLE)));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        filterChain.doFilter(request, response);
    }

    private static String extractBearerToken(String authorization) {
        if (authorization == null
                || !authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
