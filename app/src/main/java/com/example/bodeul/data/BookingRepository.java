package com.example.bodeul.data;

import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.AppointmentFollowUpRecord;
import com.example.bodeul.domain.model.AppointmentFollowUpReviewRating;
import com.example.bodeul.domain.model.AppointmentReviewStars;
import com.example.bodeul.domain.model.AppointmentFollowUpSettlementStatus;
import com.example.bodeul.domain.model.BookingHospitalOption;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import com.example.bodeul.domain.model.CompanionChatAttachment;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.User;

import java.util.List;
import java.util.Map;

/**
 * 환자와 보호자의 동행 신청 생성 및 상태 조회를 담당하는 저장소 계약이다.
 */
public interface BookingRepository {
    default boolean isKnownAppointmentAlias(String first, String second) { return false; }

    void getHospitalOptions(RepositoryCallback<List<BookingHospitalOption>> callback);

    void getMyAppointmentRequests(User currentUser, RepositoryCallback<List<AppointmentRequest>> callback);

    /** 본인 예약의 기본 입력만 확인하며, 동행 세션과 채팅은 조회하지 않는다. */
    default void getOwnCareSource(User patient, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        callback.onError("이 환경에서는 이전 환자 정보를 불러올 수 없습니다.");
    }

    default boolean isManagerProfileEnabled() {
        return false;
    }

    default void getManagerProfile(User currentUser, String requestId,
                                   RepositoryCallback<ManagerPublicProfile> callback) {
        callback.onError("이 환경에서는 매니저 프로필을 조회할 수 없습니다.");
    }

    default void getChatActivity(User user, RepositoryCallback<Map<String, ChatRoomUpdate>> callback) {
        callback.onError("채팅 읽음 정보를 조회할 수 없습니다.");
    }

    default void leaveCompletedChat(User user, String sessionId, RepositoryCallback<Boolean> callback) {
        callback.onError("이 환경에서는 채팅방을 나갈 수 없습니다.");
    }

    default void getAppointmentNotices(User user, RepositoryCallback<List<AppointmentNotice>> callback) {
        getSignedInNotices(user.getId(), callback);
    }

    default void getSignedInNotices(String uid, RepositoryCallback<List<AppointmentNotice>> callback) {
        callback.onError("예약 알림을 조회할 수 없습니다.");
    }

    void getAppointmentRequestDetail(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentRequestDetail> callback
    );

    Runnable observeAppointmentRequestDetail(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentRequestDetail> callback
    );

    void createAppointmentRequest(
            User currentUser,
            BookingRequestDraft bookingRequestDraft,
            RepositoryCallback<AppointmentRequest> callback
    );

    default void getPreviewWallet(User manager, RepositoryCallback<Wallet> callback) {
        callback.onError("개발용 정산을 확인할 수 없습니다.");
    }

    default void savePreviewWallet(User manager, Wallet expected, Bank bank, long amount, RepositoryCallback<Wallet> callback) {
        callback.onError("개발용 정산을 변경할 수 없습니다.");
    }

    default boolean isMatchPaymentPreviewEnabled() {
        return false;
    }

    default void confirmPreviewDeposit(User currentUser, AppointmentRequest request,
            RepositoryCallback<Void> callback) {
        callback.onError("이 환경에서는 모의 입금을 확인할 수 없습니다.");
    }

    default void updateInstructions(User currentUser, String requestId, BookingInstructions change,
                                    RepositoryCallback<Void> callback) {
        callback.onError("이 환경에서는 전달사항만 수정할 수 없습니다.");
    }

    void updateAppointmentRequest(
            User currentUser,
            String requestId,
            BookingRequestDraft bookingRequestDraft,
            RepositoryCallback<AppointmentRequest> callback
    );

    void cancelAppointmentRequest(
            User currentUser,
            BookingCancellation shown,
            RepositoryCallback<AppointmentRequest> callback
    );

    void getAppointmentFollowUp(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    );

    void saveAppointmentReviewStars(
            User currentUser,
            String requestId,
            long version,
            AppointmentReviewStars stars,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    );

    void saveAppointmentFollowUpReview(
            User currentUser,
            String requestId,
            AppointmentFollowUpReviewRating reviewRating,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    );

    void saveAppointmentFollowUpSettlement(
            User currentUser,
            String requestId,
            AppointmentFollowUpSettlementStatus settlementStatus,
            String settlementNote,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    );

    void sendCompanionChatMessage(
            User currentUser,
            String requestId,
            String expectedSessionId,
            String message,
            List<CompanionChatAttachment> attachments,
            RepositoryCallback<AppointmentRequestDetail> callback
    );

    void markCompanionChatRead(User currentUser, String requestId);

    boolean isFirebaseBacked();
}
