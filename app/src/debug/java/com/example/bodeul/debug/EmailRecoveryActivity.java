package com.example.bodeul.debug;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.data.coreapi.PreviewEmailRecovery;
import com.example.bodeul.ui.auth.PasswordRecoveryActivity;
import com.google.firebase.FirebaseApp;

public final class EmailRecoveryActivity extends PasswordRecoveryActivity {
    @Override protected PasswordRecovery provideRecovery() {
        String url = getString(R.string.bodeul_core_api_base_url);
        if (BuildConfig.EMAIL_RECOVERY_PREVIEW && !BuildConfig.PHONE_SIGNUP_EMULATOR
                && PreviewEmailRecovery.isPreview(url) && !FirebaseApp.getApps(this).isEmpty()) {
            try {
                FirebaseApp app = FirebaseApp.getInstance();
                if ("bodeul-dev".equals(app.getOptions().getProjectId())) return new PreviewEmailRecovery(url, app);
            } catch (IllegalStateException unavailable) {
                // 기본 프로젝트가 초기화되지 않았다면 다른 앱의 인증을 대신 쓰지 않는다.
            }
        }
        return (address, callback) -> callback.accept(PasswordRecovery.Result.UNAVAILABLE);
    }
}
