package com.example.bodeul.data.coreapi;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.google.firebase.appcheck.AppCheckToken;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Firebase ID token과 App Check token을 붙여 Core API 요청을 실행한다.
 */
final class CoreApiAuthenticatedClient {
    private static final String TAG = "BodeulCoreApi";
    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int READ_TIMEOUT_MILLIS = 20_000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_ATTACHMENT_RESPONSE_BYTES = 10 * 1024 * 1024;
    private static final String LINE_END = "\r\n";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final String baseUrl;
    private final ContentResolver contentResolver;
    private final ExecutorService executor;
    private final int responseLimit;

    CoreApiAuthenticatedClient(Context context) {
        this(context, EXECUTOR, MAX_RESPONSE_BYTES);
    }

    CoreApiAuthenticatedClient(Context context, ExecutorService executor, int responseLimit) {
        this.executor = executor;
        this.responseLimit = responseLimit;
        Context appContext = context.getApplicationContext();
        baseUrl = normalizeBaseUrl(appContext.getString(R.string.bodeul_core_api_base_url));
        contentResolver = appContext.getContentResolver();
    }

    <T> void execute(
            Operation<T> operation,
            RepositoryCallback<T> callback,
            String fallbackMessage,
            String logContext
    ) {
        execute(operation, callback, fallbackMessage, logContext, null);
    }

    <T> void executeForAccount(String expectedUid, Operation<T> operation, RepositoryCallback<T> callback,
            String fallbackMessage, String logContext) {
        if (expectedUid == null || expectedUid.isEmpty()) {
            postError(callback, "로그인 정보가 없습니다. 다시 로그인해 주세요.");
            return;
        }
        execute(operation, callback, fallbackMessage, logContext, expectedUid);
    }

    private <T> void execute(Operation<T> operation, RepositoryCallback<T> callback, String fallbackMessage,
            String logContext, @Nullable String expectedUid) {
        if (baseUrl.isEmpty()) {
            postError(callback, "Core API 주소가 설정되지 않았습니다.");
            return;
        }
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null || (expectedUid != null && !expectedUid.equals(currentUser.getUid()))) {
            postError(callback, "로그인 정보가 없습니다. 다시 로그인해 주세요.");
            return;
        }

