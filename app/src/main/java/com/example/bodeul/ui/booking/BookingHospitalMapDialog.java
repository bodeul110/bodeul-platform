package com.example.bodeul.ui.booking;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.example.bodeul.R;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/** 예약에 저장된 병원만 표시한다. 화면을 복원할 때는 권한 확인 전 위치 창을 복원하지 않는다. */
final class BookingHospitalMapDialog {
    private BottomSheetDialog active;
    private MatchHospitalMap map;
    private String requestId;
    private String query;

    void show(Activity activity, BookingCompletionSnapshot snapshot) {
        String name = snapshot.getHospitalName();
        if (active != null || name.isEmpty() || activity.isFinishing() || activity.isDestroyed()) return;

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View root = DialogContent.inflate(LayoutInflater.from(dialog.getContext()), R.layout.sheet_match_map);
        // 예약 상세에서는 매칭 화면과 달리 시트 전체 높이에서 헤더를 뺀 영역을 지도에 할당한다.
        root.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        LinearLayout.LayoutParams frame = (LinearLayout.LayoutParams) root.findViewById(R.id.frameMatchMap)
                .getLayoutParams();
        frame.height = 0;
        frame.weight = 1;
        dialog.setContentView(root);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getBehavior().setDraggable(false);
        root.findViewById(R.id.buttonMatchClose).setOnClickListener(v -> dialog.dismiss());

        requestId = snapshot.getRequestId();
        query = snapshot.getHospitalMapQuery();
        active = dialog;
        dialog.setOnDismissListener(d -> {
            if (active == dialog) dismiss();
        });

        View card = root.findViewById(R.id.layoutMatchMapCard);
        HospitalThumbnail.bind(card.findViewById(R.id.imageMatchHospital), name);
        ((TextView) card.findViewById(R.id.textMatchHospital)).setText(name);
        card.findViewById(R.id.buttonMatchLocation).setVisibility(View.GONE);
        TextView action = card.findViewById(R.id.textMatchTime);
        action.setText(R.string.booking_map_open_external);
        action.setTextColor(activity.getColor(R.color.final_text_accent_accessible));
        card.setContentDescription(activity.getString(R.string.booking_map_open_description, name));
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            if (active != dialog || !dialog.isShowing()) return;
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(query))));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(activity, R.string.final_hospital_map_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
        dialog.show();
        BookingSelectorSheet.configure(dialog, 745);
        map = new MatchHospitalMap(root, name);
        KakaoPlaceCoordinate place = snapshot.hospitalCoordinates();
        map.show(place);
    }

    void closeIfChanged(AppointmentRequest request) {
        if (active == null) return;
        BookingCompletionSnapshot current = BookingCompletionSnapshot.fromRequest(request);
        if (!requestId.equals(current.getRequestId()) || !query.equals(current.getHospitalMapQuery())) dismiss();
    }

    void dismiss() {
        if (active == null) return;
        BottomSheetDialog dialog = active;
        active = null;
        requestId = null;
        query = null;
        if (map != null) map.close();
        map = null;
        dialog.setOnDismissListener(null);
        dialog.dismiss();
    }
}
