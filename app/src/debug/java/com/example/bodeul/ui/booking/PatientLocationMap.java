package com.example.bodeul.ui.booking;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.kakao.vectormap.MapView;

/** 보호자 기기의 위치 권한 없이 서버에서 받은 한 지점만 표시한다. */
final class PatientLocationMap {
    private final FrameLayout frame;
    private final TextView hint;
    private BookingHospitalMapPreviewController map;

    PatientLocationMap(Activity activity) {
        frame = activity.findViewById(R.id.locationMapFrame);
        hint = activity.findViewById(R.id.locationMapError);
    }

    void show(double latitude, double longitude) {
        try {
            if (map == null) {
                MapView view = new MapView(frame.getContext());
                frame.addView(view, new FrameLayout.LayoutParams(-1, -1));
                map = new BookingHospitalMapPreviewController(view, hint, new TextView(frame.getContext()), hint);
                map.onResume();
            }
            frame.setVisibility(View.VISIBLE);
            map.bindVisitPlace(frame.getResources().getString(R.string.patient_location_title), latitude, longitude);
            map.onHostContentVisible();
        } catch (RuntimeException | UnsatisfiedLinkError unsupported) {
            clear();
            hint.setText(R.string.location_map_error);
            hint.setVisibility(View.VISIBLE);
        }
    }

    void clear() {
        if (map != null) map.onDestroy();
        map = null;
        frame.removeAllViews();
        frame.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
    }

    void pause() { if (map != null) map.onPause(); }
    void resume() { if (map != null) map.onResume(); }
}
