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
import com.example.bodeul.data.PharmacyHours;
import com.example.bodeul.data.MemberViewPreferences;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.data.StationExitLookup;
import java.util.ArrayList;
import java.util.Comparator;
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
    private StationExitLookup lookup;
    private List<BookingPlace> stations;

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

    static void bindHospital(View root, BookingHospitalSelection hospital, int subtitle) {
        HospitalThumbnail.bind(root.findViewById(R.id.visitHospitalPhoto), hospital.getHospitalName());
        String address = new MemberViewPreferences(root.getContext()).address(hospital.getHospitalName(),
                hospital.getHospitalLatitude(), hospital.getHospitalLongitude());
        ((TextView) root.findViewById(subtitle)).setText(address.isEmpty() ? hospital.getDepartmentName() : address);
    }

    public void clear() {
        generation++;
        if (lookup != null) lookup.cancel();
        lookup = null;
        stations = null;
        panel.findViewById(R.id.visitWalkNote).setVisibility(View.GONE);
        panel.findViewById(R.id.visitOpeningSource).setVisibility(View.GONE);
        panel.findViewById(R.id.visitExitActions).setVisibility(View.GONE);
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
                List<BookingPlace> candidates = new ArrayList<>(result);
                if (kind != VisitPlaceSearch.Kind.MEETING) {
                    candidates.sort(Comparator.comparingInt(p -> p.distanceMeters));
                }
                if (kind == VisitPlaceSearch.Kind.STATION) stations = candidates;
                showRows(candidates);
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

    private void showRows(List<BookingPlace> options) {
        rows.removeAllViews();
        for (BookingPlace place : options) addRow(place);
        panel.findViewById(R.id.visitWalkNote).setVisibility(options.isEmpty() ? View.GONE : View.VISIBLE);
        if (kind == VisitPlaceSearch.Kind.PHARMACY) {
            int ticket = generation;
            PharmacyHours.load(panel.getContext(), hours -> {
                if (ticket != generation) return;
                for (int i = 0; i < options.size(); i++) {
                    bindHours(rows.getChildAt(i), options.get(i), hours);
                }
            });
        }
    }

    private void bindHours(View row, BookingPlace place, PharmacyHours hours) {
        PharmacyHours.Window window = hours.at(place, System.currentTimeMillis());
        if (window == null) return;
        TextView detail = row.findViewById(R.id.visitPharmacyHours);
        String day = detail.getResources().getStringArray(R.array.visit_weekdays)[window.weekday()];
        String label = detail.getContext().getString(window.within()
                ? R.string.visit_hours_open : R.string.visit_hours_not_open);
        String schedule = detail.getContext().getString(R.string.visit_hours_schedule, label, day, window.interval());
        if (!window.holiday().isEmpty()) schedule += "\n" + detail.getContext().getString(
                R.string.visit_hours_holiday, window.holiday());
        detail.setText(schedule);
        View pick = row.findViewById(R.id.visitPlacePick);
        pick.setContentDescription(pick.getContentDescription() + ", " + schedule);
        panel.findViewById(R.id.visitOpeningSource).setVisibility(View.VISIBLE);
    }

    private void loadExits(BookingPlace station, int start) {
        if (lookup != null) lookup.cancel();
        lookup = new StationExitLookup();
        int ticket = ++generation;
        showRows(java.util.Collections.emptyList());
        status.setText(R.string.visit_search_loading);
        panel.findViewById(R.id.visitExitActions).setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        View next = panel.findViewById(R.id.visitExitNext);
        next.setVisibility(View.GONE);
        View previous = panel.findViewById(R.id.visitExitPrevious);
        previous.setVisibility(start > 1 ? View.VISIBLE : View.GONE);
        previous.setOnClickListener(v -> loadExits(station, start - StationExitLookup.PAGE));
        panel.findViewById(R.id.visitExitBack).setOnClickListener(v -> {
            generation++;
            if (lookup != null) lookup.cancel();
            lookup = null;
            panel.findViewById(R.id.visitExitActions).setVisibility(View.GONE);
            retry.setVisibility(View.GONE);
            status.setText(R.string.visit_nearby_station);
            if (stations != null) showRows(stations);
        });
        lookup.fetch(search, hospital, station, start, result -> {
            if (ticket != generation) return;
            showRows(result.exits());
            if (result.partial()) {
                status.setText(R.string.visit_exit_partial);
                retry.setVisibility(View.VISIBLE);
                retry.setOnClickListener(v -> loadExits(station, start));
            } else if (result.exits().isEmpty()) status.setText(R.string.visit_exit_empty);
            else status.setText(status.getContext().getString(R.string.visit_exit_number,
                    StationExitLookup.stationName(station.name), start, start + StationExitLookup.PAGE - 1));
            if (start + StationExitLookup.PAGE <= StationExitLookup.LAST_EXIT) {
                next.setVisibility(View.VISIBLE);
                next.setOnClickListener(v -> loadExits(station, start + StationExitLookup.PAGE));
            }
        });
    }

    private void addRow(BookingPlace place) {
        View row = LayoutInflater.from(rows.getContext()).inflate(R.layout.item_visit_place, rows, false);
        TextView name = row.findViewById(R.id.visitPlaceName);
        name.setText(place.name);
        TextView address = row.findViewById(R.id.visitPlaceAddress);
        address.setText(place.address);
        address.setVisibility(place.address.isEmpty() || place.name.equals(place.address) ? View.GONE : View.VISIBLE);
        if (kind == VisitPlaceSearch.Kind.STATION && lookup == null
                && !StationExitLookup.stationName(place.name).isEmpty()) {
            View exits = row.findViewById(R.id.visitStationExits);
            exits.setVisibility(View.VISIBLE);
            exits.setOnClickListener(v -> loadExits(place, 1));
        }
        if (kind != VisitPlaceSearch.Kind.MEETING && rows.getChildCount() == 0 && place.selectable) {
            row.findViewById(R.id.visitPlaceRecommendation).setVisibility(View.VISIBLE);
        }
        String distance = name.getContext().getString(R.string.visit_distance, place.distanceMeters);
        String walking = name.getContext().getString(R.string.visit_walking, place.walkingMinutes());
        ((TextView) row.findViewById(R.id.visitWalkingTime)).setText(walking);
        if (name.getResources().getConfiguration().screenWidthDp < 390
                || name.getResources().getConfiguration().fontScale > 1.05f || place.distanceMeters >= 1000) {
            ((LinearLayout) row.findViewById(R.id.visitDistanceGroup)).setOrientation(LinearLayout.VERTICAL);
        }
        ((TextView) row.findViewById(R.id.visitPlaceDistance)).setText(distance);
        View pick = row.findViewById(R.id.visitPlacePick);
        pick.setContentDescription(pick.getContext().getString(R.string.visit_pick, place.label(), distance + ", " + walking));
        boolean pharmacy = kind == VisitPlaceSearch.Kind.PHARMACY;
        if (pharmacy) {
            row.findViewById(R.id.visitPlaceChoice).setVisibility(View.VISIBLE);
            TextView hours = row.findViewById(R.id.visitPharmacyHours);
            hours.setVisibility(View.VISIBLE);
            hours.setText(R.string.visit_hours_unavailable);
        }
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
