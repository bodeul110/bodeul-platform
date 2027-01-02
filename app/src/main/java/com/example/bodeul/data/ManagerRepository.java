package com.example.bodeul.data;

import com.example.bodeul.domain.model.PatientFinalCheck;

import android.graphics.Bitmap;
import android.net.Uri;
import androidx.annotation.Nullable;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.CompanionChatAttachment;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.ManagerDocumentFileMetadata;
import com.example.bodeul.domain.model.ManagerDocumentOverview;
import com.example.bodeul.domain.model.ManagerHomeProfile;
import com.example.bodeul.domain.model.CompanionLocationAlertStage;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.MedicationComparisonDecision;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.SupportInquiry;
import com.example.bodeul.domain.model.SupportPhoto;
import com.example.bodeul.domain.model.SupportInquiryCategory;

import java.util.List;

/**
 * 매니저 홈, 가이드, 과거 이력 화면에서 사용하는 기능 전용 저장소 계약이다.
 */
public interface ManagerRepository {
    default boolean isKnownAppointmentAlias(String first, String second) { return false; }

    default void finalCheck(String managerId, String sessionId, PatientFinalCheck.Action action,
            PatientFinalCheck input, RepositoryCallback<PatientFinalCheck> callback) {
        callback.onError("최종 확인 서버에 연결할 수 없습니다.");
    }
    String MESSAGE_MATCH_APPROVAL = "매니저 자격 승인이 필요합니다.";
    String MESSAGE_PROFILE_CHANGED = "매니저 소개글이 변경되었습니다.";
    String MESSAGE_PROFILE_CONNECTION_LOST = "매니저 프로필을 불러오는 중 연결이 끊겼습니다.";
    String MESSAGE_NO_ACTIVE_SESSION = "현재 배정된 동행 일정이 없습니다.";
    String MESSAGE_STALE_GUIDE_STEP = "진행 단계가 변경되어 다시 확인해야 합니다.";
    String MESSAGE_STALE_CHAT_SESSION = "동행 정보가 변경되었습니다. 채팅을 다시 열어 주세요.";

    void getManagerDashboard(String managerUserId, RepositoryCallback<ManagerDashboard> callback);

    // 단일 동행만 사용하는 로컬 모드는 기존 대시보드를 그대로 쓴다.
    default boolean supportsAppointmentSelection() {
        return false;
    }

    default boolean supportsAssignmentRelease() {
        return false;
    }

    default void releaseAssignment(String uid, String requestId, long version, String reasonCode, String memo,
                                   RepositoryCallback<Void> callback) {
        callback.onError("현재 환경에서는 매칭을 취소할 수 없습니다.");
    }

    default ManagerRepository forAppointment(String requestId) {
        return this;
    }

    default void getManagerSchedule(String uid, RepositoryCallback<ManagerSchedule> callback) {
        getManagerAppointments(uid, new RepositoryCallback<List<AppointmentRequest>>() {
            @Override public void onSuccess(List<AppointmentRequest> rows) {
                if (rows == null) callback.onError("매칭 목록을 불러오지 못했습니다.");
                else callback.onSuccess(new ManagerSchedule(rows, java.util.Collections.emptyMap(), false));
            }

            @Override public void onError(String message) { callback.onError(message); }
        });
    }

    void advanceCurrentStep(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            RepositoryCallback<ManagerDashboard> callback);

