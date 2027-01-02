package com.example.bodeul.ui.booking;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.fragment.app.FragmentManager;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;

import java.util.List;
import java.util.function.Consumer;

/** 병원 주변 지점과 직접 검색 결과를 표시한다. 결과를 눌러야만 장소가 선택된다. */
public final class VisitPlacePanel {
    private final View panel;
    private final TextView status;
    private final View retry;
    private final LinearLayout rows;
    private final FragmentManager manager;
    private final VisitPlaceSearch search;
    private final BookingHospitalSelection hospital;
    private final VisitPlaceSearch.Kind kind;
    private final Consumer<BookingPlace> choose;
    private int generation;

    public VisitPlacePanel(View root, FragmentManager manager, VisitPlaceSearch search, BookingHospitalSelection hospital,
            VisitPlaceSearch.Kind kind, Consumer<BookingPlace> choose) {
        panel = root.findViewById(R.id.visitPlacePanel);
        status = panel.findViewById(R.id.visitPlaceStatus);
        retry = panel.findViewById(R.id.visitPlaceRetry);
        rows = panel.findViewById(R.id.visitPlaceRows);
        this.manager = manager;
        this.search = search;
        this.hospital = hospital;
        this.kind = kind;
        this.choose = choose;
    }

    public void clear() {
        generation++;
        panel.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(null);
        rows.removeAllViews();
    }

    public void load(String query) {
        load(query, ignored -> { });
    }

    void load(String query, Consumer<Boolean> allowManualEntry) {
        allowManualEntry.accept(false);
        clear();
        int ticket = generation;
        panel.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        status.setText(kind == VisitPlaceSearch.Kind.MEETING ? R.string.visit_searching : R.string.visit_search_loading);
        search.search(hospital, kind, query, new RepositoryCallback<>() {
            @Override public void onSuccess(List<BookingPlace> result) {
                if (ticket != generation) return;
                if (result.isEmpty()) {
                    status.setText(emptyText());
                    allowManualEntry.accept(true);
                    return;
                }
                if (kind == VisitPlaceSearch.Kind.STATION) status.setText(R.string.visit_nearby_station);
                else status.setVisibility(View.GONE);
                for (BookingPlace place : result) addRow(place);
            }

            @Override public void onError(String message) {
                if (ticket != generation) return;
                status.setText(R.string.visit_search_failed);
                retry.setVisibility(View.VISIBLE);
                retry.setOnClickListener(v -> load(query, allowManualEntry));
                allowManualEntry.accept(true);
            }
        });
    }

    private int emptyText() {
        if (kind == VisitPlaceSearch.Kind.STATION) return R.string.visit_search_nearby_empty;
        if (kind == VisitPlaceSearch.Kind.PHARMACY) return R.string.visit_no_pharmacy;
        return R.string.visit_search_empty;
    }

    private void addRow(BookingPlace place) {
        View row = LayoutInflater.from(rows.getContext()).inflate(R.layout.item_visit_place, rows, false);
        TextView name = row.findViewById(R.id.visitPlaceName);
        name.setText(place.name);
        TextView address = row.findViewById(R.id.visitPlaceAddress);
        address.setText(place.address);
        address.setVisibility(place.address.isEmpty() || place.name.equals(place.address) ? View.GONE : View.VISIBLE);
        String distance = name.getContext().getString(R.string.visit_distance, place.distanceMeters);
        ((TextView) row.findViewById(R.id.visitPlaceDistance)).setText(distance);
        View pick = row.findViewById(R.id.visitPlacePick);
        pick.setContentDescription(pick.getContext().getString(R.string.visit_pick, place.label(), distance));
        boolean pharmacy = kind == VisitPlaceSearch.Kind.PHARMACY;
        if (pharmacy) row.findViewById(R.id.visitPlaceChoice).setVisibility(View.VISIBLE);
        pick.setOnClickListener(v -> {
            if (!place.selectable) {
                Toast.makeText(v.getContext(), R.string.visit_search_far, Toast.LENGTH_SHORT).show();
                return;
            }
            if (pharmacy) {
                for (int i = 0; i < rows.getChildCount(); i++) {
                    View item = rows.getChildAt(i);
                    ((CheckBox) item.findViewById(R.id.visitPlaceChoice)).setChecked(item == row);
                    item.findViewById(R.id.visitPlacePick).setSelected(item == row);
                }
            }
            choose.accept(place);
        });
        View map = row.findViewById(R.id.visitPlaceMap);
        map.setContentDescription(map.getContext().getString(R.string.final_hospital_map_description, place.name));
        map.setOnClickListener(v -> VisitPlaceMapSheet.show(manager, place));
        rows.addView(row);
    }
}
