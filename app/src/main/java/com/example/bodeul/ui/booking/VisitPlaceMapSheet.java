package com.example.bodeul.ui.booking;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingPlace;
import com.kakao.vectormap.MapView;

/** 검색 결과 한 곳만 보여 준다. 확인창을 닫아도 선택에는 영향을 주지 않는다. */
public final class VisitPlaceMapSheet extends BookingSelectorSheet {
    private static final String TAG = "visitPlaceMap";
    private BookingHospitalMapPreviewController preview;

    static void show(FragmentManager manager, BookingPlace place) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        Bundle args = new Bundle();
        args.putString("name", place.name);
        args.putString("address", place.address);
        args.putDouble("latitude", place.latitude);
        args.putDouble("longitude", place.longitude);
        VisitPlaceMapSheet sheet = new VisitPlaceMapSheet();
        sheet.setArguments(args);
        sheet.show(manager, TAG);
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
            @Nullable Bundle state) {
        return inflater.inflate(R.layout.sheet_visit_place_map, parent, false);
    }

    @Override public void onViewCreated(@NonNull View root, @Nullable Bundle state) {
        Bundle args = requireArguments();
        String name = args.getString("name", "");
        String address = args.getString("address", "");
        ((TextView) root.findViewById(R.id.visitMapPlace)).setText(name);
        TextView subtitle = root.findViewById(R.id.visitMapAddress);
        subtitle.setText(address);
        if (address.isEmpty() || name.equals(address)) subtitle.setVisibility(View.GONE);
        root.findViewById(R.id.buttonMatchClose).setOnClickListener(v -> dismiss());
        TextView status = root.findViewById(R.id.textMatchMapState);
        status.setText(R.string.visit_map_error);
        if (getString(R.string.kakao_native_app_key).trim().isEmpty()) return;
        try {
            MapView view = new MapView(requireContext());
            FrameLayout frame = root.findViewById(R.id.frameMatchMap);
            frame.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
            preview = new BookingHospitalMapPreviewController(view, root.findViewById(R.id.layoutMatchMapPlaceholder),
                    root.findViewById(R.id.textMatchMapTitle), status);
            preview.bindVisitPlace(name, args.getDouble("latitude"), args.getDouble("longitude"));
            preview.onHostContentVisible();
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            status.setText(R.string.visit_map_error);
        }
    }

    @Override public void onResume() {
        super.onResume();
        if (preview != null) preview.onResume();
    }

    @Override public void onPause() {
        if (preview != null) preview.onPause();
        super.onPause();
    }

    @Override public void onDestroyView() {
        if (preview != null) preview.onDestroy();
        preview = null;
        super.onDestroyView();
    }

    @Override protected int preferredHeightDp() { return 745; }
}
