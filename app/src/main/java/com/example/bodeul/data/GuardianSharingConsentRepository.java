package com.example.bodeul.data;

import com.example.bodeul.domain.model.GuardianSharingConsent;
import com.example.bodeul.domain.model.GuardianSharingConsentScope;

import java.util.Set;

public interface GuardianSharingConsentRepository {
    // 서버가 미등록을 확인한 경우만 onSuccess(null), 접근 거부나 통신 실패는 onError로 전달한다.
    void getConsent(
            String appointmentRequestId,
            RepositoryCallback<GuardianSharingConsent> callback
    );

    void grantConsent(
            String appointmentRequestId,
            Set<GuardianSharingConsentScope> scopes,
            boolean adultPatientConfirmed,
            RepositoryCallback<GuardianSharingConsent> callback
    );

    void revokeConsent(
            String appointmentRequestId,
            RepositoryCallback<GuardianSharingConsent> callback
    );
}
