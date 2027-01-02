package com.example.bodeul.data.coreapi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.firebase.FirebaseBookingRepository;
import com.example.bodeul.domain.model.AppointmentFollowUpRecord;
import com.example.bodeul.domain.model.AppointmentFollowUpReviewRating;
import com.example.bodeul.domain.model.AppointmentReviewStars;
import com.example.bodeul.domain.model.AppointmentFollowUpSettlementStatus;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.BookingHospitalOption;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.ChatRoomUpdate;
import com.example.bodeul.domain.model.CompanionChatAttachment;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.HospitalGuideFallbackFactory;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * 예약·세션·채팅·위치·리포트는 Core API에서 읽고, 병원 가이드 등 아직 남은 보조 자료만 Firebase에서 합성한다.
 */
public final class CoreApiBookingRepository implements BookingRepository {
    private static final long CORE_REFRESH_INTERVAL_MILLIS = 10_000L;
    private static final String LEGACY_REQUIRED_MESSAGE =
            "이 예약에는 아직 Firestore 채팅 연결 정보가 없습니다.";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final CoreApiAppointmentClient appointmentClient;
    private final CoreApiCompanionSessionClient sessionClient;
    private final CoreApiFollowUpClient followUpClient;
    private final CoreApiGuardianReportRepository sharedBookings;
    private final FirebaseBookingRepository firebaseRepository;

    public CoreApiBookingRepository(
            Context context,
            FirebaseBookingRepository firebaseRepository
    ) {
        this.appointmentClient = new CoreApiAppointmentClient(context);
        this.sessionClient = new CoreApiCompanionSessionClient(context);
        this.followUpClient = new CoreApiFollowUpClient(context);
        this.firebaseRepository = firebaseRepository;
        this.sharedBookings = new CoreApiGuardianReportRepository(context, appointmentClient, sessionClient);
    }

    @Override
    public void getHospitalOptions(RepositoryCallback<List<BookingHospitalOption>> callback) {
        firebaseRepository.getHospitalOptions(callback);
    }

    @Override
    public void getMyAppointmentRequests(
            User currentUser,
            RepositoryCallback<List<AppointmentRequest>> callback
    ) {
        appointmentClient.getAppointments(currentUser == null ? null : currentUser.getId(), callback);
    }

    @Override
    public void getOwnCareSource(User patient, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        if (patient == null || patient.getRole() != UserRole.PATIENT || patient.getId() == null
                || patient.getId().isEmpty() || appointmentClient.getKnownCoreId(requestId).isEmpty()) {
            BookingRepository.super.getOwnCareSource(patient, requestId, callback);
            return;
        }
        appointmentClient.getAppointment(patient.getId(), requestId, callback);
    }

    @Override
    public boolean isKnownAppointmentAlias(String first, String second) {
        return appointmentClient.isKnownAppointmentAlias(first, second);
    }

    @Override
    public boolean isManagerProfileEnabled() {
        return CoreApiManagerProfileClient.enabled();
    }

    @Override
    public void getManagerProfile(User currentUser, String requestId,
                                  RepositoryCallback<ManagerPublicProfile> callback) {
        if (!isManagerProfileEnabled() || currentUser == null
                || (currentUser.getRole() != UserRole.PATIENT && currentUser.getRole() != UserRole.GUARDIAN)) {
            BookingRepository.super.getManagerProfile(currentUser, requestId, callback);
            return;
        }
        // 이미 열어 본 예약의 참조만 사용한다. 담당자 ID로 임의의 프로필을 검색하지 않는다.
        String coreId = appointmentClient.getKnownCoreId(requestId);
        if (coreId.isEmpty()) {
            callback.onError("예약 상세를 다시 열어 주세요.");
            return;
        }
        appointmentClient.profiles.getAssigned(currentUser.getId(), coreId, currentUser.getRole(), callback);
    }

    @Override
    public void getChatActivity(User user, RepositoryCallback<Map<String, ChatRoomUpdate>> callback) {
        sessionClient.getChatActivity(user.getId(), callback);
    }

    @Override
    public void leaveCompletedChat(User user, String sessionId, RepositoryCallback<Boolean> callback) {
        sessionClient.leaveCompletedChat(user.getId(), sessionId, callback);
    }

    @Override
    public void getSignedInNotices(String uid, RepositoryCallback<List<AppointmentNotice>> callback) {
        appointmentClient.getNotifications(uid, callback);
    }

