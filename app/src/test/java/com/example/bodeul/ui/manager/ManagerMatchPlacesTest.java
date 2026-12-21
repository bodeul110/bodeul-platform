package com.example.bodeul.ui.manager;

import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient.KeywordCallback;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ManagerMatchPlacesTest {
    @Test public void usesTheProvinceAndTheFirstDistrictOnly() {
        assertEquals("서울 종로구", ManagerMatchPlaces.district("서울특별시 종로구 검증로 1"));
        assertEquals("서울 종로구", ManagerMatchPlaces.district("서울  종로구 검증동 2"));
        assertEquals("경기 수원시", ManagerMatchPlaces.district("경기도 수원시 장안구 검증로"));
        assertEquals("세종", ManagerMatchPlaces.district("세종특별자치시 검증동 3"));
        assertEquals("", ManagerMatchPlaces.district("병원 검증구 1"));
        assertEquals("", ManagerMatchPlaces.district("서울 검증로 1"));
    }

    @Test public void sharesRequestsWithinOneAccountButNeverAfterClearing() {
        var calls = new ArrayList<KeywordCallback>();
        var results = new ArrayList<KakaoPlaceCoordinate>();
        var places = new ManagerMatchPlaces((hospital, callback) -> calls.add(callback));
        var found = new KakaoPlaceCoordinate("합성 병원", 37, 127, "경기 성남시 합성동 1");
        places.resolve("합성병원", results::add);
        places.resolve("합성병원", results::add);
        assertEquals(1, calls.size());
        places.clear();
        places.resolve("합성병원", results::add);
        calls.get(0).onSuccess(List.of(found));
        assertTrue(results.isEmpty());
        assertFalse(places.checked("합성병원"));
        calls.get(1).onSuccess(List.of(found));
        places.resolve("합성병원", results::add);
        assertEquals(2, calls.size());
        assertEquals(List.of(found, found), results);
        assertTrue(places.matches("합성병원", "경기"));
        assertTrue(places.matches("합성병원", "경기 성남시"));
        assertFalse(places.matches("합성병원", "경기 수원시"));
        assertFalse(places.matches("합성병원", ""));
    }

    @Test public void ambiguousResultsStayUnknownAndNetworkFailuresCanRetry() {
        var calls = new ArrayList<KeywordCallback>();
        var places = new ManagerMatchPlaces((hospital, callback) -> calls.add(callback));
        places.resolve("합성병원", value -> assertNull(value));
        calls.get(0).onError("조회 실패");
        assertFalse(places.checked("합성병원"));
        places.resolve("합성병원", value -> assertNull(value));
        var first = new KakaoPlaceCoordinate("합성병원", 37, 127, "경기 성남시 합성동 1");
        var second = new KakaoPlaceCoordinate("합성 병원", 36, 128, "경기 수원시 검증동 2");
        calls.get(1).onSuccess(List.of(first, second));
        assertTrue(places.checked("합성병원"));
        assertTrue(places.matches("합성병원", ""));
        assertTrue(places.matches("합성병원", null));
        assertFalse(places.matches("합성병원", "경기"));
    }
}
