package com.example.bodeul.ui.booking;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.BookingVisitDraft;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingCareDetails;
import com.example.bodeul.domain.model.BookingCouponType;
import com.example.bodeul.domain.model.BookingManagerGenderPreference;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingMeetingLocationSelection;
import com.example.bodeul.domain.model.BookingMobilitySupport;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.BookingPriceSummary;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.BookingTripType;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.util.UserProfileSanitizer;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.LinkedHashMap;

/**
 * 예약 신청 폼 입력과 비용 요약 바인딩을 담당한다.
 */
public final class BookingFormBinder {
    public interface OnHospitalSelectionChangedListener {
        void onHospitalSelectionChanged(BookingHospitalSelection selection, boolean centerChanged);
    }

    private final Context context;
    private final boolean matchPreview;
    private final View genderNotice;
    private final View guideNotice;
    @Nullable private AppointmentRequest editing;
    @Nullable private final BookingCareForm care;
    private final BookingPresentationFormatter formatter;
    private final BookingPriceEstimator priceEstimator;
    private final BookingAppointmentSelector appointmentSelector;
    private final TextView textFormTitle;
    private final TextView textFormBadge;
    private final TextView textFormHelper;
    private final TextView textLinkedSection;
    private final TextView textLinkedHelper;
    private final TextView textEstimateBase;
    private final TextView textEstimateOption;
    private final TextView textEstimateDiscount;
    private final TextView textEstimateFinal;
    private final TextView textPaymentHelper;
    private final TextView textHealthProfileSummary;
    private final TextView textHealthProfileError;
    private final TextView textHospitalSelectionError;
    private final TextInputLayout layoutHealthSummary;
    private final TextInputLayout layoutMedicationSummary;
    private final TextInputLayout layoutLinkedName;
    private final TextInputLayout layoutLinkedPhone;
    private final TextInputLayout layoutLinkedEmail;
    private final TextInputLayout layoutHospitalName;
    private final TextInputLayout layoutDepartmentName;
    private final TextInputLayout layoutMeetingPlace;
    private final TextInputLayout layoutSpecialNotes;
    private final TextInputEditText inputHealthSummary;
    private final TextInputEditText inputMedicationSummary;
    private final TextInputEditText inputLinkedName;
    private final TextInputEditText inputLinkedPhone;
    private final TextInputEditText inputLinkedEmail;
    private final TextInputEditText inputHospitalName;
    private final TextInputEditText inputDepartmentName;
    private final TextInputEditText inputMeetingPlace;
    private final TextInputEditText inputSpecialNotes;
    private final MaterialButton buttonSelectHospital;
    private final MaterialButton buttonSelectMeetingPlace;
    private final MaterialButton buttonSubmitBooking;
    private final MaterialButton buttonCancelBookingEdit;
    private final MaterialButton buttonHealthProfile;
    private final MaterialButton buttonPaymentBankTransfer;
    private final BookingOptionGroupBinder<BookingMobilitySupport> mobilityGroupBinder;
    private final BookingOptionGroupBinder<BookingTripType> tripTypeGroupBinder;
    private final BookingOptionGroupBinder<BookingManagerGenderPreference> managerGenderGroupBinder;
    private BookingOptionGroupBinder<BookingPaymentMethod> paymentMethodGroupBinder;
    private BookingOptionGroupBinder<BookingCouponType> couponTypeGroupBinder;

    private String selectedMeetingPointId = "";
    private double selectedHospitalLatitude = 0.0;
    private double selectedHospitalLongitude = 0.0;
    private boolean loading;
    private boolean bankTransferTermsLocked;
    private boolean previewMethodLocked;
    private BookingPriceSummary lockedPaymentPriceSummary;
    @Nullable
    private OnHospitalSelectionChangedListener hospitalSelectionChangedListener;

