package com.example.bodeul.ui.booking;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.bodeul.R;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;
import com.example.bodeul.ui.common.DialogContent;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/** 선택한 약국은 사용자에게 보이는 요청사항 한 줄이다. 진료·수령 기록으로 해석하지 않는다. */
final class BookingPharmacyBinder {
    private final AppCompatActivity host;
    private final EditText notes;
    private final View group;
    private final TextView choose;
    private final View clear;
    private final String prefix;
    private BookingHospitalSelection hospital;
    private VisitPlaceSearch search;
    private BottomSheetDialog dialog;
    private BottomSheetDialog manual;
    private String selected = "";

    BookingPharmacyBinder(AppCompatActivity host) {
        this(host, R.id.inputBookingSpecialNotes);
    }

    BookingPharmacyBinder(AppCompatActivity host, int notesId) {
        this.host = host;
        group = host.findViewById(R.id.visitPharmacyRow);
        notes = host.findViewById(notesId);
        choose = host.findViewById(R.id.visitPharmacyChoose);
        clear = host.findViewById(R.id.visitPharmacyClear);
        prefix = host.getString(R.string.visit_pharmacy_prefix) + " ";
        choose.setOnClickListener(v -> open());
        clear.setOnClickListener(v -> clearSelection());
        notes.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                if (!selected.isEmpty() && !selected.equals(lastLine(text.toString()))) selected = "";
                render();
            }
        });
    }

    void bind(BookingHospitalSelection hospital, @Nullable VisitPlaceSearch search) {
        close();
        this.hospital = hospital;
        this.search = search;
        group.setVisibility(hospital != null && hospital.isComplete() ? View.VISIBLE : View.GONE);
        render();
    }

    void close() {
        if (manual != null) manual.dismiss();
        manual = null;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    boolean hasSelection() { return !selected.isEmpty(); }

    void clearSelection() {
        if (hasSelection()) replace(null);
    }

    void restoreSelection(boolean attached) {
        selected = attached ? lastLine(notes.getText().toString()) : "";
        render();
    }

    private void render() {
        String label = selected;
        if (label.isEmpty()) choose.setText(R.string.visit_pharmacy_action);
        else choose.setText(label);
        clear.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String lastLine(String text) {
        String last = text.substring(text.lastIndexOf('\n') + 1);
        return last.startsWith(prefix) ? last.substring(prefix.length()).trim() : "";
    }

    private boolean replace(@Nullable String label) {
        String text = notes.getText().toString();
        if (hasSelection() && selected.equals(lastLine(text))) {
            text = text.substring(0, Math.max(0, text.lastIndexOf('\n')));
        }
        if (label != null) {
            text += (text.isEmpty() ? "" : "\n") + prefix + label;
            // 보호자 입력란의 길이 필터는 양끝 공백도 세므로 잘리기 전에 거절한다.
            if (text.length() > 2000) return false;
        }
        selected = label == null ? "" : label;
        notes.setText(text);
        return true;
    }

    private void manualEntry() {
        if (manual != null || !notes.isEnabled()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(host);
        manual = sheet;
        View root = DialogContent.inflate(host.getLayoutInflater(), R.layout.sheet_visit_pharmacy_manual);
        sheet.setContentView(root);
        root.findViewById(R.id.visitManualBack).setOnClickListener(v -> sheet.dismiss());
        new BookingPharmacyManual(root, label -> {
            if (manual != sheet || !notes.isEnabled() || !replace(label)) return false;
            close();
            return true;
        });
        sheet.setOnDismissListener(ignored -> {
            if (manual == sheet) manual = null;
        });
        sheet.show();
        BookingSelectorSheet.configure(sheet, 800, 12);
    }

    private void open() {
        if (dialog != null || manual != null || !notes.isEnabled() || hospital == null || !hospital.isComplete()) return;
        if (search == null || !BookingPlace.hasCenter(hospital)) {
            manualEntry();
            return;
        }
        BottomSheetDialog sheet = new BottomSheetDialog(host);
        dialog = sheet;
        View root = DialogContent.inflate(host.getLayoutInflater(), R.layout.sheet_visit_pharmacy);
        sheet.setContentView(root);
        ((TextView) root.findViewById(R.id.visitPharmacyHospital)).setText(hospital.getHospitalName());
        VisitPlacePanel.bindHospital(root, hospital, R.id.visitPharmacyHospitalAddress);
        root.findViewById(R.id.visitPharmacyBack).setOnClickListener(v -> close());
        root.findViewById(R.id.visitPharmacyManual).setOnClickListener(v -> manualEntry());
        View confirm = root.findViewById(R.id.visitPharmacyConfirm);
        VisitPlacePanel panel = new VisitPlacePanel(root, host.getSupportFragmentManager(), search, hospital,
                VisitPlaceSearch.Kind.PHARMACY, place -> {
                    confirm.setEnabled(true);
                    confirm.setOnClickListener(v -> {
                        if (dialog != sheet || !notes.isEnabled()) return;
                        if (replace(place.label())) close();
                        else {
                            TextView status = root.findViewById(R.id.visitPlaceStatus);
                            status.setText(R.string.visit_pharmacy_too_long);
                            status.setVisibility(View.VISIBLE);
                            status.post(() -> status.requestRectangleOnScreen(
                                    new android.graphics.Rect(0, 0, status.getWidth(), status.getHeight())));
                        }
                    });
                });
        sheet.setOnDismissListener(ignored -> {
            panel.clear();
            if (dialog == sheet) dialog = null;
        });
        sheet.show();
        BookingSelectorSheet.configure(sheet, 800, 12);
        panel.load(null);
    }
}
