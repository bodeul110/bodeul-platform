package com.bodeul.core.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.FieldMask;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.cloud.FirestoreClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("preview & database & !production")
@ConditionalOnProperty(name = "FIREBASE_PROJECT_ID", havingValue = "bodeul-dev")
public class MemberEnrollmentController {
    public static final String PATH = "/api/auth/enroll";
    private static final Set<String> TYPES = Set.of("PATIENT", "GUARDIAN", "MANAGER");
    private final JdbcTemplate jdbc;
    private final ApiErrorWriter errors;

    MemberEnrollmentController(JdbcTemplate jdbc, ApiErrorWriter errors) {
        this.jdbc = jdbc;
        this.errors = errors;
    }

    @PostMapping(PATH)
    void enroll(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().matches("Bearer [^\\s,]{1,8192}")) {
            errors.write(response, 401, "invalid_authorization", "로그인 정보를 확인해 주세요.");
            return;
        }
        boolean linked;
        try {
            var profile = resolve(headers.getFirst().substring(7));
            linked = profile != null && link(profile);
        } catch (FirebaseAuthException invalid) {
            errors.write(response, 401, "invalid_firebase_token", "다시 로그인해 주세요.");
            return;
        } catch (Exception unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            errors.write(response, 503, "enrollment_unavailable", "계정 연결을 잠시 후 다시 시도해 주세요.");
            return;
        }
        if (!linked) {
            errors.write(response, 403, "enrollment_incomplete", "가입 정보와 이메일 인증을 확인해 주세요.");
            return;
        }
        response.setContentType("application/json");
        response.getWriter().write("{\"linked\":true}");
    }

    private boolean link(ProfileData profile) {
        if (profile.choices() != null) {
            return Boolean.TRUE.equals(jdbc.queryForObject(
                    "select bodeul.enroll_preview_member_with_choices(?,?,?,?,?,?,?)", Boolean.class,
                    profile.uid(), profile.role(), profile.name(), profile.email(), profile.phone(),
                    profile.choices().collection(), profile.choices().promotions()));
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("select bodeul.enroll_new_member(?,?,?,?,?)", Boolean.class,
                profile.uid(), profile.role(), profile.name(), profile.email(), profile.phone()));
    }

    // 요청 본문에서 UID·역할·이메일을 받지 않는다. 가입 유형은 본인 생성 후 사용자 수정이 불가능하다.
    ProfileData resolve(String token) throws Exception {
        var app = FirebaseAdminConfiguration.getOrInitializeApp("bodeul-dev");
        var auth = FirebaseAuth.getInstance(app);
        var identity = auth.verifyIdToken(token, true);
        var uid = identity.getUid();
        if (!uid.matches("[a-zA-Z0-9_-]{1,128}")) return null;
        var account = auth.getUser(uid);
        if (account.isDisabled() || !account.isEmailVerified()) return null;
        var db = FirestoreClient.getFirestore(app);
        var doc = db.getAll(new DocumentReference[] { db.collection("users").document(uid) },
                FieldMask.of("name", "role", "email", "phone", "signupConsent")).get(5, TimeUnit.SECONDS).getFirst();
        return validated(uid, account.getEmail(), doc.getData());
    }

    static ProfileData validated(String uid, String email, Map<String, Object> doc) {
        if (doc == null || email == null || email.isBlank() || email.length() > 254
                || !(doc.get("email") instanceof String address) || !email.equalsIgnoreCase(address.strip())
                || !(doc.get("name") instanceof String name) || name.isBlank() || name.length() > 80
                || name.codePoints().anyMatch(Character::isISOControl)
                || !(doc.get("role") instanceof String role) || !TYPES.contains(role)) return null;
        String phone = doc.get("phone") instanceof String value ? value.replaceAll("[ -]", "") : "";
        if (!phone.matches("0[0-9]{8,10}")) return null;
        Choices choices = null;
        if (doc.get("signupConsent") instanceof Map<?, ?> terms && "dev-preview-1".equals(terms.get("version"))) {
            if (!Set.of("privacy", "service", "sensitive", "location").stream()
                    .allMatch(key -> Boolean.TRUE.equals(terms.get(key)))
                    || !(terms.get("optionalCollection") instanceof Boolean collection)
                    || !(terms.get("promotions") instanceof Boolean promotions)) return null;
            choices = new Choices(collection, promotions);
        }
        return new ProfileData(uid, role, name.strip(), email.toLowerCase(Locale.ROOT), phone, choices);
    }

    record Choices(boolean collection, boolean promotions) {}
    record ProfileData(String uid, String role, String name, String email, String phone, Choices choices) {
        ProfileData(String uid, String role, String name, String email, String phone) {
            this(uid, role, name, email, phone, null);
        }

        @Override public String toString() { return "ProfileData[비공개]"; }
    }
}