    public BookingFormBinder(
            BookingActivity context,
            boolean matchPreview,
            @Nullable BookingCareForm care,
            BookingPresentationFormatter formatter,
            BookingPriceEstimator priceEstimator,
            BookingAppointmentSelector appointmentSelector,
            TextView textFormTitle,
            TextView textFormBadge,
            TextView textFormHelper,
            TextView textLinkedSection,
            TextView textLinkedHelper,
            TextView textEstimateBase,
            TextView textEstimateOption,
            TextView textEstimateDiscount,
            TextView textEstimateFinal,
            TextView textPaymentHelper,
            TextView textHealthProfileSummary,
            TextView textHealthProfileError,
            TextView textHospitalSelectionError,
            TextInputLayout layoutHealthSummary,
            TextInputLayout layoutMedicationSummary,
            TextInputLayout layoutLinkedName,
            TextInputLayout layoutLinkedPhone,
            TextInputLayout layoutLinkedEmail,
            TextInputLayout layoutHospitalName,
            TextInputLayout layoutDepartmentName,
            TextInputLayout layoutMeetingPlace,
            TextInputLayout layoutSpecialNotes,
            TextInputEditText inputHealthSummary,
            TextInputEditText inputMedicationSummary,
            TextInputEditText inputLinkedName,
            TextInputEditText inputLinkedPhone,
            TextInputEditText inputLinkedEmail,
            TextInputEditText inputHospitalName,
            TextInputEditText inputDepartmentName,
            TextInputEditText inputMeetingPlace,
            TextInputEditText inputSpecialNotes,
            MaterialButton buttonSelectHospital,
            MaterialButton buttonSelectMeetingPlace,
            MaterialButton buttonSubmitBooking,
            MaterialButton buttonCancelBookingEdit,
            MaterialButton buttonHealthProfile,
            MaterialButton buttonMobilityIndependent,
            MaterialButton buttonMobilityWalkingAid,
            MaterialButton buttonMobilityWheelchair,
            MaterialButton buttonTripOneWay,
            MaterialButton buttonTripRoundTrip,
            MaterialButton buttonManagerGenderAny,
            MaterialButton buttonManagerGenderFemale,
            MaterialButton buttonManagerGenderMale,
            MaterialButton buttonPaymentBankTransfer,
            MaterialButton buttonPaymentCard,
            MaterialButton buttonPaymentEasyPay,
            MaterialButton buttonPaymentOnSite,
            MaterialButton buttonCouponNone,
            MaterialButton buttonCouponFirstVisit,
            MaterialButton buttonCouponFamily
    ) {
        this.context = context;
        this.matchPreview = matchPreview;
        this.genderNotice = context.findViewById(R.id.bookingMatchGenderNotice);
        this.guideNotice = context.findViewById(R.id.bookingMatchGuideNotice);
        this.care = care;
        this.formatter = formatter;
        this.priceEstimator = priceEstimator;
        this.appointmentSelector = appointmentSelector;
        this.textFormTitle = textFormTitle;
        this.textFormBadge = textFormBadge;
        this.textFormHelper = textFormHelper;
        this.textLinkedSection = textLinkedSection;
        this.textLinkedHelper = textLinkedHelper;
        this.textEstimateBase = textEstimateBase;
        this.textEstimateOption = textEstimateOption;
        this.textEstimateDiscount = textEstimateDiscount;
        this.textEstimateFinal = textEstimateFinal;
        this.textPaymentHelper = textPaymentHelper;
        this.textHealthProfileSummary = textHealthProfileSummary;
        this.textHealthProfileError = textHealthProfileError;
        this.textHospitalSelectionError = textHospitalSelectionError;
        this.layoutHealthSummary = layoutHealthSummary;
        this.layoutMedicationSummary = layoutMedicationSummary;
        this.layoutLinkedName = layoutLinkedName;
        this.layoutLinkedPhone = layoutLinkedPhone;
        this.layoutLinkedEmail = layoutLinkedEmail;
        this.layoutHospitalName = layoutHospitalName;
        this.layoutDepartmentName = layoutDepartmentName;
        this.layoutMeetingPlace = layoutMeetingPlace;
        this.layoutSpecialNotes = layoutSpecialNotes;
        this.inputHealthSummary = inputHealthSummary;
        this.inputMedicationSummary = inputMedicationSummary;
        this.inputLinkedName = inputLinkedName;
        this.inputLinkedPhone = inputLinkedPhone;
        this.inputLinkedEmail = inputLinkedEmail;
        this.inputHospitalName = inputHospitalName;
        this.inputDepartmentName = inputDepartmentName;
        this.inputMeetingPlace = inputMeetingPlace;
        this.inputSpecialNotes = inputSpecialNotes;
        this.buttonSelectHospital = buttonSelectHospital;
        this.buttonSelectMeetingPlace = buttonSelectMeetingPlace;
        this.buttonSubmitBooking = buttonSubmitBooking;
        this.buttonCancelBookingEdit = buttonCancelBookingEdit;
        this.buttonHealthProfile = buttonHealthProfile;
        this.buttonPaymentBankTransfer = buttonPaymentBankTransfer;

        mobilityGroupBinder = new BookingOptionGroupBinder<>(
                context,
                buildMobilityButtons(buttonMobilityIndependent, buttonMobilityWalkingAid, buttonMobilityWheelchair),
                BookingMobilitySupport.INDEPENDENT
        );
        tripTypeGroupBinder = new BookingOptionGroupBinder<>(
                context,
                buildTripTypeButtons(buttonTripOneWay, buttonTripRoundTrip),
                BookingTripType.ONE_WAY
        );
        managerGenderGroupBinder = new BookingOptionGroupBinder<>(
                context,
                buildManagerButtons(buttonManagerGenderAny, buttonManagerGenderFemale, buttonManagerGenderMale),
                BookingManagerGenderPreference.ANY
        );
        paymentMethodGroupBinder = new BookingOptionGroupBinder<>(
                context,
                buildPaymentButtons(
                        buttonPaymentBankTransfer,
                        buttonPaymentCard,
                        buttonPaymentEasyPay,
                        buttonPaymentOnSite
                ),
                BookingPaymentSelectionPolicy.defaultCreateMethod()
        );
        couponTypeGroupBinder = new BookingOptionGroupBinder<>(
                context,
                buildCouponButtons(buttonCouponNone, buttonCouponFirstVisit, buttonCouponFamily),
                BookingCouponType.NONE
        );

        mobilityGroupBinder.useFinalBookingStyle();
        tripTypeGroupBinder.useFinalBookingStyle();
        managerGenderGroupBinder.useFinalBookingStyle();
        paymentMethodGroupBinder.useFinalBookingStyle();
        // 계정 확인 전 Android의 자동 뷰 복원으로 건강·연락처가 나타나지 않게 한다.
        for (TextInputEditText input : editableFields()) input.setSaveEnabled(false);

        Runnable refreshEstimateAction = this::refreshEstimate;
        mobilityGroupBinder.setSelectionChangedListener(refreshEstimateAction);
        buttonMobilityWheelchair.setOnClickListener(view -> {
            mobilityGroupBinder.setSelection(BookingMobilitySupport.WHEELCHAIR);
            if (!supportsMobility()) BookingMobilityNotice.show(view);
        });
        tripTypeGroupBinder.setSelectionChangedListener(refreshEstimateAction);
        managerGenderGroupBinder.setSelectionChangedListener(refreshEstimateAction);
        paymentMethodGroupBinder.setSelectionChangedListener(refreshEstimateAction);
        couponTypeGroupBinder.setSelectionChangedListener(refreshEstimateAction);
        bindBankTransferVisibilityForCreate();
        refreshEstimate();
    }

