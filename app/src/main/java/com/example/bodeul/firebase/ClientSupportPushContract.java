package com.example.bodeul.firebase;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 문의 답변 푸시를 앱 내부 갱신 이벤트로 전달하는 규약이다.
 */
public final class ClientSupportPushContract {
    public static final String ACTION_CLIENT_SUPPORT_UPDATED =
            "com.example.bodeul.action.CLIENT_SUPPORT_UPDATED";
    public static final String EXTRA_SUPPORT_REQUEST_ID = "supportRequestId";
    public static final String EXTRA_APPOINTMENT_REQUEST_ID = "appointmentRequestId";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_BODY = "body";

    private ClientSupportPushContract() {}

    /** 백그라운드 FCM은 앱 시작 인텐트로 전달된다. 외부에서 보낸 내용이나 예약 번호는 신뢰하지 않는다. */
    @Nullable
    public static String launchRequestId(@Nullable Intent intent) {
        if (intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
                || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null;
        try {
            if (!ClientSupportPushPayload.TYPE_CLIENT_SUPPORT_ANSWERED.equals(intent.getStringExtra("type"))) {
                return null;
            }
            String id = intent.getStringExtra(EXTRA_SUPPORT_REQUEST_ID);
            return id != null && id.matches("[a-zA-Z0-9]{20}") ? id : null;
        } catch (android.os.BadParcelableException | ClassCastException ignored) {
            return null;
        }
    }

    @NonNull
    public static Intent createRefreshIntent(@NonNull String packageName, @NonNull ClientSupportPushPayload payload) {
        Intent intent = new Intent(ACTION_CLIENT_SUPPORT_UPDATED);
        intent.setPackage(packageName);
        intent.putExtra(EXTRA_SUPPORT_REQUEST_ID, payload.getSupportRequestId());
        intent.putExtra(EXTRA_APPOINTMENT_REQUEST_ID, payload.getAppointmentRequestId());
        intent.putExtra(EXTRA_TITLE, payload.getTitle());
        intent.putExtra(EXTRA_BODY, payload.getBody());
        return intent;
    }
}
