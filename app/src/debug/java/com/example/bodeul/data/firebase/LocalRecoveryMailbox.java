package com.example.bodeul.data.firebase;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import com.example.bodeul.BuildConfig;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** ADB가 전달하는 가상 계정 전용 소켓이다. 일반 앱의 네트워크에는 연결하지 않는다. */
public final class LocalRecoveryMailbox {
    private LocalRecoveryMailbox() {}

    public static JSONObject exchange(String path, JSONObject input) throws Exception {
        if (!BuildConfig.PHONE_SIGNUP_EMULATOR || !input.getString("email").endsWith("@example.invalid")) {
            throw new IOException("가상 계정 전용입니다.");
        }
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress("bodeul-recovery", LocalSocketAddress.Namespace.ABSTRACT));
            int uid = socket.getPeerCredentials().getUid();
            if (uid != 2000 && uid != 0) throw new IOException("ADB 연결을 확인하세요.");
            socket.setSoTimeout(15000);
            byte[] request = (input.put("path", "/" + path).toString() + "\n").getBytes(StandardCharsets.UTF_8);
            socket.getOutputStream().write(request);
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            for (int b; (b = in.read()) != -1 && line.size() < 4096;) {
                if (b == '\n') return new JSONObject(line.toString("UTF-8"));
                line.write(b);
            }
            throw new IOException("가상 메일함 응답을 확인하세요.");
        }
    }
}