    public void bindCreateMode(User currentUser) {
        bindCreateMode(currentUser, false);
    }

    void bindCreateMode(User currentUser, boolean resume) {
        editing = null;
        if (care != null) care.bind(currentUser, resume);
        bankTransferTermsLocked = false;
        previewMethodLocked = false;
        lockedPaymentPriceSummary = null;
        bindBankTransferVisibilityForCreate();
        refreshPaymentTermControlState();
        bindLinkedParticipantSection(currentUser);
        textFormTitle.setText(R.string.booking_form_section);
        textFormBadge.setText(R.string.booking_form_badge);
        textFormHelper.setText(R.string.booking_form_helper);
        buttonSubmitBooking.setText(R.string.final_booking_submit);
        buttonCancelBookingEdit.setVisibility(View.GONE);
        clearFormFields();
    }

    public void bindEditMode(User currentUser, AppointmentRequest request) {
        editing = request;
        if (care != null) care.bind(null, false);
        BookingPaymentMethod paymentMethod = BookingPaymentMethod.fromValue(request.getPaymentMethodCode());
        previewMethodLocked = BookingPaymentStatus.fromValue(request.getPaymentStatusCode()).isPreview();
        bankTransferTermsLocked = BookingPaymentSelectionPolicy.arePaymentTermsLockedForEdit(paymentMethod);
        // 요금 정책이 바뀌어도 일정·전달 내용 수정으로 기존 금액을 재계산하지 않는다.
        lockedPaymentPriceSummary = new BookingPriceSummary(
                request.getBasePrice(),
                request.getOptionSurchargePrice(),
                request.getCouponDiscountPrice(),
                request.getFinalPrice()
        );
        buttonPaymentBankTransfer.setVisibility(
                BookingPaymentSelectionPolicy.isBankTransferVisibleForEdit(paymentMethod)
                        ? View.VISIBLE
                        : View.GONE
        );
        bindLinkedParticipantSection(currentUser);
        textFormTitle.setText(R.string.booking_form_edit_section);
        textFormBadge.setText(R.string.booking_form_edit_badge);
        textFormHelper.setText(context.getString(
                R.string.booking_form_edit_helper,
                request.getHospitalName(),
                request.getDepartmentName()
        ));
        buttonSubmitBooking.setText(R.string.final_booking_update);
        buttonCancelBookingEdit.setVisibility(View.VISIBLE);

        inputHealthSummary.setText(request.getPatientConditionSummary());
        inputMedicationSummary.setText(request.getMedicationSummary());
        inputLinkedName.setText(resolveLinkedName(currentUser, request));
        inputLinkedPhone.setText(resolveLinkedPhone(currentUser, request));
        inputLinkedEmail.setText(resolveLinkedEmail(currentUser, request));
        applyHospitalSelection(
                new BookingHospitalSelection(
                        request.getHospitalName(),
                        request.getDepartmentName(),
                        request.getHospitalLatitude(),
                        request.getHospitalLongitude()
                ),
                false
        );
        applyMeetingLocationSelection(new BookingMeetingLocationSelection("", request.getMeetingPlace()));
        inputSpecialNotes.setText(request.getSpecialNotes());
        appointmentSelector.bindExisting(request.getAppointmentAt(), request.getHospitalAppointmentAt());

        mobilityGroupBinder.setSelection(BookingMobilitySupport.fromValue(request.getMobilitySupportCode()));
        tripTypeGroupBinder.setSelection(BookingTripType.fromValue(request.getTripTypeCode()));
        managerGenderGroupBinder.setSelection(BookingManagerGenderPreference.fromValue(
                request.getManagerGenderPreferenceCode()
        ));
        paymentMethodGroupBinder.setSelection(paymentMethod);
        couponTypeGroupBinder.setSelection(BookingCouponType.fromValue(request.getCouponCode()));
        refreshPaymentTermControlState();
        refreshEstimate();
        refreshHealthProfileSummary();
        clearErrors();
    }

