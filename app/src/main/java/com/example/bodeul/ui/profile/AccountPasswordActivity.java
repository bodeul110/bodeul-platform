package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.User;

public class AccountPasswordActivity extends SettingsDetailActivity {
    private static final String EXPECTED_USER = "account_password_user";
    private AccountPasswordViewModel change;
    private AccountPasswordForm form;

    public static Intent createIntent(Context context, String userId) {
        return new Intent(context, AccountPasswordActivity.class).putExtra(EXPECTED_USER, userId);
    }

    @Override protected int titleResource() { return R.string.final_settings_password_change; }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        findViewById(R.id.settingsDetailTitle).setVisibility(View.GONE);
        View root = findViewById(R.id.settingsDetailRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            if (form != null && windowInsets.isVisible(WindowInsetsCompat.Type.ime())) form.revealFeedback();
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
        change = new ViewModelProvider(this).get(AccountPasswordViewModel.class);
        change.status().observe(this, status -> render());
    }

    @Override protected void showUser(User user, int attempt) {
        if (!user.getId().equals(getIntent().getStringExtra(EXPECTED_USER))) {
            showError();
            return;
        }
        auth.getAccountSignInInfo(user.getId(), new RepositoryCallback<AccountSignInInfo>() {
            @Override public void onSuccess(AccountSignInInfo info) {
                if (!isCurrent(attempt)) return;
                if (info == null || !user.getId().equals(info.getUserId()) || !change.bind(info)) {
                    showError();
                    return;
                }
                ready();
                form = new AccountPasswordForm(content, change::clearError, (current, next) -> {
                    if (isCurrent(attempt)) change.submit(auth, current, next);
                });
                render();
            }
            @Override public void onError(String message) { if (isCurrent(attempt)) showError(); }
        });
    }

    private void render() {
        if (form == null || isFinishing()) return;
        AccountPasswordViewModel.Status status = change.status().getValue();
        if (status == AccountPasswordViewModel.Status.SUCCESS) {
            Toast.makeText(this, R.string.account_password_success, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        form.render(status == AccountPasswordViewModel.Status.SENDING, change.error());
    }

    @Override protected void onPrivateStateCleared() {
        if (form != null) form.clear();
        form = null;
    }
}
