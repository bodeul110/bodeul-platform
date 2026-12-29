package com.example.bodeul.debug;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.auth.QuickStartRoleActivity;

/** 외부 인증 앱을 실행하지 않고 유형 선택과 콜백 처리를 검증한다. */
public final class QuickStartPreviewActivity extends QuickStartRoleActivity {
    final LoginFigmaPreviewActivity.RecordingAuthRepository repository =
            new LoginFigmaPreviewActivity.RecordingAuthRepository();
    User authenticatedUser;

    @Override protected AuthRepository provideAuthRepository() { return repository; }
    @Override protected void onAuthenticated(User user) { authenticatedUser = user; }
}
