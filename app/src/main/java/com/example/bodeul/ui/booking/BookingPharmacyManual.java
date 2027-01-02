package com.example.bodeul.ui.booking;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import com.example.bodeul.R;
import java.util.function.Predicate;

/** 직접 입력은 사용자가 전달할 한 줄로만 만들며 병원 좌표를 약국 위치로 사용하지 않는다. */
final class BookingPharmacyManual implements TextWatcher {
    private final EditText postcode;
    private final EditText address;
    private final EditText name;
    private final View next;
    private final View error;

    BookingPharmacyManual(View root, Predicate<String> submit) {
        postcode = root.findViewById(R.id.visitManualPostcode);
        address = root.findViewById(R.id.visitManualAddress);
        name = root.findViewById(R.id.visitManualName);
        next = root.findViewById(R.id.visitManualNext);
        error = root.findViewById(R.id.visitManualError);
        postcode.addTextChangedListener(this);
        address.addTextChangedListener(this);
        name.addTextChangedListener(this);
        next.setOnClickListener(v -> {
            if (!valid()) return;
            String value = root.getResources().getString(R.string.visit_pharmacy_manual_value,
                    line(name), line(postcode), line(address));
            if (!submit.test(value)) {
                error.setVisibility(View.VISIBLE);
                error.post(() -> error.requestRectangleOnScreen(
                        new android.graphics.Rect(0, 0, error.getWidth(), error.getHeight())));
            }
        });
        name.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            if (next.isEnabled()) next.performClick();
            return true;
        });
    }

    private static String line(EditText field) {
        return field.getText().toString().replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").trim();
    }

    private boolean valid() {
        return line(postcode).matches("[0-9]{5}") && !line(address).isEmpty() && !line(name).isEmpty();
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
    @Override public void afterTextChanged(Editable s) {
        error.setVisibility(View.GONE);
        next.setEnabled(valid());
    }
}
