package com.example.bodeul.ui.booking;

import static org.junit.Assert.*;

import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.booking.BookingPatientHistory.Entry;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

public class BookingPatientHistoryTest {
    private User current = new User("auth-a", UserRole.PATIENT, "검증용", "", "010-0000-1234");
    private final List<String> reads = new ArrayList<>();
    private final AppointmentRequest prior = appointment("valid", AppointmentStatus.REQUESTED);
    private final AuthRepository auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(),
            new Class<?>[]{AuthRepository.class}, (proxy, method, args) -> {
                assertEquals("getCurrentUser", method.getName());
                success(args[0], current);
                return null;
            });
    private final BookingRepository booking = (BookingRepository) Proxy.newProxyInstance(
            BookingRepository.class.getClassLoader(), new Class<?>[]{BookingRepository.class}, (proxy, method, args) -> {
                assertSame(current, args[0]);
                if ("getMyAppointmentRequests".equals(method.getName())) {
                    success(args[1], List.of(appointment("cancelled", AppointmentStatus.CANCELED),
                            appointment("empty", AppointmentStatus.REQUESTED), prior));
                } else {
                    assertEquals("getOwnCareSource", method.getName());
                    String id = (String) args[1];
                    reads.add(id);
                    success(args[2], "empty".equals(id) ? appointment(id, AppointmentStatus.REQUESTED) : prior);
                }
                return null;
            });

    @Test public void skipsCancelledOrMissingRecordsAndRechecksTheSelectedRecord() {
        var source = BookingPatientHistory.self(auth, booking, "auth-a");
        var result = new Result();
        source.load(null, () -> true, result);
        assertEquals(List.of("empty", "valid"), reads);
        assertEquals(1, result.rows.size());
        Entry row = result.rows.get(0);
        assertEquals("***-****-1234", row.maskedPhone());
        assertEquals("", row.selectedPhone());
        assertEquals(62, row.age());
        assertNull(row.patientCode());
        assertFalse(row.toString().contains("검증용"));
        prior.setCareDetails(null);
        var retry = new Result();
        source.load(row, () -> true, retry);
        assertEquals(List.of("empty", "valid", "valid"), reads);
        assertTrue(retry.failed);
        assertNull(retry.rows);
    }

    @Test public void accountOrRoleChangeCannotFillAnotherForm() {
        var source = BookingPatientHistory.self(auth, booking, "auth-a");
        var first = new Result();
        source.load(null, () -> true, first);
        reads.clear();
        for (User other : List.of(new User("auth-b", UserRole.PATIENT, "다른 환자", "", ""),
                new User("auth-a", UserRole.GUARDIAN, "보호자", "", ""))) {
            current = other;
            var selection = new Result();
            source.load(first.rows.get(0), () -> true, selection);
            assertTrue(selection.failed);
            assertNull(selection.rows);
        }
        assertTrue(reads.isEmpty());
    }

    private static AppointmentRequest appointment(String id, AppointmentStatus status) {
        var row = new AppointmentRequest(id, "db-patient", "", "검증 병원", "내과", "2026-01-01 10:00",
                "이전 장소", "", status, "", "검증용", "01000001234", "", "", "", "", "", "",
                "INDEPENDENT", "ONE_WAY", "ANY", "BANK_TRANSFER", "NONE", 40000, 0, 0, 40000,
                "PREVIEW_MATCHING", "", "", "");
        if ("valid".equals(id)) row.setCareDetails(new BookingCareDetails("FEMALE", 62, 160, 55,
                List.of("이전 질문"), "01000000111"));
        return row;
    }

    @SuppressWarnings("unchecked")
    private static <T> void success(Object callback, T value) { ((RepositoryCallback<T>) callback).onSuccess(value); }

    private static final class Result implements RepositoryCallback<List<Entry>> {
        List<Entry> rows;
        boolean failed;
        @Override public void onSuccess(List<Entry> result) { rows = result; }
        @Override public void onError(String ignored) { failed = true; }
    }
}
