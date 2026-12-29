package com.bodeul.core.auth;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

final class ResendRecoveryMail {
    private final String key;
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    ResendRecoveryMail(String key, ObjectMapper json) {
        if (!key.matches("re_[A-Za-z0-9_-]{8,}")) {
            throw new IllegalArgumentException("인증 메일 발송 설정을 확인하세요.");
        }
        this.key = key;
        this.json = json;
    }

    HttpRequest message(String email, String code, UUID session) throws IOException {
        String text = """
                보들 비밀번호 찾기 인증번호는 %s 입니다.

                요청한 앱에서 3분 안에 입력해 주세요. 다시 요청했다면 가장 최근 번호만 사용할 수 있습니다.
                다른 사람에게 번호를 알려주지 마세요. 직접 요청하지 않았다면 이 메일을 무시해 주세요.
                """.formatted(code);
        String body = json.writeValueAsString(Map.of(
                "from", "보들 <noreply@auth.bodeul.kr>", "to", List.of(email),
                "subject", "보들 비밀번호 찾기 인증번호", "text", text));
        return HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .header("User-Agent", "bodeul-core-preview/1")
                .header("Authorization", "Bearer " + key)
                .header("Idempotency-Key", "recovery/" + session)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    boolean send(String email, String code, UUID session) throws IOException, InterruptedException {
        int status = client.send(message(email, code, session), HttpResponse.BodyHandlers.discarding()).statusCode();
        return status >= 200 && status < 300;
    }
}
