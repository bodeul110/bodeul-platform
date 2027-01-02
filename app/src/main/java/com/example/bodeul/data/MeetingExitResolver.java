package com.example.bodeul.data;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 자유 입력 문구를 외부에 전송하지 않고, 공개 역과 출구를 거쳐 저장된 선택과 일치할 때만 복구한다. */
public final class MeetingExitResolver {
    private static final Pattern EXIT = Pattern.compile("^(.{1,48}역(?: [^()]{1,18}선)?) ?([1-9]|1[0-9]|20)번 ?출구(?: \\(.+\\))?$");

    private MeetingExitResolver() {}

    public static void find(VisitPlaceSearch search, BookingHospitalSelection center, String saved,
            BooleanSupplier active, Consumer<BookingPlace> show) {
        if (search == null || !BookingPlace.hasCenter(center) || saved == null || saved.length() > 300) return;
        Matcher exit = EXIT.matcher(saved);
        if (!exit.matches() || !active.getAsBoolean()) return;
        int number = Integer.parseInt(exit.group(2));
        search.search(center, VisitPlaceSearch.Kind.STATION, null, new Results() {
            @Override public void onSuccess(List<BookingPlace> stations) {
                if (!active.getAsBoolean()) return;
                for (BookingPlace station : stations) {
                    String name = StationExitLookup.stationName(station.name);
                    if (name.isEmpty() || !(name.equals(exit.group(1)) || station.name.equals(exit.group(1)))) continue;
                    search.search(center, VisitPlaceSearch.Kind.MEETING, name + " " + number + "번출구", new Results() {
                        @Override public void onSuccess(List<BookingPlace> places) {
                            if (!active.getAsBoolean()) return;
                            BookingPlace exact = null;
                            for (BookingPlace candidate : places) {
                                if (!saved.equals(candidate.label()) || !StationExitLookup.isExit(station, candidate, number))
                                    continue;
                                if (exact != null) return;
                                exact = candidate;
                            }
                            if (exact != null) show.accept(exact);
                        }
                    });
                    return;
                }
            }
        });
    }

    private abstract static class Results implements RepositoryCallback<List<BookingPlace>> {
        @Override public void onError(String ignored) {
            // 조회 실패 시 원래 약속 장소 문구만 남긴다.
        }
    }
}
