package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.activity.ComponentDialog;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentRequest;

final class ManagerGuideArrivalDialog {
    private ManagerGuideArrivalDialog() {}

    static ComponentDialog show(Activity owner, AppointmentRequest request, Runnable confirm) {
        ComponentDialog dialog = new ComponentDialog(owner);
        dialog.setContentView(R.layout.dialog_guide_hospital_arrival);
        TextView message = dialog.findViewById(R.id.guideArrivalDestination);
        String destination = request.getDepartmentName();
        if (ManagerGuideVideoGuidancePolicy.matchesRoute(request.getHospitalName(), destination)) {
            destination = owner.getString(R.string.guide_route_snuh_department, destination.trim());
        }
        message.setText(destination == null || destination.trim().isEmpty()
                ? owner.getString(R.string.final_guide_hospital_title)
                : owner.getString(R.string.guide_route_destination_confirm, destination));
        dialog.findViewById(R.id.guideArrivalCancel).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.guideArrivalConfirm).setOnClickListener(v -> {
            v.setEnabled(false);
            dialog.dismiss();
            confirm.run();
        });
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            var metrics = owner.getResources().getDisplayMetrics();
            int width = Math.min(Math.round(314 * metrics.density),
                    owner.getWindow().getDecorView().getWidth() - Math.round(30 * metrics.density));
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(width > 0 ? width : ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }
}
