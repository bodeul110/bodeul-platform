package com.example.bodeul.ui.auth;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.firebase.ClientSupportPushContract;

/**
 * 앱 첫 실행 시 어떤 화면으로 보낼지 결정하는 진입 흐름 조정자다.
 */
public final class EntryFlowCoordinator {
    /**
     * 계산된 다음 화면 Intent를 호출자에게 전달한다.
     */
    public interface Callback {
        void onResolved(@NonNull Intent intent);
    }

    private final Context appContext;
    private final AuthRepository authRepository;
    private final PermissionGuidePreferences permissionGuidePreferences;

    public EntryFlowCoordinator(Context context) {
        this(
                context.getApplicationContext(),
                ServiceLocator.provideAuthRepository(context),
                new PermissionGuidePreferences(context)
        );
    }

    EntryFlowCoordinator(
            Context appContext,
            AuthRepository authRepository,
            PermissionGuidePreferences permissionGuidePreferences
    ) {
        this.appContext = appContext;
        this.authRepository = authRepository;
        this.permissionGuidePreferences = permissionGuidePreferences;
    }

    public void resolveLaunchIntent(@NonNull Callback callback) {
        resolveLaunchIntent(null, callback);
    }

    void resolveLaunchIntent(@Nullable String supportId, @NonNull Callback callback) {
        authRepository.getCurrentUser(new RepositoryCallback<User>() {
            @Override
            public void onSuccess(User result) {
                Intent target = AuthFlowRouter.createPostAuthIntent(appContext, result);
                if (supportId != null && (result.getRole() == UserRole.PATIENT || result.getRole() == UserRole.GUARDIAN)
                        && !AuthFlowRouter.requiresProfileCompletion(result)) {
                    target.putExtra(ClientSupportPushContract.EXTRA_SUPPORT_REQUEST_ID, supportId);
                }
                callback.onResolved(wrapWithPermissionGuide(target));
            }

            @Override
            public void onError(String message) {
                callback.onResolved(createSignedOutIntent());
            }
        });
    }

    @NonNull
    Intent createSignedOutIntent() {
        return wrapWithPermissionGuide(new Intent(appContext, RoleSelectionActivity.class));
    }

    private Intent wrapWithPermissionGuide(@NonNull Intent nextIntent) {
        if (!shouldShowPermissionGuide()) {
            return nextIntent;
        }
        return PermissionGuideActivity.createIntent(appContext, nextIntent);
    }

    private boolean shouldShowPermissionGuide() {
        return shouldShowPermissionGuide(permissionGuidePreferences.hasCompletedGuide());
    }

    static boolean shouldShowPermissionGuide(boolean guideCompleted) {
        return !guideCompleted;
    }
}
