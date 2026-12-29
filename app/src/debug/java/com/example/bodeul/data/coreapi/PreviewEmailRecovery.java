package com.example.bodeul.data.coreapi;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.firebase.FirebaseCodeRecovery;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;

/** 로그인 전 요청에는 사용자 토큰 대신 개발 앱의 App Check만 첨부한다. */
public final class PreviewEmailRecovery extends FirebaseCodeRecovery {
    private final String base;
    private final FirebaseApp app;
    private volatile RecoveryDeviceKey device;

    @Override public void clear() {
        super.clear();
        device = null;
    }

    public PreviewEmailRecovery(String base, FirebaseApp app) {
        super(FirebaseAuth.getInstance(app));
        this.base = base;
        this.app = app;
    }

    public static boolean isPreview(String base) {
        return "https://bodeul-core-api-preview-cyvvxy3kia-an.a.run.app".equals(base)
                || "https://bodeul-core-api-preview-533563500316.asia-northeast1.run.app".equals(base);
    }

    @Override protected JSONObject exchange(String path, JSONObject body) throws Exception {
        if (!BuildConfig.EMAIL_RECOVERY_PREVIEW || BuildConfig.PHONE_SIGNUP_EMULATOR || !isPreview(base)
                || !"bodeul-dev".equals(app.getOptions().getProjectId())
                || !("request".equals(path) || "verify".equals(path))) {
            return new JSONObject();
        }
        String proof = Tasks.await(FirebaseAppCheck.getInstance(app).getAppCheckToken(false),
                12, TimeUnit.SECONDS).getToken();
        if (proof == null || proof.isEmpty()) return new JSONObject();
        RecoveryDeviceKey current = "request".equals(path) ? new RecoveryDeviceKey() : device;
        if (current == null) return new JSONObject().put("error", "expired");
        body.put("device", current.encoded());
        URL url = new URL(base + "/api/auth/password-recovery/" + path);
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(18000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("X-Firebase-AppCheck", proof);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setDoOutput(true);
            byte[] content = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(content.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(content);
            }
            JSONObject reply = CoreApiAuthenticatedClient.readJsonResponse(connection);
            if ("request".equals(path)) {
                device = current;
                return new JSONObject().put("session", reply.getString("session"));
            }
            device = null;
            return new JSONObject().put("action", current.open(reply.getString("sealedAction")));
        } catch (CoreApiAuthenticatedClient.ApiException failure) {
            return new JSONObject().put("error", failure.getErrorCode());
        } finally {
            connection.disconnect();
        }
    }
}
