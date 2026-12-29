package com.example.bodeul.debug;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.ui.profile.AccountPasswordActivity;

public final class AccountPasswordPreviewActivity extends AccountPasswordActivity {
    @Override protected AuthRepository provideAuthRepository() {
        return ProfilePreviewDependencies.requireAuth();
    }
}