    @Override
    public void getAppointmentRequestDetail(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentRequestDetail> target
    ) {
        if (currentUser.getRole() == UserRole.GUARDIAN) {
            sharedBookings.getSharedDetail(currentUser, requestId, target);
            return;
        }
        String patientUid = currentUser.getRole() == UserRole.PATIENT ? currentUser.getId() : null;
        var callback = detailCallback(() -> CoreApiAuthenticatedClient.matchesAccount(patientUid), () -> false, target);
        appointmentClient.getAppointment(patientUid, requestId, new RepositoryCallback<AppointmentRequest>() {
            @Override
            public void onSuccess(AppointmentRequest request) {
                enrichWithLegacyDetail(currentUser, request, callback);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    @Override
    public Runnable observeAppointmentRequestDetail(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentRequestDetail> target
    ) {
        if (currentUser.getRole() == UserRole.GUARDIAN) {
            return observeSharedBooking(currentUser, requestId, target);
        }
        AtomicBoolean stopped = new AtomicBoolean(false);
        AtomicReference<Runnable> detachListener = new AtomicReference<>(() -> {});
        AtomicReference<Runnable> pollTask = new AtomicReference<>(() -> {});
        AtomicReference<AppointmentRequestDetail> latestLegacyDetail = new AtomicReference<>();
        String patientUid = currentUser.getRole() == UserRole.PATIENT ? currentUser.getId() : null;
        var callback = detailCallback(() -> CoreApiAuthenticatedClient.matchesAccount(patientUid), stopped::get, target);
        appointmentClient.getAppointment(patientUid, requestId, new RepositoryCallback<AppointmentRequest>() {
            @Override
            public void onSuccess(AppointmentRequest request) {
                if (stopped.get()) {
                    return;
                }
                String legacyId = appointmentClient.getKnownLegacyFirestoreId(request.getId());
                if (legacyId.isEmpty()) {
                    AppointmentRequestDetail coreOnlyDetail = toCoreOnlyDetail(request);
                    latestLegacyDetail.set(coreOnlyDetail);
                    enrichWithCoreSession(request, coreOnlyDetail, callback);
                    scheduleCoreRefresh(
                            patientUid,
                            requestId,
                            stopped,
                            latestLegacyDetail,
                            pollTask,
                            callback);
                    return;
                }

                Runnable detach = firebaseRepository.observeAppointmentRequestDetail(
                        currentUser,
                        legacyId,
                        new RepositoryCallback<AppointmentRequestDetail>() {
                            @Override
                            public void onSuccess(AppointmentRequestDetail legacyDetail) {
                                if (stopped.get()) {
                                    return;
                                }
                                latestLegacyDetail.set(legacyDetail);
                                appointmentClient.getAppointment(
                                        patientUid,
                                        request.getId(),
                                        new RepositoryCallback<AppointmentRequest>() {
                                            @Override
                                            public void onSuccess(AppointmentRequest currentRequest) {
                                                if (!stopped.get()) {
                                                    enrichWithCoreSession(
                                                            currentRequest,
                                                            legacyDetail,
                                                            new RepositoryCallback<AppointmentRequestDetail>() {
                                                                @Override
                                                                public void onSuccess(
                                                                        AppointmentRequestDetail result
                                                                ) {
                                                                    if (!stopped.get()) {
                                                                        callback.onSuccess(result);
                                                                    }
                                                                }

                                                                @Override
                                                                public void onError(String message) {
                                                                    if (!stopped.get()) {
                                                                        callback.onError(message);
                                                                    }
                                                                }
                                                            });
                                                }
                                            }

                                            @Override
                                            public void onError(String message) {
                                                if (!stopped.get()) {
                                                    callback.onError(message);
                                                }
                                            }
                                        });
                            }

                            @Override
                            public void onError(String message) {
                                if (!stopped.get()) {
                                    callback.onError(message);
                                }
                            }
                        });
                detachListener.set(detach);
                scheduleCoreRefresh(
                        patientUid,
                        requestId,
                        stopped,
                        latestLegacyDetail,
                        pollTask,
                        callback);
                if (stopped.get()) {
                    detach.run();
                }
            }

            @Override
            public void onError(String message) {
                if (!stopped.get()) {
                    callback.onError(message);
                }
            }
        });

        return () -> {
            stopped.set(true);
            detachListener.get().run();
            mainHandler.removeCallbacks(pollTask.get());
        };
    }

    @Override
    public void createAppointmentRequest(
            User currentUser,
            BookingRequestDraft bookingRequestDraft,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        if (currentUser == null || currentUser.getRole() != UserRole.PATIENT) {
            callback.onError("환자 본인으로 로그인해 주세요.");
            return;
        }
        appointmentClient.createAppointment(currentUser.getId(), bookingRequestDraft, isMatchPaymentPreviewEnabled(), callback);
    }

    private boolean payoutEnabled(User manager) {
        return isMatchPaymentPreviewEnabled() && CoreApiManagerProfileClient.enabled()
                && manager != null && manager.getRole() == UserRole.MANAGER;
    }

    @Override
    public void getPreviewWallet(User manager, RepositoryCallback<Wallet> callback) {
        if (!payoutEnabled(manager)) {
            BookingRepository.super.getPreviewWallet(manager, callback);
            return;
        }
        appointmentClient.payouts.read(manager.getId(), callback);
    }

    @Override
    public void savePreviewWallet(User manager, Wallet expected, Bank bank, long amount, RepositoryCallback<Wallet> callback) {
        if (!payoutEnabled(manager)) {
            BookingRepository.super.savePreviewWallet(manager, expected, bank, amount, callback);
            return;
        }
        appointmentClient.payouts.save(manager.getId(), expected, bank, amount, callback);
    }

    @Override
    public boolean isMatchPaymentPreviewEnabled() {
        return BuildConfig.DEBUG && BuildConfig.MATCH_PAYMENT_PREVIEW;
    }

    @Override
    public void confirmPreviewDeposit(User currentUser, AppointmentRequest request, RepositoryCallback<Void> callback) {
        if (!isMatchPaymentPreviewEnabled() || currentUser == null || currentUser.getRole() != UserRole.PATIENT) {
            callback.onError("이 계정에서는 모의 입금을 확인할 수 없습니다.");
            return;
        }
        appointmentClient.confirmPreviewDeposit(currentUser.getId(), request, callback);
    }

    @Override
    public void updateInstructions(User currentUser, String requestId, BookingInstructions change,
                                   RepositoryCallback<Void> callback) {
        if (currentUser == null || currentUser.getRole() != UserRole.PATIENT || TextUtils.isEmpty(requestId)
                || change == null || !change.valid()) {
            callback.onError("환자 본인 계정과 전달사항을 확인해 주세요.");
            return;
        }
        appointmentClient.updateInstructions(currentUser.getId(), requestId, change, callback);
    }

    @Override
    public void updateAppointmentRequest(
            User currentUser,
            String requestId,
            BookingRequestDraft bookingRequestDraft,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        appointmentClient.updateAppointment(requestId, bookingRequestDraft, callback);
    }

    @Override
    public void cancelAppointmentRequest(
            User currentUser,
            BookingCancellation shown,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        if (shown == null || !shown.matchesUser(currentUser)) {
            callback.onError("예약한 환자 본인만 취소할 수 있습니다.");
            return;
        }
        appointmentClient.cancelAppointment(shown, callback);
    }

    @Override
    public void getAppointmentFollowUp(
            User currentUser,
            String requestId,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    ) {
        withCoreId(requestId, callback, coreId ->
                followUpClient.getFollowUp(currentUser.getId(), coreId, requestId, callback));
    }

    @Override
    public void saveAppointmentReviewStars(
            User currentUser,
            String requestId,
            long version,
            AppointmentReviewStars stars,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    ) {
        if (currentUser == null || currentUser.getRole() != UserRole.PATIENT || stars == null || version < 0) {
            callback.onError("완료된 본인 예약에만 별점을 남길 수 있습니다.");
            return;
        }
        withCoreId(requestId, callback, coreId ->
                followUpClient.saveStars(currentUser.getId(), coreId, requestId, version, stars, callback));
    }

    @Override
    public void saveAppointmentFollowUpReview(
            User currentUser,
            String requestId,
            AppointmentFollowUpReviewRating reviewRating,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    ) {
        withCoreId(requestId, callback, coreId ->
                followUpClient.saveReview(coreId, requestId, reviewRating, callback));
    }

    @Override
    public void saveAppointmentFollowUpSettlement(
            User currentUser,
            String requestId,
            AppointmentFollowUpSettlementStatus settlementStatus,
            String settlementNote,
            RepositoryCallback<AppointmentFollowUpRecord> callback
    ) {
        withCoreId(requestId, callback, coreId ->
                followUpClient.saveSettlement(
                        coreId,
                        requestId,
                        settlementStatus,
                        settlementNote,
                        callback));
    }

    @Override
    public void sendCompanionChatMessage(
            User currentUser,
            String requestId,
            String expectedSessionId,
            String message,
            List<CompanionChatAttachment> attachments,
            RepositoryCallback<AppointmentRequestDetail> callback
    ) {
        CoreApiCompanionSessionClient.SessionSnapshot session =
                sessionClient.findKnown(null, appointmentClient.getKnownCoreId(requestId));
        if (session == null || TextUtils.isEmpty(expectedSessionId)
                || !expectedSessionId.equals(session.getExternalId())) {
            callback.onError("동행 정보가 변경되었습니다. 채팅을 다시 열어 주세요.");
            return;
        }
        sessionClient.sendRealtimeMessage(
                session.getCoreId(),
                message,
                attachments,
                new RepositoryCallback<CoreApiCompanionSessionClient.RealtimeSnapshot>() {
                    @Override
                    public void onSuccess(CoreApiCompanionSessionClient.RealtimeSnapshot result) {
                        getAppointmentRequestDetail(currentUser, requestId, callback);
                    }

                    @Override
                    public void onError(String errorMessage) {
                        callback.onError(errorMessage);
                    }
                });
    }

    @Override
    public void markCompanionChatRead(User currentUser, String requestId) {
        sessionClient.markRealtimeRead(resolveKnownSessionId(requestId));
    }

    @Override
    public boolean isFirebaseBacked() {
        return true;
    }

    private void enrichWithLegacyDetail(
            User currentUser,
            AppointmentRequest request,
            RepositoryCallback<AppointmentRequestDetail> callback
    ) {
        String legacyId = appointmentClient.getKnownLegacyFirestoreId(request.getId());
        if (legacyId.isEmpty()) {
            enrichWithCoreSession(request, toCoreOnlyDetail(request), callback);
            return;
        }
        firebaseRepository.getAppointmentRequestDetail(
                currentUser,
                legacyId,
                new RepositoryCallback<AppointmentRequestDetail>() {
                    @Override
                    public void onSuccess(AppointmentRequestDetail legacyDetail) {
                        enrichWithCoreSession(request, legacyDetail, callback);
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                });
    }

    private void enrichWithCoreSession(
            AppointmentRequest request,
            AppointmentRequestDetail legacyDetail,
            RepositoryCallback<AppointmentRequestDetail> callback
    ) {
        if (request.getStatus() == AppointmentStatus.REQUESTED || request.getStatus() == AppointmentStatus.CANCELED) {
            callback.onSuccess(copyDetail(request, legacyDetail, null, null, legacyDetail.getHospitalGuide()));
            return;
        }
        CompanionSession legacySession = legacyDetail.getSession();
        sessionClient.findSession(
                legacySession == null ? null : legacySession.getId(),
                appointmentClient.getKnownCoreId(request.getId()),
                new RepositoryCallback<CoreApiCompanionSessionClient.SessionSnapshot>() {
                    @Override
                    public void onSuccess(
                            CoreApiCompanionSessionClient.SessionSnapshot sessionSnapshot
                    ) {
                        if (sessionSnapshot == null) {
                            if (legacySession != null) {
                                callback.onError("PostgreSQL 동행 세션 정보를 찾지 못했습니다.");
                                return;
                            }
                            callback.onSuccess(copyDetail(
                                    request,
                                    legacyDetail,
                                    null,
                                    null,
                                    legacyDetail.getHospitalGuide()));
                            return;
                        }
                        if (!sessionSnapshot.getManagerUserId().equals(request.getManagerUserId())) {
                            callback.onError("담당 매니저가 변경되었습니다. 예약을 다시 확인해 주세요.");
                            return;
                        }
                        CompanionSession session = sessionSnapshot.merge(
                                legacySession != null && sessionSnapshot.getExternalId().equals(legacySession.getId())
                                        ? legacySession : null, request.getId());
                        sessionClient.enrichWithRealtime(
                                sessionSnapshot,
                                session,
                                new RepositoryCallback<CompanionSession>() {
                                    @Override
                                    public void onSuccess(CompanionSession realtimeSession) {
                                        if (sessionSnapshot.getStatus() != SessionStatus.COMPLETED) {
                                            callback.onSuccess(copyDetail(
                                                    request,
                                                    legacyDetail,
                                                    realtimeSession,
                                                    null,
                                                    resolveHospitalGuide(
                                                            request,
                                                            legacyDetail,
                                                            sessionSnapshot)));
                                            return;
                                        }
                                        sessionClient.getReport(
                                                sessionSnapshot,
                                                new RepositoryCallback<CoreApiCompanionSessionClient.ReportSnapshot>() {
                                                    @Override
                                                    public void onSuccess(
                                                            CoreApiCompanionSessionClient.ReportSnapshot report
                                                    ) {
                                                        callback.onSuccess(copyDetail(
                                                                request,
                                                                legacyDetail,
                                                                realtimeSession,
                                                                report.toModel(realtimeSession.getId()),
                                                                resolveHospitalGuide(
                                                                        request,
                                                                        legacyDetail,
                                                                        sessionSnapshot)));
                                                    }

                                                    @Override
                                                    public void onError(String message) {
                                                        callback.onError(message);
                                                    }
                                                });
                                    }

                                    @Override
                                    public void onError(String message) {
                                        callback.onError(message);
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                });
    }

    private String resolveKnownSessionId(String requestId) {
        String coreAppointmentId = appointmentClient.getKnownCoreId(requestId);
        CoreApiCompanionSessionClient.SessionSnapshot session = sessionClient.findKnown(
                null,
                coreAppointmentId);
        return session == null ? requestId : session.getCoreId();
    }

    private AppointmentRequestDetail copyDetail(
            AppointmentRequest request,
            AppointmentRequestDetail legacyDetail,
            @Nullable CompanionSession session,
            @Nullable SessionReport report,
            @Nullable HospitalGuide hospitalGuide
    ) {
        return new AppointmentRequestDetail(
                request,
                legacyDetail.getPatient(),
                legacyDetail.getGuardian(),
                currentManager(request),
                session,
                report,
                hospitalGuide,
                legacyDetail.getFollowUpRecord());
    }

    static HospitalGuide resolveHospitalGuide(
            AppointmentRequest request,
            AppointmentRequestDetail legacyDetail,
            CoreApiCompanionSessionClient.SessionSnapshot sessionSnapshot
    ) {
        HospitalGuide guide = sessionSnapshot.toHospitalGuide(
                request.getHospitalName(),
                request.getDepartmentName());
        HospitalGuide resolvedGuide = guide == null
                ? legacyDetail.getHospitalGuide()
                : guide;
        return HospitalGuideFallbackFactory.fallbackIfMissing(
                resolvedGuide,
                request.getHospitalName(),
                request.getDepartmentName());
    }

    private Runnable observeSharedBooking(User guardian, String requestId,
            RepositoryCallback<AppointmentRequestDetail> callback) {
        class Observer implements Runnable, RepositoryCallback<AppointmentRequestDetail> {
            boolean stopped;

            @Override public void run() {
                if (!stopped) sharedBookings.getSharedDetail(guardian, requestId, this);
            }

            @Override public void onSuccess(AppointmentRequestDetail result) {
                if (stopped) return;
                callback.onSuccess(result);
                if (!stopped) mainHandler.postDelayed(this, CORE_REFRESH_INTERVAL_MILLIS);
            }

            @Override public void onError(String message) {
                if (!stopped) callback.onError(message);
            }
        }
        Observer observer = new Observer();
        observer.run();
        return () -> {
            observer.stopped = true;
            mainHandler.removeCallbacks(observer);
        };
    }

    // 예약 조회 뒤 세션·가이드를 합치는 동안 계정이 바뀔 수 있어 전달 직전에도 검사한다.
    static RepositoryCallback<AppointmentRequestDetail> detailCallback(
            BooleanSupplier sameAccount, BooleanSupplier stopped, RepositoryCallback<AppointmentRequestDetail> target) {
        return new RepositoryCallback<AppointmentRequestDetail>() {
            @Override public void onSuccess(AppointmentRequestDetail detail) {
                if (stopped.getAsBoolean()) return;
                if (sameAccount.getAsBoolean()) target.onSuccess(detail);
                else target.onError("로그인 정보가 변경되었습니다.");
            }

            @Override public void onError(String message) {
                if (!stopped.getAsBoolean()) target.onError(sameAccount.getAsBoolean() ? message : "로그인 정보가 변경되었습니다.");
            }
        };
    }

    private void scheduleCoreRefresh(
            String patientUid,
            String requestId,
            AtomicBoolean stopped,
            AtomicReference<AppointmentRequestDetail> latestLegacyDetail,
            AtomicReference<Runnable> pollTask,
            RepositoryCallback<AppointmentRequestDetail> callback
    ) {
        Runnable refresh = new Runnable() {
            @Override
            public void run() {
                if (stopped.get()) {
                    return;
                }
                AppointmentRequestDetail legacyDetail = latestLegacyDetail.get();
                if (legacyDetail == null) {
                    mainHandler.postDelayed(this, CORE_REFRESH_INTERVAL_MILLIS);
                    return;
                }
                appointmentClient.getAppointment(
                        patientUid,
                        requestId,
                        new RepositoryCallback<AppointmentRequest>() {
                            @Override
                            public void onSuccess(AppointmentRequest request) {
                                if (stopped.get()) {
                                    return;
                                }
                                enrichWithCoreSession(
                                        request,
                                        legacyDetail,
                                        new RepositoryCallback<AppointmentRequestDetail>() {
                                            @Override
                                            public void onSuccess(AppointmentRequestDetail result) {
                                                if (!stopped.get()) {
                                                    callback.onSuccess(result);
                                                    mainHandler.postDelayed(
                                                            pollTask.get(),
                                                            CORE_REFRESH_INTERVAL_MILLIS);
                                                }
                                            }

                                            @Override
                                            public void onError(String message) {
                                                if (!stopped.get()) {
                                                    callback.onError(message);
                                                    mainHandler.postDelayed(
                                                            pollTask.get(),
                                                            CORE_REFRESH_INTERVAL_MILLIS);
                                                }
                                            }
                                        });
                            }

                            @Override
                            public void onError(String message) {
                                if (!stopped.get()) {
                                    callback.onError(message);
                                    mainHandler.postDelayed(
                                            pollTask.get(),
                                            CORE_REFRESH_INTERVAL_MILLIS);
                                }
                            }
                        });
            }
        };
        pollTask.set(refresh);
        mainHandler.postDelayed(refresh, CORE_REFRESH_INTERVAL_MILLIS);
    }

    private AppointmentRequestDetail toCoreOnlyDetail(AppointmentRequest request) {
        return new AppointmentRequestDetail(
                request,
                toParticipant(
                        request.getPatientUserId(),
                        UserRole.PATIENT,
                        request.getPatientName(),
                        request.getPatientEmail(),
                        request.getPatientPhone()),
                toParticipant(
                        request.getGuardianUserId(),
                        UserRole.GUARDIAN,
                        request.getGuardianName(),
                        request.getGuardianEmail(),
                        request.getGuardianPhone()),
                currentManager(request),
                null,
                null,
                null);
    }

    @Nullable
    static User currentManager(AppointmentRequest request) {
        // 최초 조회 때의 매니저를 재사용하면 배정 반납 후에도 이전 연락처가 보인다.
        String id = request.getManagerUserId();
        if (request.getStatus() == AppointmentStatus.REQUESTED || id == null || id.isEmpty()) return null;
        return new User(id, UserRole.MANAGER,
                request.getManagerName().isEmpty() ? "배정 매니저" : request.getManagerName(),
                request.getManagerEmail(), request.getManagerPhone());
    }

    @Nullable
    private User toParticipant(
            String userId,
            UserRole role,
            String name,
            String email,
            String phone
    ) {
        if (TextUtils.isEmpty(userId) && TextUtils.isEmpty(name)) {
            return null;
        }
        return new User(userId, role, name, email, phone);
    }

    private <T> void withLegacyId(
            String requestId,
            RepositoryCallback<T> callback,
            LegacyOperation operation
    ) {
        appointmentClient.resolveLegacyFirestoreId(
                requestId,
                new RepositoryCallback<String>() {
                    @Override
                    public void onSuccess(String legacyId) {
                        if (legacyId.isEmpty()) {
                            callback.onError(LEGACY_REQUIRED_MESSAGE);
                            return;
                        }
                        operation.run(legacyId);
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                });
    }

    private <T> void withCoreId(
            String requestId,
            RepositoryCallback<T> callback,
            CoreOperation operation
    ) {
        appointmentClient.resolveCoreId(
                requestId,
                new RepositoryCallback<String>() {
                    @Override
                    public void onSuccess(String coreId) {
                        if (coreId.isEmpty()) {
                            callback.onError("예약의 Core API 식별자를 확인하지 못했습니다.");
                            return;
                        }
                        operation.run(coreId);
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                });
    }

    private interface LegacyOperation {
        void run(String legacyId);
    }

    private interface CoreOperation {
        void run(String coreId);
    }
}
