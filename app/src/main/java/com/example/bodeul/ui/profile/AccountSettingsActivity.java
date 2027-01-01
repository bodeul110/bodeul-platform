package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.MemberChoices;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.manager.ManagerSupportActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class AccountSettingsActivity extends SettingsDetailActivity {
    private AccountSettingsBinder binder;
    private MemberChoicesFlow choices;
    private AccountSignInInfo account;
    private AccountPasswordResetViewModel reset;
    private boolean showingResetNotice;
    private boolean changingGoogle;
    public static Intent createIntent(Context context) { return new Intent(context, AccountSettingsActivity.class); }
    @Override protected int titleResource() { return R.string.final_settings_account_title; }
    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        reset = new ViewModelProvider(this).get(AccountPasswordResetViewModel.class);
        reset.status().observe(this, status -> renderResetStatus());
    }
    @Override protected void showUser(User user, int attempt) {
        reset.bind(user.getId());
        auth.getAccountSignInInfo(user.getId(), new RepositoryCallback<AccountSignInInfo>() {
            @Override public void onSuccess(AccountSignInInfo info) {
                if (!isCurrent(attempt)) return;
                if (info == null || !user.getId().equals(info.getUserId())) { showError(); return; }
                ready();
                account = info;
                binder = new AccountSettingsBinder(content, info, new AccountSettingsBinder.Actions() {
                    @Override public void changePassword() {
                        if (isCurrent(attempt) && account == info && info.canResetPassword()
                                && reset.status().getValue() == AccountPasswordResetViewModel.Status.IDLE) {
                            startActivity(AccountPasswordActivity.createIntent(AccountSettingsActivity.this, info.getUserId()));
                        }
                    }
                    @Override public void resetPassword() { confirmPasswordReset(); }
                    @Override public void consent(MemberChoices.Field field) {
                        if (!isCurrent(attempt)) return;
                        if (choices != null) { choices.toggle(field); return; }
                        explainSupport(R.string.final_settings_optional_terms, R.string.final_settings_consent_unavailable);
                    }
                    @Override public void link(AccountSignInInfo.Provider provider) {
                        if (!isCurrent(attempt) || account != info || changingGoogle) return;
                        if (provider == AccountSignInInfo.Provider.GOOGLE && info.canManageGoogle()) {
                            confirmGoogleChange(info, attempt);
                        } else {
                            message(R.string.final_settings_link_heading, provider == AccountSignInInfo.Provider.GOOGLE
                                    ? R.string.google_link_unavailable : R.string.final_settings_link_unavailable);
                        }
                    }
                    @Override public void withdraw() {
                        if (!isCurrent(attempt)) return;
                        if (choices != null) { choices.toggle(MemberChoices.Field.WITHDRAWAL); return; }
                        explainSupport(R.string.final_settings_withdraw, R.string.final_settings_withdraw_unavailable);
                    }
                });
                var repository = provideChoices();
                if (repository != null) {
                    choices = new MemberChoicesFlow(AccountSettingsActivity.this, attempt, user.getId(), repository, binder::choices);
                    choices.load();
                }
                renderResetStatus();
            }
            @Override public void onError(String message) { if (isCurrent(attempt)) showError(); }
        });
    }
    @Override protected void onPrivateStateCleared() {
        binder = null; choices = null; account = null; showingResetNotice = false;
    }
    private void confirmGoogleChange(AccountSignInInfo info, int attempt) {
        if (reset.status().getValue() != AccountPasswordResetViewModel.Status.IDLE) return;
        dismissDialog();
        boolean unlink = info.has(AccountSignInInfo.Provider.GOOGLE);
        View form = getLayoutInflater().inflate(R.layout.dialog_google_link_password, content, false);
        EditText password = form.findViewById(R.id.googleLinkPassword);
        dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.google_link_title)
                .setMessage(unlink ? R.string.google_link_disconnect_confirm : R.string.google_link_confirm)
                .setView(form).setNegativeButton(R.string.final_settings_cancel, null)
                .setPositiveButton(unlink ? R.string.google_link_disconnect : R.string.google_link_start, null)
                .setOnDismissListener(ignored -> password.setText(null)).create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!isCurrent(attempt) || changingGoogle || account != info) return;
            if (password.length() == 0) {
                password.setError(getString(R.string.google_link_password));
                return;
            }
            String current = password.getText().toString();
            password.setText(null);
            dismissDialog();
            changingGoogle = true;
            renderResetStatus();
            auth.changeGoogleLink(this, info, current, new RepositoryCallback<>() {
                @Override public void onSuccess(Void result) {
                    finishChange(getString(unlink ? R.string.google_link_removed : R.string.google_link_done));
                }
                @Override public void onError(String message) { finishChange(message); }
                private void finishChange(String text) {
                    changingGoogle = false;
                    // 구글 선택 창에서 돌아오며 화면 세대가 바뀌어도 같은 사용자만 다시 읽는다.
                    if (isFinishing() || isDestroyed() || user == null || !info.getUserId().equals(user.getId())) return;
                    Toast.makeText(AccountSettingsActivity.this, text, Toast.LENGTH_LONG).show();
                    reload();
                }
            });
        });
    }
    private void confirmPasswordReset() {
        if (account == null || !account.canResetPassword() || reset.status().getValue() != AccountPasswordResetViewModel.Status.IDLE) return;
        AccountSignInInfo confirmed = account;
        int attempt = currentAttempt();
        dismissDialog();
        dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.final_settings_password_change)
                .setMessage(getString(R.string.final_settings_password_confirm, confirmed.getEmail()))
                .setNegativeButton(R.string.final_settings_cancel, null)
                .setPositiveButton(R.string.final_settings_password_send, (view, which) -> {
                    if (isCurrent(attempt) && account == confirmed) reset.send(auth, confirmed);
                }).show();
    }
    private void renderResetStatus() {
        if (binder == null || account == null) return;
        AccountPasswordResetViewModel.Status status = reset.status().getValue();
        binder.setSending(status == AccountPasswordResetViewModel.Status.SENDING, changingGoogle);
        if (status == AccountPasswordResetViewModel.Status.SENT || status == AccountPasswordResetViewModel.Status.FAILED) {
            if (showingResetNotice) return;
            int attempt = currentAttempt();
            dismissDialog();
            showingResetNotice = true;
            dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.final_settings_password_change)
                    .setMessage(status == AccountPasswordResetViewModel.Status.SENT
                            ? R.string.final_settings_password_sent : R.string.final_settings_password_error)
                    .setCancelable(false)
                    .setPositiveButton(R.string.final_settings_confirm, (view, which) -> {
                        if (isCurrent(attempt)) {
                            showingResetNotice = false;
                            reset.acknowledgeNotice();
                        }
                    }).show();
        }
    }
    private void explainSupport(int title, int body) {
        if (user == null) return;
        int attempt = currentAttempt();
        Intent destination = user.getRole() == UserRole.MANAGER ? ManagerSupportActivity.createIntent(this) : ClientSupportActivity.createIntent(this);
        dismissDialog();
        dialog = new MaterialAlertDialogBuilder(this).setTitle(title)
                .setMessage(body).setNegativeButton(title == R.string.final_settings_withdraw
                        ? R.string.final_settings_cancel : R.string.permission_guide_confirm, null)
                .setPositiveButton(R.string.final_settings_support, (view, which) -> { if (isCurrent(attempt)) startActivity(destination); }).show();
    }
}