    public BookingRequestDraft buildDraft() {
        clearErrors();

        String healthSummary = valueOf(inputHealthSummary);
        String linkedName = valueOf(inputLinkedName);
        String linkedPhone = valueOf(inputLinkedPhone);
        String linkedEmail = valueOf(inputLinkedEmail);
        BookingHospitalSelection hospitalSelection = getHospitalSelection();
        String hospitalName = hospitalSelection.getHospitalName();
        String departmentName = hospitalSelection.getDepartmentName();
        String meetingPlace = valueOf(inputMeetingPlace);

        boolean isValid = true;
        isValid &= validateHealthProfile(healthSummary);
        if (!withoutGuardian()) {
            isValid &= validateRequired(layoutLinkedName, linkedName);
            isValid &= validateRequired(layoutLinkedPhone, linkedPhone);
            isValid &= validateLinkedPhone(linkedPhone);
            isValid &= validateLinkedEmail(linkedEmail);
        }
        boolean hospitalNameValid = validateRequired(layoutHospitalName, hospitalName);
        boolean departmentNameValid = validateRequired(layoutDepartmentName, departmentName);
        boolean hospitalValid = hospitalNameValid && departmentNameValid;
        textHospitalSelectionError.setVisibility(hospitalValid ? View.GONE : View.VISIBLE);
        isValid &= hospitalValid;
        isValid &= appointmentSelector.validateRequiredAndFormat();
        isValid &= validateRequired(layoutMeetingPlace, meetingPlace);
        isValid &= validatePaymentMethod();
        BookingCareDetails details = null;
        if (care != null && care.active()) {
            boolean matching = paymentMethodGroupBinder.getSelection().supportsMatchPaymentPreview();
            for (BookingStep step : BookingStep.values()) isValid &= care.validate(step, matching);
            if (matching) {
                details = care.details();
                isValid &= details.valid();
            }
        }

        if (!isValid) {
            return null;
        }

        BookingPriceSummary priceSummary = resolvePriceSummary();

        return BookingRequestDraft.builder()
                .careDetails(details)
                .patientConditionSummary(healthSummary)
                .medicationSummary(valueOf(inputMedicationSummary))
                .linkedParticipantName(linkedName)
                .linkedParticipantPhone(linkedPhone)
                .linkedParticipantEmail(linkedEmail)
                .hospitalName(hospitalName)
                .departmentName(departmentName)
                .hospitalLatitude(selectedHospitalLatitude)
                .hospitalLongitude(selectedHospitalLongitude)
                .appointmentAt(appointmentSelector.getAppointmentAt())
                .hospitalAppointmentAt(appointmentSelector.getHospitalAppointmentAt())
                .meetingPlace(meetingPlace)
                .specialNotes(valueOf(inputSpecialNotes))
                .mobilitySupport(mobilityGroupBinder.getSelection())
                .tripType(tripTypeGroupBinder.getSelection())
                .managerGenderPreference(managerGenderGroupBinder.getSelection())
                .paymentMethod(paymentMethodGroupBinder.getSelection())
                .couponType(couponTypeGroupBinder.getSelection())
                .priceSummary(priceSummary)
                .build();
    }

    public boolean validateStep(BookingStep step) {
        clearErrors();
        boolean careValid = care == null || care.validate(step,
                paymentMethodGroupBinder.getSelection().supportsMatchPaymentPreview());
        switch (step) {
            case PARTICIPANT:
                if (withoutGuardian()) return careValid;
                boolean name = validateRequired(layoutLinkedName, valueOf(inputLinkedName));
                boolean phone = validateLinkedPhone(valueOf(inputLinkedPhone));
                boolean email = validateLinkedEmail(valueOf(inputLinkedEmail));
                return name && phone && email && careValid;
            case VISIT:
                boolean hospital = getHospitalSelection().isComplete();
                textHospitalSelectionError.setVisibility(hospital ? View.GONE : View.VISIBLE);
                boolean appointment = appointmentSelector.validateRequiredAndFormat();
                boolean meeting = validateRequired(layoutMeetingPlace, valueOf(inputMeetingPlace));
                return hospital && appointment && meeting && careValid;
            case HEALTH:
                return validateHealthProfile(valueOf(inputHealthSummary)) && careValid;
            case PAYMENT:
                return validatePaymentMethod();
            default:
                return false;
        }
    }

    @Nullable BookingVisitDraft visitDraft(User user) {
        BookingHospitalSelection hospital = getHospitalSelection();
        String meetingAt = appointmentSelector.getAppointmentAt();
        String hospitalAt = appointmentSelector.getHospitalAppointmentAt();
        if (!hospital.isComplete() && !BookingAppointmentDateTime.isValidPair(meetingAt, hospitalAt)) return null;
        return new BookingVisitDraft(user.getId(), hospital, getMeetingLocationSelection(), meetingAt, hospitalAt);
    }

    void restoreVisit(BookingVisitDraft draft) {
        if (draft.hospital.isComplete()) {
            applyHospitalSelection(draft.hospital, false);
            applyMeetingLocationSelection(draft.meeting);
        }
        if (BookingAppointmentDateTime.isValidPair(draft.meetingAt, draft.hospitalAt)) {
            applyAppointmentAt(draft.meetingAt, draft.hospitalAt);
        }
    }

