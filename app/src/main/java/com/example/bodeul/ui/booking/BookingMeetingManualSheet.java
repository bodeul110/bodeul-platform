package com.example.bodeul.ui.booking;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.example.bodeul.R;

/** 직접 적은 만남 장소와 명시적으로 요청한 주소 검색 결과를 구분한다. */
public final class BookingMeetingManualSheet extends BookingSelectorSheet {
    static final String TAG = "bookingMeetingManual";
    static final String RESULT = "bookingMeetingManualSelection";
    private EditText input;
    private VisitPlacePanel results;
    private boolean searched;

    static BookingMeetingManualSheet create(String initial) {
        BookingMeetingManualSheet sheet = new BookingMeetingManualSheet();
        Bundle args = new Bundle();
        args.putString("meetingPlace", initial);
        sheet.setArguments(args);
        return sheet;
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle state) {
        return inflater.inflate(R.layout.sheet_booking_meeting_manual, parent, false);
    }

    @Override public void onViewCreated(@NonNull View root, @Nullable Bundle state) {
        input = root.findViewById(R.id.inputBookingMeetingManual);
        input.setText((state == null ? requireArguments() : state).getString("meetingPlace", ""));
        if (requireActivity() instanceof BookingLocationSelectorActivity host) {
            results = host.manualResults(root, place -> deliver(place.label()));
        }
        if (results != null) {
            View search = root.findViewById(R.id.visitSearchButton);
            search.setVisibility(View.VISIBLE);
            search.setOnClickListener(v -> search(root));
            input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            input.setPaddingRelative(0, input.getPaddingTop(), 0, input.getPaddingBottom());
            searched = state != null && state.getBoolean("searched");
            if (searched) {
                root.findViewById(R.id.visitPlacePanel).setVisibility(View.VISIBLE);
                TextView hint = root.findViewById(R.id.visitPlaceStatus);
                hint.setText(R.string.visit_requery);
                hint.setVisibility(View.VISIBLE);
            }
        }
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searched = false;
                if (results != null) results.clear();
                render(root);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        root.findViewById(R.id.buttonClearBookingMeetingManual).setOnClickListener(v -> input.setText(""));
        root.findViewById(R.id.buttonCloseBookingMeetingManual).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.buttonConfirmBookingMeetingManual).setOnClickListener(v -> confirm());
        input.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH && results != null) {
                search(root);
                return true;
            }
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            confirm();
            return true;
        });
        render(root);
    }

    private void search(View root) {
        String value = input.getText().toString().trim();
        if (value.isEmpty()) return;
        if (value.length() > 100) {
            input.setError(getString(R.string.visit_search_too_long));
            return;
        }
        input.clearFocus();
        androidx.core.view.WindowInsetsControllerCompat keyboard =
                androidx.core.view.ViewCompat.getWindowInsetsController(input);
        if (keyboard != null) keyboard.hide(androidx.core.view.WindowInsetsCompat.Type.ime());
        results.load(value, allowManualEntry -> {
            searched = !allowManualEntry;
            render(root);
        });
    }

    private void render(View root) {
        String value = input.getText().toString().trim();
        root.findViewById(R.id.visitSearchButton).setEnabled(!value.isEmpty());
        root.findViewById(R.id.buttonConfirmBookingMeetingManual).setVisibility(searched ? View.GONE : View.VISIBLE);
        ((TextView) root.findViewById(R.id.textBookingMeetingManualPreview)).setText(searched ? "" : value);
        root.findViewById(R.id.textBookingMeetingManualDescription).setVisibility(value.isEmpty() || searched ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.buttonConfirmBookingMeetingManual).setEnabled(!value.isEmpty());
    }

    private void confirm() {
        String value = input.getText().toString().trim();
        if (value.isEmpty() || searched) return;
        deliver(value);
    }

    private void deliver(String value) {
        if (getParentFragmentManager().isStateSaved()) return;
        Bundle result = new Bundle();
        result.putString("meetingPlace", value);
        getParentFragmentManager().setFragmentResult(RESULT, result);
        dismiss();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        state.putBoolean("searched", searched);
        if (input != null) state.putString("meetingPlace", input.getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override public void onDestroyView() {
        if (results != null) results.clear();
        results = null;
        input = null;
        super.onDestroyView();
    }
    @Override protected int preferredHeightDp() { return 650; }
}
