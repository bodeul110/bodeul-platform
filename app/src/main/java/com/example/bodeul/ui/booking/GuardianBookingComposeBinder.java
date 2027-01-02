package com.example.bodeul.ui.booking;

import android.view.inputmethod.InputMethodManager;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.coreapi.CoreApiVisitPlaceSearch;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.booking.GuardianBookingInboxCoordinator.Phase;
import com.example.bodeul.ui.booking.GuardianBookingInboxCoordinator.State;

final class GuardianBookingComposeBinder {
    private final View root;
    private final GuardianBookingTextFormatter formatter;
    private final BookingCareForm care;
    private final BookingPharmacyBinder pharmacy;
    private BookingHospitalSelection hospital;
    private String when = "";
    private String hospitalAt = "";
    private GuardianScheduleDialog picker;
    private BookingPatientHistoryDialog history;
    private Phase lastPhase;

    GuardianBookingComposeBinder(View root, GuardianBookingInboxActivity host) {
        this.root = root;
        formatter = new GuardianBookingTextFormatter(root.getContext());
        care = BuildConfig.CARE_DETAILS_PREVIEW && BuildConfig.MATCH_PAYMENT_PREVIEW
                ? new BookingCareForm(host) : null;
        pharmacy = new BookingPharmacyBinder(host, R.id.guardianFormNotes);
        for (int id : new int[]{R.id.carePatient, R.id.careGuardianship, R.id.careHealth}) {
            root.findViewById(id).setVisibility(View.GONE);
        }
        if (care != null) {
            text(R.id.guardianPreviewInfo).setVisibility(View.VISIBLE);
            Spinner payment = root.findViewById(R.id.guardianFormPayment);
            payment.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                    text(R.id.guardianPreviewInfo).setText(position <= 2
                            ? R.string.guardian_preview_notice : R.string.booking_care_payment_excluded);
                }
                @Override public void onNothingSelected(AdapterView<?> parent) { }
            });
        }
    }

    void bind(GuardianBookingInboxCoordinator coordinator) {
        root.findViewById(R.id.guardianPatientHistory).setOnClickListener(v -> {
            if (lastPhase != Phase.EDITING || history != null) return;
            var source = coordinator.patientHistory();
            if (source == null) return;
            var dialog = new BookingPatientHistoryDialog(root.getContext(), source, this::needsPatientReset, entry -> {
                if (lastPhase != Phase.EDITING) return;
                if (needsPatientReset(entry)) {
                    if (care != null) care.resetDelegated(true);
                    pharmacy.clearSelection();
                    text(R.id.guardianFormCondition).setText("");
                    text(R.id.guardianFormMedication).setText("");
                    text(R.id.guardianFormNotes).setText("");
                    text(R.id.guardianFormMeeting).setText("");
                    ((Spinner) root.findViewById(R.id.guardianFormMobility)).setSelection(0);
                }
                text(R.id.guardianFormCode).setText(entry.patientCode().toString());
                text(R.id.guardianFormName).setText(entry.name());
                text(R.id.guardianFormPhone).setText(entry.selectedPhone());
            });
            history = dialog;
            dialog.setOnDismissListener(ignored -> history = null);
            dialog.show();
        });
        Spinner gender = root.findViewById(R.id.guardianFormGender);
        gender.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                boolean any = BookingManagerGenderPreference.values()[position] == BookingManagerGenderPreference.ANY;
                root.findViewById(R.id.guardianFormGenderNotice).setVisibility(any ? View.GONE : View.VISIBLE);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        Spinner mobility = root.findViewById(R.id.guardianFormMobility);
        mobility.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                if (lastPhase == Phase.EDITING && BookingMobilitySupport.values()[position] == BookingMobilitySupport.WHEELCHAIR) {
                    BookingMobilityNotice.show(mobility);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.findViewById(R.id.guardianFormWhen).setOnClickListener(v -> pickDate());
        root.findViewById(R.id.guardianFormReview).setOnClickListener(v -> {
            if (BookingMobilitySupport.values()[index(R.id.guardianFormMobility)] == BookingMobilitySupport.WHEELCHAIR) {
                BookingMobilityNotice.show(v);
                return;
            }
            if (hospital == null || lastPhase != Phase.EDITING) return;
            boolean preview = care != null && payment().supportsMatchPaymentPreview();
            if (!preview && index(R.id.guardianFormGender) != BookingManagerGenderPreference.ANY.ordinal()) {
                error(R.string.guardian_preview_gender_unavailable);
                return;
            }
            if (care != null && !(care.validate(BookingStep.VISIT, preview)
                    & care.validate(BookingStep.PARTICIPANT, preview) & care.validate(BookingStep.HEALTH, preview))) {
                error(R.string.guardian_preview_invalid);
                return;
            }
            coordinator.review(input(R.id.guardianFormCode), draft());
        });
        root.findViewById(R.id.guardianFormEdit).setOnClickListener(v -> coordinator.edit());
        root.findViewById(R.id.guardianFormSend).setOnClickListener(v -> coordinator.sendDraft());
    }

    private boolean needsPatientReset(BookingPatientHistory.Entry entry) {
        return !input(R.id.guardianFormCode).equalsIgnoreCase(entry.patientCode().toString())
                && (!input(R.id.guardianFormCondition).isEmpty() || !input(R.id.guardianFormMedication).isEmpty()
                || !input(R.id.guardianFormNotes).isEmpty() || !input(R.id.guardianFormMeeting).isEmpty()
                || index(R.id.guardianFormMobility) > 0 || (care != null && care.hasInput()));
    }

    private void error(int message) {
        text(R.id.guardianComposeMessage).setText(message);
        ((ScrollView) root.findViewById(R.id.guardianComposeRoot)).smoothScrollTo(0, 0);
    }

    void render(State state) {
        boolean editing = state.phase == Phase.EDITING;
        boolean visible = editing || state.phase == Phase.CONFIRMING || state.phase == Phase.SENDING_DRAFT
                || state.phase == Phase.UNCERTAIN_DRAFT;
        ScrollView scroll = root.findViewById(R.id.guardianComposeRoot);
        scroll.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (lastPhase == Phase.EDITING && !editing) {
            if (history != null) history.dismiss();
            pharmacy.close();
            var keyboard = root.getContext().getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
            root.findViewById(R.id.guardianComposeFields).clearFocus();
        }
        if (!visible && hospital != null) clear();
        if (visible) {
            if (hospital == null) {
                if (care != null) care.resetDelegated(true);
                pharmacy.bind(state.hospital, CoreApiVisitPlaceSearch.available(root.getContext()));
            }
            hospital = state.hospital;
            text(R.id.guardianFormHospital).setText(root.getResources().getString(R.string.guardian_booking_form_hospital,
                    hospital.getHospitalName(), hospital.getDepartmentName()));
            root.findViewById(R.id.guardianComposeFields).setVisibility(editing ? View.VISIBLE : View.GONE);
            root.findViewById(R.id.guardianComposeConfirm).setVisibility(editing ? View.GONE : View.VISIBLE);
            text(R.id.guardianComposeMessage).setText(state.message == 0 ? "" : root.getResources().getString(state.message));
            text(R.id.guardianComposeSummary).setText(state.pending == null ? "" : root.getResources().getString(
                    R.string.guardian_booking_confirm_summary, state.pending.getPatientId(),
                    formatter.summary(state.pending.getDraft())));
            root.findViewById(R.id.guardianFormEdit).setVisibility(state.phase == Phase.CONFIRMING ? View.VISIBLE : View.GONE);
            text(R.id.guardianFormSend).setText(state.phase == Phase.UNCERTAIN_DRAFT
                    ? R.string.guardian_booking_retry_draft : R.string.guardian_booking_draft_send);
            root.findViewById(R.id.guardianFormSend).setEnabled(!state.busy());
            if (lastPhase != state.phase || state.message != 0) scroll.scrollTo(0, 0);
        }
        lastPhase = state.phase;
    }

    private BookingPaymentMethod payment() {
        return switch (index(R.id.guardianFormPayment)) {
            case 1 -> BookingPaymentMethod.BANK_TRANSFER;
            case 2 -> BookingPaymentMethod.CARD;
            case 3 -> BookingPaymentMethod.EASY_PAY;
            case 4 -> BookingPaymentMethod.ON_SITE;
            default -> BookingPaymentMethod.UNKNOWN;
        };
    }

    private BookingRequestDraft draft() {
        var mobility = BookingMobilitySupport.values()[index(R.id.guardianFormMobility)];
        var trip = BookingTripType.values()[index(R.id.guardianFormTrip)];
        var payment = payment();
        return BookingRequestDraft.builder().linkedParticipantName(input(R.id.guardianFormName))
                .careDetails(care != null && payment.supportsMatchPaymentPreview() ? care.details() : null)
                .linkedParticipantPhone(input(R.id.guardianFormPhone)).hospitalName(hospital.getHospitalName())
                .departmentName(hospital.getDepartmentName()).hospitalLatitude(hospital.getHospitalLatitude())
                .hospitalLongitude(hospital.getHospitalLongitude()).appointmentAt(when)
                .hospitalAppointmentAt(hospitalAt)
                .meetingPlace(input(R.id.guardianFormMeeting)).patientConditionSummary(input(R.id.guardianFormCondition))
                .medicationSummary(input(R.id.guardianFormMedication)).specialNotes(input(R.id.guardianFormNotes))
                .mobilitySupport(mobility).tripType(trip)
                .managerGenderPreference(BookingManagerGenderPreference.values()[index(R.id.guardianFormGender)])
                .paymentMethod(payment).priceSummary(new BookingPriceEstimator().estimate(trip, mobility, BookingCouponType.NONE)).build();
    }

    private void pickDate() {
        if (picker != null && picker.isShowing()) return;
        picker = new GuardianScheduleDialog(root.getContext(), when, hospitalAt, (meeting, time) -> {
            if (hospital == null || lastPhase != Phase.EDITING) return;
            when = meeting;
            hospitalAt = time;
            text(R.id.guardianFormWhen).setText(BookingCompletionDateTime.schedule(root.getContext(), when, hospitalAt));
        });
        picker.show();
    }

    private void clear() {
        if (care != null) care.resetDelegated(false);
        pharmacy.close();
        pharmacy.clearSelection();
        if (picker != null) picker.dismiss();
        picker = null;
        hospital = null;
        when = "";
        hospitalAt = "";
        for (int id : new int[]{R.id.guardianFormCode, R.id.guardianFormName, R.id.guardianFormPhone,
                R.id.guardianFormMeeting, R.id.guardianFormCondition, R.id.guardianFormMedication,
                R.id.guardianFormNotes, R.id.guardianComposeSummary, R.id.guardianFormHospital, R.id.guardianComposeMessage}) {
            text(id).setText("");
        }
        for (int id : new int[]{R.id.guardianFormMobility, R.id.guardianFormTrip, R.id.guardianFormGender, R.id.guardianFormPayment}) {
            ((Spinner) root.findViewById(id)).setSelection(0);
        }
        text(R.id.guardianFormWhen).setText(R.string.guardian_booking_form_when);
    }

    private TextView text(int id) { return root.findViewById(id); }
    private String input(int id) { return ((EditText) root.findViewById(id)).getText().toString().trim(); }
    private int index(int id) { return ((Spinner) root.findViewById(id)).getSelectedItemPosition(); }
}
