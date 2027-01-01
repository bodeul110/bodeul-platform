package com.bodeul.core.session;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.bodeul.core.appointment.AppointmentInboxRefresh;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.cloud.FirestoreClient;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * PostgreSQL 커밋 뒤 Firebase 토큰 저장소를 읽어 민감 내용 없는 FCM 보조 알림을 보낸다.
 */
@Component
@Profile("database")
@ConditionalOnProperty(name = "FIREBASE_PROJECT_ID")
class FirebaseCompanionNotificationListener implements AppointmentInboxRefresh.Sender {

    private static final String FIREBASE_APP_NAME = "bodeul-core-notification";
    private static final Logger LOGGER = LoggerFactory.getLogger(
            FirebaseCompanionNotificationListener.class);
    private static final int MAX_MULTICAST_TOKENS = 500;
    private static final int FIREBASE_OPERATION_TIMEOUT_SECONDS = 12;
    private static final AndroidConfig HIGH_PRIORITY = AndroidConfig.builder()
            .setPriority(AndroidConfig.Priority.HIGH)
            .build();

    private final AppUserRepository appUserRepository;
    private final GuardianSharingConsentAccess consentAccess;
    private final String firebaseProjectId;
    private final boolean legacyManagerLocationEnabled;
    private volatile Firestore firestore;
    private volatile FirebaseMessaging messaging;

