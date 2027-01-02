package com.example.bodeul.data.coreapi;

import android.content.Context;

import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentCancellation;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.BookingPricePolicy;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.UserRole;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Firebase 인증 토큰으로 Core API 예약 경계를 호출한다.
 */
final class CoreApiAppointmentClient {
    private static final String MATCH_PAYMENT = "/api/appointments/match-payment-preview";
    private final CoreApiAuthenticatedClient authenticatedClient;
    final CoreApiManagerMatchClient matches;
    final CoreApiManagerProfileClient profiles;
    final CoreApiPayoutClient payouts;
    private final String previewUnavailableMessage;
    private final String priceServerUnavailableMessage;
    private final String scheduleServerUnavailableMessage;
    private final Map<String, AppointmentReference> references = new ConcurrentHashMap<>();
    private final Map<String, UUID> pendingCreateRequestIds = new ConcurrentHashMap<>();

    CoreApiAppointmentClient(Context context) {
        authenticatedClient = new CoreApiAuthenticatedClient(context);
        matches = new CoreApiManagerMatchClient(authenticatedClient);
        profiles = new CoreApiManagerProfileClient(authenticatedClient);
        payouts = new CoreApiPayoutClient(authenticatedClient);
        previewUnavailableMessage = context.getString(R.string.match_payment_unavailable);
        priceServerUnavailableMessage = context.getString(R.string.booking_price_server_unavailable);
        scheduleServerUnavailableMessage = context.getString(R.string.booking_schedule_server_unavailable);
    }

    void getAppointments(String expectedUid, RepositoryCallback<List<AppointmentRequest>> callback) {
        authenticatedClient.executeForAccount(expectedUid, this::requestAppointments,
                callback, "예약 목록을 불러오지 못했습니다.", "내 예약 목록");
    }

    void getNotifications(String uid, RepositoryCallback<List<AppointmentNotice>> callback) {
        authenticatedClient.executeForAccount(uid, (token, check) -> parseNotifications(
                requestJson("GET", "/api/appointments/notifications", null, token, check)),
                callback, "예약 알림을 불러오지 못했습니다.", "예약 알림");
    }

