package com.example.bodeul.debug;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.coreapi.CoreApiBookingRepository;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import com.example.bodeul.domain.model.User;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.AppCheckToken;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 개발 검수본에서만 실행한다. 토큰·사용자·조회 결과는 테스트 출력에 포함하지 않는다. */
@RunWith(AndroidJUnit4.class)
public final class IntegratedAppCheckTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void integratedApkExcludesDebugProvider() throws Exception {
        assumeTrue(BuildConfig.INTEGRATED_PREVIEW);
        ClassLoader loader = context.getClassLoader();
        loader.loadClass("com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory");
        try {
            loader.loadClass("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory");
            fail("통합 APK에 디버그 인증 코드가 있습니다.");
        } catch (ClassNotFoundException expected) {
            // 디버그 토큰을 별도로 등록해도 이 빌드에서 사용할 수 없어야 한다.
        }
    }

    private void requireFreshAttestation() throws Exception {
        assertTrue("통합 개발 APK가 아닙니다.", BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW);
        assertEquals("bodeul-dev", FirebaseApp.getInstance().getOptions().getProjectId());
        try {
            AppCheckToken proof = Tasks.await(FirebaseAppCheck.getInstance().getAppCheckToken(true),
                    90, TimeUnit.SECONDS);
            assertNotNull(proof);
            assertFalse(proof.getToken().isEmpty());
            assertTrue(proof.getExpireTimeMillis() > System.currentTimeMillis());
        } catch (ExecutionException failure) {
            fail("새 App Check 토큰 발급 실패:" + failureCategory(failure));
        }
    }

    private static String failureCategory(Throwable cause) {
        // 원문에 요청 정보가 섞일 수 있으므로 알려진 사유와 수치 코드만 기록한다.
        StringBuilder result = new StringBuilder();
        Pattern code = Pattern.compile("(?i)(?:code: ?|integrity api error\\s*\\(?)(-?[0-9]{1,3})\\b");
        while (cause != null) {
            result.append(' ').append(cause.getClass().getSimpleName());
            String message = String.valueOf(cause.getMessage());
            Matcher match = code.matcher(message);
            if (match.find()) result.append(" code=").append(match.group(1));
            if (message.contains("App attestation failed")) result.append(" [앱 검증 거절]");
            if (message.contains("Too many attempts")) result.append(" [재시도 제한]");
            if (message.contains("App not registered")) result.append(" [앱 미등록]");
            if (message.contains("No AppCheckProvider")) result.append(" [제공자 없음]");
            if (message.contains("API key not valid")) result.append(" [Firebase 설정 불일치]");
            cause = cause.getCause();
        }
        return result.toString();
    }

    @Test public void freshTokenWithoutLogin() throws Exception {
        assumeTrue("fresh".equals(InstrumentationRegistry.getArguments().getString("integrityProbe")));
        assertNull("미로그인 기기에서만 확인합니다.", FirebaseAuth.getInstance().getCurrentUser());
        requireFreshAttestation();
    }

    @Test public void signedInProtectedReads() throws Exception {
        String role = InstrumentationRegistry.getArguments().getString("integrityProbe");
        assumeTrue("PATIENT".equals(role) || "GUARDIAN".equals(role) || "MANAGER".equals(role));
        requireFreshAttestation();
        FirebaseUser signedIn = FirebaseAuth.getInstance().getCurrentUser();
        assertNotNull("개발 계정에 먼저 로그인하세요.", signedIn);
        User user = read("로그인 상태", ServiceLocator.provideAuthRepository(context)::getCurrentUser);
        assertTrue("계정이 변경됐습니다.", signedIn.getUid().equals(user.getId()));
        assertEquals(role, user.getRole().name());
        BookingRepository repo = ServiceLocator.provideBookingRepository(context);
        assertTrue(repo instanceof CoreApiBookingRepository);
        // 두 API는 관찰 모드에서도 App Check를 강제한다. 이력이 없는 계정은 빈 결과도 정상이다.
        this.<List<AppointmentNotice>>read("예약 알림", cb -> repo.getAppointmentNotices(user, cb));
        this.<Map<String, ChatRoomUpdate>>read("채팅 활동", cb -> repo.getChatActivity(user, cb));
        if ("MANAGER".equals(role) && BuildConfig.MATCH_PAYMENT_PREVIEW) {
            List<com.example.bodeul.domain.model.AppointmentRequest> rows =
                    read("내 예약", cb -> repo.getMyAppointmentRequests(user, cb));
            assertNotNull(com.example.bodeul.domain.model.PreviewSettlement.from(rows));
        }
    }

    private <T> T read(String label, Consumer<RepositoryCallback<T>> request) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> value = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> request.accept(new RepositoryCallback<T>() {
            @Override public void onSuccess(T result) { value.set(result); done.countDown(); }
            @Override public void onError(String message) { done.countDown(); }
        }));
        assertTrue(label + " 시간 초과", done.await(60, TimeUnit.SECONDS));
        assertNotNull(label + " 확인 실패", value.get());
        return value.get();
    }
}
