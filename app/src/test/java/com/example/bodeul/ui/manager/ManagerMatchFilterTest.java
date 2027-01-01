package com.example.bodeul.ui.manager;

import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.example.bodeul.ui.manager.ManagerMatchFilter.People;
import com.example.bodeul.ui.manager.ManagerMatchFilter.Selection;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.*;

public class ManagerMatchFilterTest {
    @Test public void sliderBoundsTranslateToInclusiveAgesAndOpenEndedEighties() {
        assertNull(People.ALL.minAge());
        assertNull(People.ALL.maxAge());
        assertEquals(Integer.valueOf(9), new People(null, 0, 10).maxAge());
        var forties = new People("FEMALE", 40, 50);
        assertEquals(Integer.valueOf(40), forties.minAge());
        assertEquals(Integer.valueOf(49), forties.maxAge());
        assertEquals(Integer.valueOf(79), new People(null, 0, 80).maxAge());
        var senior = new People("MALE", 80, 90);
        assertEquals(Integer.valueOf(80), senior.minAge());
        assertNull(senior.maxAge());
    }

    @Test public void togglingProvinceReplacesOnlyItsOwnDistricts() {
        Set<String> selected = new HashSet<>();
        for (String region : List.of("서울 종로구", "서울 성북구", "경기 수원시", "")) {
            ManagerMatchRegionPicker.toggle(selected, region);
        }
        assertEquals(4, selected.size());
        ManagerMatchRegionPicker.toggle(selected, "서울");
        assertEquals(Set.of("서울", "경기 수원시", ""), selected);
        ManagerMatchRegionPicker.toggle(selected, "서울 종로구");
        assertEquals(Set.of("서울 종로구", "경기 수원시", ""), selected);
        ManagerMatchRegionPicker.toggle(selected, "서울 종로구");
        assertEquals(Set.of("경기 수원시", ""), selected);
    }

    @Test public void appliedDaysAndRegionsAreSnapshotsAndIntersectWithMeetingTime() {
        Set<String> days = new HashSet<>(List.of("2032-02-29", "2032-03-01"));
        Set<String> regions = new HashSet<>(List.of("서울 종로구", "경기"));
        var selected = new Selection(days, "23:40", regions, People.ALL);
        days.clear();
        regions.clear();
        assertEquals("2032-02-29", selected.firstDay());
        var seoul = offer("검증병원", "2032-02-29 23:40");
        var gyeonggi = offer("합성병원", "2032-03-01 23:40");
        var schedule = new ManagerMatchSchedule(List.of(seoul, gyeonggi, offer("합성병원", "2032-03-01 23:35"),
                offer("검증병원", "2032-03-02 23:40"), offer("미확인병원", "2032-03-01 23:40")));
        var places = new ManagerMatchPlaces((name, callback) -> callback.onSuccess(List.of(
                new KakaoPlaceCoordinate(name, 37, 127, name.equals("검증병원") ? "서울 종로구 검증로" : "경기 성남시 합성로"))));
        places.resolve("검증병원", ignored -> {});
        places.resolve("합성병원", ignored -> {});
        assertEquals(List.of(seoul, gyeonggi), selected.select(schedule, places));
        assertEquals(schedule.offers, Selection.ALL.select(schedule, places));
    }

    private static ManagerMatchOffer offer(String name, String meeting) {
        return new ManagerMatchOffer(UUID.randomUUID(), 0, name, meeting, "");
    }

    @Test public void failedAndUnqueriedHospitalsAreNotClassifiedAsAmbiguous() {
        var calls = new java.util.ArrayList<String>();
        var places = new ManagerMatchPlaces((name, callback) -> {
            calls.add(name);
            if (calls.size() == 1) callback.onError("일시 오류");
            else callback.onSuccess(List.of());
        });
        var schedule = new ManagerMatchSchedule(List.of(offer("검증병원", "2032-02-29 23:40"),
                offer("합성병원", "2032-03-01 23:40")));
        var unknown = new Selection(Set.of(), null, Set.of(""), People.ALL);
        assertTrue(unknown.select(schedule, places).isEmpty());
        ManagerMatchRegionPicker.refresh(schedule, places, () -> true, () -> {});
        assertEquals(List.of("검증병원"), calls);
        assertTrue(places.failed("검증병원"));
        assertTrue(unknown.select(schedule, places).isEmpty());
        ManagerMatchRegionPicker.refresh(schedule, places, () -> true, () -> {});
        assertEquals(List.of("검증병원", "합성병원", "검증병원"), calls);
        assertFalse(places.failed("검증병원"));
        assertEquals(schedule.offers, unknown.select(schedule, places));
    }
}
