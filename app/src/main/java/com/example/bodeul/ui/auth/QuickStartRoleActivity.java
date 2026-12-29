package com.example.bodeul.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

/** 소셜 계정의 최초 프로필에 기록할 유형을 SDK 실행 전에 명시적으로 받는다. */
public class QuickStartRoleActivity extends AppCompatActivity {
    public enum Provider { KAKAO, GOOGLE }
    private static final String EXTRA_PROVIDER = "quickStartProvider";
    private QuickStartViewModel model;
    private Provider provider;

    public static Intent createIntent(Context context, Provider provider) {
        return new Intent(context, QuickStartRoleActivity.class).putExtra(EXTRA_PROVIDER, provider.name());
    }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        String value = getIntent().getStringExtra(EXTRA_PROVIDER);
        if (Provider.GOOGLE.name().equals(value)) provider = Provider.GOOGLE;
        else if (Provider.KAKAO.name().equals(value)) provider = Provider.KAKAO;
        else { finish(); return; }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_quick_start_role);
        ViewCompat.setAccessibilityHeading(findViewById(R.id.entryTypeTitle), true);
        AuthScreenInsets.apply(findViewById(R.id.quickRoleRoot));
        model = new ViewModelProvider(this).get(QuickStartViewModel.class);
        findViewById(R.id.buttonQuickRoleBack).setOnClickListener(v -> finish());
        findViewById(R.id.cardManagerType).setOnClickListener(v -> signIn(UserRole.MANAGER));
        findViewById(R.id.cardPatientType).setOnClickListener(v ->
                MemberRolePicker.show(this, false, this::signIn));
        model.status().observe(this, status -> {
            if (isFinishing()) return;
            boolean loading = status == QuickStartViewModel.Status.LOADING;
            findViewById(R.id.quickRoleProgress).setVisibility(loading ? View.VISIBLE : View.GONE);
            findViewById(R.id.cardManagerType).setEnabled(!loading);
            findViewById(R.id.cardPatientType).setEnabled(!loading);
            if (status == QuickStartViewModel.Status.SUCCESS) {
                onAuthenticated(model.user());
            } else if (status == QuickStartViewModel.Status.FAILED) {
                Toast.makeText(this, model.takeMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void signIn(UserRole role) {
        if (!isFinishing()) model.submit(provideAuthRepository(), this, provider, role);
    }

    protected AuthRepository provideAuthRepository() { return ServiceLocator.provideAuthRepository(this); }

    protected void onAuthenticated(User user) { AuthFlowRouter.completeSignIn(this, user); }
}
