package com.example.bodeul.ui.report;

import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class FinalReportFactsTest {
    @Test public void hospitalAddressRequiresOneMatchingNameAndPosition() {
        var near = new KakaoPlaceCoordinate("검증 병원", 37.4501, 127.01, "가상의로 1");
        var far = new KakaoPlaceCoordinate("검증병원", 37.5, 127.01, "다른로 1");
        var other = new KakaoPlaceCoordinate("검증병원 분원", 37.45, 127.01, "다른로 2");
        var ambiguous = new KakaoPlaceCoordinate("검증병원", 37.45, 127.01, "다른로 3");
        assertEquals("가상의로 1", FinalReportFacts.verifiedAddress("검증병원", 37.45, 127.01, Arrays.asList(far, other, near)));
        assertEquals("", FinalReportFacts.verifiedAddress("검증병원", 37.45, 127.01, Arrays.asList(far, other)));
        assertEquals("", FinalReportFacts.verifiedAddress("검증병원", 37.45, 127.01, Arrays.asList(near, ambiguous)));
        assertEquals("", FinalReportFacts.verifiedAddress("검증병원", Double.NaN, 127.01, Collections.singletonList(near)));
    }
}
