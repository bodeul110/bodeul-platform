package com.example.bodeul.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 로그아웃 진입점을 유지하면서 인증 방식에 맞는 시점에 사용자 유형을 받는다.
 */
public class RoleSelectionActivity extends AppCompatActivity {
    private static final int ADMIN_ENTRY_REQUIRED_TAPS = 5;
    private static final long ADMIN_ENTRY_RESET_WINDOW_MS = 1_500L;

    private EntryFlowCoordinator entryFlowCoordinator;
    private boolean navigating;
    private long lastAdminEntryTapAtMillis;
    private int adminEntryTapCount;
    private boolean launchResolutionInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_role_selection);
        AuthScreenInsets.apply(findViewById(R.id.scrollRoleSelection));
        entryFlowCoordinator = new EntryFlowCoordinator(this);
        findViewById(R.id.imageRoleLogo).setOnClickListener(view -> handleAdminEntryTap());
        View.OnClickListener login = view -> navigate(LoginActivity.createMemberIntent(this));
        findViewById(R.id.buttonEntryEmail).setOnClickListener(login);
        findViewById(R.id.buttonEntryLogin).setOnClickListener(login);
        findViewById(R.id.buttonSocialKakao).setOnClickListener(view ->
                navigate(QuickStartRoleActivity.createIntent(this, QuickStartRoleActivity.Provider.KAKAO)));
        findViewById(R.id.buttonSocialGoogle).setOnClickListener(view ->
                navigate(QuickStartRoleActivity.createIntent(this, QuickStartRoleActivity.Provider.GOOGLE)));
        findViewById(R.id.buttonSocialApple).setOnClickListener(view -> new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.final_login_apple_unavailable)
                .setPositiveButton(android.R.string.ok, null).show());
    }

    @Override protected void onResume() {
        super.onResume();
        navigating = false;
    }

    private void navigate(Intent destination) {
        if (navigating || isFinishing()) return;
        navigating = true;
        startActivity(destination);
    }

    @Override
    protected void onStart() {
        super.onStart();
        resolveLaunchIntent();
    }

    private void resolveLaunchIntent() {
        if (launchResolutionInFlight) {
            return;
        }
        launchResolutionInFlight = true;
        entryFlowCoordinator.resolveLaunchIntent(intent -> {
            launchResolutionInFlight = false;
            if (navigating || isFinishing() || isDestroyed() || shouldStayOnRoleSelection(intent)) {
                return;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    private boolean shouldStayOnRoleSelection(Intent intent) {
        return intent.getComponent() != null
                && RoleSelectionActivity.class.getName().equals(intent.getComponent().getClassName());
    }

    private void handleAdminEntryTap() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastAdminEntryTapAtMillis > ADMIN_ENTRY_RESET_WINDOW_MS) {
            adminEntryTapCount = 0;
        }

        adminEntryTapCount++;
        lastAdminEntryTapAtMillis = now;
        if (adminEntryTapCount < ADMIN_ENTRY_REQUIRED_TAPS) {
            return;
        }

        adminEntryTapCount = 0;
        Toast.makeText(this, R.string.toast_admin_entry_opened, Toast.LENGTH_SHORT).show();
        navigate(LoginActivity.createIntent(this, UserRole.ADMIN));
    }
}