    FirebaseCompanionNotificationListener(
            AppUserRepository appUserRepository,
            @Value("${FIREBASE_PROJECT_ID:}") String firebaseProjectId,
            CompanionSessionProperties properties, GuardianSharingConsentAccess consentAccess) {
        this.consentAccess = consentAccess;
        this.appUserRepository = appUserRepository;
        this.firebaseProjectId = firebaseProjectId.trim();
        this.legacyManagerLocationEnabled = properties.isLegacyManagerLocationEnabled();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onChatMessage(CompanionChatMessageCreatedEvent event) {
        String title = switch (event.senderRole().toUpperCase(Locale.ROOT)) {
            case "MANAGER" -> "매니저가 안심 채팅을 보냈습니다";
            case "PATIENT" -> "환자가 안심 채팅을 보냈습니다";
            case "GUARDIAN" -> "보호자가 안심 채팅을 보냈습니다";
            default -> "안심 채팅 새 메시지가 도착했습니다";
        };
        MulticastMessage.Builder message = MulticastMessage.builder()
                .putData("type", "companion_chat_message")
                .putData("sessionId", event.sessionId().toString())
                .putData("appointmentRequestId", event.appointmentRequestId().toString())
                .putData("senderRole", event.senderRole())
                .putData("sentAtMillis", Long.toString(event.sentAt().toEpochMilli()))
                .putData("title", title)
                .putData("body", "새 안심 채팅 메시지가 도착했습니다.")
                .setAndroidConfig(HIGH_PRIORITY);
        deliver(event.sessionId(), event.recipientUserIds(), message, "채팅");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onLocationAlert(CompanionLocationAlertChangedEvent event) {
        if (!legacyManagerLocationEnabled || "none".equals(event.alertStage())) {
            return;
        }
        String title = "pharmacy_near".equals(event.alertStage())
                ? "약국 도착이 가까워졌습니다"
                : "병원 도착이 가까워졌습니다";
        String body = "pharmacy_near".equals(event.alertStage())
                ? "동행 위치가 약국 인근에 도착했습니다."
                : "동행 위치가 병원 인근에 도착했습니다.";
        MulticastMessage.Builder message = MulticastMessage.builder()
                .putData("type", "companion_location_alert")
                .putData("sessionId", event.sessionId().toString())
                .putData("appointmentRequestId", event.appointmentRequestId().toString())
                .putData("alertStage", event.alertStage())
                .putData("title", title)
                .putData("body", body)
                .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                .setAndroidConfig(HIGH_PRIORITY);
        deliver(event.sessionId(), event.recipientUserIds(), message, "위치 알림");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onArrival(CompanionArrivalRequestedEvent event) {
        var guardian = new AppUserRepository.AppUser(event.guardianId(), "", AppUserRole.GUARDIAN);
        for (var scope : List.of(InformationScope.APPOINTMENT, InformationScope.LOCATION)) {
            if (!consentAccess.isAllowed(guardian, event.appointmentRequestId(), event.patientId(), event.guardianId(), scope)) return;
        }
        String title = "보들 동행 알림";
        String body = "귀가 알림이 도착했습니다.";
        var message = MulticastMessage.builder().putData("type", "companion_arrival")
                .putData("title", title).putData("body", body)
                .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                .setAndroidConfig(HIGH_PRIORITY);
        deliver(event.sessionId(), List.of(event.guardianId()), message, "귀가 알림");
    }

    @Override
    public void refreshInbox(List<UUID> users) {
        List<String> tokens = resolveTokens(users);
        if (tokens.isEmpty()) return;
        try {
            ensureFirebaseServices();
            var message = MulticastMessage.builder().addAllTokens(tokens)
                    .putData("type", "appointment_inbox_refresh")
                    .setAndroidConfig(AndroidConfig.builder().setCollapseKey("appointment_inbox")
                            .setTtl(TimeUnit.MINUTES.toMillis(5)).build())
                    .build();
            var result = messaging.sendEachForMulticastAsync(message)
                    .get(FIREBASE_OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (result.getFailureCount() > 0) LOGGER.warn("일부 기기에 예약 알림함 신호를 전달하지 못했습니다.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            LOGGER.warn("예약 알림함 신호 전송 생략: {}", rootCauseType(unavailable));
        }
    }

    private void deliver(
            UUID sessionId,
            List<UUID> recipientUserIds,
            MulticastMessage.Builder message,
            String notificationType) {
        List<String> tokens = resolveTokens(recipientUserIds);
        if (tokens.isEmpty()) {
            LOGGER.info("동행 {} 대상 기기 토큰이 없습니다. sessionId={}", notificationType, sessionId);
            return;
        }
        try {
            ensureFirebaseServices();
            BatchResponse response = messaging.sendEachForMulticastAsync(
                            message.addAllTokens(tokens).build())
                    .get(FIREBASE_OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            LOGGER.info(
                    "동행 {} 전송을 마쳤습니다. sessionId={}, recipientCount={}, tokenCount={}, successCount={}, failureCount={}",
                    notificationType,
                    sessionId,
                    recipientUserIds.size(),
                    tokens.size(),
                    response.getSuccessCount(),
                    response.getFailureCount());
        } catch (Exception exception) {
            LOGGER.warn(
                    "동행 {} 전송을 완료하지 못했습니다. sessionId={}, recipientCount={}, tokenCount={}, errorType={}",
                    notificationType,
                    sessionId,
                    recipientUserIds.size(),
                    tokens.size(),
                    rootCauseType(exception));
        }
    }

    private List<String> resolveTokens(List<UUID> recipientUserIds) {
        Set<String> firebaseUids = new LinkedHashSet<>();
        for (UUID userId : recipientUserIds) {
            if (firebaseUids.size() >= MAX_MULTICAST_TOKENS) {
                break;
            }
            appUserRepository.findById(userId)
                    .map(AppUserRepository.AppUser::firebaseUid)
                    .filter(uid -> !uid.isBlank())
                    .ifPresent(uid -> firebaseUids.add(uid.trim()));
        }
        if (firebaseUids.isEmpty()) {
            return List.of();
        }

        Set<String> tokens = new LinkedHashSet<>();
        try {
            ensureFirebaseServices();
            DocumentReference[] references = firebaseUids.stream()
                    .map(uid -> firestore.collection("users").document(uid))
                    .toArray(DocumentReference[]::new);
            List<DocumentSnapshot> snapshots = firestore.getAll(references)
                    .get(FIREBASE_OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            for (DocumentSnapshot snapshot : snapshots) {
                Object rawTokens = snapshot.get("notificationTokens");
                if (!(rawTokens instanceof Collection<?> values)) {
                    continue;
                }
                for (Object value : values) {
                    if (tokens.size() >= MAX_MULTICAST_TOKENS) {
                        return new ArrayList<>(tokens);
                    }
                    if (value instanceof String token && !token.isBlank()) {
                        tokens.add(token.trim());
                    }
                }
            }
        } catch (Exception exception) {
            LOGGER.warn(
                    "동행 알림 대상 기기 토큰을 읽지 못했습니다. recipientCount={}, errorType={}",
                    recipientUserIds.size(),
                    rootCauseType(exception));
        }
        return new ArrayList<>(tokens);
    }

    private void ensureFirebaseServices() throws Exception {
        if (firestore != null && messaging != null) {
            return;
        }
        synchronized (this) {
            if (firestore != null && messaging != null) {
                return;
            }
            FirebaseApp app = FirebaseApp.getApps().stream()
                    .filter(candidate -> firebaseProjectId.equals(
                            candidate.getOptions().getProjectId()))
                    .findFirst()
                    .orElseGet(this::initializeFirebaseApp);
            firestore = FirestoreClient.getFirestore(app);
            messaging = FirebaseMessaging.getInstance(app);
        }
    }

    private FirebaseApp initializeFirebaseApp() {
        try {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.getApplicationDefault())
                    .setProjectId(firebaseProjectId)
                    .build();
            return FirebaseApp.initializeApp(options, FIREBASE_APP_NAME);
        } catch (Exception exception) {
            throw new IllegalStateException("Firebase Admin SDK를 초기화하지 못했습니다.", exception);
        }
    }

    private static String rootCauseType(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName();
    }
}