    /** 미완성 입력도 검증 없이 보관하되 계정 확인 후에만 호출자가 복원한다. */
    public Bundle saveInputState() {
        Bundle state = new Bundle();
        for (TextInputEditText input : editableFields()) {
            state.putString(Integer.toString(input.getId()), input.getText() == null ? "" : input.getText().toString());
        }
        state.putString("appointment", appointmentSelector.getAppointmentAt());
        state.putString("hospitalAt", appointmentSelector.getHospitalAppointmentAt());
        state.putDouble("latitude", selectedHospitalLatitude);
        state.putDouble("longitude", selectedHospitalLongitude);
        state.putString("point", selectedMeetingPointId);
        state.putString("mobility", mobilityGroupBinder.getSelection().name());
        state.putString("trip", tripTypeGroupBinder.getSelection().name());
        state.putString("gender", managerGenderGroupBinder.getSelection().name());
        state.putString("payment", paymentMethodGroupBinder.getSelection().name());
        return state;
    }

    public void restoreInputState(Bundle state) {
        for (TextInputEditText input : editableFields()) {
            input.setText(state.getString(Integer.toString(input.getId()), ""));
        }
        selectedHospitalLatitude = state.getDouble("latitude");
        selectedHospitalLongitude = state.getDouble("longitude");
        selectedMeetingPointId = state.getString("point", "");
        appointmentSelector.setAppointmentAt(state.getString("appointment", ""), state.getString("hospitalAt", ""));
        managerGenderGroupBinder.setSelection(BookingManagerGenderPreference.fromValue(state.getString("gender")));
        // 갱신된 서버 예약의 잠금 조건·금액·쿠폰은 화면 스냅샷으로 덮어쓰지 않는다.
        if (!bankTransferTermsLocked) {
            mobilityGroupBinder.setSelection(BookingMobilitySupport.fromValue(state.getString("mobility")));
            tripTypeGroupBinder.setSelection(BookingTripType.fromValue(state.getString("trip")));
            if (!previewMethodLocked) {
                paymentMethodGroupBinder.setSelection(BookingPaymentMethod.fromValue(state.getString("payment")));
            }
        }
        dispatchHospitalSelectionChanged(false);
        refreshHealthProfileSummary();
        refreshEstimate();
        clearErrors();
    }

    private TextInputEditText[] editableFields() {
        return new TextInputEditText[]{inputHealthSummary, inputMedicationSummary, inputLinkedName,
                inputLinkedPhone, inputLinkedEmail, inputHospitalName, inputDepartmentName,
                inputMeetingPlace, inputSpecialNotes};
    }

    public void setOnHospitalSelectorClickListener(View.OnClickListener listener) {
        buttonSelectHospital.setOnClickListener(listener);
    }

    public void setOnHealthProfileSelectorClickListener(View.OnClickListener listener) {
        buttonHealthProfile.setOnClickListener(listener);
    }

    public void setOnMeetingPlaceSelectorClickListener(View.OnClickListener listener) {
        buttonSelectMeetingPlace.setOnClickListener(listener);
    }

    public void setOnHospitalSelectionChangedListener(
            @Nullable OnHospitalSelectionChangedListener listener
    ) {
        hospitalSelectionChangedListener = listener;
        dispatchHospitalSelectionChanged(false);
    }

    public BookingHospitalSelection getHospitalSelection() {
        return new BookingHospitalSelection(
                valueOf(inputHospitalName),
                valueOf(inputDepartmentName),
                selectedHospitalLatitude,
                selectedHospitalLongitude
        );
    }

    public void applyHospitalSelection(BookingHospitalSelection selection) {
        applyHospitalSelection(selection, true);
    }

    public void applyAppointmentAt(String appointmentAt, String hospitalAt) {
        appointmentSelector.setAppointmentAt(appointmentAt, hospitalAt);
    }

    public BookingHealthProfileSelection getHealthProfileSelection() {
        return new BookingHealthProfileSelection(
                valueOf(inputHealthSummary),
                valueOf(inputMedicationSummary),
                valueOf(inputSpecialNotes),
                mobilityGroupBinder.getSelection()
        );
    }

    public void applyHealthProfileSelection(BookingHealthProfileSelection selection) {
        if (selection == null) {
            return;
        }
        inputHealthSummary.setText(selection.getPatientConditionSummary());
        inputMedicationSummary.setText(selection.getMedicationSummary());
        inputSpecialNotes.setText(selection.getSpecialNotes());
        mobilityGroupBinder.setSelection(selection.getMobilitySupport());
        layoutHealthSummary.setError(null);
        textHealthProfileError.setVisibility(View.GONE);
        refreshHealthProfileSummary();
        refreshEstimate();
    }

    public BookingMeetingLocationSelection getMeetingLocationSelection() {
        return new BookingMeetingLocationSelection(
                selectedMeetingPointId,
                valueOf(inputMeetingPlace)
        );
    }

    public void applyMeetingLocationSelection(BookingMeetingLocationSelection selection) {
        selectedMeetingPointId = selection.getPointId();
        inputMeetingPlace.setText(selection.getMeetingPlace());
        layoutMeetingPlace.setError(null);
    }

