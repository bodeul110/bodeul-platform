package com.example.bodeul.ui.booking;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentActivity;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.ui.support.ClientSupportActivity;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

/** 환자·보호자 양쪽에서 제한 사유를 확인하고 고객센터로 이동할 수 있는 공통 안내. */
public final class BookingMobilityNotice extends BottomSheetDialogFragment {
    private static final String TAG = "booking_mobility_notice";

    static void show(View source) {
        Context context = source.getContext();
        while (!(context instanceof FragmentActivity) && context instanceof ContextWrapper) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof FragmentActivity activity)) return;
        FragmentManager fragments = activity.getSupportFragmentManager();
        if (!fragments.isStateSaved() && fragments.findFragmentByTag(TAG) == null) {
            new BookingMobilityNotice().show(fragments, TAG);
        }
    }

    @Override
    @NonNull
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog sheet = new BottomSheetDialog(requireContext(), getTheme());
        View root = DialogContent.inflate(requireActivity().getLayoutInflater(), R.layout.sheet_booking_guardianship);
        sheet.setContentView(root);
        if (sheet.getWindow() != null) sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ((TextView) root.findViewById(R.id.careNoticeTitle)).setText(R.string.booking_mobility_notice_title);
        ((TextView) root.findViewById(R.id.careNoticeBody)).setText(R.string.booking_mobility_notice_body);
        root.findViewById(R.id.careClose).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.careConfirm).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.careInquire).setOnClickListener(v -> {
            dismiss();
            startActivity(ClientSupportActivity.createIntent(requireContext()));
        });
        return sheet;
    }

    @Override public void onStart() {
        super.onStart();
        BookingSelectorSheet.expand((BottomSheetDialog) requireDialog());
    }
}
