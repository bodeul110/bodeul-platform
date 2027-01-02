package com.example.bodeul.data;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** 역 이름만 들어간 상점이나 다른 지역의 동명 역을 출구로 추천하지 않는다. */
public final class StationExitLookup {
    public static final int PAGE = 4;
    public static final int LAST_EXIT = 20;
    public record Results(List<BookingPlace> exits, boolean partial) {}
    private final List<BookingPlace> found = new ArrayList<>();
    private int remaining;
    private boolean partial;
    private boolean cancelled;

    public void cancel() { cancelled = true; }

    public static String stationName(String name) {
        int end = name.indexOf("역 ");
        if (end < 0 && name.endsWith("역")) return name;
        return end > 0 ? name.substring(0, end + 1) : "";
    }

    public static boolean isExit(BookingPlace station, BookingPlace result, int number) {
        String name = stationName(station.name);
        if (number < 1 || number > LAST_EXIT || name.isEmpty() || !result.selectable || BookingPlace.meters(station.latitude, station.longitude,
                result.latitude, result.longitude) > 700) return false;
        String label = result.name.replace(" ", "");
        String exit = number + "번출구";
        if (!label.endsWith(exit)) return false;
        String base = label.substring(0, label.length() - exit.length());
        return base.equals(name.replace(" ", "")) || base.equals(station.name.replace(" ", ""));
    }

    public void fetch(VisitPlaceSearch search, BookingHospitalSelection hospital, BookingPlace station,
                      int start, Consumer<Results> done) {
        if (cancelled) return;
        remaining = PAGE;
        for (int i = 0; i < PAGE; i++) {
            int exit = start + i;
            search.search(hospital, VisitPlaceSearch.Kind.MEETING, stationName(station.name) + " " + exit + "번출구",
                    new RepositoryCallback<>() {
                        @Override public void onSuccess(List<BookingPlace> data) {
                            if (cancelled) return;
                            for (BookingPlace candidate : data) {
                                if (isExit(station, candidate, exit)) {
                                    found.add(candidate);
                                    break;
                                }
                            }
                            finish(done);
                        }

                        @Override public void onError(String message) {
                            if (cancelled) return;
                            partial = true;
                            finish(done);
                        }
                    });
        }
    }

    private void finish(Consumer<Results> done) {
        if (--remaining == 0) {
            found.sort(Comparator.comparingInt(p -> p.distanceMeters));
            done.accept(new Results(found, partial));
        }
    }
}
