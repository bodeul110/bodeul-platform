package com.example.bodeul.ui.booking;

import android.util.Log;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.kakao.vectormap.KakaoMap;
import com.kakao.vectormap.KakaoMapReadyCallback;
import com.kakao.vectormap.LatLng;
import com.kakao.vectormap.MapLifeCycleCallback;
import com.kakao.vectormap.MapView;
import com.kakao.vectormap.camera.CameraUpdateFactory;
import com.kakao.vectormap.label.Label;
import com.kakao.vectormap.label.LabelOptions;
import com.kakao.vectormap.label.LabelStyle;

/**
 * 예약에 저장될 실제 병원 좌표만 지도에 표시한다.
 */
final class BookingHospitalMapPreviewController {
    private static final String TAG = "BookingHospitalMap";

    private final MapView mapView;
    private final View placeholder;
    private final TextView placeholderTitle;
    private final TextView placeholderBody;
    private BookingHospitalSelection currentSelection =
            new BookingHospitalSelection("", "", 0.0, 0.0);
    private KakaoMap kakaoMap;
    private Label hospitalMarker;
    private boolean publicHospital;
    private boolean visitPlace;
    private boolean mapFailed;
    private boolean mapStarted;
    private boolean hostResumed;
    private boolean hostDestroyed;
    private final Runnable startMapRunnable = this::startMapIfNeeded;

    BookingHospitalMapPreviewController(
            MapView mapView,
            View placeholder,
            TextView placeholderTitle,
            TextView placeholderBody
    ) {
        this.mapView = mapView;
        this.placeholder = placeholder;
        this.placeholderTitle = placeholderTitle;
        this.placeholderBody = placeholderBody;
        mapView.setVisibility(View.INVISIBLE);
        renderPlaceholder();
    }

    void bindSelection(@NonNull BookingHospitalSelection selection) {
        publicHospital = false;
        currentSelection = selection;
        render();
    }

    // 직접 매칭 전에는 병원명으로 검색한 공개 좌표만 있고 진료과는 전달하지 않는다.
    void bindHospitalLocation(String name, double latitude, double longitude) {
        publicHospital = true;
        currentSelection = new BookingHospitalSelection(name, "", latitude, longitude);
        render();
    }

    void bindVisitPlace(String name, double latitude, double longitude) {
        visitPlace = true;
        bindHospitalLocation(name, latitude, longitude);
    }

    void onResume() {
        if (hostDestroyed) {
            return;
        }
        hostResumed = true;
        if (mapStarted) {
            mapView.resume();
        }
    }

    void onPause() {
        hostResumed = false;
        if (mapStarted) {
            mapView.pause();
        }
    }

    void onHostContentVisible() {
        if (!hostDestroyed) {
            mapView.post(startMapRunnable);
        }
    }

    void onDestroy() {
        hostDestroyed = true;
        hostResumed = false;
        mapView.removeCallbacks(startMapRunnable);
        if (mapStarted) {
            mapView.pause();
        }
        kakaoMap = null;
        hospitalMarker = null;
    }

    private void startMapIfNeeded() {
        if (hostDestroyed) {
            return;
        }
        if (mapStarted) {
            render();
            return;
        }
        mapStarted = true;
        try {
            startMap();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            mapStarted = false;
            mapFailed = true;
            render();
        }
    }

    private void startMap() {
        mapView.start(new MapLifeCycleCallback() {
            @Override
            public void onMapDestroy() {
                kakaoMap = null;
                hospitalMarker = null;
            }

            @Override
            public void onMapError(Exception exception) {
                if (hostDestroyed) {
                    return;
                }
                Log.w(TAG, "지도 미리보기 초기화 실패: " + exception.getClass().getSimpleName());
                mapFailed = true;
                render();
            }
        }, new KakaoMapReadyCallback() {
            @Override
            public void onMapReady(KakaoMap map) {
                if (hostDestroyed) {
                    return;
                }
                kakaoMap = map;
                render();
            }
        });
        if (hostResumed) {
            mapView.resume();
        }
    }

    private void render() {
        if (!currentSelection.isComplete() && !publicHospital) {
            removeMarker();
            mapView.setVisibility(View.INVISIBLE);
            renderPlaceholder();
            return;
        }
        if (!hasCoordinates(currentSelection)) {
            removeMarker();
            mapView.setVisibility(View.INVISIBLE);
            placeholder.setVisibility(View.VISIBLE);
            placeholderTitle.setText(currentSelection.getHospitalName());
            placeholderBody.setText(R.string.booking_main_map_manual_body);
            return;
        }
        if (mapFailed) {
            showMapError();
            return;
        }
        if (kakaoMap == null) {
            mapView.setVisibility(View.INVISIBLE);
            placeholder.setVisibility(View.VISIBLE);
            placeholderTitle.setText(currentSelection.getHospitalName());
            placeholderBody.setText(visitPlace ? R.string.visit_map_loading : R.string.booking_main_map_loading_body);
            return;
        }

        try {
            showMarker();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            mapFailed = true;
            hospitalMarker = null;
            showMapError();
        }
    }

    private void showMapError() {
        mapView.setVisibility(View.INVISIBLE);
        placeholder.setVisibility(View.VISIBLE);
        placeholderTitle.setText(currentSelection.getHospitalName());
        placeholderBody.setText(visitPlace ? R.string.visit_map_error : R.string.booking_main_map_error_body);
    }

    private void showMarker() {
        LatLng position = LatLng.from(
                currentSelection.getHospitalLatitude(),
                currentSelection.getHospitalLongitude()
        );
        if (hospitalMarker == null) {
            LabelOptions options = LabelOptions.from(position);
            options.setStyles(LabelStyle.from(visitPlace ? R.drawable.ic_visit_place : R.drawable.ic_map_marker_hospital));
            hospitalMarker = kakaoMap.getLabelManager().getLayer().addLabel(options);
            if (hospitalMarker == null) {
                showMapError();
                return;
            }
        } else {
            hospitalMarker.moveTo(position);
        }
        kakaoMap.moveCamera(CameraUpdateFactory.newCenterPosition(position));
        placeholder.setVisibility(View.GONE);
        mapView.setVisibility(View.VISIBLE);
    }

    private void renderPlaceholder() {
        placeholder.setVisibility(View.VISIBLE);
        placeholderTitle.setText(R.string.booking_main_map_empty_title);
        placeholderBody.setText(R.string.booking_main_map_empty_body);
    }

    private void removeMarker() {
        if (hospitalMarker != null) {
            hospitalMarker.remove();
            hospitalMarker = null;
        }
    }

    private boolean hasCoordinates(BookingHospitalSelection selection) {
        return selection.getHospitalLatitude() != 0.0
                && selection.getHospitalLongitude() != 0.0;
    }
}
