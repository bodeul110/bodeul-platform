package com.bodeul.core.account;

import java.util.UUID;
import java.util.Optional;

interface AccountDeletionImpactRepository {

    PostgreSqlImpact inspect(UUID userId);

    default Optional<PreviewMemberImpact> inspectPreviewMember(UUID userId) {
        return Optional.empty();
    }

    record PreviewMemberImpact(long choices, long careDetails, long cancellations, long introductions,
                               long matchingGender, long portraits, long qualifications, long qualificationImages) { }

    default Optional<BookingApprovalImpact> inspectBookingApprovals(UUID userId) {
        return Optional.empty();
    }

    record BookingApprovalImpact(long approvalCount, long activeApprovalCount, long auditCount) { }

    default Optional<BookingDraftImpact> inspectBookingDrafts(UUID userId) {
        return Optional.empty();
    }

    record BookingDraftImpact(long draftCount, long originalCount, long activeDraftCount) { }

    default Optional<PreviewManagerImpact> inspectPreviewManagerHolds(UUID userId) {
        return Optional.empty();
    }

    record PreviewManagerImpact(long holdCount, long activeHoldCount) { }

    default SessionRecordImpact inspectSessionRecords(UUID userId) {
        return new SessionRecordImpact(Optional.empty(), Optional.empty());
    }

    record SessionRecordImpact(Optional<Long> voiceReportDrafts, Optional<Long> companionFinalChecks,
                               Optional<Long> companionStepNotes) {
        public SessionRecordImpact(Optional<Long> voice, Optional<Long> checks) {
            this(voice, checks, Optional.empty());
        }
        boolean complete() {
            return voiceReportDrafts.isPresent() && companionFinalChecks.isPresent() && companionStepNotes.isPresent();
        }
    }

    record PostgreSqlImpact(
            long profileCount,
            long appointmentCount,
            long activeAppointmentCount,
            long companionSessionCount,
            long activeCompanionSessionCount,
            long sessionReportCount,
            long appointmentFollowUpCount,
            long assignmentAuditCount,
            long relatedChatMessageCount,
            long sentChatMessageCount,
            long relatedChatAttachmentCount,
            long relatedChatReadReceiptCount,
            long relatedLocationCount,
            long activeLegalHoldCount,
            long bankTransferPaymentCount,
            long paymentEventCount) {
    }
}
