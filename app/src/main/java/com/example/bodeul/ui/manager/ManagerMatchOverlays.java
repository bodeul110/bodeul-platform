package com.example.bodeul.ui.manager;

import android.content.Context;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.ui.booking.MatchHospitalMap;

/** 매칭 직후와 매칭내역에서 전달사항·위치 창을 같은 방식으로 열고 닫는다. */
final class ManagerMatchOverlays {
    private final Context context;
    private final ManagerMatchPlaces places;
    private ManagerMatchSheet overlay;
    private MatchHospitalMap map;

    ManagerMatchOverlays(Context context, ManagerMatchPlaces places) {
        this.context = context;
        this.places = places;
    }

    void notes(AppointmentRequest confirmed) {
        if (overlay != null) return;
        overlay = new ManagerMatchSheet(context, R.layout.sheet_match_notes);
        Window window = overlay.dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ManagerMatchBinder.notes(overlay.root.findViewById(R.id.layoutMatchNotes), confirmed);
        show(overlay);
    }

    void location(String hospital, KakaoPlaceCoordinate booked) {
        if (overlay != null || hospital == null || hospital.trim().isEmpty()) return;
        overlay = new ManagerMatchSheet(context, R.layout.sheet_match_map);
        View card = overlay.root.findViewById(R.id.layoutMatchMapCard);
        ((TextView) card.findViewById(R.id.textMatchHospital)).setText(hospital);
        HospitalThumbnail.bind(card.findViewById(R.id.imageMatchHospital), hospital);
        card.findViewById(R.id.buttonMatchLocation).setVisibility(View.GONE);
        TextView address = card.findViewById(R.id.textMatchTime);
        address.setText(R.string.match_map_wait);
        MatchHospitalMap current = new MatchHospitalMap(overlay.root, hospital);
        map = current;
        show(overlay);
        if (booked != null) current.show(booked);
        places.resolve(hospital, place -> {
            if (map != current) return;
            String label = addressFor(place, booked);
            if (label.isEmpty()) address.setText(R.string.match_address_missing);
            else address.setText(label);
            if (booked == null) current.show(place);
        });
    }

    // 같은 이름으로 검색된 다른 지점의 주소를 예약된 좌표 옆에 표시하지 않는다.
    static String addressFor(KakaoPlaceCoordinate place, KakaoPlaceCoordinate booked) {
        if (place == null) return "";
        if (booked != null && (Math.abs(booked.getLatitude() - place.getLatitude()) > 0.001
                || Math.abs(booked.getLongitude() - place.getLongitude()) > 0.001)) return "";
        return place.getAddress();
    }

    private void show(ManagerMatchSheet sheet) {
        sheet.dialog.setOnDismissListener(dialog -> {
            if (overlay == sheet) clear();
        });
        sheet.dialog.show();
    }

    void clear() {
        if (map != null) map.close();
        map = null;
        if (overlay == null) return;
        overlay.dialog.setOnDismissListener(null);
        overlay.dialog.dismiss();
        overlay = null;
    }
}
