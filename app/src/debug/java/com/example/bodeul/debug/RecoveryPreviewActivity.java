package com.example.bodeul.debug;

import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.ui.auth.PasswordRecoveryActivity;

/** 계측 테스트에서 외부 메일을 발송하지 않고 동일한 로그인 저장소 계약을 검사한다. */
public final class RecoveryPreviewActivity extends PasswordRecoveryActivity {
    @Override protected PasswordRecovery provideRecovery() {
        return PasswordRecovery.byLink(new LoginFigmaPreviewActivity.RecordingAuthRepository());
    }
}
