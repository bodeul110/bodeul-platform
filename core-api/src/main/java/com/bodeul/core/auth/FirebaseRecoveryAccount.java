package com.bodeul.core.auth;

import java.util.Arrays;
import java.util.Optional;

import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.springframework.web.util.UriComponentsBuilder;

final class FirebaseRecoveryAccount {
    private final FirebaseAuth auth;
    private final AppUserRepository users;

    FirebaseRecoveryAccount(FirebaseAuth auth, AppUserRepository users) {
        this.auth = auth;
        this.users = users;
    }

    Optional<String> eligibleUid(String email) throws FirebaseAuthException {
        UserRecord account;
        try {
            account = auth.getUserByEmail(email);
        } catch (FirebaseAuthException failure) {
            if (failure.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) return Optional.empty();
            throw failure;
        }
        if (account.isDisabled() || !email.equalsIgnoreCase(account.getEmail())
                || Arrays.stream(account.getProviderData()).noneMatch(p -> "password".equals(p.getProviderId()))) {
            return Optional.empty();
        }
        return users.findByFirebaseUid(account.getUid())
                .filter(user -> switch (user.role()) {
                    case PATIENT, MANAGER, GUARDIAN -> true;
                    case ADMIN -> false;
                }).map(AppUserRepository.AppUser::firebaseUid);
    }

    String resetAction(String email) throws FirebaseAuthException {
        var link = UriComponentsBuilder.fromUriString(auth.generatePasswordResetLink(email)).build();
        if (!"https".equals(link.getScheme()) || !"resetPassword".equals(link.getQueryParams().getFirst("mode"))) {
            throw new IllegalStateException("재설정 링크 형식이 올바르지 않습니다.");
        }
        String action = link.getQueryParams().getFirst("oobCode");
        if (action == null || action.isBlank()) throw new IllegalStateException("재설정 정보가 없습니다.");
        return action;
    }
}
