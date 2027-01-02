package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.fragment.app.FragmentManager;
import com.example.bodeul.R;
import com.example.bodeul.data.coreapi.CoreApiVisitPlaceSearch;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.ui.booking.VisitPlacePanel;

/** 환자의 희망 약국과 매니저가 도착을 확인한 약국을 구별한다. */
final class ManagerPharmacyChoice {
    private final View root;
    private final FragmentManager fragments;
    private final Button preferred;
    private final TextView chosen;
    private VisitPlacePanel panel;
    private String sessionId = "";
    private String selected = "";
    private boolean enabled;

    ManagerPharmacyChoice(View root, FragmentManager fragments) {
        this.root = root;
        this.fragments = fragments;
        preferred = root.findViewById(R.id.guideRequestedPharmacy);
        chosen = root.findViewById(R.id.guideChosenPharmacy);
    }

    void reset() {
        if (panel != null) panel.clear();
        panel = null;
        sessionId = "";
        preferred.setText("");
        preferred.setVisibility(View.GONE);
        preferred.setOnClickListener(null);
        choose("");
    }

    void bind(ManagerDashboard dashboard, boolean busy) {
        enabled = !busy;
        preferred.setEnabled(enabled);
        if (dashboard == null || dashboard.getSession() == null || dashboard.getAppointmentRequest() == null) {
            reset();
            return;
        }
        if (sessionId.equals(dashboard.getSession().getId())) return;
        reset();
        var search = CoreApiVisitPlaceSearch.available(root.getContext());
        if (search == null) return;
        sessionId = dashboard.getSession().getId();
        var request = dashboard.getAppointmentRequest();
        var hospital = new BookingHospitalSelection(request.getHospitalName(), request.getDepartmentName(),
                request.getHospitalLatitude(), request.getHospitalLongitude());
        String label = preference(request.getSpecialNotes(), root.getContext().getString(R.string.visit_pharmacy_prefix));
        choose(dashboard.getSession().getStepNotes().get("PHARMACY_ROUTE"));
        if (!label.isEmpty()) {
            preferred.setVisibility(View.VISIBLE);
            preferred.setText(root.getContext().getString(R.string.step_records_preferred, label));
            preferred.setOnClickListener(v -> {
                if (!enabled) return;
                LinearLayout rows = root.findViewById(R.id.visitPlaceRows);
                for (int i = 0; i < rows.getChildCount(); i++) {
                    View row = rows.getChildAt(i);
                    ((CheckBox) row.findViewById(R.id.visitPlaceChoice)).setChecked(false);
                    row.findViewById(R.id.visitPlacePick).setSelected(false);
                }
                choose(label);
            });
        }
        if (BookingPlace.hasCenter(hospital)) {
            panel = new VisitPlacePanel(root, fragments, search, hospital,
                    VisitPlaceSearch.Kind.PHARMACY, place -> {
                        if (enabled) choose(place.label());
                    });
            panel.load(null);
        }
    }

    static String preference(String notes, String prefix) {
        if (notes == null) return "";
        String end = notes.substring(notes.lastIndexOf('\n') + 1).trim();
        if (!end.startsWith(prefix + " ")) return "";
        String place = end.substring(prefix.length()).trim();
        return place.length() <= 300 ? place : "";
    }

    private void choose(String name) {
        selected = name;
        chosen.setVisibility(name.isEmpty() ? View.GONE : View.VISIBLE);
        chosen.setText(name.isEmpty() ? "" : chosen.getContext().getString(R.string.step_records_arrived, name));
        preferred.setSelected(!name.isEmpty() && preferred.getText().toString().endsWith(name));
    }

    String selected(String session) { return sessionId.equals(session) ? selected : ""; }
}
