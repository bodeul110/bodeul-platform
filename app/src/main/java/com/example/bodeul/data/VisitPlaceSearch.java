package com.example.bodeul.data;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import java.util.List;

public interface VisitPlaceSearch {
    enum Kind { STATION, MEETING, PHARMACY }

    void search(BookingHospitalSelection hospital, Kind kind, String query,
            RepositoryCallback<List<BookingPlace>> callback);
}
