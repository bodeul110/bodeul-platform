package com.example.bodeul.ui.booking;

import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewTreeLifecycleOwner;

import com.example.bodeul.R;
import com.example.bodeul.data.MeetingExitResolver;
import com.example.bodeul.data.coreapi.CoreApiVisitPlaceSearch;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;
import com.example.bodeul.ui.common.DetailViews;
import com.kakao.vectormap.MapView;

/** 기록 도중 동의 철회나 계정 전환으로 본문이 사라지면 지도와 진행 중인 조회도 폐기한다. */
public final class RecordedPlaceMap extends FrameLayout implements DefaultLifecycleObserver {
    private BookingHospitalMapPreviewController map;
    private Lifecycle lifecycle;

    public RecordedPlaceMap(android.content.Context context) {
        super(context);
        setVisibility(GONE);
        }

    public static void add(LinearLayout parent, AppointmentRequest request, boolean hospital) {
        RecordedPlaceMap map = new RecordedPlaceMap(parent.getContext());
        parent.addView(map, -1, DetailViews.dp(parent.getContext(), 300));
        map.bind(request, hospital);
    }

    private void bind(AppointmentRequest request, boolean hospital) {
        BookingHospitalSelection center = new BookingHospitalSelection(request.getHospitalName(),
                request.getDepartmentName(), request.getHospitalLatitude(), request.getHospitalLongitude());
        if (!BookingPlace.hasCenter(center) || getResources().getString(R.string.kakao_native_app_key).trim().isEmpty()) return;
        post(() -> {
            if (!isAttachedToWindow()) return;
            LifecycleOwner owner = ViewTreeLifecycleOwner.get(this);
            if (owner == null) return;
            lifecycle = owner.getLifecycle();
            if (hospital) {
                drawPin(center.getHospitalName(), center.getHospitalLatitude(), center.getHospitalLongitude(), true);
            } else {
                MeetingExitResolver.find(CoreApiVisitPlaceSearch.available(getContext()), center, request.getMeetingPlace(),
                        this::active, place -> drawPin(place.name, place.latitude, place.longitude, false));
            }
        });
    }

    private boolean active() {
        return isAttachedToWindow() && lifecycle != null && lifecycle.getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    private void drawPin(String name, double latitude, double longitude, boolean hospital) {
        if (!active() || map != null) return;
        try {
            MapView view = new MapView(getContext());
            addView(view, -1, -1);
            LinearLayout placeholder = new LinearLayout(getContext());
            placeholder.setOrientation(LinearLayout.VERTICAL);
            placeholder.setGravity(Gravity.CENTER);
            addView(placeholder, -1, -1);
            TextView title = DetailViews.text(placeholder, name, R.style.FinalGuideSection);
            TextView status = DetailViews.text(placeholder, "", R.style.FinalProfileBody);
            title.setGravity(Gravity.CENTER);
            status.setGravity(Gravity.CENTER);
            map = new BookingHospitalMapPreviewController(view, placeholder, title, status);
            if (hospital) map.bindHospitalLocation(name, latitude, longitude);
            else map.bindVisitPlace(name, latitude, longitude);
            setVisibility(VISIBLE);
            lifecycle.addObserver(this);
            map.onHostContentVisible();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            release();
            setVisibility(GONE);
        }
    }

    @Override public void onResume(@NonNull LifecycleOwner owner) { if (map != null) map.onResume(); }
    @Override public void onPause(@NonNull LifecycleOwner owner) { if (map != null) map.onPause(); }
    @Override public void onDestroy(@NonNull LifecycleOwner owner) { release(); }
    @Override protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }
    private void release() {
        if (lifecycle != null) lifecycle.removeObserver(this);
        lifecycle = null;
        if (map != null) map.onDestroy();
        map = null;
    }
}
