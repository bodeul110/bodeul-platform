package com.example.bodeul.data.coreapi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPriceSummary;
import com.example.bodeul.domain.model.BookingRequestDraft;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class CoreApiAppointmentClientTest {
    private static final String UPDATE_MESSAGE = "예약 요금 업데이트를 준비 중입니다.";

    @Test public void notificationsRequireValidDestinationTimeAndDeadline() throws Exception {
        String id = UUID.randomUUID().toString();
        String item = "{\"appointmentId\":\"" + id + "\",\"kind\":\"PREVIEW_DEPOSIT_DUE\","
                + "\"appointmentAtMillis\":5000,\"occurredAtMillis\":1000,\"deadlineMillis\":4000}";
        JSONObject body = new JSONObject("{\"notifications\":[" + item + "]}");
        var notice = CoreApiAppointmentClient.parseNotifications(body).get(0);
        assertEquals(id, notice.appointmentId());
        assertEquals(4000L, notice.deadlineMillis());
        for (String invalid : new String[]{item.replace(id, "../other"), item.replace("5000", "0"),
                item.replace("deadlineMillis", "missing"), "null", "{}"}) {
            assertThrows(JSONException.class, () -> CoreApiAppointmentClient.parseNotifications(
                    new JSONObject("{\"notifications\":[" + invalid + "]}")));
        }
        assertThrows(JSONException.class, () -> CoreApiAppointmentClient.parseNotifications(new JSONObject()));
        assertEquals(1, CoreApiAppointmentClient.parseNotifications(new JSONObject("{\"notifications\":["
                + item.replace("PREVIEW_DEPOSIT_DUE", "FUTURE_TYPE") + "," + item + "]}")).size());
    }

    @Test public void managerListAcceptsOnlyAnExplicitArray() throws Exception {
        assertEquals(0, CoreApiAppointmentClient.requireAppointmentArray(new JSONObject("{\"appointments\":[]}")).length());
        for (String body : new String[]{"{}", "{\"appointments\":null}", "{\"appointments\":{}}", "{\"appointments\":[null]}", "{\"appointments\":[3]}"}) {
            try {
                CoreApiAppointmentClient.requireAppointmentArray(new JSONObject(body));
                fail("잘못된 응답은 빈 목록으로 처리할 수 없습니다.");
            } catch (org.json.JSONException expected) { /* 집계 오류로 전달한다. */ }
        }
    }

    @Test
    public void createBodySendsTheDisplayedAmountInsteadOfReplacingItWithServerPrice() throws Exception {
        for (int amount : new int[]{0, 40_000, 69_000, 96_000}) {
            JSONObject body = CoreApiAppointmentClient.buildCreateDraftBody(draft(amount));
            assertEquals("mvp-fixed-40000-v1", body.getString("pricePolicyVersion"));
            assertEquals(amount, body.getInt("expectedFinalPrice"));
        }
    }

    @Test
    public void onlyExplicitHospitalTimesAreSentOnCreateAndEdit() throws Exception {
        BookingRequestDraft legacy = draft(40_000).toBuilder().appointmentAt("2028-02-29 10:17").build();
        assertFalse(CoreApiAppointmentClient.buildDraftBody(legacy).has("hospitalAppointmentAt"));
        assertFalse(CoreApiAppointmentClient.buildCreateDraftBody(legacy).has("hospitalAppointmentAt"));
        BookingRequestDraft pair = legacy.toBuilder().hospitalAppointmentAt("2028-02-29 10:45").build()
                .toBuilder().build();
        for (JSONObject body : List.of(CoreApiAppointmentClient.buildCreateDraftBody(pair),
                CoreApiAppointmentClient.buildDraftBody(pair))) {
            assertEquals("2028-02-29 10:17", body.getString("appointmentAt"));
            assertEquals("2028-02-29 10:45", body.getString("hospitalAppointmentAt"));
        }
    }

    @Test
    public void twoTimeCreationCannotRetryOnAServerThatSilentlyDropsTheSecondTime() throws Exception {
        JSONObject body = requestBody().put("hospitalAppointmentAt", "2028-02-29 10:45");
        List<String> paths = new ArrayList<>();
        try {
            CoreApiAppointmentClient.requestCreateWithRetry(body, (path, payload) -> {
                paths.add(path);
                if (paths.size() == 1) throw new IOException("응답 없음");
                throw new CoreApiAuthenticatedClient.ApiException(404, "이전 서버");
            }, "일정 준비 중");
            fail("구형 경로로 예약을 보내면 안 됩니다.");
        } catch (CoreApiAuthenticatedClient.ApiException expected) {
            assertEquals("일정 준비 중", expected.getUserMessage());
        }
        String path = "/api/appointments/price-confirmed/with-hospital-time";
        assertEquals(List.of(path, path), paths);
        assertEquals("/api/appointments/id/with-hospital-time",
                CoreApiAppointmentClient.schedulePath("/api/appointments/id", body));
    }

    @Test
    public void editBodyDoesNotImposeTheNewPriceContractOnLegacyAppointments() throws Exception {
        JSONObject body = CoreApiAppointmentClient.buildDraftBody(draft(96_000));
        assertFalse(body.has("pricePolicyVersion"));
        assertFalse(body.has("expectedFinalPrice"));
    }

    @Test
    public void createUsesOnlyThePriceConfirmedPath() throws Exception {
        JSONObject body = requestBody();
        JSONObject expected = new JSONObject().put("id", UUID.randomUUID().toString());
        JSONObject response = CoreApiAppointmentClient.requestCreateWithRetry(body, (path, payload) -> {
            assertEquals("/api/appointments/price-confirmed", path);
            assertSame(body, payload);
            return expected;
        }, UPDATE_MESSAGE);
        assertSame(expected, response);
    }

    @Test
    public void transportRetryKeepsTheSamePathBodyAndRequestId() throws Exception {
        JSONObject body = requestBody();
        List<String> paths = new ArrayList<>();
        List<JSONObject> attempts = new ArrayList<>();
        CoreApiAppointmentClient.requestCreateWithRetry(body, (path, payload) -> {
            paths.add(path);
            attempts.add(payload);
            if (attempts.size() == 1) {
                throw new IOException("응답 유실");
            }
            return new JSONObject();
        }, UPDATE_MESSAGE);

        assertEquals(List.of("/api/appointments/price-confirmed", "/api/appointments/price-confirmed"), paths);
        assertSame(body, attempts.get(0));
        assertSame(body, attempts.get(1));
        assertEquals(body.getString("clientRequestId"), attempts.get(1).getString("clientRequestId"));
        assertEquals(40_000, attempts.get(1).getInt("expectedFinalPrice"));
    }

    @Test
    public void oldServerNeverFallsBackToUnconfirmedCreate() throws Exception {
        for (int status : new int[]{404, 405}) {
            List<String> paths = new ArrayList<>();
            try {
                CoreApiAppointmentClient.requestCreateWithRetry(requestBody(), (path, body) -> {
                    paths.add(path);
                    throw new CoreApiAuthenticatedClient.ApiException(status, "이전 서버 오류");
                }, UPDATE_MESSAGE);
                fail("구형 서버에서는 신규 예약을 중단해야 합니다.");
            } catch (CoreApiAuthenticatedClient.ApiException expected) {
                assertEquals(status, expected.getStatusCode());
                assertEquals(UPDATE_MESSAGE, expected.getUserMessage());
            }
            assertEquals(List.of("/api/appointments/price-confirmed"), paths);
        }
    }

    @Test
    public void priceConflictAndAuthorizationFailuresAreNotRetriedOrReplaced() throws Exception {
        for (int status : new int[]{401, 403, 409, 503}) {
            List<String> paths = new ArrayList<>();
            CoreApiAuthenticatedClient.ApiException failure =
                    new CoreApiAuthenticatedClient.ApiException(status, "서버 안내");
            try {
                CoreApiAppointmentClient.requestCreateWithRetry(requestBody(), (path, body) -> {
                    paths.add(path);
                    throw failure;
                }, UPDATE_MESSAGE);
                fail("오류를 사용자에게 전달해야 합니다.");
            } catch (CoreApiAuthenticatedClient.ApiException expected) {
                assertSame(failure, expected);
            }
            assertEquals(1, paths.size());
        }
    }

    @Test
    public void rollbackDuringTransportRetryStillDoesNotUseTheLegacyPath() throws Exception {
        List<String> paths = new ArrayList<>();
        try {
            CoreApiAppointmentClient.requestCreateWithRetry(requestBody(), (path, body) -> {
                paths.add(path);
                if (paths.size() == 1) {
                    throw new IOException("첫 응답 유실");
                }
                throw new CoreApiAuthenticatedClient.ApiException(404, "서버 롤백");
            }, UPDATE_MESSAGE);
            fail("롤백 중에는 구형 생성 경로로 재시도하지 않아야 합니다.");
        } catch (CoreApiAuthenticatedClient.ApiException expected) {
            assertEquals(UPDATE_MESSAGE, expected.getUserMessage());
        }
        assertEquals(List.of("/api/appointments/price-confirmed", "/api/appointments/price-confirmed"), paths);
    }

    @Test
    public void previewCreationOnlyRetriesTheSamePreviewRouteAndRequest() throws Exception {
        var body = requestBody().put("hospitalAppointmentAt", "2029-04-03 11:15");
        List<String> paths = new ArrayList<>();
        var error = assertThrows(CoreApiAuthenticatedClient.ApiException.class, () ->
                CoreApiAppointmentClient.requestCreateWithRetry(body, true, (path, payload) -> {
                    assertSame(body, payload);
                    paths.add(path);
                    if (paths.size() == 1) throw new IOException("응답 유실");
                    throw new CoreApiAuthenticatedClient.ApiException(405, "구형 서버");
                }, "모의 결제 불가"));
        assertEquals("모의 결제 불가", error.getUserMessage());
        assertEquals(List.of("/api/appointments/match-payment-preview",
                "/api/appointments/match-payment-preview"), paths);
    }

    @Test
    public void depositIsBoundToDisplayedAmountAndVersionNotARealTransfer() throws Exception {
        String deadline = "2030-04-03T10:20:00.001234Z";
        var data = new JSONObject().put("status", "REQUESTED").put("paymentMethodCode", "BANK_TRANSFER")
                .put("paymentStatusCode", "PREVIEW_DEPOSIT_DUE").put("previewPaymentUntil", deadline)
                .put("finalPrice", 40000);
        var shown = CoreApiAppointmentClient.parseRequest(data, "test-id", 8);
        var body = CoreApiAppointmentClient.previewDepositBody(shown);
        assertEquals(deadline, shown.getPreviewPaymentUntil());
        assertEquals(2, body.length());
        assertEquals(40000, body.getInt("expectedFinalPrice"));
        assertEquals(8, body.getLong("version"));
        for (String state : List.of("AWAITING_DEPOSIT", "PREVIEW_MATCHING", "PREVIEW_EXPIRED", "AUTHORIZED")) {
            var request = CoreApiAppointmentClient.parseRequest(data.put("paymentStatusCode", state), "test-id", 1);
            assertThrows(JSONException.class, () -> CoreApiAppointmentClient.previewDepositBody(request));
        }
    }

    @Test public void instructionsSendOnlyThreeFieldsAndTheShownVersion() throws Exception {
        var shown = CoreApiAppointmentClient.parseRequest(new JSONObject().put("status", "REQUESTED")
                .put("patientConditionSummary", " 합성 상태 ").put("medicationSummary", "합성 복약")
                .put("specialNotes", "첫 줄\n두 번째 줄").put("finalPrice", 40000), "sample", 13);
        var instructions = BookingInstructions.from(shown);
        assertFalse(instructions.toString().contains("합성"));
        var body = CoreApiAppointmentClient.instructionsBody(instructions);
        assertEquals(4, body.length());
        assertEquals(13L, body.getLong("version"));
        assertEquals("합성 상태", body.getString("patientConditionSummary"));
        assertEquals("합성 복약", body.getString("medicationSummary"));
        assertEquals("첫 줄\n두 번째 줄", body.getString("specialNotes"));
        var empty = CoreApiAppointmentClient.instructionsBody(new BookingInstructions(0, "없음", null, ""));
        assertEquals("", empty.getString("specialNotes"));
        assertEquals("", empty.getString("medicationSummary"));
    }

    @Test public void instructionsRejectMissingVersionBlankConditionAndOverflow() {
        String full = "가".repeat(2000);
        assertEquals(true, new BookingInstructions(0, full, full, full).valid());
        for (var input : List.of(new BookingInstructions(-1, "정상", "", ""),
                new BookingInstructions(0, "\n  ", "합성", "예시"),
                new BookingInstructions(0, full + "가", "", ""),
                new BookingInstructions(0, "합성", full + "가", ""),
                new BookingInstructions(0, "합성", "", full + "가"))) {
            assertThrows(JSONException.class, () -> CoreApiAppointmentClient.instructionsBody(input));
        }
    }

    private static BookingRequestDraft draft(int amount) {
        return BookingRequestDraft.builder()
                .paymentMethod(BookingPaymentMethod.BANK_TRANSFER)
                .priceSummary(new BookingPriceSummary(amount, 0, 0, amount))
                .build();
    }

    private static JSONObject requestBody() throws Exception {
        return CoreApiAppointmentClient.buildCreateDraftBody(draft(40_000))
                .put("clientRequestId", UUID.randomUUID().toString());
    }
}