    public void setLoading(boolean loading) {
        if (care != null) care.setLoading(loading);
        this.loading = loading;
        appointmentSelector.setEnabled(!loading);
        inputHealthSummary.setEnabled(!loading);
        inputMedicationSummary.setEnabled(!loading);
        inputLinkedName.setEnabled(!loading);
        inputLinkedPhone.setEnabled(!loading);
        inputLinkedEmail.setEnabled(!loading);
        inputMeetingPlace.setEnabled(!loading);
        inputSpecialNotes.setEnabled(!loading);
        buttonHealthProfile.setEnabled(!loading);
        buttonSelectHospital.setEnabled(!loading);
        buttonSelectMeetingPlace.setEnabled(!loading);
        refreshPaymentTermControlState();
        managerGenderGroupBinder.setEnabled(!loading);
        buttonSubmitBooking.setEnabled(!loading);
        buttonCancelBookingEdit.setEnabled(!loading);
    }

    private boolean withoutGuardian() {
        return (previewMethodLocked || (care != null && care.active()
                && paymentMethodGroupBinder.getSelection().supportsMatchPaymentPreview()))
                && valueOf(inputLinkedName).isEmpty() && valueOf(inputLinkedPhone).isEmpty()
                && valueOf(inputLinkedEmail).isEmpty();
    }

    private void bindLinkedParticipantSection(User user) {
        String counterpartRole = formatter.toCounterpartRoleLabel(user.getRole());
        textLinkedSection.setText(context.getString(R.string.booking_linked_section_format, counterpartRole));
        textLinkedHelper.setText(context.getString(R.string.booking_linked_helper_format, counterpartRole));
        if (previewMethodLocked || (care != null && care.active())) {
            textLinkedSection.setText(R.string.booking_guardian_optional);
            textLinkedHelper.setText(R.string.booking_guardian_optional_detail);
        }
        layoutLinkedName.setHint(context.getString(R.string.booking_linked_name_hint_format, counterpartRole));
        layoutLinkedPhone.setHint(context.getString(R.string.booking_linked_phone_hint_format, counterpartRole));
        layoutLinkedEmail.setHint(context.getString(R.string.booking_linked_email_hint_format, counterpartRole));
        inputLinkedName.setHint(context.getString(R.string.booking_linked_name_hint_format, counterpartRole));
        inputLinkedPhone.setHint(context.getString(R.string.booking_linked_phone_hint_format, counterpartRole));
        inputLinkedEmail.setHint(context.getString(R.string.booking_linked_email_hint_format, counterpartRole));
    }

    private void refreshEstimate() {
        BookingPriceSummary summary = resolvePriceSummary();

        textEstimateBase.setText(context.getString(
                R.string.booking_price_base_line,
                formatter.formatPrice(summary.getBasePrice())
        ));
        textEstimateOption.setText(lockedPaymentPriceSummary != null
                ? context.getString(R.string.booking_price_saved_option_line,
                        formatter.formatPrice(summary.getOptionSurchargePrice()))
                : context.getString(
                R.string.booking_price_option_line,
                formatter.toTripTypeLabel(tripTypeGroupBinder.getSelection().name()),
                formatter.toMobilityLabel(mobilityGroupBinder.getSelection().name()),
                formatter.formatPrice(summary.getOptionSurchargePrice())
        ));
        textEstimateDiscount.setText(context.getString(
                R.string.booking_price_discount_line,
                formatter.toCouponLabel(couponTypeGroupBinder.getSelection().name()),
                formatter.formatPrice(summary.getCouponDiscountPrice())
        ));
        textEstimateFinal.setText(context.getString(
                R.string.booking_price_final_line,
                formatter.formatPrice(summary.getFinalPrice())
        ));
        bindPaymentHelper();
    }

    private void clearFormFields() {
        inputHealthSummary.setText(null);
        inputMedicationSummary.setText(null);
        inputLinkedName.setText(null);
        inputLinkedPhone.setText(null);
        inputLinkedEmail.setText(null);
        inputHospitalName.setText(null);
        inputDepartmentName.setText(null);
        selectedHospitalLatitude = 0.0;
        selectedHospitalLongitude = 0.0;
        dispatchHospitalSelectionChanged(false);
        inputMeetingPlace.setText(null);
        selectedMeetingPointId = "";
        inputSpecialNotes.setText(null);
        appointmentSelector.clear();
        mobilityGroupBinder.setSelection(BookingMobilitySupport.INDEPENDENT);
        tripTypeGroupBinder.setSelection(BookingTripType.ONE_WAY);
        managerGenderGroupBinder.setSelection(BookingManagerGenderPreference.ANY);
        paymentMethodGroupBinder.setSelection(BookingPaymentSelectionPolicy.defaultCreateMethod());
        couponTypeGroupBinder.setSelection(BookingCouponType.NONE);
        refreshHealthProfileSummary();
        clearErrors();
        refreshEstimate();
    }

