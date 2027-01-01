package com.example.bodeul.domain.model;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** 인증 제공자가 확인한 로그인 방식만 표시한다. 프로필의 이메일만으로 비밀번호 계정을 추정하지 않는다. */
public final class AccountSignInInfo {
    public enum Provider { EMAIL, GOOGLE, KAKAO, NAVER, APPLE, UNKNOWN }

    private final String userId;
    private final String authEmail;
    private final String displayEmail;
    private final Set<Provider> providers;
    private final Set<Provider> manageable;

    public AccountSignInInfo(String userId, String authEmail, Collection<String> providerIds, String customProvider) {
        this(userId, authEmail, null, providerIds, customProvider);
    }

    public AccountSignInInfo(String userId, String authEmail, String profileEmail, Collection<String> providerIds, String customProvider) {
        this(userId, authEmail, profileEmail, providerIds, customProvider, false);
    }

    public AccountSignInInfo(String userId, String authEmail, String profileEmail, Collection<String> providerIds,
                             String customProvider, boolean googleChangeAvailable) {
        this(userId, authEmail, profileEmail, providerIds, customProvider,
                googleChangeAvailable ? EnumSet.of(Provider.GOOGLE) : EnumSet.noneOf(Provider.class));
    }

    public AccountSignInInfo(String userId, String authEmail, String profileEmail, Collection<String> providerIds,
                             String customProvider, EnumSet<Provider> available) {
        this.manageable = Collections.unmodifiableSet(available.clone());
        this.userId = clean(userId);
        this.authEmail = contactEmail(authEmail);
        this.displayEmail = this.authEmail.isEmpty() ? contactEmail(profileEmail) : this.authEmail;
        EnumSet<Provider> found = EnumSet.noneOf(Provider.class);
        if (providerIds != null) for (String id : providerIds) {
            if ("password".equals(id)) found.add(Provider.EMAIL);
            if ("google.com".equals(id)) found.add(Provider.GOOGLE);
            if ("apple.com".equals(id)) found.add(Provider.APPLE);
            if ("oidc.kakao".equals(id)) found.add(Provider.KAKAO);
        }
        // 커스텀 로그인은 기존 서버가 발급하는 UID와 가입 제공자가 함께 일치해야 표시한다.
        if (this.userId.startsWith("kakao_") && "KAKAO".equals(customProvider)) found.add(Provider.KAKAO);
        if (this.userId.startsWith("naver_") && "NAVER".equals(customProvider)) found.add(Provider.NAVER);
        if (found.isEmpty()) found.add(Provider.UNKNOWN);
        providers = Collections.unmodifiableSet(found);
    }

    public String getUserId() { return userId; }
    public String getEmail() { return displayEmail; }
    public boolean has(Provider provider) { return providers.contains(provider); }
    public boolean canResetPassword() { return has(Provider.EMAIL) && !authEmail.isEmpty() && !userId.isEmpty(); }
    public boolean canManageGoogle() { return canManage(Provider.GOOGLE); }
    public boolean canManage(Provider provider) {
        return (provider == Provider.KAKAO || provider == Provider.APPLE || provider == Provider.GOOGLE)
                && manageable.contains(provider) && canResetPassword()
                && !userId.startsWith("kakao_") && !userId.startsWith("naver_");
    }
    public boolean canLinkGoogle(String googleEmail) {
        return canManageGoogle() && !has(Provider.GOOGLE) && authEmail.equalsIgnoreCase(clean(googleEmail));
    }
    public Provider getPrimaryProvider() { return providers.iterator().next(); }
    public boolean matches(String expectedId, String expectedEmail) {
        return !userId.isEmpty() && userId.equals(expectedId) && !authEmail.isEmpty() && authEmail.equalsIgnoreCase(clean(expectedEmail));
    }
    // 소셜 로그인에서 이메일을 받지 못했을 때 저장한 내부 주소는 연락처가 아니다.
    private static String contactEmail(String raw) {
        String email = clean(raw);
        return email.toLowerCase(Locale.ROOT).endsWith("@bodeul.local") ? "" : email;
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