        final String requestUid = currentUser.getUid();
        currentUser.getIdToken(false).addOnCompleteListener(idTokenTask -> {
            String idToken = idTokenTask.isSuccessful() && idTokenTask.getResult() != null
                    ? idTokenTask.getResult().getToken()
                    : "";
            if (TextUtils.isEmpty(idToken)) {
                postError(callback, "인증 정보를 가져오지 못했습니다. 다시 로그인해 주세요.");
                return;
            }

            FirebaseAppCheck.getInstance().getAppCheckToken(false).addOnCompleteListener(appCheckTask -> {
                AppCheckToken tokenResult = appCheckTask.isSuccessful()
                        ? appCheckTask.getResult()
                        : null;
                String appCheckToken = tokenResult == null ? "" : tokenResult.getToken();
                executor.execute(() -> {
                    try {
                        // 토큰 대기나 앞선 요청 처리 중 사용자가 바뀌면 이전 계정의 요청과 화면 갱신을 중단한다.
                        if (!matchesAccount(requestUid)) {
                            postError(callback, "로그인 정보가 변경되었습니다.");
                            return;
                        }
                        T result = runWithEnrollment(operation, idToken, appCheckToken, requestUid);
                        mainHandler.post(() -> {
                            if (matchesAccount(requestUid)) callback.onSuccess(result);
                            else callback.onError("로그인 정보가 변경되었습니다.");
                        });
                    } catch (ApiException exception) {
                        Log.w(TAG, logContext + " 요청 실패: HTTP " + exception.statusCode);
                        postError(callback, exception.userMessage);
                    } catch (Exception exception) {
                        Log.w(TAG, logContext + " 요청 실패: " + exception.getClass().getSimpleName());
                        postError(callback, fallbackMessage);
                    }
                });
            });
        });
    }

    private <T> T runWithEnrollment(Operation<T> operation, String idToken, String appCheckToken,
            String uid) throws Exception {
        try {
            return operation.run(idToken, appCheckToken);
        } catch (ApiException failure) {
            // 인증 필터에서 업무 처리 전 거절된 경우만 1회 재실행한다. 통신 오류나 일반 403은 재시도하지 않는다.
            if (!BuildConfig.INTEGRATED_PREVIEW || !failure.needsEnrollment()
                    || appCheckToken.isEmpty() || !matchesAccount(uid)) throw failure;
            JSONObject enrollment = requestJson("POST", "/api/auth/enroll", new JSONObject(), idToken, appCheckToken);
            if (!enrollment.optBoolean("linked") || !matchesAccount(uid)) throw failure;
            return operation.run(idToken, appCheckToken);
        }
    }

    static boolean matchesAccount(@Nullable String expectedUid) {
        if (expectedUid == null) return true;
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        return current != null && expectedUid.equals(current.getUid());
    }

    JSONObject requestJson(
            String method,
            String path,
            @Nullable JSONObject body,
            String idToken,
            @Nullable String appCheckToken
    ) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = openAuthenticatedConnection(method, path, idToken, appCheckToken);
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream outputStream = connection.getOutputStream()) {
                    outputStream.write(payload);
                }
            }
            return new JSONObject(readResponseBody(connection, responseLimit));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    JSONArray requestJsonArray(String path, String idToken, @Nullable String appCheckToken) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = openAuthenticatedConnection("GET", path, idToken, appCheckToken);
            return readJsonArrayResponse(connection);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    JSONObject requestMultipartJson(
            String path,
            String clientMessageId,
            String body,
            List<UploadPart> attachments,
            String idToken,
            @Nullable String appCheckToken
    ) throws Exception {
        Map<String, String> textParts = new LinkedHashMap<>();
        textParts.put("clientMessageId", clientMessageId);
        textParts.put("body", body == null ? "" : body);
        return requestMultipartJson(
                "POST",
                path,
                textParts,
                attachments,
                idToken,
                appCheckToken);
    }

    JSONObject requestMultipartJson(
            String method,
            String path,
            Map<String, String> textParts,
            List<UploadPart> attachments,
            String idToken,
            @Nullable String appCheckToken
    ) throws Exception {
        String boundary = "bodeul-" + UUID.randomUUID();
        HttpURLConnection connection = null;
        try {
            connection = openAuthenticatedConnection(method, path, idToken, appCheckToken);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            connection.setChunkedStreamingMode(8192);
            try (OutputStream outputStream = connection.getOutputStream()) {
                if (textParts != null) {
                    for (Map.Entry<String, String> entry : textParts.entrySet()) {
                        writeTextPart(
                                outputStream,
                                boundary,
                                entry.getKey(),
                                entry.getValue() == null ? "" : entry.getValue());
                    }
                }
                if (attachments != null) {
                    for (UploadPart attachment : attachments) {
                        writeFilePart(outputStream, boundary, attachment);
                    }
                }
                writeUtf8(outputStream, "--" + boundary + "--" + LINE_END);
            }
            return readJsonResponse(connection);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    byte[] requestRoutePart(String path, String hash, String idToken, String appCheckToken) throws Exception {
        HttpURLConnection connection = openAuthenticatedConnection("GET", path, idToken, appCheckToken);
        try {
            String tag = "\"" + hash + "\"";
            connection.setRequestProperty("Accept", "application/octet-stream");
            connection.setRequestProperty("If-Match", tag);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK || !tag.equals(connection.getHeaderField("ETag"))
                    || !"application/octet-stream".equals(connection.getContentType())) {
                throw new IOException("길안내 영상을 받을 수 없습니다.");
            }
            return readAllBytes(connection.getInputStream(), RouteVideoCache.CHUNK);
        } finally {
            connection.disconnect();
        }
    }

    byte[] requestAttachment(
            String path,
            String idToken,
            @Nullable String appCheckToken
    ) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = openAuthenticatedConnection("GET", path, idToken, appCheckToken);
            connection.setRequestProperty("Accept", "image/jpeg, image/png, application/pdf");
            int statusCode = connection.getResponseCode();
            InputStream responseStream = statusCode >= 200 && statusCode < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            if (statusCode < 200 || statusCode >= 300) {
                String responseBody = responseStream == null
                        ? ""
                        : readAll(responseStream, MAX_RESPONSE_BYTES);
                throw ApiException.fromResponse(statusCode, responseBody);
            }
            if (responseStream == null) {
                throw new IOException("Core API attachment response is empty");
            }
            return readAllBytes(responseStream, MAX_ATTACHMENT_RESPONSE_BYTES);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    <T> void postError(RepositoryCallback<T> callback, String message) {
        mainHandler.post(() -> callback.onError(message));
    }

    private HttpURLConnection openAuthenticatedConnection(
            String method,
            String path,
            String idToken,
            @Nullable String appCheckToken
    ) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        if (path.contains("/route-video")) {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
        }
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        connection.setReadTimeout(READ_TIMEOUT_MILLIS);
        connection.setRequestProperty("Authorization", "Bearer " + idToken);
        connection.setRequestProperty("Accept", "application/json");
        if (!TextUtils.isEmpty(appCheckToken)) {
            connection.setRequestProperty("X-Firebase-AppCheck", appCheckToken);
        }
        return connection;
    }

    static JSONObject readJsonResponse(HttpURLConnection connection) throws Exception {
        return new JSONObject(readResponseBody(connection));
    }

    static JSONArray readJsonArrayResponse(HttpURLConnection connection) throws Exception {
        return new JSONArray(readResponseBody(connection));
    }

    private static String readResponseBody(HttpURLConnection connection) throws Exception {
        return readResponseBody(connection, MAX_RESPONSE_BYTES);
    }

    private static String readResponseBody(HttpURLConnection connection, int limit) throws Exception {
        int statusCode = connection.getResponseCode();
        InputStream responseStream = statusCode >= 200 && statusCode < 300
                ? connection.getInputStream()
                : connection.getErrorStream();
        String responseBody = responseStream == null
                ? ""
                : readAll(responseStream, limit);
        if (statusCode < 200 || statusCode >= 300) {
            throw ApiException.fromResponse(statusCode, responseBody);
        }
        return responseBody;
    }

    private void writeTextPart(
            OutputStream outputStream,
            String boundary,
            String name,
            String value
    ) throws IOException {
        writeUtf8(outputStream, "--" + boundary + LINE_END);
        writeUtf8(outputStream, "Content-Disposition: form-data; name=\"" + name + "\""
                + LINE_END + LINE_END);
        writeUtf8(outputStream, value);
        writeUtf8(outputStream, LINE_END);
    }

    private void writeFilePart(
            OutputStream outputStream,
            String boundary,
            UploadPart attachment
    ) throws IOException {
        String safeFileName = attachment.fileName
                .replace("\\", "_")
                .replace("/", "_")
                .replace("\r", "_")
                .replace("\n", "_")
                .replace("\"", "_");
        writeUtf8(outputStream, "--" + boundary + LINE_END);
        writeUtf8(outputStream,
                "Content-Disposition: form-data; name=\"attachments\"; filename=\""
                        + safeFileName + "\"" + LINE_END);
        writeUtf8(outputStream, "Content-Type: " + attachment.contentType
                + LINE_END + LINE_END);
        long written = 0L;
        try (InputStream inputStream = contentResolver.openInputStream(attachment.fileUri)) {
            if (inputStream == null) {
                throw new IOException("Attachment stream is unavailable");
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                written += read;
                if (written > attachment.sizeBytes) {
                    throw new IOException("Attachment size changed while uploading");
                }
                outputStream.write(buffer, 0, read);
            }
        }
        if (written != attachment.sizeBytes) {
            throw new IOException("Attachment size changed while uploading");
        }
        writeUtf8(outputStream, LINE_END);
    }

    private void writeUtf8(OutputStream outputStream, String value) throws IOException {
        outputStream.write(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String fallbackErrorMessage(int statusCode) {
        if (statusCode == 401) {
            return "로그인이 만료되었습니다. 다시 로그인해 주세요.";
        }
        if (statusCode == 403) {
            return "이 정보에 접근할 권한이 없습니다.";
        }
        if (statusCode == 404) {
            return "요청한 정보를 찾지 못했습니다.";
        }
        if (statusCode == 409) {
            return "다른 변경이 먼저 반영되었습니다. 다시 불러온 뒤 시도해 주세요.";
        }
        return "서버에 일시적으로 연결하지 못했습니다.";
    }

    private static String readAll(InputStream inputStream, int maxBytes) throws IOException {
        return new String(readAllBytes(inputStream, maxBytes), StandardCharsets.UTF_8);
    }

    private static byte[] readAllBytes(InputStream inputStream, int maxBytes) throws IOException {
        try (InputStream stream = new BufferedInputStream(inputStream);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                if (outputStream.size() + read > maxBytes) {
                    throw new IOException("Core API response is too large");
                }
                outputStream.write(buffer, 0, read);
            }
            return outputStream.toByteArray();
        }
    }

    private static String optText(JSONObject object, String key) {
        if (object == null || object.isNull(key)) {
            return "";
        }
        return normalizeText(object.optString(key, ""));
    }

    private String normalizeBaseUrl(String value) {
        String normalized = normalizeText(value);
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    interface Operation<T> {
        T run(String idToken, @Nullable String appCheckToken) throws Exception;
    }

    static final class UploadPart {
        private final Uri fileUri;
        private final String fileName;
        private final String contentType;
        private final long sizeBytes;

        UploadPart(Uri fileUri, String fileName, String contentType, long sizeBytes) {
            this.fileUri = fileUri;
            this.fileName = fileName;
            this.contentType = contentType;
            this.sizeBytes = sizeBytes;
        }
    }

    static final class ApiException extends Exception {
        private final int statusCode;
        private final String userMessage;
        private final String errorCode;

        ApiException(int statusCode, String userMessage) {
            this(statusCode, userMessage, "");
        }

        private ApiException(int statusCode, String userMessage, String errorCode) {
            super("Core API request failed: " + statusCode);
            this.statusCode = statusCode;
            this.userMessage = userMessage;
            this.errorCode = errorCode;
        }

        static ApiException fromResponse(int statusCode, String body) {
            try {
                JSONObject error = new JSONObject(body);
                String message = optText(error, "message");
                return new ApiException(statusCode, message.isEmpty() ? fallbackErrorMessage(statusCode) : message,
                        optText(error, "error"));
            } catch (JSONException ignored) {
                // 프록시 오류 등은 서버의 업무 오류로 판단하지 않는다.
            }
            return new ApiException(statusCode, fallbackErrorMessage(statusCode));
        }

        boolean needsEnrollment() {
            return statusCode == 403 && "role_not_found".equals(errorCode);
        }

        String getErrorCode() {
            return errorCode;
        }

        int getStatusCode() {
            return statusCode;
        }

        String getUserMessage() {
            return userMessage;
        }
    }
}