    private void applyHospitalSelection(BookingHospitalSelection selection, boolean userSelection) {
        boolean centerChanged = !TextUtils.equals(valueOf(inputHospitalName), selection.getHospitalName())
                || Double.compare(selectedHospitalLatitude, selection.getHospitalLatitude()) != 0
                || Double.compare(selectedHospitalLongitude, selection.getHospitalLongitude()) != 0;
        boolean departmentChanged = !TextUtils.equals(valueOf(inputDepartmentName), selection.getDepartmentName());
        inputHospitalName.setText(selection.getHospitalName());
        inputDepartmentName.setText(selection.getDepartmentName());
        selectedHospitalLatitude = selection.getHospitalLatitude();
        selectedHospitalLongitude = selection.getHospitalLongitude();
        if (userSelection && (centerChanged || departmentChanged)) {
            selectedMeetingPointId = "";
            inputMeetingPlace.setText(null);
        }
        layoutHospitalName.setError(null);
        layoutDepartmentName.setError(null);
        textHospitalSelectionError.setVisibility(View.GONE);
        dispatchHospitalSelectionChanged(userSelection && centerChanged);
    }

    private void dispatchHospitalSelectionChanged(boolean centerChanged) {
        if (hospitalSelectionChangedListener != null) {
            hospitalSelectionChangedListener.onHospitalSelectionChanged(getHospitalSelection(), centerChanged);
        }
    }

    private boolean validateRequired(TextInputLayout layout, String value) {
        if (TextUtils.isEmpty(value)) {
            layout.setError(context.getString(R.string.error_required_field));
            return false;
        }
        return true;
    }

    private boolean validateHealthProfile(String healthSummary) {
        if (!supportsMobility()) {
            BookingMobilityNotice.show(inputHealthSummary);
            return false;
        }
        boolean valid = validateRequired(layoutHealthSummary, healthSummary);
        if (valueOf(inputSpecialNotes).length() > 2000) {
            layoutSpecialNotes.setError(context.getString(R.string.visit_pharmacy_too_long));
            valid = false;
        }
        textHealthProfileError.setVisibility(View.GONE);
        return valid;
    }

    private void refreshHealthProfileSummary() {
        String condition = valueOf(inputHealthSummary);
        if (TextUtils.isEmpty(condition)) {
            textHealthProfileSummary.setText(R.string.booking_health_profile_main_summary_empty);
            return;
        }
        textHealthProfileSummary.setText(context.getString(
                R.string.booking_health_profile_main_summary_format,
                formatter.toMobilityLabel(mobilityGroupBinder.getSelection().name()),
                condition
        ));
    }

    private boolean validateLinkedPhone(String phone) {
        if (UserProfileSanitizer.isValidPhone(phone)) {
            return true;
        }
        layoutLinkedPhone.setError(context.getString(R.string.error_phone_invalid));
        return false;
    }

    private boolean validateLinkedEmail(String email) {
        if (TextUtils.isEmpty(email) || Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            return true;
        }
        layoutLinkedEmail.setError(context.getString(R.string.error_email_invalid));
        return false;
    }

    private boolean supportsMobility() {
        return mobilityGroupBinder.getSelection() != BookingMobilitySupport.WHEELCHAIR
                || (editing != null && BookingMobilitySupport.WHEELCHAIR.name().equals(editing.getMobilitySupportCode()));
    }

    private boolean validatePaymentMethod() {
        if (paymentMethodGroupBinder.getSelection().isSelectableForRequest()) {
            return true;
        }
        bindPaymentHelper();
        return false;
    }

    private void bindPaymentHelper() {
        guideNotice.setVisibility((editing == null ? matchPreview : previewMethodLocked) ? View.VISIBLE : View.GONE);
        BookingPaymentMethod paymentMethod = paymentMethodGroupBinder.getSelection();
        boolean matching = editing == null ? matchPreview && paymentMethod.supportsMatchPaymentPreview() : previewMethodLocked;
        genderNotice.setVisibility(matching && managerGenderGroupBinder.getSelection() != BookingManagerGenderPreference.ANY
                ? View.VISIBLE : View.GONE);
        if (!paymentMethod.isSelectableForRequest()) {
            textPaymentHelper.setText(R.string.booking_payment_unknown_selection_required);
            textPaymentHelper.setTextColor(ContextCompat.getColor(context, R.color.bodeul_error));
            return;
        }
        if (bankTransferTermsLocked || previewMethodLocked) {
            textPaymentHelper.setText(bankTransferTermsLocked ? R.string.booking_payment_bank_transfer_edit_locked
                    : R.string.match_payment_edit_method_locked);
            textPaymentHelper.setTextColor(ContextCompat.getColor(context, R.color.bodeul_text_secondary));
            return;
        }
        String helper = context.getString(
                R.string.booking_payment_helper_format,
                formatter.toPaymentMethodLabel(paymentMethod.name()),
                formatter.toManagerGenderPreferenceLabel(managerGenderGroupBinder.getSelection().name())
        );
        if (care != null && care.active() && !paymentMethod.supportsMatchPaymentPreview()) {
            helper += "\n" + context.getString(R.string.booking_care_payment_excluded);
        }
        textPaymentHelper.setText(helper);
        textPaymentHelper.setTextColor(ContextCompat.getColor(context, R.color.bodeul_text_secondary));
    }

