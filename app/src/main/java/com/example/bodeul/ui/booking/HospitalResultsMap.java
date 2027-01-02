package com.example.bodeul.ui.booking;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingHospitalOption;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.kakao.vectormap.KakaoMap;
import com.kakao.vectormap.KakaoMapReadyCallback;
import com.kakao.vectormap.LatLng;
import com.kakao.vectormap.MapLifeCycleCallback;
import com.kakao.vectormap.MapView;
import com.kakao.vectormap.camera.CameraUpdateFactory;
import com.kakao.vectormap.label.CompetitionType;
import com.kakao.vectormap.label.LabelLayerOptions;
import com.kakao.vectormap.label.LabelOptions;
import com.kakao.vectormap.label.OrderingType;
import com.kakao.vectormap.label.LabelStyle;

import java.util.List;
import java.util.function.Consumer;

/** 목록의 좌표만 사용한다. 이동·다시 보기로 환자 위치를 조회하거나 선택하지 않는다. */
final class HospitalResultsMap {
    private final BottomSheetDialog dialog;
    private final View root;
    private final List<BookingHospitalOption> places;
    private final Consumer<BookingHospitalOption> choose;
    private final TextView status;
    private BookingHospitalOption selected;
    private MapView mapView;
    private KakaoMap map;
    private boolean closed;
    private long nextRank;

    HospitalResultsMap(Activity activity, List<BookingHospitalOption> options,
                       Consumer<BookingHospitalOption> choose) {
        places = options;
        this.choose = choose;
        dialog = new BottomSheetDialog(activity);
        root = DialogContent.inflate(LayoutInflater.from(dialog.getContext()), R.layout.sheet_hospital_results);
        status = root.findViewById(R.id.hospitalMapStatus);
        root.getLayoutParams().height = FrameLayout.LayoutParams.MATCH_PARENT;
        dialog.setContentView(root);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getBehavior().setDraggable(false);
        dialog.setOnDismissListener(d -> close());
        root.findViewById(R.id.buttonMatchClose).setOnClickListener(v -> close());
        root.findViewById(R.id.hospitalMapList).setOnClickListener(v -> close());
        root.findViewById(R.id.hospitalMapCenter).setOnClickListener(v -> center());
        root.findViewById(R.id.hospitalMapChoose).setOnClickListener(v -> {
            if (selected == null || closed || activity.isFinishing() || activity.isDestroyed()) return;
            close();
            choose.accept(selected);
        });
    }

    void show(BookingHospitalOption initial, boolean nativeMap) {
        dialog.show();
        BookingSelectorSheet.configure(dialog, 745);
        select(initial);
        if (!nativeMap || places.isEmpty() || root.getResources().getString(R.string.kakao_native_app_key).trim().isEmpty()) {
            fail();
            return;
        }
        try {
            mapView = new MapView(root.getContext());
            FrameLayout frame = root.findViewById(R.id.hospitalMapSurface);
            frame.addView(mapView, new FrameLayout.LayoutParams(-1, -1));
            mapView.start(new MapLifeCycleCallback() {
                @Override public void onMapDestroy() { map = null; }
                @Override public void onMapError(Exception exception) { fail(); }
            }, new KakaoMapReadyCallback() {
                @Override public void onMapReady(KakaoMap ready) {
                    if (closed) return;
                    try {
                        map = ready;
                        // 같은 병원 부지에 본관과 부속시설이 겹쳐도 방금 선택한 핀이 위에 남아야 한다.
                        var results = map.getLabelManager().addLayer(LabelLayerOptions.from("hospital-results")
                                .setClickable(true)
                                .setCompetitionType(CompetitionType.Same)
                                .setOrderingType(OrderingType.Rank));
                        nextRank = places.size() + 1L;
                        long rank = places.size();
                        for (BookingHospitalOption option : places) {
                            LabelOptions pin = LabelOptions.from(position(option)).setTag(option).setClickable(true)
                                    .setRank(option == initial ? nextRank : rank--)
                                    .setStyles(LabelStyle.from(R.drawable.bodeul_map_result_pin)
                                            .setAnchorPoint(0.5f, 0.93f));
                            if (results == null || results.addLabel(pin) == null) {
                                fail();
                                return;
                            }
                        }
                        map.setOnLabelClickListener((m, layer, pin) -> {
                            if (closed || !(pin.getTag() instanceof BookingHospitalOption option)) return false;
                            pin.changeRank(++nextRank);
                            select(option);
                            center();
                            return true;
                        });
                        map.setOnMapClickListener((m, point, screen, poi) -> select(null));
                        status.setVisibility(View.GONE);
                        center();
                    } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
                        fail();
                    }
                }
            });
            mapView.resume();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            fail();
        }
    }

    private static LatLng position(BookingHospitalOption row) {
        return LatLng.from(row.getLatitude(), row.getLongitude());
    }

    private void center() {
        if (map == null || closed) return;
        try {
            if (selected != null || places.size() == 1) {
                map.moveCamera(CameraUpdateFactory.newCenterPosition(
                        position(selected == null ? places.get(0) : selected), 16));
            } else {
                LatLng[] points = new LatLng[places.size()];
                for (int i = 0; i < places.size(); i++) points[i] = position(places.get(i));
                map.moveCamera(CameraUpdateFactory.fitMapPoints(points, 80));
            }
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            fail();
        }
    }

    private void select(BookingHospitalOption option) {
        if (closed) return;
        selected = option;
        root.findViewById(R.id.hospitalSelectedCard).setVisibility(option == null ? View.GONE : View.VISIBLE);
        if (option == null) return;
        HospitalThumbnail.bind(root.findViewById(R.id.hospitalMapImage), option.getHospitalName());
        ((TextView) root.findViewById(R.id.hospitalMapName)).setText(option.getHospitalName());
        TextView address = root.findViewById(R.id.hospitalMapAddress);
        address.setText(option.getAddress());
        address.setVisibility(option.getAddress().isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void fail() {
        if (closed) return;
        map = null;
        root.findViewById(R.id.hospitalMapSurface).setVisibility(View.GONE);
        root.findViewById(R.id.hospitalMapCenter).setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.visit_map_error);
    }

    void pause() { updateLifecycle(false); }
    void resume() { updateLifecycle(true); }

    private void updateLifecycle(boolean active) {
        if (closed || mapView == null) return;
        try {
            if (active) mapView.resume();
            else mapView.pause();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            fail();
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        map = null;
        dialog.setOnDismissListener(null);
        dialog.dismiss();
        if (mapView != null) {
            try { mapView.finish(); }
            catch (RuntimeException | UnsatisfiedLinkError ignored) {
                // 지도 초기화에 실패한 경우에도 사용자 선택을 반환한다.
            }
            mapView = null;
        }
    }
}
