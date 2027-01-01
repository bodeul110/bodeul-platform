package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.ManagerSchedule.Action;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.booking.BookingCancelDialog;
import com.example.bodeul.ui.booking.BookingStatusCoordinator;

final class ManagerAssignmentBinder {
    private ManagerAssignmentBinder() {}

    static void bind(View root, LinearLayout actions, AppointmentRequest request, Action action,
            ManagerMatchPlaces places, ManagerMatchOverlays overlays, View.OnClickListener showNotes, View.OnClickListener chat,
            View.OnClickListener open) {
        Context context = root.getContext();
        AppointmentStatus status = request.getStatus();
        boolean canceled = status == AppointmentStatus.CANCELED;
        boolean active = (status == AppointmentStatus.MATCHED || status == AppointmentStatus.IN_PROGRESS)
                && action.allowsChat();
        TextView label = root.findViewById(R.id.assignmentStatus);
        label.setText(ManagerHomeDashboardBinder.statusLabel(status));
        int color = status == AppointmentStatus.IN_PROGRESS ? R.color.final_text_error
                : status == AppointmentStatus.COMPLETED ? R.color.final_text_primary : R.color.final_text_secondary;
        label.setTextColor(context.getColor(color));
        TextView time = root.findViewById(R.id.assignmentTime);
        if (!canceled && !TextUtils.isEmpty(request.getAppointmentAt())) {
            time.setText(context.getString(R.string.match_meeting_time,
                    ManagerMatchBinder.date(context, request.getAppointmentAt())));
        } else time.setVisibility(View.GONE);

        bindHospital(root, request, places, overlays);
        LinearLayout patient = root.findViewById(R.id.layoutMatchPatient);
        LinearLayout meeting = root.findViewById(R.id.layoutMatchMeeting);
        View notes = root.findViewById(R.id.buttonMatchNotes);
        if (active) {
            ManagerMatchBinder.patientRows(patient, request);
            ManagerMatchBinder.assignedMeeting(root, request, false);
            notes.setOnClickListener(showNotes);
        } else {
            notes.setVisibility(View.GONE);
            root.findViewById(R.id.assignmentPatientTitle).setVisibility(View.GONE);
            patient.setVisibility(View.GONE);
            TextView title = root.findViewById(R.id.assignmentMeetingTitle);
            if (canceled) {
                title.setText(R.string.assignment_canceled);
                ManagerMatchBinder.row(meeting, R.string.assignment_canceled_state,
                        context.getString(R.string.assignment_canceled_done), false);
                var cancellation = request.getCancellation();
                if (cancellation != null && cancellation.actorRole() == UserRole.PATIENT) {
                    label.setText(R.string.assignment_patient_canceled);
                    ManagerMatchBinder.row(meeting, R.string.booking_cancel_time,
                            BookingStatusCoordinator.cancellationTime(cancellation), false);
                    // 상대방의 자유 입력 내용은 표시하지 않는다.
                    ManagerMatchBinder.row(meeting, R.string.booking_cancel_reason,
                            BookingCancelDialog.reasonLabel(context, cancellation), false);
                }
            } else {
                title.setVisibility(View.GONE);
                ManagerMatchBinder.note(meeting, R.string.assignment_closed);
            }
        }
        if (canceled) {
            actions.setVisibility(View.GONE);
            return;
        }
        if (active) {
            View message = actions.findViewById(R.id.buttonAssignmentChat);
            message.setVisibility(View.VISIBLE);
            message.setOnClickListener(chat);
            ManagerMatchBinder.stackIfCompact(actions);
        }
        TextView primary = actions.findViewById(R.id.buttonAssignmentPrimary);
        primary.setVisibility(View.VISIBLE);
        primary.setText(action == Action.NONE ? R.string.assignment_journal : ManagerHomeDashboardBinder.guideLabel(action));
        primary.setOnClickListener(open);
    }

    private static void bindHospital(View root, AppointmentRequest request, ManagerMatchPlaces places,
            ManagerMatchOverlays overlays) {
        LinearLayout card = root.findViewById(R.id.assignmentHospital);
        ManagerMatchBinder.stackIfCompact(root.findViewById(R.id.assignmentHeader));
        ManagerMatchBinder.stackIfCompact(card);
        String name = request.getHospitalName();
        if (TextUtils.isEmpty(name) || name.trim().isEmpty()) {
            card.setVisibility(View.GONE);
            return;
        }
        ((TextView) card.findViewById(R.id.textMatchHospital)).setText(name);
        HospitalThumbnail.bind(card.findViewById(R.id.imageMatchHospital), name);
        TextView address = card.findViewById(R.id.textMatchTime);
        address.setText(R.string.match_map_wait);
        double lat = request.getHospitalLatitude();
        double lng = request.getHospitalLongitude();
        KakaoPlaceCoordinate booked = lat > 0 && lat <= 90 && lng > 0 && lng <= 180
                ? new KakaoPlaceCoordinate(name, lat, lng) : null;
        places.resolve(name, place -> {
            String label = ManagerMatchOverlays.addressFor(place, booked);
            if (label.isEmpty()) address.setText(R.string.match_address_missing);
            else address.setText(label);
        });
        card.findViewById(R.id.buttonMatchLocation).setOnClickListener(v -> overlays.location(name, booked));
    }
}
