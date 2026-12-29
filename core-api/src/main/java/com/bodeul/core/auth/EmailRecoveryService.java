package com.bodeul.core.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class EmailRecoveryService {
    private static final Logger LOG = LoggerFactory.getLogger(EmailRecoveryService.class);
    private final SecureRandom random = new SecureRandom();
    private final EmailRecoveryRepository repository;
    private final FirebaseRecoveryAccount accounts;
    private final ResendRecoveryMail mail;
    private final SecretKeySpec key;
    private final Executor deliveries;

    EmailRecoveryService(EmailRecoveryRepository repository, FirebaseRecoveryAccount accounts,
            ResendRecoveryMail mail, byte[] secret, Executor deliveries) {
        if (secret.length != 32) throw new IllegalArgumentException("인증번호 보호 키 설정을 확인하세요.");
        this.repository = repository;
        this.accounts = accounts;
        this.mail = mail;
        this.key = new SecretKeySpec(secret, "HmacSHA256");
        this.deliveries = deliveries;
    }

    Map<String, String> request(String email, RecoveryDevice device) {
        UUID id = UUID.randomUUID();
        if (!repository.reserve(id, tag("address", email))) return Map.of("error", "limited");

        // Cloud Run에서 요청 처리 중에 발송하되, 가입 여부나 발송 지연에 따라 응답 시점을 바꾸지 않는다.
        CompletableFuture<Void> delivery = CompletableFuture.runAsync(() -> deliver(email, id, device), deliveries);
        CompletableFuture<Void> window = new CompletableFuture<>();
        window.completeOnTimeout(null, 4, TimeUnit.SECONDS).join();
        if (!delivery.isDone()) LOG.warn("인증 메일 전송이 응답 대기 시간을 넘겼습니다.");
        return Map.of("session", id.toString());
    }

    private void deliver(String email, UUID id, RecoveryDevice device) {
        try {
            var uid = accounts.eligibleUid(email);
            if (uid.isEmpty()) return;
            String digits = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            if (mail.send(email, digits, id)) {
                repository.activate(id, tag(id + ":" + device.encoded(), digits), tag("uid", uid.get()));
            } else {
                LOG.warn("인증 메일 전송이 거절됐습니다.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            LOG.warn("인증 메일을 발급하지 못했습니다.");
        }
    }

    Map<String, String> verify(String email, UUID id, String digits, RecoveryDevice device) {
        String result = repository.consume(id, tag("address", email), tag(id + ":" + device.encoded(), digits));
        if ("wrong".equals(result)) return Map.of("error", "wrong");
        if ("expired".equals(result)) return Map.of("error", "expired");
        try {
            byte[] expected = HexFormat.of().parseHex(result);
            var uid = accounts.eligibleUid(email);
            if (uid.isPresent() && MessageDigest.isEqual(expected, tag("uid", uid.get()))) {
                String action = accounts.resetAction(email);
                // Firebase가 이메일로 링크를 생성하는 사이에 주소 주인이 바뀐 경우에도 반환하지 않는다.
                if (uid.equals(accounts.eligibleUid(email))) return Map.of("sealedAction", device.seal(action));
            }
            return Map.of("error", "expired");
        } catch (Exception unavailable) {
            LOG.warn("인증번호 확인 후 비밀번호 재설정 준비에 실패했습니다.");
            return Map.of("error", "unavailable");
        }
    }

    private byte[] tag(String purpose, String value) {
        try {
            Mac mac = Mac.getInstance(key.getAlgorithm());
            mac.init(key);
            return mac.doFinal((purpose + ":" + value).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("인증번호 보호 기능을 사용할 수 없습니다.");
        }
    }
}
