package com.example.bodeul.data.coreapi;

import static org.junit.Assert.*;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.BookingInstructions;
import com.example.bodeul.domain.model.BookingPaymentApproval;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingRequestDraft;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class BookingCareJsonTest {
    private static final BookingCareDetails CARE = new BookingCareDetails(
            "FEMALE", 67, 161, 60, List.of("가상 질문", "검수용 질문"), "01000000000");

    private static BookingRequestDraft draft() {
        return BookingRequestDraft.builder().paymentMethod(BookingPaymentMethod.CARD)
                .specialNotes("주의사항").careDetails(CARE).build().withPaymentApproval(BookingPaymentApproval.empty());
    }

    @Test public void onlyExplicitPatientPreviewContainsCare() throws Exception {
        var current = draft();
        assertEquals(CARE, current.getCareDetails());
        var body = CoreApiAppointmentClient.patientCreateBody(current, true);
        assertEquals(CARE, BookingCareJson.read(new JSONObject(body.toString())));
        assertEquals("주의사항", body.getString("specialNotes"));
        assertFalse(CoreApiAppointmentClient.buildCreateDraftBody(current).has("careDetails"));
        assertFalse(CoreApiAppointmentClient.buildDraftBody(current).has("careDetails"));
        assertThrows(JSONException.class, () -> CoreApiAppointmentClient.patientCreateBody(current, false));
        assertThrows(JSONException.class, () -> CoreApiAppointmentClient.patientCreateBody(
                current.toBuilder().paymentMethod(BookingPaymentMethod.ON_SITE).build(), true));
    }

    @Test public void lateDetailIsDiscardedOnLogoutOrSubscriptionStop() {
        AtomicBoolean owner = new AtomicBoolean(true);
        AtomicBoolean stopped = new AtomicBoolean(false);
        List<String> delivery = new ArrayList<>();
        var callback = CoreApiBookingRepository.detailCallback(owner::get, stopped::get,
                new RepositoryCallback<AppointmentRequestDetail>() {
                    @Override public void onSuccess(AppointmentRequestDetail detail) { delivery.add("표시"); }
                    @Override public void onError(String message) { delivery.add(message); }
                });
        callback.onSuccess(null);
        owner.set(false);
        callback.onSuccess(null);
        stopped.set(true);
        owner.set(true);
        callback.onSuccess(null);
        callback.onError("뒤늦은 오류");
        assertEquals(List.of("표시", "로그인 정보가 변경되었습니다."), delivery);
    }

    @Test public void unsupportedServerDoesNotReceiveAnOldRequestAfterRetry() throws Exception {
        var body = CoreApiAppointmentClient.patientCreateBody(draft(), true);
        List<String> paths = new ArrayList<>();
        CoreApiAppointmentClient.CreateRequestSender sender = (path, sent) -> {
            paths.add(path);
            assertSame(body, sent);
            if (paths.size() == 1) throw new IOException();
            throw new CoreApiAuthenticatedClient.ApiException(404, "구형 서버");
        };
        assertThrows(CoreApiAuthenticatedClient.ApiException.class,
                () -> CoreApiAppointmentClient.requestCreateWithRetry(body, true, sender, "지원하지 않음"));
        assertThrows(JSONException.class,
                () -> CoreApiAppointmentClient.requestCreateWithRetry(body, false, sender, "잘못된 경로"));
        String route = "/api/appointments/match-payment-preview/with-care-details";
        assertEquals(List.of(route, route), paths);
    }

    @Test public void onlyDetailParserAcceptsCareAndChecksSavedResponse() throws Exception {
        var body = CoreApiAppointmentClient.patientCreateBody(draft(), true).put("status", "MATCHED");
        assertNull(CoreApiAppointmentClient.parseRequest(body, "test", 1).getCareDetails());
        BookingCareJson.verifySaved(body, CARE);
        assertThrows(JSONException.class, () -> BookingCareJson.verifySaved(new JSONObject(), CARE));
        body.getJSONObject("careDetails").put("emergencyPhone", "020000000");
        assertThrows(JSONException.class, () -> BookingCareJson.verifySaved(body, CARE));
        body.getJSONObject("careDetails").put("age", "67");
        assertThrows(JSONException.class, () -> BookingCareJson.read(body));
    }

    @Test public void instructionsKeepPatientFactsAndVersion() throws Exception {
        var edit = CARE.withInstructions(List.of(" 변경 "), "01000000001");
        var change = new BookingInstructions(9, "기저질환", "약", "특이사항", edit);
        var body = CoreApiAppointmentClient.instructionsBody(change);
        assertEquals(9L, body.getLong("version"));
        assertEquals(edit, BookingCareJson.read(body));
        assertEquals(CARE.heightCm(), edit.heightCm());
        assertEquals(List.of("변경"), edit.questions());
        assertFalse(change.toString().contains("기저질환"));
        assertFalse(edit.toString().contains(edit.emergencyPhone()));
        assertFalse(edit.toString().contains("변경"));
    }

    @Test public void rejectsMalformedOrExcessiveValuesAndDoesNotMutateTheDraft() {
        ArrayList<String> input = new ArrayList<>(List.of("가상"));
        var snapshot = CARE.withInstructions(input, CARE.emergencyPhone());
        input.clear();
        assertEquals(List.of("가상"), snapshot.questions());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.questions().clear());
        for (List<String> questions : List.of(List.of(" "), List.of("1", "2", "3", "4", "5"), List.of("예".repeat(101)))) {
            assertThrows(JSONException.class, () -> BookingCareJson.encode(CARE.withInstructions(questions, CARE.emergencyPhone())));
        }
        assertFalse(CARE.withInstructions(List.of(), "+01000000000").valid());
        assertTrue(CARE.withInstructions(List.of(), "020000000").valid());
    }
}
