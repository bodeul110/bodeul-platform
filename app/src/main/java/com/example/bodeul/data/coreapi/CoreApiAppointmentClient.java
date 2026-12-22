package com.example.bodeul.data.coreapi;

import android.content.Context;

import androidx.annotation.Nullable;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.BookingPricePolicy;
import com.example.bodeul.domain.model.BookingRequestDraft;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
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
    private final String previewUnavailableMessage;
    private final String priceServerUnavailableMessage;
    private final String scheduleServerUnavailableMessage;
    private final Map<String, AppointmentReference> references = new ConcurrentHashMap<>();
    private final Map<String, UUID> pendingCreateRequestIds = new ConcurrentHashMap<>();

    CoreApiAppointmentClient(Context context) {
        authenticatedClient = new CoreApiAuthenticatedClient(context);
        matches = new CoreApiManagerMatchClient(authenticatedClient);
        previewUnavailableMessage = context.getString(R.string.match_payment_unavailable);
        priceServerUnavailableMessage = context.getString(R.string.booking_price_server_unavailable);
        scheduleServerUnavailableMessage = context.getString(R.string.booking_schedule_server_unavailable);
    }

    void getAppointments(RepositoryCallback<List<AppointmentRequest>> callback) {
        executeAuthenticated(
                (idToken, appCheckToken) -> {
                    JSONObject response = requestJson(
                            "GET",
                            "/api/appointments",
                            null,
                            idToken,
                            appCheckToken);
                    JSONArray appointments = response.optJSONArray("appointments");
                    List<AppointmentRequest> result = new ArrayList<>();
                    if (appointments == null) {
                        return result;
                    }
                    for (int index = 0; index < appointments.length(); index++) {
                        JSONObject item = appointments.optJSONObject(index);
                        if (item != null) {
                            result.add(parseAndRemember(item).request);
                        }
                    }
                    return result;
                },
                callback,
                "예약 목록을 불러오지 못했습니다."
        );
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
        JSONObject item = requestJson("GET", "/api/appointments/" + coreId, null, token, check);
        if (!coreId.equals(item.getString("id"))) {
            throw new JSONException("선택한 예약과 응답이 다릅니다.");
        }
        return parseAndRemember(item).request;
    }

    void getConfirmedMatch(String uid, ManagerMatchOffer offer, RepositoryCallback<AppointmentRequest> callback) {
        authenticatedClient.executeForAccount(uid, (idToken, check) -> {
            JSONObject item = requestJson("GET", "/api/appointments/" + offer.getId(), null, idToken, check);
            if (!offer.getId().toString().equals(item.getString("id"))
                    || !AppointmentStatus.MATCHED.name().equals(item.getString("status"))) {
                throw new JSONException("확정된 예약 정보를 다시 확인해 주세요.");
            }
            return parseAndRemember(item).request;
        }, callback, "매칭 상세 정보를 불러오지 못했습니다.", "확정된 매칭 조회");
    }

    static JSONArray requireAppointmentArray(JSONObject response) throws JSONException {
        // 잘못된 응답을 빈 목록으로 바꾸면 매칭 집계가 거짓 0건으로 표시된다.
        JSONArray items = response.getJSONArray("appointments");
        for (int index = 0; index < items.length(); index++) items.getJSONObject(index);
        return items;
    }

    void getAppointment(
            String requestId,
            RepositoryCallback<AppointmentRequest> callback
    ) {
        resolveReference(requestId, new RepositoryCallback<AppointmentReference>() {
            @Override
            public void onSuccess(AppointmentReference reference) {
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
        try {
            draftPayload = buildCreateDraftBody(draft).toString();
        } catch (JSONException exception) {
            postError(callback, "예약 입력값을 확인해 주세요.");
            return;
        }
        boolean preview = previewEnabled && draft.getPaymentMethod().supportsMatchPaymentPreview();
        String pendingKey = uid + ":" + preview + ":" + draftPayload;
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
                    return parseAndRemember(response).request;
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
            JSONObject result = requestJson("PUT", "/api/appointments/" + UUID.fromString(id) + "/instructions",
                    instructionsBody(change), token, check);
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
        return new JSONObject().put("version", change.version()).put("patientConditionSummary", change.condition())
                .put("medicationSummary", change.medication()).put("specialNotes", change.notes());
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

    void cancelAppointment(
            String requestId,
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
                            JSONObject body = new JSONObject();
                            body.put("version", current.reference.version);
                            return parseAndRemember(requestJson(
                                    "POST",
                                    "/api/appointments/" + current.reference.coreId + "/cancel",
                                    body,
                                    idToken,
                                    appCheckToken)).request;
                        },
                        callback,
                        "동행 요청을 취소하지 못했습니다."
                );
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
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

        getAppointments(new RepositoryCallback<List<AppointmentRequest>>() {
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
        });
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
        String path = preview ? MATCH_PAYMENT : schedulePath("/api/appointments/price-confirmed", body);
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