    static List<AppointmentNotice> parseNotifications(JSONObject body) throws JSONException {
        JSONArray rows = body.getJSONArray("notifications");
        if (rows.length() > 100) throw new JSONException("알림 개수가 올바르지 않습니다.");
        List<AppointmentNotice> result = new ArrayList<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject item = rows.getJSONObject(index);
            String id = item.getString("appointmentId");
            AppointmentNotice.Kind kind;
            try {
                kind = AppointmentNotice.Kind.valueOf(item.getString("kind"));
            } catch (IllegalArgumentException ignored) {
                // 새 서버에서 추가된 종류만 건너뛰고 잘못된 예약으로 이동하지 않는다.
                continue;
            }
            long appointment = item.getLong("appointmentAtMillis");
            long occurred = item.getLong("occurredAtMillis");
            long deadline = kind == AppointmentNotice.Kind.PREVIEW_DEPOSIT_DUE ? item.getLong("deadlineMillis") : 0;
            if (id.length() != 36 || !isUuid(id) || appointment <= 0 || occurred <= 0
                    || (kind == AppointmentNotice.Kind.PREVIEW_DEPOSIT_DUE && deadline <= 0)) {
                throw new JSONException("예약 알림 형식이 올바르지 않습니다.");
            }
            result.add(new AppointmentNotice(id, kind, appointment, occurred, deadline));
        }
        return result;
    }

    void getManagerAppointments(String expectedUid, RepositoryCallback<List<AppointmentRequest>> callback) {
        authenticatedClient.executeForAccount(expectedUid, this::requestAppointments,
                callback, "매칭 목록을 불러오지 못했습니다.", "매니저 매칭 목록");
    }

    List<AppointmentRequest> requestAppointments(String token, @Nullable String check) throws Exception {
        JSONArray items = requireAppointmentArray(requestJson("GET", "/api/appointments", null, token, check));
        List<AppointmentRequest> result = new ArrayList<>();
        for (int index = 0; index < items.length(); index++) {
            result.add(parseAndRemember(items.getJSONObject(index)).request);
        }
        return result;
    }

    AppointmentRequest requestAppointment(String coreId, String token, @Nullable String check) throws Exception {
        return requestDetail(coreId, token, check, false);
    }

    private AppointmentRequest requestDetail(String coreId, String token, @Nullable String check,
                                              boolean includeCare) throws Exception {
        String path = "/api/appointments/" + UUID.fromString(coreId) + (includeCare ? "?includeCareDetails=true" : "");
        JSONObject item = requestJson("GET", path, null, token, check);
        if (!coreId.equals(item.getString("id"))) {
            throw new JSONException("선택한 예약과 응답이 다릅니다.");
        }
        AppointmentRequest result = parseAndRemember(item).request;
        if (includeCare) result.setCareDetails(BookingCareJson.read(item));
        return result;
    }

    void getAssignedInstructions(String uid, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        authenticatedClient.executeForAccount(uid, (token, check) -> {
            String coreId = getKnownCoreId(requestId);
            if (coreId.isEmpty()) throw new JSONException("배정 목록을 다시 불러와 주세요.");
            AppointmentRequest result = requestDetail(coreId, token, check, BuildConfig.CARE_DETAILS_PREVIEW);
            if (!result.getId().equals(requestId) || normalizeText(result.getManagerUserId()).isEmpty()
                    || (result.getStatus() != AppointmentStatus.MATCHED && result.getStatus() != AppointmentStatus.IN_PROGRESS)) {
                throw new JSONException("현재 배정 정보를 확인해 주세요.");
            }
            return result;
        }, callback, "매니저 전달사항을 불러오지 못했습니다.", "배정 예약 전달사항 조회");
    }

    void getConfirmedMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<AppointmentRequest> callback) {
        authenticatedClient.executeForAccount(uid, (idToken, check) -> {
            AppointmentRequest result = requestDetail(offer.getId().toString(), idToken, check, false);
            if (result.getStatus() != AppointmentStatus.MATCHED) {
                throw new JSONException("확정된 예약 정보를 다시 확인해 주세요.");
            }
            return result;
        }, callback, "매칭 상세 정보를 불러오지 못했습니다.", "확정된 매칭 조회");
    }

    static JSONArray requireAppointmentArray(JSONObject response) throws JSONException {
        // 잘못된 응답을 빈 목록으로 바꾸면 결제 내역과 매칭 집계가 잘못된 0건으로 표시된다.
        JSONArray items = response.getJSONArray("appointments");
        for (int index = 0; index < items.length(); index++) items.getJSONObject(index);
        return items;
    }

    void getAppointment(
            String requestId,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        getAppointment(null, requestId, callback);
    }

    void getAppointment(@Nullable String patientUid, String requestId, RepositoryCallback<AppointmentRequest> callback) {
        resolveReference(requestId, new RepositoryCallback<AppointmentReference>() {
            @Override
            public void onSuccess(AppointmentReference reference) {
                if (patientUid != null) {
                    authenticatedClient.executeForAccount(patientUid,
                            (token, check) -> requestDetail(reference.coreId, token, check, BuildConfig.CARE_DETAILS_PREVIEW),
                            callback, "예약 상세 정보를 불러오지 못했습니다.", "환자 예약 상세 조회");
                    return;
                }
                executeAuthenticated(
                        (idToken, appCheckToken) -> requestAppointment(reference.coreId, idToken, appCheckToken),
                        callback,
                        "예약 상세 정보를 불러오지 못했습니다."
                );
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    void createAppointment(
            String uid, BookingRequestDraft draft, boolean previewEnabled,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        String draftPayload;
        boolean preview = previewEnabled && draft != null && draft.getPaymentMethod().supportsMatchPaymentPreview();
        try {
            draftPayload = patientCreateBody(draft, preview && BuildConfig.CARE_DETAILS_PREVIEW).toString();
        } catch (JSONException exception) {
            postError(callback, "예약 입력값을 확인해 주세요.");
            return;
        }
        String pendingKey = uid + ":" + preview + ":" + draftFingerprint(draftPayload);
        UUID clientRequestId = pendingCreateRequestIds.computeIfAbsent(pendingKey, ignored -> UUID.randomUUID());
        authenticatedClient.executeForAccount(uid,
                (idToken, appCheckToken) -> {
                    JSONObject body = new JSONObject(draftPayload);
                    body.put("clientRequestId", clientRequestId.toString());
                    JSONObject response = requestCreateWithRetry(
                            body, preview,
                            (path, request) -> requestJson("POST", path, request, idToken, appCheckToken),
                            preview ? previewUnavailableMessage : body.has("hospitalAppointmentAt")
                                    ? scheduleServerUnavailableMessage : priceServerUnavailableMessage);
                    BookingCareJson.verifySaved(response, draft.getCareDetails());
                    AppointmentRequest created = parseAndRemember(response).request;
                    created.setCareDetails(draft.getCareDetails());
                    return created;
                },
                new RepositoryCallback<AppointmentRequest>() {
                    @Override
                    public void onSuccess(AppointmentRequest result) {
                        pendingCreateRequestIds.remove(pendingKey, clientRequestId);
                        callback.onSuccess(result);
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                },
                "동행 요청을 저장하지 못했습니다.", "예약 신청"
        );
    }

    // 재시도 식별자를 보관할 때 실패한 예약의 질문이나 연락처 원문은 남기지 않는다.
    private static String draftFingerprint(String payload) {
        try {
            return Arrays.toString(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    void confirmPreviewDeposit(String uid, AppointmentRequest request, RepositoryCallback<Void> callback) {
        authenticatedClient.executeForAccount(uid, (token, check) -> {
            String id = getKnownCoreId(request.getId());
            if (id.isEmpty()) throw new JSONException("예약을 다시 불러와 주세요.");
            JSONObject receipt = requestJson("POST", MATCH_PAYMENT + "/" + UUID.fromString(id) + "/deposit",
                    previewDepositBody(request), token, check);
            if (!id.equals(receipt.getString("appointmentId"))) throw new JSONException("예약이 일치하지 않습니다.");
            return null;
        }, callback, "모의 입금 결과를 확인하지 못했습니다. 예약을 새로고침해 주세요.", "모의 입금");
    }

    static JSONObject previewDepositBody(AppointmentRequest request) throws JSONException {
        if (!request.isPreviewDepositDue() || request.getPreviewPaymentVersion() < 0 || request.getFinalPrice() < 0) {
            throw new JSONException("모의 입금 대기 상태가 아닙니다.");
        }
        return new JSONObject().put("version", request.getPreviewPaymentVersion())
                .put("expectedFinalPrice", request.getFinalPrice());
    }

    void updateInstructions(String uid, String requestId, BookingInstructions change,
                            RepositoryCallback<Void> callback) {
        authenticatedClient.executeForAccount(uid, (token, check) -> {
            String id = getKnownCoreId(requestId);
            if (id.isEmpty()) throw new JSONException("예약을 다시 불러와 주세요.");
            boolean extended = change.careDetails() != null;
            if (extended && !BuildConfig.CARE_DETAILS_PREVIEW) throw new JSONException("추가 정보 검수 설정을 확인해 주세요.");
            String route = extended ? "/care-details" : "/instructions";
            JSONObject result = requestJson("PUT", "/api/appointments/" + UUID.fromString(id) + route,
                    instructionsBody(change), token, check);
            BookingCareJson.verifySaved(result, change.careDetails());
            if (!id.equals(result.getString("id")) || result.getLong("version") != change.version() + 1
                    || !change.condition().equals(result.getString("patientConditionSummary"))
                    || !change.medication().equals(result.getString("medicationSummary"))
                    || !change.notes().equals(result.getString("specialNotes"))) {
                throw new JSONException("저장된 전달사항을 확인하지 못했습니다.");
            }
            return null;
        }, callback, "전달사항을 저장하지 못했습니다. 예약을 새로고침해 주세요.", "전달사항 수정");
    }

    static JSONObject instructionsBody(BookingInstructions change) throws JSONException {
        if (change == null || !change.valid()) throw new JSONException("전달사항을 확인해 주세요.");
        JSONObject body = new JSONObject().put("version", change.version()).put("patientConditionSummary", change.condition())
                .put("medicationSummary", change.medication()).put("specialNotes", change.notes());
        if (change.careDetails() != null) body.put("careDetails", BookingCareJson.encode(change.careDetails()));
        return body;
    }

    void updateAppointment(
            String requestId,
            BookingRequestDraft draft,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        resolveReference(requestId, new RepositoryCallback<AppointmentReference>() {
            @Override
            public void onSuccess(AppointmentReference reference) {
                executeAuthenticated(
                        (idToken, appCheckToken) -> {
                            ApiAppointment current = parseAndRemember(requestJson(
                                    "GET",
                                    "/api/appointments/" + reference.coreId,
                                    null,
                                    idToken,
                                    appCheckToken));
                            JSONObject body = buildDraftBody(draft);
                            body.put("version", current.reference.version);
                            return parseAndRemember(requestJson(
                                    "PUT",
                                    schedulePath("/api/appointments/" + current.reference.coreId, body),
                                    body,
                                    idToken,
                                    appCheckToken)).request;
                        },
                        callback,
                        "동행 요청을 수정하지 못했습니다."
                );
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    void cancelAppointment(BookingCancellation shown, RepositoryCallback<AppointmentRequest> callback) {
        authenticatedClient.executeForAccount(shown.accountId(), (token, check) -> {
            String id = getKnownCoreId(shown.requestId());
            if (id.isEmpty()) throw new JSONException("취소할 예약을 다시 불러와 주세요.");
            // 매칭 직전 확인한 버전을 최신 버전으로 바꿔 보내면 새 배정까지 취소된다.
            JSONObject body = cancellationBody(shown);
            // 사유가 있는 요청을 구형 경로로 재시도하면 사유 없이 예약이 종료된다.
            String route = body.has("reasonCode") ? "/cancel-with-reason" : "/cancel";
            JSONObject result = requestJson("POST", "/api/appointments/" + UUID.fromString(id) + route,
                    body, token, check);
            if (!id.equals(result.getString("id")) || !AppointmentStatus.CANCELED.name().equals(result.getString("status"))
                    || result.getLong("version") != shown.version() + 1) {
                throw new JSONException("취소 결과를 다시 확인해 주세요.");
            }
            AppointmentRequest saved = parseAndRemember(result).request;
            if (body.has("reasonCode")) {
                AppointmentCancellation cancellation = saved.getCancellation();
                if (cancellation == null || cancellation.actorRole() != UserRole.PATIENT
                        || !shown.reasonCode().equals(cancellation.reasonCode()) || !shown.memo().equals(cancellation.memo())) {
                    throw new JSONException("저장된 취소 사유를 다시 확인해 주세요.");
                }
            }
            return saved;
        }, callback, "취소 결과를 확인하지 못했습니다. 예약을 새로고침해 주세요.", "예약 취소");
    }

    static JSONObject cancellationBody(BookingCancellation shown) throws JSONException {
        if (shown == null || shown.version() < 0 || (shown.status() != AppointmentStatus.REQUESTED
                && shown.status() != AppointmentStatus.MATCHED)) {
            throw new JSONException("취소할 예약의 버전과 상태가 필요합니다.");
        }
        if ("".equals(shown.reasonCode()) && "".equals(shown.memo())) {
            return new JSONObject().put("version", shown.version());
        }
        return reasonBody(shown.version(), shown.reasonCode(), shown.memo());
    }

    static JSONObject reasonBody(long version, String reasonCode, String memo) throws JSONException {
        if (version < 0 || !AppointmentCancellation.knownReason(reasonCode) || memo == null
                || memo.codePointCount(0, memo.length()) > 100 || memo.indexOf(0) >= 0
                || !memo.equals(memo.trim()) || "OTHER".equals(reasonCode) != !memo.isEmpty()) {
            throw new JSONException("취소 사유를 확인해 주세요.");
        }
        return new JSONObject().put("version", version).put("reasonCode", reasonCode).put("memo", memo);
    }

    @Nullable
    private static AppointmentCancellation parseCancellation(JSONObject item) throws JSONException {
        if (item.isNull("cancellation")) return null;
        JSONObject entry = item.getJSONObject("cancellation");
        String actor = requireText(entry, "actorRole");
        String code = requireText(entry, "reasonCode");
        String note = optText(entry, "memo");
        if (!("PATIENT".equals(actor) || "MANAGER".equals(actor)) || !AppointmentCancellation.knownReason(code)
                || (!"OTHER".equals(code) && !note.isEmpty()) || note.length() > 200) {
            throw new JSONException("취소 내역을 확인할 수 없습니다.");
        }
        return new AppointmentCancellation(UserRole.valueOf(actor), code, note, requireText(entry, "canceledAt"));
    }

    void resolveLegacyFirestoreId(
            String requestId,
            RepositoryCallback<String> callback
    ) {
        resolveReference(requestId, new RepositoryCallback<AppointmentReference>() {
            @Override
            public void onSuccess(AppointmentReference reference) {
                callback.onSuccess(reference.legacyFirestoreId);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    void resolveCoreId(
            String requestId,
            RepositoryCallback<String> callback
    ) {
        resolveReference(requestId, new RepositoryCallback<AppointmentReference>() {
            @Override
            public void onSuccess(AppointmentReference reference) {
                callback.onSuccess(reference.coreId);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    String getKnownLegacyFirestoreId(String requestId) {
        AppointmentReference reference = references.get(normalizeText(requestId));
        return reference == null ? "" : reference.legacyFirestoreId;
    }

    String getKnownCoreId(String requestId) {
        AppointmentReference reference = references.get(normalizeText(requestId));
        return reference == null ? "" : reference.coreId;
    }

    // 이관 예약의 알림은 UUID, 앱 상세는 기존 ID다. 같은 응답으로 등록한 두 키만 인정한다.
    boolean isKnownAppointmentAlias(String first, String second) {
        if (first == null || second == null || first.isEmpty() || second.isEmpty() || first.equals(second)) return false;
        AppointmentReference ref = references.get(first);
        return ref != null && ref == references.get(second)
                && ((first.equals(ref.coreId) && second.equals(ref.legacyFirestoreId))
                || (second.equals(ref.coreId) && first.equals(ref.legacyFirestoreId)));
    }

    private void resolveReference(
            String requestId,
            RepositoryCallback<AppointmentReference> callback
    ) {
        String normalizedRequestId = normalizeText(requestId);
        AppointmentReference known = references.get(normalizedRequestId);
        if (known != null) {
            callback.onSuccess(known);
            return;
        }
        if (isUuid(normalizedRequestId)) {
            AppointmentReference direct = new AppointmentReference(
                    normalizedRequestId,
                    "",
                    0L);
            references.put(normalizedRequestId, direct);
            callback.onSuccess(direct);
            return;
        }

        executeAuthenticated(this::requestAppointments, new RepositoryCallback<List<AppointmentRequest>>() {
            @Override
            public void onSuccess(List<AppointmentRequest> result) {
                AppointmentReference resolved = references.get(normalizedRequestId);
                if (resolved == null) {
                    callback.onError("예약 정보를 찾지 못했습니다.");
                    return;
                }
                callback.onSuccess(resolved);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        }, "예약 목록을 불러오지 못했습니다.");
    }

    static JSONObject patientCreateBody(BookingRequestDraft draft, boolean careEnabled) throws JSONException {
        JSONObject body = buildCreateDraftBody(draft);
        if (draft.getCareDetails() != null) {
            if (!careEnabled || !draft.getPaymentMethod().supportsMatchPaymentPreview()) {
                throw new JSONException("개발 모의 신청에서만 추가 정보를 입력할 수 있습니다.");
            }
            body.put("careDetails", BookingCareJson.encode(draft.getCareDetails()));
        }
        return body;
    }

    static JSONObject buildCreateDraftBody(BookingRequestDraft draft) throws JSONException {
        JSONObject body = buildDraftBody(draft);
        body.put("pricePolicyVersion", BookingPricePolicy.VERSION);
        body.put("expectedFinalPrice", draft.getPriceSummary().getFinalPrice());
        return body;
    }

    static String schedulePath(String path, JSONObject draft) {
        return draft.has("hospitalAppointmentAt") ? path + "/with-hospital-time" : path;
    }

    static JSONObject requestCreateWithRetry(
            JSONObject body,
            CreateRequestSender sender,
            String unavailableMessage
    ) throws Exception {
        return requestCreateWithRetry(body, false, sender, unavailableMessage);
    }

    static JSONObject requestCreateWithRetry(JSONObject body, boolean preview, CreateRequestSender sender,
            String unavailableMessage) throws Exception {
        // 모의 신청도 구형 서버에서 기존 생성 경로로 우회하지 않는다.
        if (body.has("careDetails") && !preview) throw new JSONException("모의 신청을 확인해 주세요.");
        String path = preview ? MATCH_PAYMENT + (body.has("careDetails") ? "/with-care-details" : "")
                : schedulePath("/api/appointments/price-confirmed", body);
        try {
            try {
                return sender.send(path, body);
            } catch (IOException firstFailure) {
                return sender.send(path, body);
            }
        } catch (CoreApiAuthenticatedClient.ApiException exception) {
            if (exception.getStatusCode() == 404 || exception.getStatusCode() == 405) {
                throw new CoreApiAuthenticatedClient.ApiException(
                        exception.getStatusCode(), unavailableMessage);
            }
            throw exception;
        }
    }

    interface CreateRequestSender {
        JSONObject send(String path, JSONObject body) throws Exception;
    }

    static JSONObject buildDraftBody(BookingRequestDraft draft) throws JSONException {
        if (draft == null) {
            throw new JSONException("예약 입력값이 없습니다.");
        }
        BookingPaymentMethod paymentMethod = draft.getPaymentMethod();
        if (paymentMethod == null || !paymentMethod.isSelectableForRequest()) {
            throw new JSONException("결제 수단을 다시 선택해 주세요.");
        }
        JSONObject body = new JSONObject();
        body.put("linkedParticipantName", draft.getLinkedParticipantName());
        body.put("linkedParticipantPhone", draft.getLinkedParticipantPhone());
        body.put("linkedParticipantEmail", draft.getLinkedParticipantEmail());
        body.put("patientConditionSummary", draft.getPatientConditionSummary());
        body.put("medicationSummary", draft.getMedicationSummary());
        body.put("hospitalName", draft.getHospitalName());
        body.put("departmentName", draft.getDepartmentName());
        body.put("hospitalLatitude", draft.getHospitalLatitude());
        body.put("hospitalLongitude", draft.getHospitalLongitude());
        body.put("appointmentAt", draft.getAppointmentAt());
        if (!draft.getHospitalAppointmentAt().isEmpty()) {
            body.put("hospitalAppointmentAt", draft.getHospitalAppointmentAt());
        }
        body.put("meetingPlace", draft.getMeetingPlace());
        body.put("specialNotes", draft.getSpecialNotes());
        body.put("mobilitySupportCode", draft.getMobilitySupport().name());
        body.put("tripTypeCode", draft.getTripType().name());
        body.put("managerGenderPreferenceCode", draft.getManagerGenderPreference().name());
        body.put("paymentMethodCode", paymentMethod.name());
        body.put("couponCode", draft.getCouponType().name());
        return body;
    }

    private ApiAppointment parseAndRemember(JSONObject item) throws JSONException {
        String coreId = requireText(item, "id");
        String legacyFirestoreId = optText(item, "legacyFirestoreId");
        long version = item.getLong("version");
        String externalId = legacyFirestoreId.isEmpty() ? coreId : legacyFirestoreId;
        AppointmentRequest request = parseRequest(item, externalId, version);
        AppointmentReference reference = new AppointmentReference(
                coreId,
                legacyFirestoreId,
                version);
        references.put(coreId, reference);
        references.put(externalId, reference);
        if (!legacyFirestoreId.isEmpty()) {
            references.put(legacyFirestoreId, reference);
        }
        return new ApiAppointment(request, reference);
    }

    static AppointmentRequest parseRequest(JSONObject item, String externalId, long version) throws JSONException {
        AppointmentStatus status;
        try {
            status = AppointmentStatus.valueOf(requireText(item, "status"));
        } catch (IllegalArgumentException exception) {
            throw new JSONException("알 수 없는 예약 상태입니다.");
        }

        AppointmentRequest request = new AppointmentRequest(
                externalId,
                optText(item, "patientUserId"),
                optText(item, "guardianUserId"),
                optText(item, "hospitalName"),
                optText(item, "departmentName"),
                item.optDouble("hospitalLatitude", 0d),
                item.optDouble("hospitalLongitude", 0d),
                optText(item, "appointmentAt"),
                optText(item, "meetingPlace"),
                optText(item, "specialNotes"),
                status,
                optText(item, "managerUserId"),
                optText(item, "patientName"),
                optText(item, "patientPhone"),
                optText(item, "patientEmail"),
                optText(item, "guardianName"),
                optText(item, "guardianPhone"),
                optText(item, "guardianEmail"),
                optText(item, "patientConditionSummary"),
                optText(item, "medicationSummary"),
                optText(item, "mobilitySupportCode"),
                optText(item, "tripTypeCode"),
                optText(item, "managerGenderPreferenceCode"),
                optText(item, "paymentMethodCode"),
                optText(item, "couponCode"),
                item.optInt("basePrice", 0),
                item.optInt("optionSurchargePrice", 0),
                item.optInt("couponDiscountPrice", 0),
                item.optInt("finalPrice", 0),
                optText(item, "paymentStatusCode"),
                optText(item, "paymentApprovalCode"),
                optText(item, "paymentApprovedAt"),
                optText(item, "paymentProviderLabel")
        );
        request.setManagerProfile(
                optText(item, "managerName"),
                optText(item, "managerPhone"),
                optText(item, "managerEmail"));
        request.setServerVersion(version);
        request.setCancellation(parseCancellation(item));
        request.setPublicCode(optText(item, "publicCode"));
        request.setHospitalAppointmentAt(optText(item, "hospitalAppointmentAt"));
        if (BookingPaymentStatus.fromValue(request.getPaymentStatusCode()).isPreview()) {
            request.setPreviewPayment(optText(item, "previewPaymentUntil"), version);
        }
        return request;
    }

    private <T> void executeAuthenticated(
            CoreApiAuthenticatedClient.Operation<T> operation,
            RepositoryCallback<T> callback,
            String fallbackMessage
    ) {
        authenticatedClient.execute(operation, callback, fallbackMessage, "예약 API");
    }

    private JSONObject requestJson(
            String method,
            String path,
            @Nullable JSONObject body,
            String idToken,
            @Nullable String appCheckToken
    ) throws Exception {
        return authenticatedClient.requestJson(
                method,
                path,
                body,
                idToken,
                appCheckToken);
    }

    private static String requireText(JSONObject object, String key) throws JSONException {
        String value = optText(object, key);
        if (value.isEmpty()) {
            throw new JSONException(key + " 값이 없습니다.");
        }
        return value;
    }

    private static String optText(JSONObject object, String key) {
        if (object == null || object.isNull(key)) {
            return "";
        }
        return normalizeText(object.optString(key, ""));
    }

    private static String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private <T> void postError(RepositoryCallback<T> callback, String message) {
        authenticatedClient.postError(callback, message);
    }

    private static final class AppointmentReference {
        private final String coreId;
        private final String legacyFirestoreId;
        private final long version;

        private AppointmentReference(String coreId, String legacyFirestoreId, long version) {
            this.coreId = coreId;
            this.legacyFirestoreId = legacyFirestoreId;
            this.version = version;
        }
    }

    private static final class ApiAppointment {
        private final AppointmentRequest request;
        private final AppointmentReference reference;

        private ApiAppointment(AppointmentRequest request, AppointmentReference reference) {
            this.request = request;
            this.reference = reference;
        }
    }

}
