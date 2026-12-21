package com.example.bodeul.data.coreapi;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Iterator;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Firebase 인증 헤더를 쓰는 Core API 연결과 서명된 파일 전송을 분리한다. */
final class VoiceRecordingUpload {
    private VoiceRecordingUpload() {}

    static URI checkedTarget(JSONObject upload, UUID session, UUID draft, long bytes)
            throws JSONException, IOException {
        URI target = URI.create(upload.getString("url"));
        JSONObject headers = upload.getJSONObject("headers");
        String path = target.getRawPath();
        String suffix = "/voice-report-drafts/" + session + "/" + draft + ".m4a";
        if (!"PUT".equals(upload.getString("method")) || !"https".equals(target.getScheme())
                || !"storage.googleapis.com".equals(target.getHost()) || target.getPort() != -1
                || target.getRawUserInfo() != null || target.getRawFragment() != null
                || target.getRawQuery() == null || !path.endsWith(suffix)
                || !path.substring(0, path.length() - suffix.length()).matches("/bodeul-dev-voice-[a-z0-9-]+")
                || headers.length() != 3 || !"audio/mp4".equals(headers.getString("Content-Type"))
                || !"0".equals(headers.getString("x-goog-if-generation-match"))
                || !("1," + bytes).equals(headers.getString("x-goog-content-length-range"))) {
            throw new IOException("녹음 업로드 주소 또는 요청 형식이 올바르지 않습니다.");
        }
        return target;
    }

    static void put(JSONObject upload, UUID session, UUID draft, File file, BooleanSupplier active)
            throws Exception {
        long size = file.length();
        URI target = checkedTarget(upload, session, draft, size);
        HttpURLConnection connection = (HttpURLConnection) target.toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(45_000);
            connection.setRequestMethod("PUT");
            connection.setFixedLengthStreamingMode(size);
            connection.setDoOutput(true);
            JSONObject headers = upload.getJSONObject("headers");
            for (Iterator<String> keys = headers.keys(); keys.hasNext();) {
                String name = keys.next();
                connection.setRequestProperty(name, headers.getString(name));
            }
            try (FileInputStream input = new FileInputStream(file);
                 OutputStream output = connection.getOutputStream()) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (!active.getAsBoolean()) throw new IOException("녹음 전송 계정이 변경되었습니다.");
                    output.write(buffer, 0, count);
                }
            }
            int code = connection.getResponseCode();
            // PUT 성공 뒤 응답만 유실된 재시도: 덮어쓰지 않고 Core API가 원본 크기를 다시 검증한다.
            if ((code < 200 || code >= 300) && code != 412) throw new IOException("녹음을 올리지 못했습니다.");
        } finally {
            connection.disconnect();
        }
    }
}
