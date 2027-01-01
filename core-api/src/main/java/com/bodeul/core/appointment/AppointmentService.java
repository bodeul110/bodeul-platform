package com.bodeul.core.appointment;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import com.fasterxml.jackson.annotation.JsonInclude;

public interface AppointmentService {

    List<AppointmentView> getMyAppointments(AppUserRepository.AppUser appUser);

    AppointmentView getAppointment(AppUserRepository.AppUser appUser, UUID appointmentId);

    AppointmentView createAppointment(
            AppUserRepository.AppUser appUser,
            CreateAppointmentCommand command);

    AppointmentView updateAppointment(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            UpdateAppointmentCommand command);

    AppointmentView updateInstructions(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            UpdateInstructionsCommand command);

    AppointmentView cancelAppointment(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            long version);

    AppointmentView cancelWithReason(AppUserRepository.AppUser appUser, UUID appointmentId,
                                     CancellationRequest request);

    record CancellationView(String actorRole, String reasonCode, String memo, String canceledAt) {}

    AppointmentFollowUpView getAppointmentFollowUp(
            AppUserRepository.AppUser appUser,
            UUID appointmentId);

    AppointmentFollowUpView updateAppointmentFollowUp(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            UpdateAppointmentFollowUpCommand command);

    record AppointmentDraft(
            String linkedParticipantName,
            String linkedParticipantPhone,
            String linkedParticipantEmail,
            String patientConditionSummary,
            String medicationSummary,
            String hospitalName,
            String departmentName,
            double hospitalLatitude,
            double hospitalLongitude,
            String appointmentAt,
            String hospitalAppointmentAt,
            String meetingPlace,
            String specialNotes,
            String mobilitySupportCode,
            String tripTypeCode,
            String managerGenderPreferenceCode,
            String paymentMethodCode,
            String couponCode) {
    }

    record CreateAppointmentCommand(
            UUID clientRequestId,
            AppointmentDraft draft,
            String pricePolicyVersion,
            Integer expectedFinalPrice,
            boolean previewPayment,
            PreviewCareDetails careDetails) {

        public CreateAppointmentCommand(UUID clientRequestId, AppointmentDraft draft,
                String pricePolicyVersion, Integer expectedFinalPrice, boolean previewPayment) {
            this(clientRequestId, draft, pricePolicyVersion, expectedFinalPrice, previewPayment, null);
        }

        public CreateAppointmentCommand(UUID clientRequestId, AppointmentDraft draft,
                String pricePolicyVersion, Integer expectedFinalPrice) {
            this(clientRequestId, draft, pricePolicyVersion, expectedFinalPrice, false);
        }

        public CreateAppointmentCommand(UUID clientRequestId, AppointmentDraft draft) {
            this(clientRequestId, draft, null, null);
        }
    }

    record UpdateInstructionsCommand(long version, String patientConditionSummary,
                                     String medicationSummary, String specialNotes) {
    }

    record UpdateAppointmentCommand(long version, AppointmentDraft draft) {
    }

    record ReviewStars(int kindness, int professionalism, int communication) {
        public ReviewStars {
            if (kindness < 1 || kindness > 5 || professionalism < 1 || professionalism > 5
                    || communication < 1 || communication > 5) {
                throw AppointmentException.invalidRequest("별점은 항목마다 1~5점으로 선택해 주세요.");
            }
        }
    }

    record UpdateAppointmentFollowUpCommand(
            long version,
            String reviewRatingCode,
            String settlementStatus,
            String settlementNote,
            String supportEscalationStatus,
            ReviewStars reviewStars) {
    }

    record AppointmentView(
            UUID id,
            String legacyFirestoreId,
            String publicCode,
            UUID patientUserId,
            UUID guardianUserId,
            UUID managerUserId,
            String managerName,
            String managerPhone,
            String managerEmail,
            String patientName,
            String patientPhone,
            String patientEmail,
            String guardianName,
            String guardianPhone,
            String guardianEmail,
            String hospitalName,
            String departmentName,
            double hospitalLatitude,
            double hospitalLongitude,
            String appointmentAt,
            String hospitalAppointmentAt,
            String meetingPlace,
            String specialNotes,
            String patientConditionSummary,
            String medicationSummary,
            String mobilitySupportCode,
            String tripTypeCode,
            String managerGenderPreferenceCode,
            String status,
            int basePrice,
            int optionSurchargePrice,
            int couponDiscountPrice,
            int finalPrice,
            String paymentMethodCode,
            String couponCode,
            String paymentStatusCode,
            String paymentApprovalCode,
            String paymentApprovedAt,
            String paymentProviderLabel,
            @JsonInclude(JsonInclude.Include.NON_NULL) String previewPaymentUntil,
            @JsonInclude(JsonInclude.Include.NON_NULL) CancellationView cancellation,
            long version) {
    }

    record AppointmentFollowUpView(
            UUID appointmentRequestId,
            String reviewRatingCode,
            String reviewSavedAt,
            String settlementFollowUpStatus,
            String settlementFollowUpNote,
            String settlementFollowUpSavedAt,
            String supportEscalationStatus,
            String supportEscalatedAt,
            ReviewStars reviewStars,
            long version) {
    }
}
