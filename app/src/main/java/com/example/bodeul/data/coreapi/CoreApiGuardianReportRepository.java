package com.example.bodeul.data.coreapi;

import android.content.Context;

import androidx.annotation.Nullable;

import com.example.bodeul.data.GuardianReportRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.GuardianSharingConsent;
import com.example.bodeul.domain.model.GuardianSharingConsentScope;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.GuardianReportDashboard;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.HospitalGuideFallbackFactory;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.SessionReport;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/**
 * 보호자 화면의 예약·세션·리포트를 Core API 원본만으로 조합한다.
 */
public final class CoreApiGuardianReportRepository implements GuardianReportRepository {
    private final CoreApiAppointmentClient appointmentClient;
    private final CoreApiCompanionSessionClient sessionClient;

    private final CoreApiAuthenticatedClient client;
    private final boolean legacyLocation;

    public CoreApiGuardianReportRepository(Context context) {
        this(context, new CoreApiAppointmentClient(context), new CoreApiCompanionSessionClient(context));
    }

    CoreApiGuardianReportRepository(Context context, CoreApiAppointmentClient appointments,
            CoreApiCompanionSessionClient sessions) {
        appointmentClient = appointments;
        sessionClient = sessions;
        client = new CoreApiAuthenticatedClient(context);
        legacyLocation = com.example.bodeul.util.LegacyManagerLocationSharingPolicy.isEnabled(context);
    }

    @Override
    public void getGuardianDashboard(User guardian, RepositoryCallback<GuardianReportDashboard> callback) {
        if (guardian == null || guardian.getRole() != UserRole.GUARDIAN) {
            callback.onError("보호자 계정으로 로그인해주세요.");
            return;
        }
        client.executeForAccount(guardian.getId(), (token, check) -> {
            List<AppointmentRequest> appointments = appointmentClient.requestAppointments(token, check);
            List<CoreApiCompanionSessionClient.SessionSnapshot> sessions = sessionClient.requestSessions(token, check);
            List<GuardianReportEntry> entries = new ArrayList<>();
            for (AppointmentRequest appointment : appointments) {
                String id = appointmentClient.getKnownCoreId(appointment.getId());
                entries.add(readEntry(appointment, findSession(sessions, id), false, token, check));
            }
            return new GuardianReportDashboard(guardian, entries);
        }, callback, "보호자 예약을 불러오지 못했습니다.", "보호자 예약 목록");
    }

    @Override
    public void getGuardianEntry(User guardian, String requestId, RepositoryCallback<GuardianReportEntry> callback) {
        readShared(guardian, requestId, false, callback);
    }

