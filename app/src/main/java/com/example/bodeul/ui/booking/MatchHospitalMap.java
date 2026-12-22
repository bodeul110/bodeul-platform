package com.example.bodeul.ui.booking;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.kakao.vectormap.MapView;

import java.util.List;

/** 위치 권한 없이 가이드의 공개 병원명만 검색한다. 동명 병원을 임의로 선택하지 않는다. */
public final class MatchHospitalMap {
    private final View root;
    private final String hospital;
    private BookingHospitalMapPreviewController map;
    private boolean closed;

    public MatchHospitalMap(View root, String hospital) {
        this.root = root;
        this.hospital = hospital;
    }

    public void show(KakaoPlaceCoordinate place) {
        if (closed) return;
        if (place == null || root.getResources().getString(R.string.kakao_native_app_key).trim().isEmpty()) {
            unavailable(place == null ? R.string.match_map_unknown : R.string.booking_map_load_failure);
            return;
        }
        try {
            FrameLayout frame = root.findViewById(R.id.frameMatchMap);
            MapView view = new MapView(root.getContext());
            frame.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
            map = new BookingHospitalMapPreviewController(view, root.findViewById(R.id.layoutMatchMapPlaceholder),
                    root.findViewById(R.id.textMatchMapTitle), root.findViewById(R.id.textMatchMapState));
            map.bindHospitalLocation(hospital, place.getLatitude(), place.getLongitude());
            map.onResume();
            map.onHostContentVisible();
        } catch (RuntimeException | UnsatisfiedLinkError unsupported) {
            unavailable(R.string.booking_map_load_failure);
        }
    }

    public static KakaoPlaceCoordinate exact(String name, List<KakaoPlaceCoordinate> result) {
        if (result == null) return null;
        KakaoPlaceCoordinate match = null;
        for (KakaoPlaceCoordinate place : result) {
            if (place == null || place.getName() == null || !place.getName().replace(" ", "").equals(name.replace(" ", ""))) continue;
            if (match != null || !(place.getLatitude() > 0 && place.getLatitude() <= 90)
                    || !(place.getLongitude() > 0 && place.getLongitude() <= 180)) return null;
            match = place;
        }
        return match;
    }

    private void unavailable(int message) {
        root.findViewById(R.id.layoutMatchMapPlaceholder).setVisibility(View.VISIBLE);
        ((TextView) root.findViewById(R.id.textMatchMapState)).setText(message);
    }

    public void close() {
        closed = true;
        if (map != null) map.onDestroy();
    }
}
