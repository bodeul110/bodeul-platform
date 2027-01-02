package com.example.bodeul.data.coreapi;

import android.content.Context;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;

public final class CoreApiAndroidRelease {
    public enum Channel { TEAM, PLAY, FIREBASE }

    public record Release(int versionCode, Channel channel) {
        public Release {
            if (versionCode < 1 || versionCode > 2_100_000_000 || channel == null)
                throw new IllegalArgumentException();
        }
        public boolean newerThan(int installed) { return versionCode > installed; }
    }

    private CoreApiAndroidRelease() {}

    public static void load(Context context, String uid, RepositoryCallback<Release> callback) {
        CoreApiAuthenticatedClient client = new CoreApiAuthenticatedClient(context.getApplicationContext());
        client.executeForAccount(uid, (token, proof) -> {
            var result = client.requestJson("GET", "/api/account/preview-android-release", null, token, proof);
            if (!(result.get("versionCode") instanceof Integer code)) throw new IllegalArgumentException();
            return new Release(code, Channel.valueOf(result.getString("channel")));
        }, callback, context.getString(R.string.finish_version_unavailable), "개발 앱 버전 조회");
    }
}
