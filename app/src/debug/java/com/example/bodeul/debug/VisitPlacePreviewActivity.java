package com.example.bodeul.debug;

import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.ui.booking.BookingLocationSelectorActivity;

/** 기기 위치나 실제 장소 검색이 필요 없는 예약 위치 검증 화면. */
public final class VisitPlacePreviewActivity extends BookingLocationSelectorActivity {
    final PreviewVisitPlaceSearch places = new PreviewVisitPlaceSearch();

    @Override protected VisitPlaceSearch createPlaceSearch() { return places; }
}
