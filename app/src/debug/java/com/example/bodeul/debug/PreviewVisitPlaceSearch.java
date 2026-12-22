package com.example.bodeul.debug;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import java.util.List;

final class PreviewVisitPlaceSearch implements VisitPlaceSearch {
    int calls;
    boolean fail;
    RepositoryCallback<List<BookingPlace>> pending;

    @Override public void search(BookingHospitalSelection hospital, Kind kind, String query,
            RepositoryCallback<List<BookingPlace>> callback) {
        calls++;
        if (fail) {
            fail = false;
            callback.onError("검색 실패");
        } else if ("지연".equals(query)) {
            pending = callback;
        } else if ("없음".equals(query)) {
            callback.onSuccess(List.of());
        } else if ("멀리".equals(query)) {
            callback.onSuccess(List.of(new BookingPlace(hospital, "먼 광장", "먼길 1", 36.9, 127, 5000)));
        } else {
            String title = kind == Kind.STATION ? "예시역" : kind == Kind.PHARMACY ? "예시 약국" : "가까운 광장";
            callback.onSuccess(List.of(new BookingPlace(hospital, title, "예시로 12", 37.501, 127, 5000)));
        }
    }
}
