package com.example.bodeul.debug;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.data.firebase.LocalPasswordRecovery;
import com.example.bodeul.ui.auth.PasswordRecoveryActivity;

public final class LocalRecoveryActivity extends PasswordRecoveryActivity {
    @Override protected PasswordRecovery provideRecovery() {
        if (!BuildConfig.PHONE_SIGNUP_EMULATOR) {
            return (address, callback) -> callback.accept(PasswordRecovery.Result.UNAVAILABLE);
        }
        return new LocalPasswordRecovery(getApplicationContext());
    }
}
