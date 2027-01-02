package com.example.bodeul.data;

import static org.junit.Assert.*;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class PlaceLookupTest {
    private final BookingHospitalSelection center = new BookingHospitalSelection("병원", "내과", 37.5, 127);
    private final BookingPlace station = place("혜화역 4호선", 37.501);
    private final BookingPlace exit = place("혜화역 1번출구", 37.502);

    private BookingPlace place(String name, double lat) {
        return new BookingPlace(center, name, "만남로 10", lat, 127, 5000);
    }

    @Test public void matchesOnlyExactLocalExitAndUsesStraightLineEstimate() {
        assertTrue(StationExitLookup.isExit(station, exit, 1));
        assertTrue(StationExitLookup.isExit(station, place("혜화역 4호선 11번 출구", 37.502), 11));
        for (String invalid : List.of("혜화역 11번출구", "혜화역 1번출구 카페", "다른혜화역 1번출구")) {
            assertFalse(StationExitLookup.isExit(station, place(invalid, 37.502), 1));
        }
        assertFalse(StationExitLookup.isExit(station, place(exit.name, 37.520), 1));
        assertFalse(StationExitLookup.isExit(station, place("혜화역 21번출구", 37.501), 21));
        assertEquals(1, place("같은 위치", 37.5).walkingMinutes());
        assertEquals(4, exit.walkingMinutes());
    }

    @Test public void outOfOrderPartialResultsAreSortedAndCancelledCallbacksAreIgnored() {
        List<RepositoryCallback<List<BookingPlace>>> pending = new ArrayList<>();
        List<StationExitLookup.Results> results = new ArrayList<>();
        List<String> queries = new ArrayList<>();
        VisitPlaceSearch search = (c, kind, query, callback) -> {
            assertEquals(VisitPlaceSearch.Kind.MEETING, kind);
            queries.add(query);
            pending.add(callback);
        };
        new StationExitLookup().fetch(search, center, station, 1, results::add);
        assertEquals(List.of("혜화역 1번출구", "혜화역 2번출구", "혜화역 3번출구", "혜화역 4번출구"), queries);
        BookingPlace closer = place("혜화역 4번출구", 37.501);
        pending.get(2).onError("오류");
        pending.get(0).onSuccess(List.of(exit, exit));
        pending.get(3).onSuccess(List.of(place("혜화역 4번출구점", 37.5), closer));
        assertTrue(results.isEmpty());
        pending.get(1).onSuccess(List.of());
        assertEquals(1, results.size());
        assertTrue(results.get(0).partial());
        assertEquals(List.of(closer, exit), results.get(0).exits());
        pending.clear();
        StationExitLookup next = new StationExitLookup();
        next.fetch(search, center, station, 5, results::add);
        next.cancel();
        for (var callback : pending) callback.onError("늦은 응답");
        assertEquals(1, results.size());
    }

    @Test public void restoreNeverForwardsFreeTextAndRequiresOneMatchingAddress() {
        List<String> sent = new ArrayList<>();
        List<BookingPlace> displayed = new ArrayList<>();
        List<BookingPlace> candidates = new ArrayList<>(List.of(exit));
        VisitPlaceSearch service = (c, kind, query, cb) -> {
            if (kind == VisitPlaceSearch.Kind.STATION) {
                assertNull(query);
                cb.onSuccess(List.of(station));
            } else {
                sent.add(query);
                cb.onSuccess(candidates);
            }
        };
        MeetingExitResolver.find(service, center, "직접 입력한 집 주소", () -> true, displayed::add);
        MeetingExitResolver.find(service, center, "집앞역 1번출구 (민감한 메모)", () -> true, displayed::add);
        assertTrue(sent.isEmpty());
        MeetingExitResolver.find(service, center, "혜화역 1번출구 (직접 입력)", () -> true, displayed::add);
        assertTrue(displayed.isEmpty());
        assertEquals(List.of("혜화역 1번출구"), sent);
        MeetingExitResolver.find(service, center, exit.label(), () -> true, displayed::add);
        candidates.add(place(exit.name, 37.503));
        MeetingExitResolver.find(service, center, exit.label(), () -> true, displayed::add);
        assertEquals(List.of(exit), displayed);
    }

    @Test public void leavingRecordIgnoresLateMapResponse() {
        AtomicBoolean open = new AtomicBoolean(true);
        AtomicReference<RepositoryCallback<List<BookingPlace>>> pending = new AtomicReference<>();
        MeetingExitResolver.find((c, kind, query, callback) -> {
            if (query == null) callback.onSuccess(List.of(station));
            else pending.set(callback);
        }, center, exit.label(), open::get, place -> fail("이미 닫힌 화면"));
        open.set(false);
        pending.get().onSuccess(List.of(exit));
    }
}
