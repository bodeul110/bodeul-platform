package com.example.bodeul.ui.profile;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.ProfileThumbnail;
import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.auth.AuthFlowRouter;
import com.example.bodeul.ui.auth.ProfileCompletionActivity;
import com.example.bodeul.ui.auth.RoleSelectionActivity;
import com.example.bodeul.ui.auth.LoginActivity;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.chat.ChatRoomsActivity;
import com.example.bodeul.ui.home.ClientHomeInsets;
import com.example.bodeul.ui.manager.ManagerActivity;
import com.example.bodeul.ui.navigation.*;
import com.example.bodeul.util.StatePanelHelper;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/** 인증된 역할별로 완성본 마이페이지를 표시하고 기존 상세 화면으로 연결한다. */
public class ClientProfileActivity extends AppCompatActivity {
    private AuthRepository auth;
    private ClientProfileBinder binder;
    private ClientProfileCoordinator coordinator;
    private ProfileActionRouter actions;
    private final ManagerProfileSheet managerProfile = new ManagerProfileSheet();
    private User user;
    private int generation;
    private BottomNavigationView navigation;

    protected boolean isManagerPage() { return false; }
    protected AuthRepository provideAuthRepository() { return ServiceLocator.provideAuthRepository(this); }
    protected ManagerRepository provideManagerRepository() { return ServiceLocator.provideManagerRepository(this); }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_client_profile);
        auth = provideAuthRepository();
        binder = new ClientProfileBinder(findViewById(android.R.id.content));
        coordinator = new ClientProfileCoordinator(this);
        actions = new ProfileActionRouter(this);
        navigation = findViewById(isManagerPage() ? R.id.profileManagerBottomNavigation : R.id.clientBottomNavigation);
        findViewById(isManagerPage() ? R.id.clientBottomNavigation : R.id.profileManagerBottomNavigation).setVisibility(View.GONE);
        ClientHomeInsets.apply(findViewById(R.id.scrollClientProfile), findViewById(R.id.profileTopBar), navigation);
        if (isManagerPage()) {
            navigation.setSelectedItemId(R.id.navManagerProfile);
            navigation.setOnItemSelectedListener(item -> {
                if (user == null || item.getItemId() == R.id.navManagerProfile) return false;
                if (item.getItemId() == R.id.navManagerChat) startActivity(ChatRoomsActivity.createIntent(this));
                else {
                    startActivity(ManagerActivity.createTabIntent(this, item.getItemId()));
                    finish();
                }
                return false;
            });
        } else {
            ClientBottomNavigationBinder.bind(navigation, ClientBottomNavigationTab.PROFILE,
                    tab -> { if (user != null) ClientBottomNavigationRouter.open(this, ClientBottomNavigationTab.PROFILE, tab); });
        }
        findViewById(R.id.buttonProfileSettings).setOnClickListener(view -> {
            if (user != null) startActivity(ProfileSettingsActivity.createIntent(this));
        });
        findViewById(R.id.buttonProfileNotifications).setOnClickListener(view -> actions.open(ProfileMenuItem.NOTIFICATIONS, user));
        findViewById(R.id.buttonProfileEdit).setOnClickListener(view -> actions.showAccount(user, true));
        if (isManagerPage()) bindManagerProfile();
        findViewById(R.id.buttonProfileWithdraw).setOnClickListener(view -> actions.open(ProfileMenuItem.SETTLEMENT, user));
        findViewById(R.id.buttonProfileGeneral).setOnClickListener(view -> { if (isManagerPage()) actions.explainRole(user); });
        findViewById(R.id.buttonProfileManager).setOnClickListener(view -> {
            if (isManagerPage() || user == null) return;
            int attempt = generation;
            actions.offerManagerSignup(() -> {
                if (user == null || attempt != generation) return;
                generation++;
                clearPrivateState();
                auth.signOut();
                startActivity(LoginActivity.createIntent(this, UserRole.MANAGER)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
        });
        clearPrivateState();
    }

    private void bindManagerProfile() {
        ManagerRepository repository = provideManagerRepository();
        View button = findViewById(R.id.buttonProfileView);
        View.OnClickListener account = v -> actions.showAccount(user, false);
        if (repository == null || !repository.isManagerProfileEnabled()) {
            button.setOnClickListener(account);
            return;
        }
        // 공개 프로필과 별개로 이름·이메일 영역에서는 기존 비공개 계정 정보를 볼 수 있다.
        findViewById(R.id.profileIdentity).setOnClickListener(account);
        button.setContentDescription(getString(R.string.public_manager_own));
        button.setOnClickListener(view -> {
            if (user != null) managerProfile.showOwn(this, repository, user.getId());
        });
    }

    @Override protected void onStart() { super.onStart(); reload(); }
    @Override protected void onStop() {
        generation++;
        actions.dismiss();
        clearPrivateState();
        super.onStop();
    }
    private void reload() {
        int attempt = ++generation;
        clearPrivateState();
        StatePanelHelper.hide(findViewById(R.id.clientProfileStatePanel));
        findViewById(R.id.progressClientProfile).setVisibility(View.VISIBLE);
        auth.getCurrentUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User result) {
                if (attempt != generation) return;
                findViewById(R.id.progressClientProfile).setVisibility(View.GONE);
                if (result == null) { showAuth(); return; }
                if (AuthFlowRouter.requiresProfileCompletion(result)) {
                    startActivity(ProfileCompletionActivity.createIntent(ClientProfileActivity.this)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish(); return;
                }
                boolean allowed = ProfileAccessPolicy.canOpenHome(result.getRole(), isManagerPage());
                if (!allowed) { showPermission(); return; }
                user = result;
                if (BuildConfig.INTEGRATED_PREVIEW && isManagerPage()) {
                    ManagerRepository managers = provideManagerRepository();
                    if (managers != null && managers.isManagerProfileEnabled()) {
                        managers.getOwnProfile(user.getId(), new RepositoryCallback<com.example.bodeul.domain.model.ManagerPublicProfile>() {
                            @Override public void onSuccess(com.example.bodeul.domain.model.ManagerPublicProfile row) {
                                if (attempt == generation && row != null)
                                    com.example.bodeul.data.ManagerPortrait.bind(findViewById(R.id.ownPortrait), row.portrait(), 13);
                            }
                            @Override public void onError(String message) { /* 공개 조회에 실패하면 기본 아이콘을 유지한다. */ }
                        });
                    }
                } else if (BuildConfig.INTEGRATED_PREVIEW) auth.loadOwnPhoto(user.getId(), new RepositoryCallback<byte[]>() {
                    @Override public void onSuccess(byte[] data) {
                        if (attempt == generation) displayPortrait(findViewById(R.id.ownPortrait), data, 13);
                    }
                    @Override public void onError(String message) { /* 기본 이미지를 유지한다. */ }
                });
                binder.bind(coordinator.createScreenModel(result), isManagerPage(), item -> actions.open(item, user));
                findViewById(R.id.clientProfileContentContainer).setVisibility(View.VISIBLE);
                navigation.setVisibility(View.VISIBLE);
                setHeaderEnabled(true);
            }
            @Override public void onError(String message) {
                if (attempt != generation) return;
                findViewById(R.id.progressClientProfile).setVisibility(View.GONE);
                showAuth();
            }
        });
    }
    static void displayPortrait(ImageView target, byte[] jpeg, int inset) {
        android.graphics.Bitmap photo = ProfileThumbnail.decode(jpeg);
        int padding = photo == null ? Math.round(inset * target.getResources().getDisplayMetrics().density) : 0;
        target.setPadding(padding, padding, padding, padding);
        target.setClipToOutline(target.getBackground() != null);
        target.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (photo == null) target.setImageResource(R.drawable.bodeul_final_profile_avatar);
        else target.setImageBitmap(photo);
    }
    private void clearPrivateState() {
        displayPortrait(findViewById(R.id.ownPortrait), null, 13);
        managerProfile.dismiss();
        user = null;
        binder.clear();
        findViewById(R.id.clientProfileContentContainer).setVisibility(View.GONE);
        navigation.setVisibility(View.GONE);
        setHeaderEnabled(false);
    }
    private void setHeaderEnabled(boolean enabled) {
        for (int id : new int[]{R.id.buttonProfileSettings, R.id.buttonProfileNotifications,
                R.id.buttonProfileGeneral, R.id.buttonProfileManager}) findViewById(id).setEnabled(enabled);
    }
    private void showAuth() {
        StatePanelHelper.show(findViewById(R.id.clientProfileStatePanel), StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_auth), getString(R.string.state_auth_title), getString(R.string.state_auth_body),
                getString(R.string.final_profile_retry), view -> reload(),
                getString(R.string.state_action_open_login), view -> openLogin());
    }
    private void showPermission() {
        StatePanelHelper.show(findViewById(R.id.clientProfileStatePanel), StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_permission), getString(R.string.state_permission_title, getString(R.string.client_profile_title)),
                getString(R.string.state_permission_body), getString(R.string.state_action_open_login), view -> openLogin(), null, null);
    }
    private void openLogin() {
        startActivity(new Intent(this, RoleSelectionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
}
