package com.example.bodeul.data;

import android.app.Activity;

import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.AccountSignInInfo;
import com.example.bodeul.domain.model.UserRole;

/**
 * 로그인, 회원가입, 현재 사용자 조회를 담당하는 인증 저장소 계약이다.
 */
public interface AuthRepository {
    // 앱 시작이나 화면 진입 시 현재 로그인한 사용자를 확인한다.
    void getCurrentUser(RepositoryCallback<User> callback);

    // 이메일, 비밀번호, 역할 조합이 맞는지 확인하고 로그인 결과를 반환한다.
    void signIn(String email, String password, UserRole expectedRole, RepositoryCallback<User> callback);

    // 구글 계정 선택 UI를 띄워 Firebase 인증과 사용자 프로필 검증을 함께 처리한다.
    void signInWithGoogle(Activity activity, UserRole expectedRole, RepositoryCallback<User> callback);

    default boolean appleLoginAvailable() { return false; }

    default void resumeAppleLogin(UserRole role, RepositoryCallback<User> callback) {
        callback.onError("Apple 로그인을 다시 진행해 주세요.");
    }

    default void signInWithApple(Activity activity, UserRole expectedRole, RepositoryCallback<User> callback) {
        callback.onError("현재 Apple 로그인을 이용할 수 없습니다.");
    }

    // 카카오 로그인 SDK와 Firebase custom token 인증을 이어서 처리한다.
    void signInWithKakao(Activity activity, UserRole expectedRole, RepositoryCallback<User> callback);

    // 네이버 로그인 SDK와 Firebase custom token 인증을 이어서 처리한다.
    void signInWithNaver(Activity activity, UserRole expectedRole, RepositoryCallback<User> callback);

    // 인증 메일을 다시 보내기 위해 이메일 비밀번호를 재확인한 뒤 발송한다.
    void resendVerificationEmail(String email, String password, RepositoryCallback<Void> callback);

    // 현재 로그인한 사용자의 이름과 연락처를 보완 저장한다.
    void updateCurrentUserProfile(String name, String phone, RepositoryCallback<User> callback);

    default void loadOwnPhoto(String uid, RepositoryCallback<byte[]> callback) {
        callback.onError("프로필 사진을 불러오지 못했습니다.");
    }

    default void saveOwnPhoto(String uid, byte[] jpeg, RepositoryCallback<Void> callback) {
        callback.onError("프로필 사진을 저장하지 못했습니다.");
    }

    // 새 사용자 계정을 만들고 바로 로그인 가능한 상태로 준비한다.
    void register(
            String name,
            String email,
            String phone,
            String password,
            UserRole role,
            RepositoryCallback<User> callback
    );

    // 입력한 이메일로 비밀번호 재설정 안내를 보낸다.
    void resetPassword(String email, RepositoryCallback<Void> callback);

    // 설정 진입 시 실제 인증 계정과 로그인 방식을 다시 확인한다. 미지원 저장소는 성공을 가장하지 않는다.
    default void getAccountSignInInfo(String expectedUserId, RepositoryCallback<AccountSignInInfo> callback) {
        callback.onError("현재 계정의 로그인 정보를 확인할 수 없습니다.");
    }

    // 확인창을 연 계정과 발송 시점의 계정이 같을 때만 기존 재설정 메일을 보낸다.
    default void resetCurrentAccountPassword(String expectedUserId, String expectedEmail, RepositoryCallback<Void> callback) {
        callback.onError("현재 계정의 비밀번호 재설정을 이용할 수 없습니다.");
    }

    default void changeCurrentAccountPassword(AccountSignInInfo expected, String currentPassword,
                                              String newPassword, RepositoryCallback<Void> callback) {
        callback.onError("현재 계정의 비밀번호를 변경할 수 없습니다.");
    }

    default void changeGoogleLink(Activity activity, AccountSignInInfo expected, String currentPassword,
                                  RepositoryCallback<Void> callback) {
        callback.onError("현재 계정의 구글 연동 상태를 변경할 수 없습니다.");
    }

    default void changeProviderLink(Activity activity, AccountSignInInfo expected,
                                    AccountSignInInfo.Provider provider, String password,
                                    RepositoryCallback<Void> callback) {
        if (provider == AccountSignInInfo.Provider.GOOGLE) {
            changeGoogleLink(activity, expected, password, callback);
        } else {
            callback.onError("현재 계정의 로그인 수단을 변경할 수 없습니다.");
        }
    }

    // 현재 세션을 종료하고 다음 진입에서 다시 로그인하도록 만든다.
    void signOut();

    // 저장소가 실제 Firebase를 사용하는지 화면에서 구분할 때 사용한다.
    boolean isFirebaseBacked();
}
