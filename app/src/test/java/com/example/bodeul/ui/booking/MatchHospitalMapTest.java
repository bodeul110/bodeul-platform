package com.example.bodeul.ui.booking;

import com.example.bodeul.data.map.KakaoPlaceCoordinate;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class MatchHospitalMapTest {
    @Test public void onlyOneExactPublicHospitalMayBeShown() {
        var matched = new KakaoPlaceCoordinate("합성 병원", 37, 127);
        var different = new KakaoPlaceCoordinate("합성 병원 장례식장", 37, 127);
        var duplicate = new KakaoPlaceCoordinate("합성병원", 36, 128);
        assertSame(matched, MatchHospitalMap.exact("합성병원", List.of(different, matched)));
        assertNull(MatchHospitalMap.exact("합성병원", List.of(matched, duplicate)));
        assertNull(MatchHospitalMap.exact("합성병원", List.of(different)));
        assertNull(MatchHospitalMap.exact("합성병원", List.of(new KakaoPlaceCoordinate("합성병원", 0, 0))));
    }
}
