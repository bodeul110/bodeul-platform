package com.example.bodeul.ui.booking;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingInstructions;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.function.Consumer;

/** 전달사항 원문은 이 창 안에서만 편집하고 화면 복원 상태에 담지 않는다. */
final class BookingInstructionsSheet {
    private final BottomSheetDialog dialog;
    private final BookingInstructions original;
    private final View close;
    private final EditText condition, medication, notes;
    private final Section medical, precautions;
    private final Consumer<BookingInstructions> submit;
    private boolean saving;

    BookingInstructionsSheet(Context context, BookingInstructions original, boolean editable,
                             Consumer<BookingInstructions> submit, Runnable closed) {
        this.original = original;
        this.submit = submit;
        dialog = new BottomSheetDialog(context);
        View root = LayoutInflater.from(dialog.getContext()).inflate(R.layout.sheet_booking_instructions, null);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(unused -> closed.run());
        close = root.findViewById(R.id.closeInstructions);
        close.setOnClickListener(v -> dialog.dismiss());
        condition = root.findViewById(R.id.inputInstructionsCondition);
        medication = root.findViewById(R.id.inputInstructionsMedication);
        notes = root.findViewById(R.id.inputInstructionsNotes);
        medical = new Section(root, R.id.editInstructionsMedical, R.id.readInstructionsMedical,
                R.id.formInstructionsMedical, R.id.applyInstructionsMedical, R.id.cancelInstructionsMedical);
        precautions = new Section(root, R.id.editInstructionsNotes, R.id.readInstructionsNotes,
                R.id.formInstructionsNotes, R.id.applyInstructionsNotes, R.id.cancelInstructionsNotes);
        String medicationText = original.medication().isEmpty() ? "" :
                context.getString(R.string.instructions_medication) + ": " + original.medication();
        medical.bind((original.condition() + "\n" + medicationText).trim(), editable);
        precautions.bind(original.notes(), editable);
    }

    void show() {
        dialog.show();
        BookingSelectorSheet.configure(dialog, 740);
    }

    void dismiss() {
        dialog.setOnDismissListener(null);
        dialog.dismiss();
    }

    private void edit(Section selected) {
        if (saving) return;
        condition.setText(original.condition());
        medication.setText(original.medication());
        notes.setText(original.notes());
        for (EditText field : new EditText[]{condition, medication, notes}) field.setError(null);
        medical.edit(selected == medical, selected == null);
        precautions.edit(selected == precautions, selected == null);
        dialog.setCancelable(selected == null);
        dialog.getBehavior().setDraggable(selected == null);
        if (selected == null) {
            if (dialog.getWindow() != null) WindowCompat.getInsetsController(dialog.getWindow(), close)
                    .hide(WindowInsetsCompat.Type.ime());
            return;
        }
        EditText field = selected == medical ? condition : notes;
        field.requestFocus();
        field.setSelection(field.length());
        field.post(() -> {
            if (dialog.isShowing() && field.hasFocus() && dialog.getWindow() != null) {
                WindowCompat.getInsetsController(dialog.getWindow(), field).show(WindowInsetsCompat.Type.ime());
            }
        });
    }

    private void save(Section section) {
        if (saving || section.form.getVisibility() != View.VISIBLE) return;
        BookingInstructions change = new BookingInstructions(original.version(), condition.getText().toString(),
                medication.getText().toString(), notes.getText().toString());
        if (!valid(condition, change.condition()) || !valid(medication, change.medication())
                || !valid(notes, change.notes())) return;
        if (change.equals(original)) {
            edit(null);
            return;
        }
        saving = true;
        close.setEnabled(false);
        section.cancel.setEnabled(false);
        section.apply.setEnabled(false);
        section.apply.setText(R.string.instructions_saving);
        condition.setEnabled(false);
        medication.setEnabled(false);
        notes.setEnabled(false);
        submit.accept(change);
    }

    private boolean valid(EditText input, String value) {
        if (input == condition && value.isEmpty()) {
            input.setError(input.getContext().getString(R.string.instructions_required));
        } else if (value.length() > BookingInstructions.MAX_LENGTH) {
            input.setError(input.getContext().getString(R.string.instructions_length, BookingInstructions.MAX_LENGTH));
        } else {
            return true;
        }
        input.requestFocus();
        return false;
    }

    private final class Section {
        final View pencil, form, cancel;
        final TextView body, apply;

        Section(View root, int pencilId, int bodyId, int formId, int applyId, int cancelId) {
            pencil = root.findViewById(pencilId);
            body = root.findViewById(bodyId);
            form = root.findViewById(formId);
            apply = root.findViewById(applyId);
            cancel = root.findViewById(cancelId);
        }

        void bind(String value, boolean editable) {
            if (value.isEmpty()) body.setText(R.string.final_booking_status_note_empty);
            else body.setText(value);
            if (!editable) return;
            pencil.setVisibility(View.VISIBLE);
            pencil.setOnClickListener(v -> BookingInstructionsSheet.this.edit(this));
            cancel.setOnClickListener(v -> BookingInstructionsSheet.this.edit(null));
            apply.setOnClickListener(v -> save(this));
        }

        void edit(boolean editing, boolean canEdit) {
            pencil.setVisibility(canEdit ? View.VISIBLE : View.INVISIBLE);
            form.setVisibility(editing ? View.VISIBLE : View.GONE);
            body.setVisibility(editing ? View.GONE : View.VISIBLE);
        }
    }
}
