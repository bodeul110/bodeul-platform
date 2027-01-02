package com.bodeul.core.appointment;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import com.bodeul.core.appointment.AppUserProfileRepository.AppUserProfile;
import com.bodeul.core.appointment.AppointmentDraftNormalizer.NormalizedDraft;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentMutation;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentRecord;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentFollowUpMutation;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentFollowUpRecord;
import com.bodeul.core.appointment.AppointmentRepository.ParticipantSnapshot;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("database")
class DefaultAppointmentService implements AppointmentService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter APPOINTMENT_FORMATTER = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm", Locale.KOREA)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int BASE_PRICE = AppointmentPricePolicy.BASE_PRICE;
    private static final int PUBLIC_CODE_MAX_ATTEMPTS = 5;
    private static final Set<String> REVIEW_RATINGS = Set.of(
            "excellent", "good", "ok", "disappointing", "need_help");
    private static final Set<String> SETTLEMENT_STATUSES = Set.of(
            "CONFIRMED", "NEEDS_HELP", "OVERTIME_REVIEW", "REFUND_REVIEW");

    private final AppointmentRepository appointmentRepository;
    private final AppUserProfileRepository profileRepository;
    private final GuardianSharingConsentAccess consentAccess;
    private final Clock clock;
    private final Supplier<String> publicCodeSupplier;
    private final PreviewCareDetailsRepository careDetails;

    @Autowired
    DefaultAppointmentService(
            AppointmentRepository appointmentRepository,
            AppUserProfileRepository profileRepository,
            GuardianSharingConsentAccess consentAccess,
            AppointmentPublicCodeGenerator publicCodeGenerator,
            @Nullable PreviewCareDetailsRepository careDetails) {
        this(
                appointmentRepository,
                profileRepository,
                consentAccess,
                Clock.systemUTC(),
                publicCodeGenerator::nextCode,
                careDetails);
    }

    DefaultAppointmentService(
            AppointmentRepository appointmentRepository,
            AppUserProfileRepository profileRepository,
            GuardianSharingConsentAccess consentAccess,
            Clock clock) {
        this(
                appointmentRepository,
                profileRepository,
                consentAccess,
                clock,
                new AppointmentPublicCodeGenerator()::nextCode);
    }

    DefaultAppointmentService(
            AppointmentRepository appointmentRepository,
            AppUserProfileRepository profileRepository,
            GuardianSharingConsentAccess consentAccess,
            Clock clock,
            Supplier<String> publicCodeSupplier) {
        this(appointmentRepository, profileRepository, consentAccess, clock, publicCodeSupplier, null);
    }

    DefaultAppointmentService(
            AppointmentRepository appointmentRepository,
            AppUserProfileRepository profileRepository,
            GuardianSharingConsentAccess consentAccess,
            Clock clock,
            Supplier<String> publicCodeSupplier,
            PreviewCareDetailsRepository careDetails) {
        this.appointmentRepository = appointmentRepository;
        this.profileRepository = profileRepository;
        this.consentAccess = consentAccess;
        this.clock = clock;
        this.publicCodeSupplier = publicCodeSupplier;
        this.careDetails = careDetails;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AppointmentView> getMyAppointments(AppUserRepository.AppUser appUser) {
        requireReadableRole(appUser);
        List<AppointmentRecord> appointments = appointmentRepository.findAllForParticipant(appUser.id(), appUser.role())
                .stream()
                .filter(appointment -> guardianCanReadAppointment(appUser, appointment))
                .toList();
        Map<UUID, CancellationView> cancellations = cancellationsFor(appUser, appointments);
        return appointments.stream()
                .map(appointment -> toViewForReader(appUser, appointment, cancellations.get(appointment.id())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public AppointmentView getAppointment(
            AppUserRepository.AppUser appUser,
            UUID appointmentId) {
        requireReadableRole(appUser);
        AppointmentRecord appointment = findAppointment(appointmentId);
        requireReader(appUser, appointment);
        return toViewForReader(appUser, appointment);
    }

    @Override
    @Transactional
    public AppointmentView createAppointment(
            AppUserRepository.AppUser appUser,
            CreateAppointmentCommand command) {
        requireSupportedRole(appUser);
        if (appUser.role() == AppUserRole.GUARDIAN) {
            throw AppointmentException.guardianCreationNotSupported();
        }
        if (command == null || command.clientRequestId() == null) {
            throw AppointmentException.invalidRequest("중복 생성 방지용 clientRequestId가 필요합니다.");
        }

        NormalizedDraft draft = AppointmentDraftNormalizer.normalize(command.draft(),
                command.previewPayment() && appUser.role() == AppUserRole.PATIENT);
        if (command.previewPayment() && (!Set.of("CARD", "BANK_TRANSFER").contains(draft.paymentMethodCode())
                || appUser.role() != AppUserRole.PATIENT || draft.hospitalAppointmentAt() == null)) {
            throw AppointmentException.invalidRequest("환자 본인의 카드·무통장입금 예약만 모의 결제를 이용할 수 있습니다.");
        }
        if (command.careDetails() != null && (!command.previewPayment() || careDetails == null)) {
            throw AppointmentException.matchingUnavailable();
        }
        String createRequestFingerprint = AppointmentCreateFingerprint.from(
                toCreateFingerprintRequest(
                        appUser,
                        command.clientRequestId(),
                        draft), command.careDetails());
        var existing = appointmentRepository.findByClientRequestId(
                appUser.id(),
                command.clientRequestId());
        if (existing.isPresent()) {
            requireIdempotentCreateFingerprintMatches(
                    existing.get(), command.previewPayment(),
                    createRequestFingerprint);
            return toViewForReader(appUser, existing.get());
        }

        // 과거 요청의 재시도는 저장된 견적을 반환하고, 새 예약만 현재 가격 계약을 요구한다.
        AppointmentPricePolicy.requireConfirmation(command);
        requireFutureAppointment(draft);
        if (command.previewPayment()) requireDirectMatchOptions(draft, null);
        if (!"NONE".equals(draft.couponCode())) {
            throw AppointmentException.invalidRequest("현재 신규 예약에는 쿠폰을 적용할 수 없습니다.");
        }
        ParticipantPair participants = resolveParticipants(appUser, draft);
        Price price = new Price(BASE_PRICE, 0, 0, BASE_PRICE);
        AppointmentMutation mutation = toMutation(
                command.clientRequestId(),
                appUser.id(),
                appUser.role(),
                participants,
                draft,
                price,
                participants.patient(),
                command.previewPayment());

        for (int attempt = 0; attempt < PUBLIC_CODE_MAX_ATTEMPTS; attempt++) {
            var inserted = appointmentRepository.insert(
                    mutation,
                    publicCodeSupplier.get(),
                    createRequestFingerprint);
            if (inserted.isPresent()) {
                // 재시도 경로에서 수정된 질문이나 연락처를 처음 입력값으로 되돌리지 않는다.
                if (command.careDetails() != null) {
                    careDetails.insert(inserted.get(), appUser.id(), command.careDetails());
                }
                return toViewForReader(appUser, inserted.get());
            }

            var idempotentResult = appointmentRepository.findByClientRequestId(
                    appUser.id(), command.clientRequestId());
            if (idempotentResult.isPresent()) {
                requireIdempotentCreateFingerprintMatches(
                        idempotentResult.get(), command.previewPayment(),
                        createRequestFingerprint);
                return toViewForReader(appUser, idempotentResult.get());
            }
        }
        throw AppointmentException.publicCodeUnavailable();
    }

    @Override
    @Transactional
    public AppointmentView updateAppointment(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            UpdateAppointmentCommand command) {
        requireSupportedRole(appUser);
        if (appUser.role() == AppUserRole.GUARDIAN) {
            throw AppointmentException.guardianMutationNotSupported();
        }
        if (command == null || command.version() < 0) {
            throw AppointmentException.invalidRequest("예약 버전이 필요합니다.");
        }

        AppointmentRecord existing = findAppointment(appointmentId);
        requireParticipant(appUser, existing);
        if (!"REQUESTED".equals(existing.status())) {
            throw AppointmentException.stateConflict();
        }
        if (existing.version() != command.version()) {
            throw AppointmentException.versionConflict();
        }

        NormalizedDraft draft = AppointmentDraftNormalizer.normalize(command.draft(),
                existing.previewPayment() && appUser.role() == AppUserRole.PATIENT);
        requireFutureAppointment(draft);
        if (existing.previewPayment() && (!"PREVIEW_MATCHING".equals(existing.paymentStatusCode())
                || !existing.paymentMethodCode().equals(draft.paymentMethodCode())
                || existing.previewExpired(clock.instant()))) {
            throw AppointmentException.stateConflict();
        }
        if (existing.previewPayment()) requireDirectMatchOptions(draft, existing);
        if (existing.hospitalAppointmentAt() != null && draft.hospitalAppointmentAt() == null
                && !existing.appointmentAt().equals(draft.appointmentAt())) {
            throw AppointmentException.invalidRequest("일정을 바꿀 때는 병원 예약 시간도 함께 확인해 주세요.");
        }
        ParticipantPair participants = resolveParticipants(appUser, draft);
        requireRequesterLink(existing, participants);
        // 수정은 기존 견적을 보존한다. 새 정책으로 과거 원장·입금액을 재계산하지 않는다.
        Price price = new Price(existing.basePrice(), existing.optionSurchargePrice(),
                existing.couponDiscountPrice(), existing.finalPrice());
        if ("BANK_TRANSFER".equals(existing.paymentMethodCode())
                || "BANK_TRANSFER".equals(draft.paymentMethodCode())) {
            if (!existing.paymentMethodCode().equals(draft.paymentMethodCode())
                    || !existing.mobilitySupportCode().equals(draft.mobilitySupportCode())
                    || !existing.tripTypeCode().equals(draft.tripTypeCode())
                    || !existing.couponCode().equals(draft.couponCode())) {
                throw AppointmentException.bankTransferTermsConflict();
            }
        }
        if (!existing.couponCode().equals(draft.couponCode())) {
            throw AppointmentException.invalidRequest("접수된 예약의 쿠폰은 변경할 수 없습니다.");
        }
        ParticipantSnapshot requester = existing.requesterRole() == AppUserRole.PATIENT
                ? participants.patient()
                : participants.guardian();
        AppointmentMutation mutation = toMutation(
                null,
                existing.requesterUserId(),
                existing.requesterRole(),
                participants,
                draft,
                price,
                requester,
                existing.previewPayment());

        return appointmentRepository.update(appointmentId, command.version(), mutation)
                .map(appointment -> toViewForReader(appUser, appointment))
                .orElseThrow(AppointmentException::versionConflict);
    }

    private void requireDirectMatchOptions(NormalizedDraft draft, @Nullable AppointmentRecord existing) {
        // 이전 예약의 일정·메모만 수정할 때는 기존 선택을 다시 제한하지 않는다.
        if ("WHEELCHAIR".equals(draft.mobilitySupportCode())
                && (existing == null || !draft.mobilitySupportCode().equals(existing.mobilitySupportCode()))) {
            throw AppointmentException.invalidRequest("휠체어·와상 동행은 아직 신청할 수 없습니다. 고객센터에 문의해 주세요.");
        }
        if (!"ANY".equals(draft.managerGenderPreferenceCode())
                && (existing == null || !draft.managerGenderPreferenceCode().equals(existing.managerGenderPreferenceCode()))
                && !appointmentRepository.hasPreviewMatchingGender(draft.managerGenderPreferenceCode())) {
            throw AppointmentException.invalidRequest("선택한 성별로 등록된 매니저가 없습니다. 성별 무관을 선택하거나 나중에 다시 시도해 주세요.");
        }
        if ((existing == null || !draft.hospitalName().equals(existing.hospitalName())
                || !draft.departmentName().equals(existing.departmentName()))
                && !appointmentRepository.hasMatchGuide(draft.hospitalName(), draft.departmentName())) {
            throw AppointmentException.invalidRequest("이 병원·진료과는 아직 직접 매칭을 지원하지 않습니다. 병원·진료과를 다시 선택해 주세요.");
        }
    }

    @Override
    @Transactional
    public AppointmentView updateInstructions(AppUserRepository.AppUser appUser, UUID appointmentId,
                                               UpdateInstructionsCommand command) {
        requireSupportedRole(appUser);
        if (appUser.role() != AppUserRole.PATIENT) {
            throw AppointmentException.guardianMutationNotSupported();
        }
        AppointmentRecord existing = findAppointment(appointmentId);
        requireParticipant(appUser, existing);
        if (!"REQUESTED".equals(existing.status()) || existing.managerUserId() != null
                || !existing.appointmentAt().isAfter(clock.instant())
                || "AWAITING_DEPOSIT".equals(existing.paymentStatusCode())
                || (existing.previewPayment() && (!"PREVIEW_MATCHING".equals(existing.paymentStatusCode())
                    || existing.previewExpired(clock.instant())))) {
            throw AppointmentException.stateConflict();
        }
        var normalized = AppointmentDraftNormalizer.normalizeInstructions(command);
        if (existing.version() != normalized.version()) throw AppointmentException.versionConflict();
        return appointmentRepository.updateInstructions(appointmentId, appUser.id(), normalized)
                .map(appointment -> toViewForReader(appUser, appointment))
                .orElseThrow(AppointmentException::versionConflict);
    }

    @Override
    @Transactional
    public AppointmentView cancelAppointment(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            long version) {
        return cancel(appUser, appointmentId, version, null);
    }

    @Override
    @Transactional
    public AppointmentView cancelWithReason(AppUserRepository.AppUser appUser, UUID appointmentId,
                                             CancellationRequest request) {
        return cancel(appUser, appointmentId, request.version(), request);
    }

    private AppointmentView cancel(AppUserRepository.AppUser appUser, UUID appointmentId, long version,
                                   CancellationRequest request) {
        requireSupportedRole(appUser);
        if (appUser.role() == AppUserRole.GUARDIAN) {
            throw AppointmentException.guardianMutationNotSupported();
        }
        if (version < 0) {
            throw AppointmentException.invalidRequest("예약 버전이 필요합니다.");
        }

        AppointmentRecord existing = findAppointment(appointmentId);
        requireParticipant(appUser, existing);
        if (!"REQUESTED".equals(existing.status()) && !"MATCHED".equals(existing.status())) {
            throw AppointmentException.stateConflict();
        }
        if (existing.version() != version) {
            throw AppointmentException.versionConflict();
        }

        if ("MATCHED".equals(existing.status()) && !existing.appointmentAt().atZone(SEOUL).toLocalDate()
                .isAfter(java.time.LocalDate.now(clock.withZone(SEOUL)).plusDays(2))) {
            throw AppointmentException.stateConflict();
        }
        AppointmentRecord canceled = appointmentRepository.cancel(appointmentId, version)
                .orElseThrow(AppointmentException::versionConflict);
        if ("MATCHED".equals(existing.status())
                && !appointmentRepository.cancelActiveSession(appointmentId)) {
            throw AppointmentException.stateConflict();
        }
        if (request != null) appointmentRepository.recordCancellation(appointmentId, appUser.id(), request);
        Instant cancellationBoundary = appointmentRepository.findCancellationBoundary(appointmentId)
                .orElseThrow(AppointmentException::stateConflict);
        consentAccess.finalizeExpiryAfterCareBoundary(appointmentId, cancellationBoundary);
        return toViewForReader(appUser, canceled);
    }

    @Override
    @Transactional(readOnly = true)
    public AppointmentFollowUpView getAppointmentFollowUp(
            AppUserRepository.AppUser appUser,
            UUID appointmentId) {
        requireReadableRole(appUser);
        AppointmentRecord appointment = findAppointment(appointmentId);
        requireParticipantRelationshipOrAssignedManager(appUser, appointment);
        requireGuardianScope(appUser, appointment, InformationScope.REPORT);
        return appointmentRepository.findFollowUpByAppointmentId(appointmentId)
                .map(record -> toFollowUpView(record, appUser.role() == AppUserRole.PATIENT))
                .orElseGet(() -> emptyFollowUpView(appointmentId));
    }

    @Override
    @Transactional
    public AppointmentFollowUpView updateAppointmentFollowUp(
            AppUserRepository.AppUser appUser,
            UUID appointmentId,
            UpdateAppointmentFollowUpCommand command) {
        requireSupportedRole(appUser);
        if (appUser.role() == AppUserRole.GUARDIAN) {
            throw AppointmentException.guardianMutationNotSupported();
        }
        if (command == null || command.version() < 0) {
            throw AppointmentException.invalidRequest("후속 기록 버전이 필요합니다.");
        }
        AppointmentRecord appointment = findAppointment(appointmentId);
        requireParticipantRelationship(appUser, appointment);
        requireGuardianScope(appUser, appointment, InformationScope.REPORT);
        if (!"COMPLETED".equals(appointment.status())) {
            throw AppointmentException.stateConflict();
        }

        String reviewRatingCode = normalizeOptionalCode(
                command.reviewRatingCode(), REVIEW_RATINGS, false, "후기 만족도");
        String settlementStatus = normalizeOptionalCode(
                command.settlementStatus(), SETTLEMENT_STATUSES, true, "정산 확인 상태");
        if (!normalizeText(command.supportEscalationStatus()).isEmpty()) {
            throw AppointmentException.supportEscalationNotSupported();
        }
        if (reviewRatingCode == null && command.reviewStars() == null
                && settlementStatus == null) {
            throw AppointmentException.invalidRequest("저장할 후속 기록이 필요합니다.");
        }
        String settlementNote = settlementStatus == null
                ? null
                : limitText(normalizeText(command.settlementNote()), "정산 확인 메모", 2_000);

        var existing = appointmentRepository.findFollowUpByAppointmentId(appointmentId);
        long currentVersion = existing.map(AppointmentFollowUpRecord::version).orElse(0L);
        if (currentVersion != command.version()) {
            throw AppointmentException.versionConflict();
        }
        AppointmentFollowUpMutation mutation = new AppointmentFollowUpMutation(
                appointmentId,
                appUser.id(),
                command.version(),
                reviewRatingCode,
                settlementStatus,
                settlementNote,
                command.reviewStars());
        return (existing.isEmpty()
                        ? appointmentRepository.insertFollowUp(mutation)
                        : appointmentRepository.updateFollowUp(mutation))
                .map(record -> toFollowUpView(record, true))
                .orElseThrow(AppointmentException::versionConflict);
    }

    private AppointmentRecord findAppointment(UUID appointmentId) {
        if (appointmentId == null) {
            throw AppointmentException.invalidRequest("예약 ID가 필요합니다.");
        }
        return appointmentRepository.findById(appointmentId)
                .orElseThrow(AppointmentException::notFound);
    }

    private void requireSupportedRole(AppUserRepository.AppUser appUser) {
        if (appUser == null
                || (appUser.role() != AppUserRole.PATIENT && appUser.role() != AppUserRole.GUARDIAN)) {
            throw AppointmentException.roleNotSupported();
        }
    }

    private void requireReadableRole(AppUserRepository.AppUser appUser) {
        if (appUser == null
                || (appUser.role() != AppUserRole.PATIENT
                && appUser.role() != AppUserRole.GUARDIAN
                && appUser.role() != AppUserRole.MANAGER)) {
            throw AppointmentException.readRoleNotSupported();
        }
    }

    private void requireReader(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment) {
        if (appUser.role() == AppUserRole.MANAGER) {
            if (!appUser.id().equals(appointment.managerUserId())) {
                throw AppointmentException.permissionDenied();
            }
            return;
        }
        requireParticipant(appUser, appointment);
    }

    private void requireParticipant(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment) {
        requireParticipantRelationship(appUser, appointment);
        if (!guardianCanReadAppointment(appUser, appointment)) {
            throw AppointmentException.permissionDenied();
        }
    }

    private void requireParticipantRelationshipOrAssignedManager(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment) {
        if (appUser.role() == AppUserRole.MANAGER) {
            if (!appUser.id().equals(appointment.managerUserId())) {
                throw AppointmentException.permissionDenied();
            }
            return;
        }
        requireParticipantRelationship(appUser, appointment);
    }

    private void requireParticipantRelationship(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment) {
        UUID participantId = appUser.role() == AppUserRole.PATIENT
                ? appointment.patientUserId()
                : appointment.guardianUserId();
        if (!appUser.id().equals(participantId)) {
            throw AppointmentException.permissionDenied();
        }
    }

    private boolean guardianCanReadAppointment(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment) {
        return appUser.role() != AppUserRole.GUARDIAN
                || consentAccess.isAllowed(
                appUser,
                appointment.id(),
                appointment.patientUserId(),
                appointment.guardianUserId(),
                InformationScope.APPOINTMENT);
    }

    private void requireGuardianScope(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment,
            InformationScope scope) {
        if (appUser.role() == AppUserRole.GUARDIAN
                && !consentAccess.isAllowed(
                appUser,
                appointment.id(),
                appointment.patientUserId(),
                appointment.guardianUserId(),
                scope)) {
            throw AppointmentException.permissionDenied();
        }
    }

    private void requireRequesterLink(
            AppointmentRecord existing,
            ParticipantPair participants) {
        UUID requesterParticipantId = existing.requesterRole() == AppUserRole.PATIENT
                ? participants.patientUserId()
                : participants.guardianUserId();
        if (!existing.requesterUserId().equals(requesterParticipantId)) {
            throw AppointmentException.requesterLinkConflict();
        }
    }

    private ParticipantPair resolveParticipants(
            AppUserRepository.AppUser appUser,
            NormalizedDraft draft) {
        AppUserProfile currentProfile = profileRepository.findById(appUser.id())
                .filter(profile -> profile.role() == appUser.role())
                .orElseThrow(AppointmentException::profileNotReady);
        ParticipantSnapshot currentSnapshot = requireCompleteProfile(currentProfile);

        AppUserRole linkedRole = appUser.role() == AppUserRole.PATIENT
                ? AppUserRole.GUARDIAN
                : AppUserRole.PATIENT;
        // 타인의 가입 정보로 예약자가 입력하지 않은 연락처를 채우지 않는다.
        ParticipantSnapshot linkedSnapshot = new ParticipantSnapshot(
                draft.linkedParticipantName(),
                draft.linkedParticipantPhone(),
                draft.linkedParticipantEmail());
        var linkedProfile = resolveLinkedProfile(linkedRole, linkedSnapshot);

        if (appUser.role() == AppUserRole.PATIENT) {
            return new ParticipantPair(
                    appUser.id(),
                    linkedProfile.map(AppUserProfile::id).orElse(null),
                    currentSnapshot,
                    linkedSnapshot);
        }
        return new ParticipantPair(
                linkedProfile.map(AppUserProfile::id).orElse(null),
                appUser.id(),
                linkedSnapshot,
                currentSnapshot);
    }

    private java.util.Optional<AppUserProfile> resolveLinkedProfile(
            AppUserRole role,
            ParticipantSnapshot submitted) {
        Map<UUID, AppUserProfile> candidates = new LinkedHashMap<>();
        if (!submitted.email().isEmpty()) {
            for (AppUserProfile profile : profileRepository.findByEmail(role, submitted.email())) {
                candidates.put(profile.id(), profile);
            }
        }
        if (!submitted.phone().isEmpty()) {
            for (AppUserProfile profile : profileRepository.findByPhone(role, submitted.phone())) {
                candidates.put(profile.id(), profile);
            }
        }
        if (candidates.size() > 1) {
            throw AppointmentException.participantAmbiguous();
        }
        return candidates.values().stream().findFirst().filter(profile ->
                submitted.name().equals(normalizeName(profile.name()))
                        && submitted.phone().equals(normalizePhone(profile.phone()))
                        && (submitted.email().isEmpty() || submitted.email().equals(normalizeEmail(profile.email()))));
    }

    private ParticipantSnapshot requireCompleteProfile(AppUserProfile profile) {
        ParticipantSnapshot snapshot = toSnapshot(profile);
        if (snapshot.name().isEmpty()
                || (snapshot.email().isEmpty() && snapshot.phone().isEmpty())) {
            throw AppointmentException.profileNotReady();
        }
        return snapshot;
    }

    private ParticipantSnapshot toSnapshot(AppUserProfile profile) {
        return new ParticipantSnapshot(
                normalizeName(profile.name()),
                normalizePhone(profile.phone()),
                normalizeEmail(profile.email()));
    }

    private void requireFutureAppointment(NormalizedDraft draft) {
        if (!draft.appointmentAt().isAfter(clock.instant())) {
            throw AppointmentException.invalidRequest("예약 일시는 현재보다 이후여야 합니다.");
        }
    }

    private void requireIdempotentCreateFingerprintMatches(
            AppointmentRecord existing, boolean previewPayment, String createRequestFingerprint) {
        if (existing.previewPayment() != previewPayment) throw AppointmentException.idempotencyConflict();
        String storedFingerprint = appointmentRepository
                .findCreateRequestFingerprint(existing.id())
                .orElseThrow(AppointmentException::idempotencyConflict);
        if (!storedFingerprint.equals(createRequestFingerprint)) {
            throw AppointmentException.idempotencyConflict();
        }
    }

    private AppointmentCreateFingerprint.CreateRequest toCreateFingerprintRequest(
            AppUserRepository.AppUser appUser, UUID clientRequestId, NormalizedDraft draft) {
        return AppointmentDraftNormalizer.toFingerprintRequest(appUser, clientRequestId, draft);
    }

    private AppointmentMutation toMutation(
            UUID clientRequestId,
            UUID requesterUserId,
            AppUserRole requesterRole,
            ParticipantPair participants,
            NormalizedDraft draft,
            Price price,
            ParticipantSnapshot requester,
            boolean previewPayment) {
        return new AppointmentMutation(
                clientRequestId,
                participants.patientUserId(),
                participants.guardianUserId(),
                requesterUserId,
                requesterRole,
                participants.patient(),
                participants.guardian(),
                requester,
                draft.hospitalName(),
                draft.departmentName(),
                draft.hospitalLatitude(),
                draft.hospitalLongitude(),
                draft.appointmentAt(),
                draft.hospitalAppointmentAt(),
                draft.appointmentAt().toEpochMilli(),
                draft.appointmentAt().atZone(SEOUL).toLocalDate().toString(),
                draft.meetingPlace(),
                draft.specialNotes(),
                draft.patientConditionSummary(),
                draft.medicationSummary(),
                draft.mobilitySupportCode(),
                draft.tripTypeCode(),
                draft.managerGenderPreferenceCode(),
                price.basePrice(),
                price.optionSurchargePrice(),
                price.couponDiscountPrice(),
                price.finalPrice(),
                draft.paymentMethodCode(),
                draft.couponCode(),
                previewPayment ? "PREVIEW_MATCHING" : switch (draft.paymentMethodCode()) {
                    case "ON_SITE" -> "DEFERRED";
                    case "BANK_TRANSFER" -> "AWAITING_DEPOSIT";
                    default -> "PENDING";
                });
    }

    private Map<UUID, CancellationView> cancellationsFor(AppUserRepository.AppUser reader,
                                                         List<AppointmentRecord> appointments) {
        if (reader.role() == AppUserRole.GUARDIAN) return Map.of();
        List<UUID> ids = appointments.stream()
                .filter(a -> "CANCELED".equals(a.status()) || "REQUESTED".equals(a.status()))
                .map(AppointmentRecord::id).toList();
        return ids.isEmpty() ? Map.of() : appointmentRepository.cancellations(reader.id(), ids);
    }

    private AppointmentView toViewForReader(AppUserRepository.AppUser appUser, AppointmentRecord appointment) {
        return toViewForReader(appUser, appointment, cancellationsFor(appUser, List.of(appointment)).get(appointment.id()));
    }

    private AppointmentView toViewForReader(
            AppUserRepository.AppUser appUser,
            AppointmentRecord appointment, CancellationView cancellation) {
        boolean guardianView = appUser.role() == AppUserRole.GUARDIAN;
        boolean canceledManagerView = appUser.role() == AppUserRole.MANAGER && "CANCELED".equals(appointment.status());
        boolean hideParticipants = guardianView || canceledManagerView;
        boolean managerViewAfterCareEnded = appUser.role() == AppUserRole.MANAGER
                && !canceledManagerView && appointmentRepository.hasCareEnded(appointment.id());
        boolean redactCareDetails = hideParticipants || managerViewAfterCareEnded;
        boolean canReadPublicCode = appUser.id().equals(appointment.requesterUserId())
                || (appUser.role() == AppUserRole.MANAGER
                && appUser.id().equals(appointment.managerUserId()));
        AppUserProfile manager = guardianView || appointment.managerUserId() == null
                ? null
                : profileRepository.findById(appointment.managerUserId()).orElse(null);
        boolean expired = appointment.previewExpired(clock.instant());
        boolean showDeadline = appUser.role() == AppUserRole.PATIENT && !expired
                && appointment.previewPaymentUntil() != null;
        return new AppointmentView(
                appointment.id(),
                guardianView ? "" : nullToEmpty(appointment.firestoreId()),
                canReadPublicCode ? nullToEmpty(appointment.publicCode()) : "",
                hideParticipants ? null : appointment.patientUserId(),
                hideParticipants ? null : appointment.guardianUserId(),
                guardianView ? null : appointment.managerUserId(),
                guardianView || manager == null ? "" : manager.name(),
                guardianView || manager == null ? "" : manager.phone(),
                guardianView || manager == null ? "" : manager.email(),
                hideParticipants ? "" : appointment.patient().name(),
                hideParticipants ? "" : appointment.patient().phone(),
                hideParticipants ? "" : appointment.patient().email(),
                hideParticipants ? "" : appointment.guardian().name(),
                hideParticipants ? "" : appointment.guardian().phone(),
                hideParticipants ? "" : appointment.guardian().email(),
                appointment.hospitalName(),
                appointment.departmentName(),
                appointment.hospitalLatitude(),
                appointment.hospitalLongitude(),
                APPOINTMENT_FORMATTER.format(appointment.appointmentAt().atZone(SEOUL)),
                appointment.hospitalAppointmentAt() == null ? null
                        : APPOINTMENT_FORMATTER.format(appointment.hospitalAppointmentAt().atZone(SEOUL)),
                hideParticipants ? "" : appointment.meetingPlace(),
                redactCareDetails ? "" : appointment.specialNotes(),
                redactCareDetails ? "" : appointment.patientConditionSummary(),
                redactCareDetails ? "" : appointment.medicationSummary(),
                redactCareDetails ? "" : appointment.mobilitySupportCode(),
                guardianView ? "" : appointment.tripTypeCode(),
                guardianView ? "" : appointment.managerGenderPreferenceCode(),
                expired ? "CANCELED" : appointment.status(),
                guardianView ? 0 : appointment.basePrice(),
                guardianView ? 0 : appointment.optionSurchargePrice(),
                guardianView ? 0 : appointment.couponDiscountPrice(),
                guardianView ? 0 : appointment.finalPrice(),
                guardianView ? "" : appointment.paymentMethodCode(),
                guardianView ? "" : appointment.couponCode(),
                guardianView ? "" : expired ? "PREVIEW_EXPIRED" : appointment.paymentStatusCode(),
                guardianView ? "" : appointment.paymentApprovalCode(),
                guardianView || appointment.paymentApprovedAt() == null
                        ? ""
                        : appointment.paymentApprovedAt().toString(),
                guardianView ? "" : appointment.paymentProviderLabel(),
                showDeadline ? appointment.previewPaymentUntil().toString() : null,
                cancellation,
                appointment.version());
    }

    private AppointmentFollowUpView toFollowUpView(AppointmentFollowUpRecord followUp, boolean includeStars) {
        return new AppointmentFollowUpView(
                followUp.appointmentId(),
                nullToEmpty(followUp.reviewRatingCode()),
                instantText(followUp.reviewSavedAt()),
                nullToEmpty(followUp.settlementStatus()),
                nullToEmpty(followUp.settlementNote()),
                instantText(followUp.settlementSavedAt()),
                nullToEmpty(followUp.supportEscalationStatus()),
                instantText(followUp.supportEscalatedAt()),
                includeStars ? followUp.reviewStars() : null,
                followUp.version());
    }

    private AppointmentFollowUpView emptyFollowUpView(UUID appointmentId) {
        return new AppointmentFollowUpView(
                appointmentId, "", "", "", "", "", "", "", null, 0L);
    }

    private String limitText(String value, String label, int maxLength) {
        if (value.length() > maxLength) {
            throw AppointmentException.invalidRequest(label + "은(는) " + maxLength + "자 이하로 입력해 주세요.");
        }
        return value;
    }

    private String normalizeOptionalCode(
            String value,
            Set<String> allowed,
            boolean uppercase,
            String label) {
        if (value == null) {
            return null;
        }
        String normalized = normalizeText(value);
        normalized = uppercase
                ? normalized.toUpperCase(Locale.ROOT)
                : normalized.toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw AppointmentException.invalidRequest(label + " 값을 확인해 주세요.");
        }
        return normalized;
    }

    private String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalizeName(String value) {
        return normalizeText(value).replaceAll("\\s+", " ");
    }

    private String normalizeEmail(String value) {
        return normalizeText(value).toLowerCase(Locale.ROOT);
    }

    private String normalizePhone(String value) {
        String digits = value == null ? "" : value.replaceAll("[^0-9]", "");
        if (digits.startsWith("82") && digits.length() >= 11) {
            digits = "0" + digits.substring(2);
        }
        if (digits.length() == 11) {
            return digits.substring(0, 3) + "-" + digits.substring(3, 7) + "-" + digits.substring(7);
        }
        if (digits.length() == 10) {
            int prefix = digits.startsWith("02") ? 2 : 3;
            int middle = prefix + (10 - prefix) / 2;
            return digits.substring(0, prefix) + "-" + digits.substring(prefix, middle) + "-" + digits.substring(middle);
        }
        if (digits.length() == 9 && digits.startsWith("02")) {
            return digits.substring(0, 2) + "-" + digits.substring(2, 5) + "-" + digits.substring(5);
        }
        return digits;
    }

    private boolean isValidPhone(String value) {
        String digits = value.replaceAll("[^0-9]", "");
        return digits.startsWith("0") && digits.length() >= 9 && digits.length() <= 11;
    }

    private boolean isValidEmail(String value) {
        int at = value.indexOf('@');
        int dot = value.lastIndexOf('.');
        return at > 0 && dot > at + 1 && dot < value.length() - 1 && value.indexOf(' ') < 0;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String instantText(Instant value) {
        return value == null ? "" : value.toString();
    }

    private record ParticipantPair(
            UUID patientUserId,
            UUID guardianUserId,
            ParticipantSnapshot patient,
            ParticipantSnapshot guardian) {
    }

    private record Price(
            int basePrice,
            int optionSurchargePrice,
            int couponDiscountPrice,
            int finalPrice) {
    }
}
