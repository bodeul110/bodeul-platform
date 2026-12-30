package com.example.bodeul.firebase;

import android.app.Application;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;

/**
 * 통합 개발 검수본과 릴리스는 각 빌드의 Firebase 프로젝트에서 Play Integrity로 인증한다.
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
                PlayIntegrityAppCheckProviderFactory.getInstance()
        );
        firebaseAppCheck.setTokenAutoRefreshEnabled(true);
    }
}