    void getSharedDetail(User guardian, String requestId, RepositoryCallback<AppointmentRequestDetail> callback) {
        readShared(guardian, requestId, true, new RepositoryCallback<GuardianReportEntry>() {
            @Override public void onSuccess(GuardianReportEntry entry) {
                callback.onSuccess(new AppointmentRequestDetail(entry.getAppointmentRequest(), entry.getPatient(),
                        guardian, entry.getManager(), entry.getSession(), entry.getSessionReport(),
                        entry.getHospitalGuide()));
            }

            @Override public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    private void readShared(User guardian, String requestId, boolean includeRealtime,
            RepositoryCallback<GuardianReportEntry> callback) {
        if (guardian == null || guardian.getRole() != UserRole.GUARDIAN) {
            callback.onError("보호자 계정으로 로그인해주세요.");
            return;
        }
        appointmentClient.resolveCoreId(requestId, new RepositoryCallback<String>() {
            @Override public void onSuccess(String coreId) {
                client.executeForAccount(guardian.getId(), (token, check) -> {
                    AppointmentRequest appointment = appointmentClient.requestAppointment(coreId, token, check);
                    // 공유 철회 후 목록에서 빠진 세션을 과거 참조나 Firestore에서 되살리지 않는다.
                    CoreApiCompanionSessionClient.SessionSnapshot session =
                            findSession(sessionClient.requestSessions(token, check), coreId);
                    return readEntry(appointment, session, includeRealtime, token, check);
                }, callback, "공유된 예약을 불러오지 못했습니다.", "보호자 예약 상세");
            }

            @Override public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    private GuardianReportEntry readEntry(AppointmentRequest appointment,
            @Nullable CoreApiCompanionSessionClient.SessionSnapshot snapshot,
            boolean includeRealtime, String token, @Nullable String check) throws Exception {
        if (snapshot == null) return toEntry(appointment, null, null, null);
        CompanionSession session = snapshot.merge(null, appointment.getId());
        SessionReport report = null;
        if (includeRealtime || snapshot.getStatus() == SessionStatus.COMPLETED) {
            GuardianSharingConsent consent = CoreApiGuardianSharingConsentRepository.requestConsent(
                    client, snapshot.getCoreAppointmentId(), "GET", null, token, check);
            if (!canReadAppointment(consent)) {
                throw new JSONException("예약 공유 상태가 변경되었습니다.");
            }
            if (includeRealtime && canReadRealtime(consent, legacyLocation)) {
                sessionClient.requestRealtime(snapshot, token, check).applyTo(session);
            }
            if (canReadReport(consent, snapshot.getStatus())) {
                report = sessionClient.requestReport(snapshot, token, check).toModel(session.getId());
            }
        }
        return toEntry(appointment, session, report, snapshot);
    }

    static boolean canReadAppointment(@Nullable GuardianSharingConsent consent) {
        return consent != null && consent.isActive()
                && consent.getScopes().contains(GuardianSharingConsentScope.APPOINTMENT);
    }

    // 환자 위치는 전용 API에서만 읽는다. 위치 동의로 채팅 조회를 요청하지 않는다.
    static boolean canReadRealtime(@Nullable GuardianSharingConsent consent, boolean legacyLocation) {
        return canReadAppointment(consent)
                && (consent.getScopes().contains(GuardianSharingConsentScope.CHAT)
                || (legacyLocation && consent.isLocationSharingAvailable()
                && consent.getScopes().contains(GuardianSharingConsentScope.LOCATION)));
    }

    static boolean canReadReport(@Nullable GuardianSharingConsent consent, SessionStatus status) {
        return status == SessionStatus.COMPLETED && canReadAppointment(consent)
                && consent.getScopes().contains(GuardianSharingConsentScope.REPORT);
    }

    @Override
    public boolean isFirebaseBacked() {
        return true;
    }

    @Nullable
    static CoreApiCompanionSessionClient.SessionSnapshot findSession(
            List<CoreApiCompanionSessionClient.SessionSnapshot> sessions, String coreId) throws JSONException {
        CoreApiCompanionSessionClient.SessionSnapshot found = null;
        for (CoreApiCompanionSessionClient.SessionSnapshot session : sessions) {
            if (!session.getCoreAppointmentId().equals(coreId)) continue;
            if (found != null) throw new JSONException("동행 세션을 확인할 수 없습니다.");
            found = session;
        }
        return found;
    }

    private GuardianReportEntry toEntry(
            AppointmentRequest appointment,
            @Nullable CompanionSession session,
            @Nullable SessionReport report,
            @Nullable CoreApiCompanionSessionClient.SessionSnapshot sessionSnapshot
    ) {
        HospitalGuide guide = sessionSnapshot == null
                ? null
                : sessionSnapshot.toHospitalGuide(
                        appointment.getHospitalName(),
                        appointment.getDepartmentName());
        return new GuardianReportEntry(
                appointment,
                new User(
                        appointment.getPatientUserId(),
                        UserRole.PATIENT,
                        appointment.getPatientName(),
                        appointment.getPatientEmail(),
                        appointment.getPatientPhone()),
                toManager(appointment),
                session,
                report,
                guide == null
                        ? HospitalGuideFallbackFactory.create(
                                appointment.getHospitalName(),
                                appointment.getDepartmentName())
                        : guide);
    }

    @Nullable
    private User toManager(AppointmentRequest appointment) {
        if (appointment.getManagerUserId().isEmpty()) {
            return null;
        }
        String name = appointment.getManagerName().isEmpty()
                ? "배정 매니저"
                : appointment.getManagerName();
        return new User(
                appointment.getManagerUserId(),
                UserRole.MANAGER,
                name,
                appointment.getManagerEmail(),
                appointment.getManagerPhone());
    }
}
