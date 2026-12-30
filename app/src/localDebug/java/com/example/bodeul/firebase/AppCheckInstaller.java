package com.example.bodeul.firebase;

import android.app.Application;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;

/**
 * 개발자가 직접 설치하는 일반 Debug에서만 등록된 디버그 토큰을 사용한다.
 */
public final class AppCheckInstaller {
    private AppCheckInstaller() {
    }

    public static void installIfConfigured(Application application) {
        FirebaseApp firebaseApp = FirebaseApp.initializeApp(application);
        if (firebaseApp == null) {
            return;
        }

        FirebaseAppCheck firebaseAppCheck = FirebaseAppCheck.getInstance();
        firebaseAppCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
        );
        firebaseAppCheck.setTokenAutoRefreshEnabled(true);
    }
}