    private void bindBankTransferVisibilityForCreate() {
        buttonPaymentBankTransfer.setVisibility(
                BookingPaymentSelectionPolicy.isBankTransferVisibleForCreate(BuildConfig.DEBUG)
                        ? View.VISIBLE
                        : View.GONE
        );
    }

    private void refreshPaymentTermControlState() {
        boolean enabled = !loading && !bankTransferTermsLocked;
        mobilityGroupBinder.setEnabled(enabled);
        tripTypeGroupBinder.setEnabled(enabled);
        paymentMethodGroupBinder.setEnabled(enabled && !previewMethodLocked);
        couponTypeGroupBinder.setEnabled(false);
    }

    private BookingPriceSummary resolvePriceSummary() {
        if (lockedPaymentPriceSummary != null) {
            return lockedPaymentPriceSummary;
        }
        return priceEstimator.estimate(
                tripTypeGroupBinder.getSelection(),
                mobilityGroupBinder.getSelection(),
                couponTypeGroupBinder.getSelection()
        );
    }

    private void clearErrors() {
        if (care != null) care.clearErrors();
        layoutHealthSummary.setError(null);
        layoutMedicationSummary.setError(null);
        layoutLinkedName.setError(null);
        layoutLinkedPhone.setError(null);
        layoutLinkedEmail.setError(null);
        layoutHospitalName.setError(null);
        layoutDepartmentName.setError(null);
        textHospitalSelectionError.setVisibility(View.GONE);
        layoutMeetingPlace.setError(null);
        layoutSpecialNotes.setError(null);
        textHealthProfileError.setVisibility(View.GONE);
    }

    private String resolveLinkedName(User user, AppointmentRequest request) {
        return user.getRole() == UserRole.GUARDIAN
                ? request.getPatientName()
                : request.getGuardianName();
    }

    private String resolveLinkedPhone(User user, AppointmentRequest request) {
        return user.getRole() == UserRole.GUARDIAN
                ? request.getPatientPhone()
                : request.getGuardianPhone();
    }

    private String resolveLinkedEmail(User user, AppointmentRequest request) {
        return user.getRole() == UserRole.GUARDIAN
                ? request.getPatientEmail()
                : request.getGuardianEmail();
    }

    private String valueOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }

    private LinkedHashMap<BookingMobilitySupport, MaterialButton> buildMobilityButtons(
            MaterialButton independentButton,
            MaterialButton walkingAidButton,
            MaterialButton wheelchairButton
    ) {
        LinkedHashMap<BookingMobilitySupport, MaterialButton> optionButtons = new LinkedHashMap<>();
        optionButtons.put(BookingMobilitySupport.INDEPENDENT, independentButton);
        optionButtons.put(BookingMobilitySupport.WALKING_AID, walkingAidButton);
        optionButtons.put(BookingMobilitySupport.WHEELCHAIR, wheelchairButton);
        return optionButtons;
    }

    private LinkedHashMap<BookingTripType, MaterialButton> buildTripTypeButtons(
            MaterialButton oneWayButton,
            MaterialButton roundTripButton
    ) {
        LinkedHashMap<BookingTripType, MaterialButton> optionButtons = new LinkedHashMap<>();
        optionButtons.put(BookingTripType.ONE_WAY, oneWayButton);
        optionButtons.put(BookingTripType.ROUND_TRIP, roundTripButton);
        return optionButtons;
    }

    private LinkedHashMap<BookingManagerGenderPreference, MaterialButton> buildManagerButtons(
            MaterialButton anyButton,
            MaterialButton femaleButton,
            MaterialButton maleButton
    ) {
        LinkedHashMap<BookingManagerGenderPreference, MaterialButton> optionButtons = new LinkedHashMap<>();
        optionButtons.put(BookingManagerGenderPreference.ANY, anyButton);
        optionButtons.put(BookingManagerGenderPreference.FEMALE, femaleButton);
        optionButtons.put(BookingManagerGenderPreference.MALE, maleButton);
        return optionButtons;
    }

    private LinkedHashMap<BookingPaymentMethod, MaterialButton> buildPaymentButtons(
            MaterialButton bankTransferButton,
            MaterialButton cardButton,
            MaterialButton easyPayButton,
            MaterialButton onSiteButton
    ) {
        LinkedHashMap<BookingPaymentMethod, MaterialButton> optionButtons = new LinkedHashMap<>();
        optionButtons.put(BookingPaymentMethod.BANK_TRANSFER, bankTransferButton);
        optionButtons.put(BookingPaymentMethod.CARD, cardButton);
        optionButtons.put(BookingPaymentMethod.EASY_PAY, easyPayButton);
        optionButtons.put(BookingPaymentMethod.ON_SITE, onSiteButton);
        return optionButtons;
    }

    private LinkedHashMap<BookingCouponType, MaterialButton> buildCouponButtons(
            MaterialButton noneButton,
            MaterialButton firstVisitButton,
            MaterialButton familyButton
    ) {
        LinkedHashMap<BookingCouponType, MaterialButton> optionButtons = new LinkedHashMap<>();
        optionButtons.put(BookingCouponType.NONE, noneButton);
        optionButtons.put(BookingCouponType.FIRST_VISIT, firstVisitButton);
        optionButtons.put(BookingCouponType.FAMILY, familyButton);
        return optionButtons;
    }
}
