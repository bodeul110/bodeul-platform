package com.example.bodeul.ui.auth;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentManager;
import com.example.bodeul.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

public final class RegistrationTypeSheet extends BottomSheetDialogFragment {
    static final String RESULT = "registrationType";
    static final String MANAGER = "manager";

    @Override public int getTheme() { return R.style.FinalDocumentSheetTheme; }

    static void open(FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(RESULT) == null) {
            new RegistrationTypeSheet().showNow(manager, RESULT);
        }
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                                       @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.sheet_registration_type, parent, false);
        ViewCompat.setAccessibilityHeading(root.findViewById(R.id.entryTypeTitle), true);
        root.findViewById(R.id.buttonRegistrationClose).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.cardPatientType).setOnClickListener(v -> select(false));
        root.findViewById(R.id.cardManagerType).setOnClickListener(v -> select(true));
        return root;
    }

    @Override public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) requireDialog();
        dialog.getBehavior().setShouldRemoveExpandedCorners(false);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private void select(boolean manager) {
        if (isStateSaved() || isRemoving()) return;
        Bundle result = new Bundle();
        result.putBoolean(MANAGER, manager);
        getParentFragmentManager().setFragmentResult(RESULT, result);
        dismiss();
    }
}