    static boolean matchesAdvanceExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        if (session == null) {
            return false;
        }
        return normalize(expectedSessionId).equals(normalize(session.getId()))
                && normalize(expectedStepCode).equals(normalize(session.getCurrentStepCode()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    void saveGuardianUpdate(String managerUserId, String guardianUpdate, RepositoryCallback<ManagerDashboard> callback);

    /** 확인 시점의 내용을 고정한다. 같은 동행에서도 다른 기기가 공유문을 먼저 수정할 수 있다. */
    record ReceptionConfirmation(String sessionId, String managerId, String stepCode, int order,
                                 String previousUpdate) {
        public static ReceptionConfirmation from(CompanionSession session) {
            return new ReceptionConfirmation(session.getId(), session.getManagerUserId(),
                    session.getCurrentStepCode(), session.getCurrentStepOrder(), session.getGuardianUpdate());
        }

        public boolean matches(CompanionSession session) {
            return session != null && !normalize(sessionId).isEmpty() && !normalize(managerId).isEmpty()
                    && ("RECEPTION_QUEUE".equals(stepCode) || "LEGACY_CORE_RECEPTION".equals(stepCode))
                    && session.getStatus() != null && session.getStatus() != SessionStatus.READY
                    && session.getStatus() != SessionStatus.CANCELED && session.getStatus() != SessionStatus.CARE_ENDED
                    && session.getStatus() != SessionStatus.COMPLETED && session.getCareEndedAtMillis() == 0
                    && equals(from(session));
        }

        @Override public String toString() { return "ReceptionConfirmation[비공개]"; }
    }

    default void saveReceptionUpdate(String managerUserId, ReceptionConfirmation expected, String message,
                                     RepositoryCallback<ManagerDashboard> callback) {
        getManagerDashboard(managerUserId, new RepositoryCallback<ManagerDashboard>() {
            @Override public void onSuccess(ManagerDashboard dashboard) {
                if (dashboard == null || !expected.matches(dashboard.getSession())) {
                    callback.onError(MESSAGE_STALE_GUIDE_STEP);
                    return;
                }
                saveGuardianUpdate(managerUserId, message, callback);
            }

            @Override public void onError(String message) { callback.onError(message); }
        });
    }

    /** 진료 보조 화면에서 확인한 세션과 단계가 그대로일 때만 보호자 공유 내용을 저장한다. */
    default void saveConsultationGuardianUpdate(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String guardianUpdate,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        getManagerDashboard(managerUserId, new RepositoryCallback<ManagerDashboard>() {
            @Override
            public void onSuccess(ManagerDashboard dashboard) {
                if (dashboard == null || !matchesConsultationExpectation(
                        dashboard.getSession(), expectedSessionId, expectedStepCode)) {
                    callback.onError(MESSAGE_STALE_GUIDE_STEP);
                    return;
                }
                saveGuardianUpdate(managerUserId, guardianUpdate, callback);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    void sendCompanionChatMessage(
            String managerUserId,
            String expectedRequestId,
            String expectedSessionId,
            String message,
            List<CompanionChatAttachment> attachments,
            RepositoryCallback<ManagerDashboard> callback
    );

    void markCompanionChatRead(String managerUserId, String expectedRequestId, String expectedSessionId);

    /** 화면에서 연 예약·세션이 같고 대화가 열려 있을 때만 기록한다. 참여자 인가는 저장소가 수행한다. */
    static boolean matchesChatExpectation(
            CompanionSession session,
            String expectedRequestId,
            String expectedSessionId
    ) {
        return session != null
                && !normalize(expectedRequestId).isEmpty()
                && !normalize(expectedSessionId).isEmpty()
                && normalize(expectedRequestId).equals(normalize(session.getAppointmentRequestId()))
                && normalize(expectedSessionId).equals(normalize(session.getId()))
                && session.getStatus() != null
                && session.getStatus() != SessionStatus.CARE_ENDED
                && session.getStatus() != SessionStatus.COMPLETED
                && session.getStatus() != SessionStatus.CANCELED;
    }

    void saveCompanionLocationAlert(String managerUserId, CompanionLocationAlertStage stage);

    void shareCurrentLocation(
            String managerUserId,
            double latitude,
            double longitude,
            String locationSummary,
            RepositoryCallback<ManagerDashboard> callback
    );

    void updateLiveLocationSharingState(
            String managerUserId,
            boolean active,
            RepositoryCallback<ManagerDashboard> callback
    );

    void saveLocationSummary(String managerUserId, String locationSummary, RepositoryCallback<ManagerDashboard> callback);

    void saveFieldPhotoNote(String managerUserId, String fieldPhotoNote, RepositoryCallback<ManagerDashboard> callback);

    /** 진료 보조 화면에서 확인한 세션과 단계가 그대로일 때만 현장 메모를 저장한다. */
    default void saveConsultationFieldNote(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String fieldPhotoNote,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        getManagerDashboard(managerUserId, new RepositoryCallback<ManagerDashboard>() {
            @Override
            public void onSuccess(ManagerDashboard dashboard) {
                if (dashboard == null || !matchesConsultationExpectation(
                        dashboard.getSession(), expectedSessionId, expectedStepCode)) {
                    callback.onError(MESSAGE_STALE_GUIDE_STEP);
                    return;
                }
                saveFieldPhotoNote(managerUserId, fieldPhotoNote, callback);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    static boolean matchesConsultationExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        String stepCode = normalize(expectedStepCode);
        return ("CONSULTATION_SUPPORT".equals(stepCode)
                || "LEGACY_CORE_CONSULTATION".equals(stepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    /** 진료 요약 메모도 세션과 단계가 일치하는 쓰기 경계에서만 저장한다. */
    default void saveConsultationSummaryNote(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String note,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        callback.onError("진료 요약 저장에는 Core API 연결이 필요합니다.");
    }

    static boolean matchesConsultationSummaryExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        return "CONSULTATION_SUMMARY".equals(normalize(expectedStepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    /** 기초 측정값은 화면에서 확인한 세션과 단계가 그대로일 때만 저장한다. */
    default void savePharmacyVisit(String managerUserId, String sessionId, String label,
            RepositoryCallback<ManagerDashboard> callback) {
        callback.onError("방문 약국 저장에는 Core API 연결이 필요합니다.");
    }

    default void saveVitalsNote(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String note,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        callback.onError("기초 측정 저장에는 Core API 연결이 필요합니다.");
    }

    static boolean matchesVitalsExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        return "VITALS_CHECK".equals(normalize(expectedStepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    /** 수납 화면의 공유 메모는 확인한 세션과 해당 수납 단계가 그대로일 때만 저장한다. */
    default void savePaymentEvidenceNote(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String note,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        callback.onError("수납 메모 저장에는 Core API 연결이 필요합니다.");
    }

    static boolean matchesPaymentExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        String stepCode = normalize(expectedStepCode);
        return ("PAYMENT_EVIDENCE".equals(stepCode)
                || "LEGACY_CORE_PAYMENT".equals(stepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    /** 첨부 용도와 현재 단계가 일치해야 선택 창을 연 시점의 세션에만 파일을 반영한다. */
    static boolean matchesArtifactExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode,
            String purpose
    ) {
        String normalizedPurpose = normalize(purpose);
        String requiredStepCode;
        if (CompanionSessionArtifactUploadPolicy.PAYMENT_EVIDENCE.equals(normalizedPurpose)) {
            requiredStepCode = "PAYMENT_EVIDENCE";
        } else if (CompanionSessionArtifactUploadPolicy.PRESCRIPTION_IMAGE.equals(
                normalizedPurpose)) {
            requiredStepCode = "PRESCRIPTION_DOCUMENTS";
        } else {
            return false;
        }
        return requiredStepCode.equals(normalize(expectedStepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    /** 복약 확인 입력은 화면에서 확인한 세션과 해당 약국 단계가 그대로일 때만 적용한다. */
    static boolean matchesMedicationExpectation(
            CompanionSession session,
            String expectedSessionId,
            String expectedStepCode
    ) {
        String stepCode = normalize(expectedStepCode);
        return ("MEDICATION_CONFIRMATION".equals(stepCode)
                || "LEGACY_CORE_PHARMACY".equals(stepCode))
                && matchesAdvanceExpectation(session, expectedSessionId, expectedStepCode);
    }

    void saveMedicationNote(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String medicationNote,
            RepositoryCallback<ManagerDashboard> callback);

    void savePharmacySummary(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String pharmacySummary,
            RepositoryCallback<ManagerDashboard> callback);

    void updatePreConsultationConfirmed(
            String managerUserId,
            boolean preConsultationConfirmed,
            RepositoryCallback<ManagerDashboard> callback
    );

    void updatePrescriptionCollected(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            boolean prescriptionCollected,
            RepositoryCallback<ManagerDashboard> callback
    );

    void updatePharmacyCompleted(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            boolean pharmacyCompleted,
            RepositoryCallback<ManagerDashboard> callback);

    void updateMedicationGuidanceCompleted(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            boolean medicationGuidanceCompleted,
            RepositoryCallback<ManagerDashboard> callback
    );

    default void replaceSessionArtifacts(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String purpose,
            String clientRequestId,
            List<Uri> fileUris,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        callback.onError("현재 실행 모드에서는 동행 첨부를 저장할 수 없습니다.");
    }

    default void clearSessionArtifacts(
            String managerUserId,
            String expectedSessionId,
            String expectedStepCode,
            String purpose,
            RepositoryCallback<ManagerDashboard> callback
    ) {
        callback.onError("현재 실행 모드에서는 동행 첨부를 삭제할 수 없습니다.");
    }

    void getManagerHomeProfile(String managerUserId, RepositoryCallback<ManagerHomeProfile> callback);

    /** 미지원 환경은 기존 배정 내역으로 바로 연결한다. */
    default boolean supportsDirectMatching() {
        return false;
    }

    default void getMatchOffers(String uid, RepositoryCallback<List<ManagerMatchOffer>> callback) {
        callback.onError("이 환경에서는 직접 매칭을 사용할 수 없습니다.");
    }

    default boolean isManagerProfileEnabled() {
        return false;
    }

    default void getQualificationReviews(String uid, RepositoryCallback<List<QualificationReview>> callback) {
        callback.onError("이 환경에서는 선택 증빙을 조회할 수 없습니다.");
    }

    /** 새 등록은 버전 0, 교체·철회는 조회한 버전으로 요청한다. 이미지를 비우면 철회한다. */
    default void submitQualificationReview(String uid, QualificationSamples.Kind kind, long version,
                                           @Nullable Bitmap image, boolean publishOnApproval,
                                           RepositoryCallback<List<QualificationReview>> callback) {
        callback.onError("이 환경에서는 선택 증빙을 변경할 수 없습니다.");
    }

    default void getOwnProfile(String uid, RepositoryCallback<ManagerPublicProfile> callback) {
        callback.onError("이 환경에서는 매니저 프로필을 조회할 수 없습니다.");
    }

    default void saveIntroduction(String uid, String introduction, long version,
                                  RepositoryCallback<ManagerPublicProfile> callback) {
        callback.onError("이 환경에서는 자기소개를 저장할 수 없습니다.");
    }

    default void savePublicPortrait(String uid, String introduction, long version, String pixels,
                                    RepositoryCallback<ManagerPublicProfile> callback) {
        callback.onError("이 환경에서는 검수용 공개 사진을 저장할 수 없습니다.");
    }

    default void getMatchOffers(String uid, String sex, Integer minAge, Integer maxAge,
                                RepositoryCallback<List<ManagerMatchOffer>> callback) {
        if (sex == null && minAge == null && maxAge == null) {
            getMatchOffers(uid, callback);
            return;
        }
        callback.onError("이 환경에서는 성별과 나이로 일정을 조회할 수 없습니다.");
    }

    default void claimMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<ManagerMatchOffer.Result> callback) {
        callback.onError("이 환경에서는 직접 매칭을 사용할 수 없습니다.");
    }

    default void getAssignedInstructions(String uid, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        callback.onError("현재 배정된 예약의 전달사항을 확인할 수 없습니다.");
    }

    default void getConfirmedMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<AppointmentRequest> callback) {
        callback.onError("매칭 상세 정보를 불러오지 못했습니다.");
    }

    /** 인증된 매니저 본인에게 배정된 목록만 반환한다. 미지원 저장소는 0건으로 위장하지 않는다. */
    default void getManagerAppointments(
            String managerUserId,
            RepositoryCallback<List<AppointmentRequest>> callback
    ) {
        callback.onError("현재 연결에서는 매칭 목록을 조회할 수 없습니다.");
    }

    void getManagerDocumentOverview(String managerUserId, RepositoryCallback<ManagerDocumentOverview> callback);

    void getManagerHistoryDetails(
            String managerUserId,
            RepositoryCallback<List<AppointmentRequestDetail>> callback
    );

    void saveManagerDocumentSummary(
            String managerUserId,
            String documentSummary,
            RepositoryCallback<ManagerHomeProfile> callback
    );

    void saveManagerDocumentFileMetadata(
            String managerUserId,
            ManagerDocumentFileMetadata documentFileMetadata,
            RepositoryCallback<ManagerHomeProfile> callback
    );

    void saveManagerDocumentDraftFileMetadata(
            String managerUserId,
            ManagerDocumentFileMetadata documentFileMetadata,
            RepositoryCallback<ManagerHomeProfile> callback
    );

    void saveManagerAvailabilitySummary(
            String managerUserId,
            String availabilitySummary,
            RepositoryCallback<ManagerHomeProfile> callback
    );

    void submitSessionReport(
            String managerUserId,
            String summary,
            String treatmentNotes,
            String medicationNotes,
            String medicationName,
            String medicationChangeSummary,
            String medicationScheduleNote,
            MedicationComparisonDecision medicationComparisonDecision,
            String medicationComparisonNote,
            String nextVisitAt,
            RepositoryCallback<SessionReport> callback
    );

    void getSupportInquiries(
            String managerUserId,
            RepositoryCallback<List<SupportInquiry>> callback
    );

    void submitSupportInquiry(
            String managerUserId,
            SupportInquiryCategory category,
            String title,
            String body,
            RepositoryCallback<List<SupportInquiry>> callback
    );

    boolean isFirebaseBacked();

    default boolean supportsManagerPhoto() { return false; }

    default void submitSupportInquiry(String managerId, SupportInquiryCategory category,
            String title, String body, SupportPhoto photo, RepositoryCallback<List<SupportInquiry>> callback) {
        callback.onError("현재 문의 사진을 첨부할 수 없습니다.");
    }
}
