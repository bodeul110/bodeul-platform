package com.bodeul.core.appointment;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.appointment.AppUserProfileRepository.AppUserProfile;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentMutation;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentRecord;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentFollowUpMutation;
import com.bodeul.core.appointment.AppointmentRepository.AppointmentFollowUpRecord;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import com.bodeul.core.consent.GuardianSharingConsentAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class DefaultAppointmentServiceTests {

    private static final UUID PATIENT_ID = UUID.fromString("db7cc9f9-4f3e-4f73-b572-cf653564e887");
    private static final UUID GUARDIAN_ID = UUID.fromString("bfbc7b03-3f42-4016-85c0-0981097bf1f2");
    private static final UUID SECOND_GUARDIAN_ID = UUID.fromString("1f80557d-bfb6-43ad-81d5-9c7532754ab8");
    private static final UUID MANAGER_ID = UUID.fromString("04e9b7fd-9727-4f81-af7b-ab3534339fd0");
    private static final UUID OTHER_PATIENT_ID = UUID.fromString("ced5cb21-c07d-4d0e-a151-2994b6d40793");
    private static final UUID APPOINTMENT_ID = UUID.fromString("27bf3a07-6605-48ab-adbf-c7b18551a639");
    private static final Instant NOW = Instant.parse("2026-07-18T00:00:00Z");

    private FakeAppointmentRepository appointmentRepository;
    private FakeAppUserProfileRepository profileRepository;
    private DefaultAppointmentService service;

    @BeforeEach
    void setUp() {
        appointmentRepository = new FakeAppointmentRepository();
        profileRepository = new FakeAppUserProfileRepository();
        profileRepository.add(new AppUserProfile(
                PATIENT_ID,
                AppUserRole.PATIENT,
                "환자 사용자",
                "patient@example.com",
                "010-1234-5678"));
        profileRepository.add(new AppUserProfile(
                GUARDIAN_ID,
                AppUserRole.GUARDIAN,
                "보호자 사용자",
                "guardian@example.com",
                "010-9876-5432"));
        profileRepository.add(new AppUserProfile(
                SECOND_GUARDIAN_ID,
                AppUserRole.GUARDIAN,
                "다른 보호자",
                "other-guardian@example.com",
                "010-2222-3333"));
        profileRepository.add(new AppUserProfile(
                MANAGER_ID,
                AppUserRole.MANAGER,
                "매니저 사용자",
                "manager@example.com",
                "010-5555-7777"));
        service = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) -> true,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void patientCreatesAppointmentWithServerOwnedPriceAndLinkedGuardian() {
        var created = service.createAppointment(
                patient(),
                confirmedCreate(
                        UUID.fromString("7e80b784-1212-429e-b4ea-a5f9e8db7488"),
                        draft()));

        assertThat(created.id()).isEqualTo(APPOINTMENT_ID);
        assertThat(created.patientUserId()).isEqualTo(PATIENT_ID);
        assertThat(created.guardianUserId()).isEqualTo(GUARDIAN_ID);
        assertThat(created.patientName()).isEqualTo("환자 사용자");
        assertThat(created.guardianName()).isEqualTo("보호자 사용자");
        assertThat(created.basePrice()).isEqualTo(40_000);
        assertThat(created.optionSurchargePrice()).isZero();
        assertThat(created.couponDiscountPrice()).isZero();
        assertThat(created.finalPrice()).isEqualTo(40_000);
        assertThat(created.paymentStatusCode()).isEqualTo("PENDING");
        assertThat(created.status()).isEqualTo("REQUESTED");
        assertThat(created.publicCode()).matches("^BD-[A-Z0-9]{6}$");
    }

    @Test
    void guardianEmailCannotFillInOrLinkADifferentContactOnCreateOrEdit() {
        // 신규 가입 연락처는 이메일 조회로만 후보가 되며 숫자로 저장된다.
        profileRepository.add(new AppUserProfile(GUARDIAN_ID, AppUserRole.GUARDIAN,
                "보호자 사용자", "guardian@example.com", "01098765432"));
        var created = service.createAppointment(patient(), confirmedCreate(UUID.randomUUID(),
                draftWithLinkedGuardian("보호자 사용자", "01055550000", "guardian@example.com")));
        assertThat(created.guardianUserId()).isNull();
        assertThat(created.guardianPhone()).isEqualTo("010-5555-0000");
        assertThat(appointmentRepository.current.orElseThrow().guardian().phone()).isEqualTo("010-5555-0000");

        var updated = service.updateAppointment(patient(), created.id(), new AppointmentService.UpdateAppointmentCommand(
                created.version(), draftWithLinkedGuardian("입력된 보호자", "01098765432", "guardian@example.com")));
        assertThat(updated.guardianUserId()).isNull();
        assertThat(updated.guardianName()).isEqualTo("입력된 보호자");
        assertThat(appointmentRepository.current.orElseThrow().guardian().name()).isEqualTo("입력된 보호자");

        var matched = service.updateAppointment(patient(), created.id(),
                new AppointmentService.UpdateAppointmentCommand(updated.version(), draft()));
        assertThat(matched.guardianUserId()).isEqualTo(GUARDIAN_ID);
        assertThat(matched.guardianPhone()).isEqualTo("010-9876-5432");
    }

    @Test
    void guardianPhoneDoesNotReplaceMissingOrMismatchedEmail() {
        var created = service.createAppointment(patient(), confirmedCreate(UUID.randomUUID(),
                draftWithLinkedGuardian("보호자 사용자", "01098765432", "")));
        assertThat(created.guardianUserId()).isEqualTo(GUARDIAN_ID);
        assertThat(created.guardianEmail()).isEmpty();

        var updated = service.updateAppointment(patient(), created.id(), new AppointmentService.UpdateAppointmentCommand(
                created.version(), draftWithLinkedGuardian("보호자 사용자", "01098765432", "other@example.com")));
        assertThat(updated.guardianUserId()).isNull();
        assertThat(updated.guardianEmail()).isEqualTo("other@example.com");
    }

    @Test
    void previewBindsCareDetailsToTheFirstRequestWithoutOverwritingLaterChangesOnRetry() {
        var care = mock(PreviewCareDetailsRepository.class);
        service = new DefaultAppointmentService(appointmentRepository, profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) -> true,
                Clock.fixed(NOW, ZoneOffset.UTC), () -> "BD-ABC123", care);
        UUID requestId = UUID.randomUUID();
        var draft = draftWithOptions(scheduledDraft("2026-12-20 10:30", "2026-12-20 11:00"),
                "WALKING_AID", "ROUND_TRIP", "NONE");
        var original = new PreviewCareDetails("MALE", 60, 170, 70, List.of("질문1", "질문2"), "01000000000");
        var command = new AppointmentService.CreateAppointmentCommand(
                requestId, draft, "mvp-fixed-40000-v1", 40_000, true, original);
        service.createAppointment(patient(), command);
        appointmentRepository.matchGuideAvailable = false;
        service.createAppointment(patient(), command);

        for (PreviewCareDetails other : new PreviewCareDetails[]{
                null,
                new PreviewCareDetails("MALE", 60, 170, 70, List.of("질문2", "질문1"), "01000000000"),
                new PreviewCareDetails("MALE", 60, 170, 70, original.questions(), "01000000001"),
                new PreviewCareDetails("MALE", 60, 170, 71, original.questions(), "01000000000")}) {
            assertThatThrownBy(() -> service.createAppointment(patient(), new AppointmentService.CreateAppointmentCommand(
                    requestId, draft, "mvp-fixed-40000-v1", 40_000, true, other)))
                    .isInstanceOfSatisfying(AppointmentException.class, failure ->
                            assertThat(failure.error()).isEqualTo("appointment_idempotency_conflict"));
        }
        verify(care).insert(any(), eq(PATIENT_ID), eq(original));
        verifyNoMoreInteractions(care);
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void previewRequiresRegisteredMatchingGenderAndValidGuideBeforeInserting() {
        var source = scheduledDraft("2026-12-20 10:30", "2026-12-20 11:00");
        var walk = draftWithOptions(source, "INDEPENDENT", "ONE_WAY", "NONE");
        var preference = new AppointmentService.AppointmentDraft(
                walk.linkedParticipantName(), walk.linkedParticipantPhone(), walk.linkedParticipantEmail(),
                walk.patientConditionSummary(), walk.medicationSummary(), walk.hospitalName(),
                walk.departmentName(), walk.hospitalLatitude(), walk.hospitalLongitude(),
                walk.appointmentAt(), walk.hospitalAppointmentAt(), walk.meetingPlace(), walk.specialNotes(),
                walk.mobilitySupportCode(), walk.tripTypeCode(), "FEMALE", "BANK_TRANSFER", "NONE");
        appointmentRepository.matchGuideAvailable = false;
        for (var draft : List.of(source, preference, walk)) {
            var command = new AppointmentService.CreateAppointmentCommand(
                    UUID.randomUUID(), draft, "mvp-fixed-40000-v1", 40_000, true, null);
            assertThatThrownBy(() -> service.createAppointment(patient(), command))
                    .isInstanceOf(AppointmentException.class)
                    .hasMessageContaining(draft == source ? "휠체어" : draft == preference ? "등록된 매니저" : "진료과");
        }
        assertThat(appointmentRepository.insertCount).isZero();
        appointmentRepository.matchGuideAvailable = true;
        appointmentRepository.hasFemaleManager = true;
        var booking = service.createAppointment(patient(), new AppointmentService.CreateAppointmentCommand(
                UUID.randomUUID(), preference, "mvp-fixed-40000-v1", 40_000, true, null));
        assertThat(booking.managerGenderPreferenceCode()).isEqualTo("FEMALE");
    }

    @Test
    void newBookingsKeepTheSamePriceForEveryMobilityAndTripSelection() {
        for (String mobility : List.of("INDEPENDENT", "WALKING_AID", "WHEELCHAIR")) {
            for (String trip : List.of("ONE_WAY", "ROUND_TRIP")) {
                var created = service.createAppointment(patient(),
                        confirmedCreate(UUID.randomUUID(),
                                draftWithOptions(draft(), mobility, trip, "NONE")));
                assertThat(created.finalPrice()).isEqualTo(40_000);
                assertThat(created.optionSurchargePrice()).isZero();
                assertThat(created.couponDiscountPrice()).isZero();
            }
        }
    }

    @Test
    void oldAppCannotCreateWithoutPriceConfirmation() {
        assertThatThrownBy(() -> service.createAppointment(patient(),
                new AppointmentService.CreateAppointmentCommand(UUID.randomUUID(), draft())))
                .isInstanceOfSatisfying(AppointmentException.class, failure -> {
                    assertThat(failure.status().value()).isEqualTo(409);
                    assertThat(failure.error()).isEqualTo("appointment_price_confirmation_required");
                });
        assertThat(appointmentRepository.insertCount).isZero();
        assertThat(profileRepository.lookupCount).isZero();
    }

    @Test
    void wrongOrIncompletePriceConfirmationDoesNotCreateAnAppointment() {
        for (String version : new String[]{null, "", "mvp-fixed-40000-v0", "mvp-fixed-40000-v1"}) {
            for (Integer amount : new Integer[]{null, -1, 0, 39_999, 40_000, 69_000, 96_000}) {
                if ("mvp-fixed-40000-v1".equals(version) && Integer.valueOf(40_000).equals(amount)) {
                    continue;
                }
                assertThatThrownBy(() -> service.createAppointment(patient(),
                        new AppointmentService.CreateAppointmentCommand(
                                UUID.randomUUID(), draft(), version, amount)))
                        .isInstanceOfSatisfying(AppointmentException.class, failure ->
                                assertThat(failure.error()).isEqualTo("appointment_price_confirmation_required"));
            }
        }
        assertThat(appointmentRepository.insertCount).isZero();
        assertThat(profileRepository.lookupCount).isZero();
    }

    @Test
    void oldAppRetryOfAlreadySavedNewPriceDoesNotInsertAgain() {
        UUID requestId = UUID.randomUUID();
        var created = service.createAppointment(patient(), confirmedCreate(requestId, draft()));

        var retried = service.createAppointment(patient(),
                new AppointmentService.CreateAppointmentCommand(requestId, draft()));

        assertThat(retried.id()).isEqualTo(created.id());
        assertThat(retried.finalPrice()).isEqualTo(40_000);
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void newBookingRejectsLegacyCouponsInsteadOfSilentlyDiscounting() {
        for (String coupon : List.of("FIRST_VISIT", "FAMILY")) {
            assertThatThrownBy(() -> service.createAppointment(patient(),
                    confirmedCreate(UUID.randomUUID(),
                            draftWithOptions(draft(), "INDEPENDENT", "ONE_WAY", coupon))))
                    .isInstanceOf(AppointmentException.class)
                    .hasMessage("현재 신규 예약에는 쿠폰을 적용할 수 없습니다.");
        }
        assertThat(appointmentRepository.insertCount).isZero();
    }

    @Test
    void legacyAppointmentEditKeepsItsOriginalPriceAndCoupon() {
        appointmentRepository.current = Optional.of(
                existingAppointment("REQUESTED", 0, null, "CARD", "FAMILY"));
        var updated = service.updateAppointment(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(0,
                        draftWithOptions(draftWithMeetingPlace("별관 2층"),
                                "INDEPENDENT", "ONE_WAY", "FAMILY")));
        assertThat(updated.basePrice()).isEqualTo(69_000);
        assertThat(updated.optionSurchargePrice()).isEqualTo(37_000);
        assertThat(updated.couponDiscountPrice()).isEqualTo(10_000);
        assertThat(updated.finalPrice()).isEqualTo(96_000);
        assertThat(updated.couponCode()).isEqualTo("FAMILY");
        assertThat(updated.meetingPlace()).isEqualTo("별관 2층");
    }

    @Test
    void exactCreateRetryReturnsSavedLegacyPriceInsteadOfNewTariff() {
        UUID clientRequestId = UUID.randomUUID();
        var command = confirmedCreate(clientRequestId, draft());
        service.createAppointment(patient(), command);
        appointmentRepository.putLegacyClientRequest(clientRequestId,
                existingAppointment("REQUESTED", 0));

        var retried = service.createAppointment(patient(),
                new AppointmentService.CreateAppointmentCommand(clientRequestId, draft()));

        assertThat(retried.finalPrice()).isEqualTo(69_000);
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void legacyCouponCreateRetryRemainsValidAfterNewCouponsAreDisabled() {
        UUID clientRequestId = UUID.randomUUID();
        var legacyDraft = draftWithOptions(draft(), "WHEELCHAIR", "ROUND_TRIP", "FAMILY");
        appointmentRepository.putLegacyClientRequest(clientRequestId,
                existingAppointment("REQUESTED", 0, null, "CARD", "FAMILY"));
        // 이전 계약으로 정규화·저장된 지문을 사용한다. 신규 생성은 호출하지 않는다.
        appointmentRepository.createRequestFingerprints.put(APPOINTMENT_ID,
                AppointmentCreateFingerprint.from(new AppointmentCreateFingerprint.CreateRequest(
                        PATIENT_ID, AppUserRole.PATIENT, clientRequestId,
                        legacyDraft.linkedParticipantName(), "010-9876-5432",
                        "guardian@example.com", legacyDraft.patientConditionSummary(),
                        legacyDraft.medicationSummary(), legacyDraft.hospitalName(), legacyDraft.departmentName(),
                        legacyDraft.hospitalLatitude(), legacyDraft.hospitalLongitude(),
                        Instant.parse("2026-12-20T01:30:00Z"), null, legacyDraft.meetingPlace(),
                        legacyDraft.specialNotes(), "WHEELCHAIR", "ROUND_TRIP", "ANY", "CARD", "FAMILY")));

        var retried = service.createAppointment(patient(),
                new AppointmentService.CreateAppointmentCommand(clientRequestId, legacyDraft));

        assertThat(retried.finalPrice()).isEqualTo(96_000);
        assertThat(retried.couponCode()).isEqualTo("FAMILY");
        assertThat(appointmentRepository.insertCount).isZero();
    }

    private static AppointmentService.CreateAppointmentCommand confirmedCreate(
            UUID clientRequestId, AppointmentService.AppointmentDraft draft) {
        return new AppointmentService.CreateAppointmentCommand(
                clientRequestId, draft, "mvp-fixed-40000-v1", 40_000);
    }

    @Test
    void legacyBankTransferEditKeepsPriceWhileTermChangesAreRejected() {
        appointmentRepository.current = Optional.of(
                existingAppointment("REQUESTED", 0, null, "BANK_TRANSFER", "NONE"));
        var unchangedTerms = draftWithOptions(draftWithPaymentMethod("BANK_TRANSFER"),
                "INDEPENDENT", "ONE_WAY", "NONE");
        var updated = service.updateAppointment(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(0, unchangedTerms));
        assertThat(updated.finalPrice()).isEqualTo(69_000);
        assertThat(updated.paymentMethodCode()).isEqualTo("BANK_TRANSFER");
        assertThatThrownBy(() -> service.updateAppointment(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(updated.version(),
                        draftWithOptions(unchangedTerms, "WHEELCHAIR", "ONE_WAY", "NONE"))))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("무통장입금 예약의 결제수단·이동 조건·쿠폰·입금액은 생성 후 변경할 수 없습니다.");
        assertThat(appointmentRepository.current.orElseThrow().finalPrice()).isEqualTo(69_000);
    }

    @Test
    void existingAppointmentCannotApplyAnotherCoupon() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));
        assertThatThrownBy(() -> service.updateAppointment(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(0,
                        draftWithOptions(draft(), "INDEPENDENT", "ONE_WAY", "FIRST_VISIT"))))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("접수된 예약의 쿠폰은 변경할 수 없습니다.");
    }

    @Test
    void publicCodeCollisionIsRetriedWithANewCode() {
        var codes = new ArrayDeque<>(List.of("BD-COLLID", "BD-UNIQUE"));
        appointmentRepository.publicCodeCollisionsRemaining = 1;
        service = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) -> true,
                Clock.fixed(NOW, ZoneOffset.UTC),
                codes::removeFirst);

        var created = service.createAppointment(
                patient(),
                confirmedCreate(UUID.randomUUID(), draft()));

        assertThat(created.publicCode()).isEqualTo("BD-UNIQUE");
        assertThat(appointmentRepository.insertCount).isEqualTo(2);
    }

    @Test
    void repeatedClientRequestIdReturnsTheExistingAppointment() {
        UUID clientRequestId = UUID.fromString("c521b77c-2655-4604-9883-c92bc4d828f7");
        var command = confirmedCreate(clientRequestId, draft());

        var first = service.createAppointment(patient(), command);
        var second = service.createAppointment(patient(), command);

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void originalCreateRetryStillMatchesAfterAppointmentEdit() {
        UUID clientRequestId = UUID.fromString("61328893-eacb-4b0c-a716-8b95fbe253ee");
        var original = confirmedCreate(clientRequestId, draft());
        var created = service.createAppointment(patient(), original);

        service.updateAppointment(
                patient(),
                created.id(),
                new AppointmentService.UpdateAppointmentCommand(
                        created.version(),
                        draftWithMeetingPlace("별관 2층")));

        var retried = service.createAppointment(patient(), original);

        assertThat(retried.id()).isEqualTo(created.id());
        assertThat(retried.meetingPlace()).isEqualTo("별관 2층");
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void exactCreateRetryDoesNotResolveChangedProfilesAgain() {
        UUID clientRequestId = UUID.fromString("94ecb4f3-7a6c-4458-af68-8ec78a984d45");
        var command = confirmedCreate(clientRequestId, draft());
        var created = service.createAppointment(patient(), command);
        int lookupCountAfterCreate = profileRepository.lookupCount;
        profileRepository.add(new AppUserProfile(
                PATIENT_ID,
                AppUserRole.PATIENT,
                "변경된 환자",
                "changed-patient@example.com",
                "010-0000-0001"));
        profileRepository.add(new AppUserProfile(
                GUARDIAN_ID,
                AppUserRole.GUARDIAN,
                "변경된 보호자",
                "changed-guardian@example.com",
                "010-0000-0002"));

        var retried = service.createAppointment(patient(), command);

        assertThat(retried.id()).isEqualTo(created.id());
        assertThat(retried.patientName()).isEqualTo("환자 사용자");
        assertThat(retried.guardianName()).isEqualTo("보호자 사용자");
        assertThat(profileRepository.lookupCount).isEqualTo(lookupCountAfterCreate);
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void exactCreateRetryAfterAppointmentTimeReturnsExisting() {
        UUID clientRequestId = UUID.fromString("de0e43fb-7333-4f7c-8c05-a72eff342faf");
        var command = confirmedCreate(clientRequestId, draft());
        var created = service.createAppointment(patient(), command);
        var laterService = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) -> true,
                Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC));

        var retried = laterService.createAppointment(patient(), command);

        assertThat(retried.id()).isEqualTo(created.id());
        assertThat(appointmentRepository.insertCount).isEqualTo(1);
    }

    @Test
    void editedValuesCannotReuseTheOriginalCreateRequestId() {
        UUID clientRequestId = UUID.fromString("81434b49-5475-4437-80bf-df60269981ef");
        var created = service.createAppointment(
                patient(),
                confirmedCreate(clientRequestId, draft()));
        AppointmentService.AppointmentDraft editedDraft = draftWithMeetingPlace("별관 2층");
        service.updateAppointment(
                patient(),
                created.id(),
                new AppointmentService.UpdateAppointmentCommand(created.version(), editedDraft));

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(clientRequestId, editedDraft)))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("같은 clientRequestId를 다른 예약 내용으로 다시 사용할 수 없습니다.");
    }

    @Test
    void legacyCreateWithoutFingerprintFailsClosed() {
        UUID clientRequestId = UUID.fromString("d4c8eacf-c830-4568-aabb-4dc19696a540");
        appointmentRepository.putLegacyClientRequest(
                clientRequestId,
                existingAppointment("REQUESTED", 0));

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(clientRequestId, draft())))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("같은 clientRequestId를 다른 예약 내용으로 다시 사용할 수 없습니다.");
    }

    @Test
    void bankTransferAppointmentStartsInAwaitingDeposit() {
        var created = service.createAppointment(
                patient(),
                confirmedCreate(
                        UUID.randomUUID(),
                        draftWithPaymentMethod("BANK_TRANSFER")));

        assertThat(created.paymentMethodCode()).isEqualTo("BANK_TRANSFER");
        assertThat(created.paymentStatusCode()).isEqualTo("AWAITING_DEPOSIT");
    }

    @Test
    void repeatedClientRequestIdRejectsDifferentPaymentMethod() {
        UUID clientRequestId = UUID.fromString("ecda4a53-fc5f-4128-98c6-6030acb19b08");
        service.createAppointment(
                patient(),
                confirmedCreate(clientRequestId, draft()));

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(
                        clientRequestId,
                        draftWithPaymentMethod("BANK_TRANSFER"))))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("같은 clientRequestId를 다른 예약 내용으로 다시 사용할 수 없습니다.");
    }

    @Test
    void repeatedClientRequestIdRejectsDifferentResolvedGuardian() {
        UUID clientRequestId = UUID.fromString("193833c4-709a-487d-8310-32cab93888ce");
        service.createAppointment(
                patient(),
                confirmedCreate(clientRequestId, draft()));

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(
                        clientRequestId,
                        draftWithLinkedGuardian(
                                "다른 보호자",
                                "010-2222-3333",
                                "other-guardian@example.com"))))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("같은 clientRequestId를 다른 예약 내용으로 다시 사용할 수 없습니다.");
    }

    @Test
    void bankTransferPaymentMethodCannotChangeDuringAppointmentEdit() {
        var created = service.createAppointment(
                patient(),
                confirmedCreate(
                        UUID.randomUUID(),
                        draftWithPaymentMethod("BANK_TRANSFER")));

        assertThatThrownBy(() -> service.updateAppointment(
                patient(),
                created.id(),
                new AppointmentService.UpdateAppointmentCommand(created.version(), draft())))
                .isInstanceOf(AppointmentException.class)
                .hasMessage("무통장입금 예약의 결제수단·이동 조건·쿠폰·입금액은 생성 후 변경할 수 없습니다.");
    }

    @Test
    void managerCanReadAssignedAppointmentList() {
        var manager = new AppUserRepository.AppUser(
                UUID.randomUUID(),
                "manager-firebase-uid",
                AppUserRole.MANAGER);

        assertThat(service.getMyAppointments(manager)).isEmpty();
    }

    @Test
    void assignedManagerProfileIsIncludedInAppointmentView() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1, MANAGER_ID));

        var appointment = service.getAppointment(patient(), APPOINTMENT_ID);

        assertThat(appointment.publicCode()).isEqualTo("BD-LEGACY");
        assertThat(appointment.managerUserId()).isEqualTo(MANAGER_ID);
        assertThat(appointment.managerName()).isEqualTo("매니저 사용자");
        assertThat(appointment.managerEmail()).isEqualTo("manager@example.com");
        assertThat(appointment.managerPhone()).isEqualTo("010-5555-7777");
    }

    @Test
    void assignedManagerCanReadCareDetailsBeforeCareEnds() {
        appointmentRepository.current = Optional.of(existingAppointment("IN_PROGRESS", 1, MANAGER_ID));

        var appointment = service.getAppointment(manager(), APPOINTMENT_ID);

        assertThat(appointment.specialNotes()).isEqualTo("진료 20분 전 도착");
        assertThat(appointment.patientConditionSummary()).isEqualTo("휠체어 이동 지원 필요");
        assertThat(appointment.medicationSummary()).isEqualTo("아침 약 복용");
        assertThat(appointment.mobilitySupportCode()).isEqualTo("INDEPENDENT");
    }

    @Test
    void canceledAppointmentShowsOnlyCancellationCategoryAndNoPatientContactsToManager() {
        appointmentRepository.current = Optional.of(existingAppointment("CANCELED", 2, MANAGER_ID));
        appointmentRepository.cancellation = new AppointmentService.CancellationView(
                "PATIENT", "HEALTH", null, NOW.toString());
        var row = service.getAppointment(manager(), APPOINTMENT_ID);
        assertThat(row.cancellation().reasonCode()).isEqualTo("HEALTH");
        assertThat(row.patientUserId()).isNull();
        assertThat(row.guardianUserId()).isNull();
        assertThat(row.patientPhone()).isEmpty();
        assertThat(row.guardianPhone()).isEmpty();
        assertThat(row.meetingPlace()).isEmpty();
        assertThat(row.specialNotes()).isEmpty();
        assertThat(row.patientConditionSummary()).isEmpty();
        assertThat(row.medicationSummary()).isEmpty();
        assertThat(service.getAppointment(patient(), APPOINTMENT_ID).patientName()).isNotEmpty();
    }

    @Test
    void assignedManagerCannotReadCareDetailsAfterCareBoundary() {
        appointmentRepository.current = Optional.of(existingAppointment("IN_PROGRESS", 1, MANAGER_ID));
        appointmentRepository.careEnded = true;

        var appointment = service.getAppointment(manager(), APPOINTMENT_ID);

        assertThat(appointment.specialNotes()).isEmpty();
        assertThat(appointment.patientConditionSummary()).isEmpty();
        assertThat(appointment.medicationSummary()).isEmpty();
        assertThat(appointment.mobilitySupportCode()).isEmpty();
        assertThat(appointment.patientName()).isEqualTo("환자 사용자");
        assertThat(appointment.hospitalName()).isEqualTo("서울대학교병원");
        assertThat(appointment.status()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void patientRetainsCareDetailsAfterCareBoundary() {
        appointmentRepository.current = Optional.of(existingAppointment("IN_PROGRESS", 1, MANAGER_ID));
        appointmentRepository.careEnded = true;

        var appointment = service.getAppointment(patient(), APPOINTMENT_ID);

        assertThat(appointment.specialNotes()).isEqualTo("진료 20분 전 도착");
        assertThat(appointment.patientConditionSummary()).isEqualTo("휠체어 이동 지원 필요");
        assertThat(appointment.medicationSummary()).isEqualTo("아침 약 복용");
        assertThat(appointment.mobilitySupportCode()).isEqualTo("INDEPENDENT");
    }

    @Test
    void linkedParticipantCannotReadRequesterPublicCode() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));

        var appointment = service.getAppointment(guardian(), APPOINTMENT_ID);
        var listedAppointment = service.getMyAppointments(guardian()).getFirst();

        assertThat(appointment.publicCode()).isEmpty();
        assertThat(listedAppointment.publicCode()).isEmpty();
    }

    @Test
    void assignedManagerCanReadPublicCode() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1, MANAGER_ID));

        var appointment = service.getAppointment(manager(), APPOINTMENT_ID);

        assertThat(appointment.publicCode()).isEqualTo("BD-LEGACY");
    }

    @Test
    void unassignedManagerCannotReadAppointmentOrPublicCode() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1, MANAGER_ID));
        var unassignedManager = new AppUserRepository.AppUser(
                UUID.randomUUID(),
                "unassigned-manager-firebase-uid",
                AppUserRole.MANAGER);

        assertThatThrownBy(() -> service.getAppointment(unassignedManager, APPOINTMENT_ID))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_permission_denied");
    }

    @Test
    void managerCannotUsePatientAppointmentWriteApi() {
        var manager = new AppUserRepository.AppUser(
                UUID.randomUUID(),
                "manager-firebase-uid",
                AppUserRole.MANAGER);

        assertThatThrownBy(() -> service.createAppointment(
                manager,
                confirmedCreate(UUID.randomUUID(), draft())))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_role_not_supported");
    }

    @Test
    void guardianCannotCreateAppointmentOrResolvePatientProfile() {
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        assertThatThrownBy(() -> service.createAppointment(
                guardian,
                confirmedCreate(UUID.randomUUID(), draft())))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("guardian_appointment_creation_not_supported");
        assertThat(appointmentRepository.insertCount).isZero();
        assertThat(profileRepository.lookupCount).isZero();
    }

    @Test
    void guardianAppointmentViewContainsOnlyScheduleAndHospitalFields() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        var view = service.getAppointment(guardian, APPOINTMENT_ID);

        assertThat(view.hospitalName()).isEqualTo("서울대학교병원");
        assertThat(view.departmentName()).isEqualTo("내과");
        assertThat(view.appointmentAt()).isNotBlank();
        assertThat(view.meetingPlace()).isEmpty();
        assertThat(view.status()).isEqualTo("REQUESTED");
        assertThat(view.legacyFirestoreId()).isEmpty();
        assertThat(view.patientUserId()).isNull();
        assertThat(view.guardianUserId()).isNull();
        assertThat(view.managerUserId()).isNull();
        assertThat(view.patientName()).isEmpty();
        assertThat(view.patientPhone()).isEmpty();
        assertThat(view.patientEmail()).isEmpty();
        assertThat(view.guardianName()).isEmpty();
        assertThat(view.managerName()).isEmpty();
        assertThat(view.specialNotes()).isEmpty();
        assertThat(view.patientConditionSummary()).isEmpty();
        assertThat(view.medicationSummary()).isEmpty();
        assertThat(view.paymentMethodCode()).isEmpty();
        assertThat(view.couponCode()).isEmpty();
        assertThat(view.paymentApprovalCode()).isEmpty();
        assertThat(view.finalPrice()).isZero();
        assertThat(profileRepository.lookupCount).isZero();
    }

    @Test
    void guardianCannotUpdateAppointmentOrResolveProfiles() {
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        assertThatThrownBy(() -> service.updateAppointment(
                guardian,
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(0, draft())))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("guardian_appointment_mutation_not_supported");
        assertThat(profileRepository.lookupCount).isZero();
    }

    @Test
    void participantFromAnotherAppointmentIsRejected() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));
        var otherPatient = new AppUserRepository.AppUser(
                OTHER_PATIENT_ID,
                "other-patient",
                AppUserRole.PATIENT);

        assertThatThrownBy(() -> service.getAppointment(otherPatient, APPOINTMENT_ID))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_permission_denied");
    }

    @Test
    void guardianRelationshipWithoutExplicitConsentIsRejected() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);
        var failClosedService = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) -> false,
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThatThrownBy(() -> failClosedService.getAppointment(guardian, APPOINTMENT_ID))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_permission_denied");
    }

    @Test
    void staleVersionIsRejectedBeforeUpdate() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 3));

        assertThatThrownBy(() -> service.updateAppointment(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(2, draft())))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_version_conflict");
    }

    @Test
    void guardianUpdateIsRejectedBeforeParticipantRelinking() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 0));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);
        AppointmentService.AppointmentDraft differentPatient = new AppointmentService.AppointmentDraft(
                "다른 환자",
                "010-1111-2222",
                "different@example.com",
                "보행 지원 필요",
                "",
                "서울대학교병원",
                "내과",
                37.5796,
                126.9990,
                "2026-12-20 10:30",
                null,
                "본관 1층",
                "",
                "WALKING_AID",
                "ONE_WAY",
                "ANY",
                "CARD",
                "NONE");

        assertThatThrownBy(() -> service.updateAppointment(
                guardian,
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentCommand(0, differentPatient)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("guardian_appointment_mutation_not_supported");
    }

    @Test
    void guardianCannotCancelAppointmentEvenWithAppointmentScope() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1));
        RecordingConsentAccess consentAccess = new RecordingConsentAccess();
        var guardianService = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                consentAccess,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        assertThatThrownBy(() -> guardianService.cancelAppointment(guardian, APPOINTMENT_ID, 1))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("guardian_appointment_mutation_not_supported");
        assertThat(appointmentRepository.current.orElseThrow().status()).isEqualTo("MATCHED");
        assertThat(appointmentRepository.sessionCanceled).isFalse();
        assertThat(consentAccess.finalizedAppointmentId).isNull();
    }

    @Test
    void instructionsRejectNonOwnersLateWritesAndInvalidFields() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 4));
        var command = new AppointmentService.UpdateInstructionsCommand(4, "요약", "", "");
        for (AppUserRole role : new AppUserRole[]{AppUserRole.PATIENT, AppUserRole.GUARDIAN, AppUserRole.MANAGER}) {
            var other = new AppUserRepository.AppUser(GUARDIAN_ID, "not-patient", role);
            assertThatThrownBy(() -> service.updateInstructions(other, APPOINTMENT_ID, command))
                    .isInstanceOf(AppointmentException.class);
        }
        for (var invalid : java.util.List.of(
                new AppointmentService.UpdateInstructionsCommand(4, "  ", "", ""),
                new AppointmentService.UpdateInstructionsCommand(4, "요약", null, ""),
                new AppointmentService.UpdateInstructionsCommand(4, "요약", "약".repeat(2001), ""),
                new AppointmentService.UpdateInstructionsCommand(4, "요약", "", "긴".repeat(2001)))) {
            assertThatThrownBy(() -> service.updateInstructions(patient(), APPOINTMENT_ID, invalid))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            e -> assertThat(e.error()).isEqualTo("invalid_appointment_request"));
        }
        for (String state : new String[]{"MATCHED", "IN_PROGRESS", "COMPLETED", "CANCELED"}) {
            appointmentRepository.current = Optional.of(existingAppointment(state, 4));
            assertThatThrownBy(() -> service.updateInstructions(patient(), APPOINTMENT_ID, command))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            e -> assertThat(e.error()).isEqualTo("appointment_state_conflict"));
        }
        assertThat(appointmentRepository.attemptedInstructions).isNull();
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 4));
        assertThatThrownBy(() -> service.updateInstructions(patient(), APPOINTMENT_ID, command))
                .isInstanceOfSatisfying(AppointmentException.class,
                        e -> assertThat(e.error()).isEqualTo("appointment_version_conflict"));
        assertThat(appointmentRepository.attemptedInstructions).isEqualTo(command);
    }

    @Test
    void cancellationReasonSurvivesReloadOnlyAfterSuccessfulVersionCheck() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 4));
        assertThatThrownBy(() -> service.cancelWithReason(patient(), APPOINTMENT_ID,
                new CancellationRequest(3, "OTHER", "이전 요청"))).isInstanceOf(AppointmentException.class);
        assertThat(appointmentRepository.cancellation).isNull();
        var response = service.cancelWithReason(patient(), APPOINTMENT_ID,
                new CancellationRequest(4, "OTHER", "  변경 사유  "));
        assertThat(response.cancellation()).isEqualTo(
                new AppointmentService.CancellationView("PATIENT", "OTHER", "변경 사유", NOW.toString()));
        assertThat(service.getAppointment(patient(), APPOINTMENT_ID).cancellation()).isEqualTo(response.cancellation());
    }

    @Test
    void bothPatientCancellationRoutesCloseAtSeoulMidnightTwoCalendarDaysBeforeMeeting() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1));
        var midnight = new DefaultAppointmentService(appointmentRepository, profileRepository,
                (user, appointment, patient, guardian, scope) -> true,
                Clock.fixed(Instant.parse("2026-12-17T15:00:00Z"), ZoneOffset.UTC));
        assertThatThrownBy(() -> midnight.cancelAppointment(patient(), APPOINTMENT_ID, 1))
                .isInstanceOf(AppointmentException.class);
        assertThatThrownBy(() -> midnight.cancelWithReason(patient(), APPOINTMENT_ID,
                new CancellationRequest(1, "OTHER", "기한 이후"))).isInstanceOf(AppointmentException.class);
        assertThat(appointmentRepository.sessionCanceled).isFalse();
        assertThat(appointmentRepository.cancellation).isNull();
        var previous = new DefaultAppointmentService(appointmentRepository, profileRepository,
                (user, appointment, patient, guardian, scope) -> true,
                Clock.fixed(Instant.parse("2026-12-17T14:59:59Z"), ZoneOffset.UTC));
        assertThat(previous.cancelAppointment(patient(), APPOINTMENT_ID, 1).status()).isEqualTo("CANCELED");
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 2));
        assertThat(midnight.cancelAppointment(patient(), APPOINTMENT_ID, 2).status()).isEqualTo("CANCELED");
    }

    @Test
    void matchedAppointmentCancellationAlsoCancelsTheActiveSession() {
        appointmentRepository.current = Optional.of(existingAppointment("MATCHED", 1));

        var canceled = service.cancelAppointment(patient(), APPOINTMENT_ID, 1);

        assertThat(canceled.status()).isEqualTo("CANCELED");
        assertThat(appointmentRepository.sessionCanceled).isTrue();
    }

    @Test
    void requestedAppointmentCanBeCanceled() {
        appointmentRepository.current = Optional.of(existingAppointment("REQUESTED", 4));
        RecordingConsentAccess consentAccess = new RecordingConsentAccess();
        var cancellationService = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                consentAccess,
                Clock.fixed(NOW, ZoneOffset.UTC));

        var canceled = cancellationService.cancelAppointment(patient(), APPOINTMENT_ID, 4);

        assertThat(canceled.status()).isEqualTo("CANCELED");
        assertThat(canceled.version()).isEqualTo(5);
        assertThat(consentAccess.finalizedAppointmentId).isEqualTo(APPOINTMENT_ID);
        assertThat(consentAccess.careEndedAt).isEqualTo(NOW);
    }

    @Test
    void profileBackfillIsRequiredBeforeCreatingAppointments() {
        profileRepository.profiles.put(PATIENT_ID, new AppUserProfile(
                PATIENT_ID,
                AppUserRole.PATIENT,
                "",
                "",
                ""));

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(UUID.randomUUID(), draft())))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_profile_not_ready");
    }

    @Test
    void appointmentTimeMustBeInTheFuture() {
        AppointmentService.AppointmentDraft pastDraft = new AppointmentService.AppointmentDraft(
                "보호자 사용자",
                "010-9876-5432",
                "guardian@example.com",
                "",
                "",
                "서울대학교병원",
                "내과",
                37.5796,
                126.9990,
                "2026-07-17 10:30",
                null,
                "본관 1층",
                "",
                "INDEPENDENT",
                "ONE_WAY",
                "ANY",
                "CARD",
                "NONE");

        assertThatThrownBy(() -> service.createAppointment(
                patient(),
                confirmedCreate(UUID.randomUUID(), pastDraft)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("invalid_appointment_request");
    }

    @Test
    void participantReadsEmptyFollowUpBeforeFirstSave() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));

        var followUp = service.getAppointmentFollowUp(patient(), APPOINTMENT_ID);

        assertThat(followUp.appointmentRequestId()).isEqualTo(APPOINTMENT_ID);
        assertThat(followUp.reviewRatingCode()).isEmpty();
        assertThat(followUp.version()).isZero();
    }

    @Test
    void guardianNeedsReportScopeInAdditionToAppointmentForFollowUp() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));
        var appointmentOnlyService = new DefaultAppointmentService(
                appointmentRepository,
                profileRepository,
                (appUser, appointmentId, patientUserId, guardianUserId, scope) ->
                        scope == com.bodeul.core.consent.AdultPatientGuardianSharingPolicy
                                .InformationScope.APPOINTMENT,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        assertThatThrownBy(() -> appointmentOnlyService.getAppointmentFollowUp(
                guardian,
                APPOINTMENT_ID))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_permission_denied");
    }

    @Test
    void participantSavesFollowUpActionsWithOptimisticVersion() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));

        var review = service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        0, "excellent", null, null, null, null));
        var settlement = service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        review.version(), null, "NEEDS_HELP", "결제 내역 확인 요청", null, null));

        assertThat(settlement.reviewRatingCode()).isEqualTo("excellent");
        assertThat(settlement.settlementFollowUpStatus()).isEqualTo("NEEDS_HELP");
        assertThat(settlement.settlementFollowUpNote()).isEqualTo("결제 내역 확인 요청");
        assertThat(settlement.version()).isEqualTo(2);
    }

    @Test
    void patientStarsDoNotCopyOrReplaceTheOverallRatingOrSettlement() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3, manager().id()));
        var overall = service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(0, "good", null, null, null, null));
        assertThat(overall.reviewStars()).isNull();
        var stars = new AppointmentService.ReviewStars(4, 5, 2);
        var command = new AppointmentService.UpdateAppointmentFollowUpCommand(
                overall.version(), null, null, null, null, stars);
        var updated = service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID, command);
        assertThat(updated.reviewRatingCode()).isEqualTo("good");
        assertThat(updated.reviewSavedAt()).isEqualTo(overall.reviewSavedAt());
        assertThat(updated.reviewStars()).isEqualTo(stars);
        service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(2, null, "NEEDS_HELP", "문의", null, null));
        assertThat(service.getAppointmentFollowUp(patient(), APPOINTMENT_ID).reviewStars()).isEqualTo(stars);
        assertThat(service.getAppointmentFollowUp(manager(), APPOINTMENT_ID).reviewStars()).isNull();
        assertThat(service.getAppointmentFollowUp(guardian(), APPOINTMENT_ID).reviewStars()).isNull();
        assertThatThrownBy(() -> service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID, command))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_version_conflict");
        assertThat(service.getAppointmentFollowUp(patient(), APPOINTMENT_ID).settlementFollowUpNote())
                .isEqualTo("문의");
    }

    @Test
    void starsAreRestrictedToThePatientAndCompletedAppointments() {
        var stars = new AppointmentService.ReviewStars(1, 3, 5);
        var command = new AppointmentService.UpdateAppointmentFollowUpCommand(0, null, null, null, null, stars);
        appointmentRepository.current = Optional.of(existingAppointment("ASSIGNED", 1, manager().id()));
        assertThatThrownBy(() -> service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID, command))
                .isInstanceOf(AppointmentException.class);
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 2, manager().id()));
        for (var other : java.util.List.of(guardian(), manager(),
                new AppUserRepository.AppUser(UUID.randomUUID(), "other", AppUserRole.PATIENT))) {
            assertThatThrownBy(() -> service.updateAppointmentFollowUp(other, APPOINTMENT_ID, command))
                    .isInstanceOf(AppointmentException.class);
        }
        var saved = service.updateAppointmentFollowUp(patient(), APPOINTMENT_ID, command);
        assertThat(saved.reviewRatingCode()).isEmpty();
        assertThat(saved.reviewSavedAt()).isEmpty();
        assertThat(saved.reviewStars()).isEqualTo(stars);
    }

    @Test
    void guardianCannotWriteFollowUpEvenWithReportScope() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));
        var guardian = new AppUserRepository.AppUser(
                GUARDIAN_ID,
                "guardian-firebase-uid",
                AppUserRole.GUARDIAN);

        assertThatThrownBy(() -> service.updateAppointmentFollowUp(
                guardian,
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        0, "excellent", null, null, null, null)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("guardian_appointment_mutation_not_supported");
        assertThat(appointmentRepository.followUp).isEmpty();
    }

    @Test
    void followUpWriteRequiresCompletedAppointment() {
        appointmentRepository.current = Optional.of(existingAppointment("IN_PROGRESS", 3));

        assertThatThrownBy(() -> service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        0, "good", null, null, null, null)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_state_conflict");
    }

    @Test
    void staleFollowUpVersionIsRejected() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));
        appointmentRepository.followUp = Optional.of(new AppointmentFollowUpRecord(
                APPOINTMENT_ID,
                "good",
                NOW,
                "",
                "",
                null,
                "",
                null,
                null,
                2));

        assertThatThrownBy(() -> service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        1, "excellent", null, null, null, null)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("appointment_version_conflict");
    }

    @Test
    void supportEscalationWriteIsRejectedAndLegacyValueRemainsReadable() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));
        appointmentRepository.followUp = Optional.of(new AppointmentFollowUpRecord(
                APPOINTMENT_ID,
                "good",
                NOW,
                "",
                "",
                null,
                "DIALED_119",
                NOW,
                null,
                2));

        assertThat(service.getAppointmentFollowUp(patient(), APPOINTMENT_ID)
                .supportEscalationStatus()).isEqualTo("DIALED_119");
        assertThatThrownBy(() -> service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        2, "excellent", null, null, "GUIDE_VIEWED", null)))
                .isInstanceOf(AppointmentException.class)
                .extracting(exception -> ((AppointmentException) exception).error())
                .isEqualTo("support_escalation_not_supported");
        assertThat(appointmentRepository.followUp).get()
                .extracting(AppointmentFollowUpRecord::supportEscalationStatus)
                .isEqualTo("DIALED_119");
        assertThat(appointmentRepository.followUp).get()
                .extracting(AppointmentFollowUpRecord::version)
                .isEqualTo(2L);
    }

    @Test
    void reviewUpdatePreservesLegacySupportEscalationColumns() {
        appointmentRepository.current = Optional.of(existingAppointment("COMPLETED", 3));
        appointmentRepository.followUp = Optional.of(new AppointmentFollowUpRecord(
                APPOINTMENT_ID,
                "good",
                NOW,
                "",
                "",
                null,
                "MANAGER_CALLED",
                NOW,
                null,
                2));

        var updated = service.updateAppointmentFollowUp(
                patient(),
                APPOINTMENT_ID,
                new AppointmentService.UpdateAppointmentFollowUpCommand(
                        2, "excellent", null, null, null, null));

        assertThat(updated.reviewRatingCode()).isEqualTo("excellent");
        assertThat(updated.supportEscalationStatus()).isEqualTo("MANAGER_CALLED");
        assertThat(updated.supportEscalatedAt()).isNotEmpty();
        assertThat(updated.version()).isEqualTo(3L);
    }

    private AppUserRepository.AppUser patient() {
        return new AppUserRepository.AppUser(PATIENT_ID, "patient-firebase-uid", AppUserRole.PATIENT);
    }

    private AppUserRepository.AppUser guardian() {
        return new AppUserRepository.AppUser(GUARDIAN_ID, "guardian-firebase-uid", AppUserRole.GUARDIAN);
    }

    private AppUserRepository.AppUser manager() {
        return new AppUserRepository.AppUser(MANAGER_ID, "manager-firebase-uid", AppUserRole.MANAGER);
    }

    @Test
    void scheduleKeepsLegacyTimeAndValidatesHospitalTimeInSeoul() {
        assertThat(service.createAppointment(patient(), confirmedCreate(UUID.randomUUID(), draft()))
                .hospitalAppointmentAt()).isNull();
        String meeting = "2026-12-20 23:55";
        for (String invalid : List.of("", "2026-12-20 23:50", "2026-12-21 00:00", "2026-12-20 24:00")) {
            assertThatThrownBy(() -> service.createAppointment(patient(),
                    confirmedCreate(UUID.randomUUID(), scheduledDraft(meeting, invalid))))
                    .isInstanceOfSatisfying(AppointmentException.class, error -> assertThat(error.status().value()).isEqualTo(400));
        }
        var atMeeting = service.createAppointment(patient(),
                confirmedCreate(UUID.randomUUID(), scheduledDraft(meeting, meeting)));
        assertThat(atMeeting.hospitalAppointmentAt()).isEqualTo(meeting);
        assertThat(atMeeting.appointmentAt()).isEqualTo(meeting);
    }

    @Test
    void hospitalTimeIsPartOfCreateReplayAndCannotBeLeftBehindWhenMoving() {
        UUID request = UUID.randomUUID();
        var first = confirmedCreate(request, scheduledDraft("2026-12-20 10:30", "2026-12-20 11:05"));
        var created = service.createAppointment(patient(), first);
        assertThat(service.createAppointment(patient(), first)).isEqualTo(created);
        assertThatThrownBy(() -> service.createAppointment(patient(),
                confirmedCreate(request, scheduledDraft("2026-12-20 10:30", "2026-12-20 11:10"))))
                .isInstanceOf(AppointmentException.class);
        assertThatThrownBy(() -> service.updateAppointment(patient(), created.id(),
                new AppointmentService.UpdateAppointmentCommand(created.version(), scheduledDraft("2026-12-20 10:40", null))))
                .isInstanceOf(AppointmentException.class).hasMessageContaining("병원 예약 시간");
        var changed = service.updateAppointment(patient(), created.id(),
                new AppointmentService.UpdateAppointmentCommand(created.version(),
                        scheduledDraft("2026-12-20 10:40", "2026-12-20 11:15")));
        assertThat(changed.appointmentAt()).isEqualTo("2026-12-20 10:40");
        assertThat(changed.hospitalAppointmentAt()).isEqualTo("2026-12-20 11:15");
    }

    private AppointmentService.AppointmentDraft draft() {
        return scheduledDraft("2026-12-20 10:30", null);
    }

    private AppointmentService.AppointmentDraft scheduledDraft(String meeting, String hospital) {
        return new AppointmentService.AppointmentDraft(
                "보호자 사용자",
                "01098765432",
                "GUARDIAN@example.com",
                "휠체어 이동 지원 필요",
                "아침 약 복용",
                "서울대학교병원",
                "내과",
                37.5796,
                126.9990,
                meeting,
                hospital,
                "본관 1층",
                "진료 20분 전 도착",
                "WHEELCHAIR",
                "ROUND_TRIP",
                "ANY",
                "CARD",
                "NONE");
    }

    private AppointmentService.AppointmentDraft draftWithOptions(
            AppointmentService.AppointmentDraft source, String mobility, String trip, String coupon) {
        return new AppointmentService.AppointmentDraft(
                source.linkedParticipantName(), source.linkedParticipantPhone(), source.linkedParticipantEmail(),
                source.patientConditionSummary(), source.medicationSummary(), source.hospitalName(),
                source.departmentName(), source.hospitalLatitude(), source.hospitalLongitude(),
                source.appointmentAt(), source.hospitalAppointmentAt(), source.meetingPlace(), source.specialNotes(), mobility, trip,
                source.managerGenderPreferenceCode(), source.paymentMethodCode(), coupon);
    }

    private AppointmentService.AppointmentDraft draftWithPaymentMethod(String paymentMethodCode) {
        AppointmentService.AppointmentDraft source = draft();
        return new AppointmentService.AppointmentDraft(
                source.linkedParticipantName(),
                source.linkedParticipantPhone(),
                source.linkedParticipantEmail(),
                source.patientConditionSummary(),
                source.medicationSummary(),
                source.hospitalName(),
                source.departmentName(),
                source.hospitalLatitude(),
                source.hospitalLongitude(),
                source.appointmentAt(),
                source.hospitalAppointmentAt(),
                source.meetingPlace(),
                source.specialNotes(),
                source.mobilitySupportCode(),
                source.tripTypeCode(),
                source.managerGenderPreferenceCode(),
                paymentMethodCode,
                source.couponCode());
    }

    private AppointmentService.AppointmentDraft draftWithMeetingPlace(String meetingPlace) {
        AppointmentService.AppointmentDraft source = draft();
        return new AppointmentService.AppointmentDraft(
                source.linkedParticipantName(),
                source.linkedParticipantPhone(),
                source.linkedParticipantEmail(),
                source.patientConditionSummary(),
                source.medicationSummary(),
                source.hospitalName(),
                source.departmentName(),
                source.hospitalLatitude(),
                source.hospitalLongitude(),
                source.appointmentAt(),
                source.hospitalAppointmentAt(),
                meetingPlace,
                source.specialNotes(),
                source.mobilitySupportCode(),
                source.tripTypeCode(),
                source.managerGenderPreferenceCode(),
                source.paymentMethodCode(),
                source.couponCode());
    }

    private AppointmentService.AppointmentDraft draftWithLinkedGuardian(
            String name,
            String phone,
            String email) {
        AppointmentService.AppointmentDraft source = draft();
        return new AppointmentService.AppointmentDraft(
                name,
                phone,
                email,
                source.patientConditionSummary(),
                source.medicationSummary(),
                source.hospitalName(),
                source.departmentName(),
                source.hospitalLatitude(),
                source.hospitalLongitude(),
                source.appointmentAt(),
                source.hospitalAppointmentAt(),
                source.meetingPlace(),
                source.specialNotes(),
                source.mobilitySupportCode(),
                source.tripTypeCode(),
                source.managerGenderPreferenceCode(),
                source.paymentMethodCode(),
                source.couponCode());
    }

    private AppointmentRecord existingAppointment(String status, long version) {
        return existingAppointment(status, version, null);
    }

    private AppointmentRecord existingAppointment(String status, long version, UUID managerUserId) {
        return existingAppointment(status, version, managerUserId, "CARD", "NONE");
    }

    private AppointmentRecord existingAppointment(
            String status, long version, UUID managerUserId, String paymentMethod, String coupon) {
        return new AppointmentRecord(
                APPOINTMENT_ID,
                "legacy-firestore-id",
                "BD-LEGACY",
                PATIENT_ID,
                GUARDIAN_ID,
                managerUserId,
                PATIENT_ID,
                AppUserRole.PATIENT,
                new AppointmentRepository.ParticipantSnapshot(
                        "환자 사용자", "010-1234-5678", "patient@example.com"),
                new AppointmentRepository.ParticipantSnapshot(
                        "보호자 사용자", "010-9876-5432", "guardian@example.com"),
                "서울대학교병원",
                "내과",
                37.5796,
                126.9990,
                Instant.parse("2026-12-20T01:30:00Z"),
                null,
                "본관 1층",
                "진료 20분 전 도착",
                "휠체어 이동 지원 필요",
                "아침 약 복용",
                "INDEPENDENT",
                "ONE_WAY",
                "ANY",
                status,
                69_000,
                "FAMILY".equals(coupon) ? 37_000 : 0,
                "FAMILY".equals(coupon) ? 10_000 : 0,
                "FAMILY".equals(coupon) ? 96_000 : 69_000,
                paymentMethod,
                coupon,
                "PENDING",
                "",
                null,
                "",
                null,
                version);
    }

    private final class FakeAppointmentRepository implements AppointmentRepository {
        private Optional<AppointmentRecord> current = Optional.empty();
        private Optional<AppointmentFollowUpRecord> followUp = Optional.empty();
        private final Map<String, AppointmentRecord> byClientRequest = new HashMap<>();
        private final Map<UUID, String> createRequestFingerprints = new HashMap<>();
        private int insertCount;
        private int publicCodeCollisionsRemaining;
        private boolean sessionCanceled;
        private boolean careEnded;

        @Override
        public List<AppointmentRecord> findAllForParticipant(UUID userId, AppUserRole role) {
            return current.stream().toList();
        }

        @Override
        public Optional<AppointmentRecord> findById(UUID appointmentId) {
            return current.filter(appointment -> appointment.id().equals(appointmentId));
        }

        @Override
        public Optional<AppointmentRecord> findByClientRequestId(
                UUID requesterUserId,
                UUID clientRequestId) {
            return Optional.ofNullable(byClientRequest.get(requesterUserId + ":" + clientRequestId));
        }

        @Override
        public Optional<String> findCreateRequestFingerprint(UUID appointmentId) {
            return Optional.ofNullable(createRequestFingerprints.get(appointmentId));
        }

        @Override
        public boolean hasHospitalTime() { return true; }

        boolean matchGuideAvailable = true;
        boolean hasFemaleManager;

        @Override
        public boolean hasPreviewMatchingGender(String gender) {
            return hasFemaleManager && "FEMALE".equals(gender);
        }

        @Override
        public boolean hasMatchGuide(String hospital, String department) {
            return matchGuideAvailable && "서울대학교병원".equals(hospital) && "내과".equals(department);
        }

        @Override
        public boolean hasCareEnded(UUID appointmentId) {
            return careEnded;
        }

        @Override
        public Optional<AppointmentRecord> insert(
                AppointmentMutation mutation,
                String publicCode,
                String createRequestFingerprint) {
            insertCount++;
            if (publicCodeCollisionsRemaining > 0) {
                publicCodeCollisionsRemaining--;
                return Optional.empty();
            }
            AppointmentRecord inserted = fromMutation(mutation, publicCode, "REQUESTED", 0);
            current = Optional.of(inserted);
            byClientRequest.put(
                    mutation.requesterUserId() + ":" + mutation.clientRequestId(),
                    inserted);
            createRequestFingerprints.put(inserted.id(), createRequestFingerprint);
            return Optional.of(inserted);
        }

        @Override
        public Optional<AppointmentRecord> update(
                UUID appointmentId,
                long expectedVersion,
                AppointmentMutation mutation) {
            if (current.isEmpty() || current.get().version() != expectedVersion) {
                return Optional.empty();
            }
            AppointmentRecord updated = fromMutation(
                    mutation,
                    current.get().publicCode(),
                    "REQUESTED",
                    expectedVersion + 1);
            current = Optional.of(updated);
            byClientRequest.replaceAll((key, appointment) ->
                    appointment.id().equals(updated.id()) ? updated : appointment);
            return current;
        }

        private AppointmentService.UpdateInstructionsCommand attemptedInstructions;

        @Override
        public Optional<AppointmentRecord> updateInstructions(UUID id, UUID patientId,
                AppointmentService.UpdateInstructionsCommand command) {
            attemptedInstructions = command;
            // 조회와 수정 사이에 다른 요청이 먼저 반영된 경우를 재현한다.
            return Optional.empty();
        }

        void putLegacyClientRequest(UUID clientRequestId, AppointmentRecord appointment) {
            current = Optional.of(appointment);
            byClientRequest.put(PATIENT_ID + ":" + clientRequestId, appointment);
        }

        private AppointmentService.CancellationView cancellation;

        @Override
        public void recordCancellation(UUID appointmentId, UUID patientId, CancellationRequest request) {
            assertThat(patientId).isEqualTo(PATIENT_ID);
            assertThat(appointmentId).isEqualTo(APPOINTMENT_ID);
            cancellation = new AppointmentService.CancellationView("PATIENT", request.reasonCode(),
                    request.memo(), NOW.toString());
        }

        @Override
        public Map<UUID, AppointmentService.CancellationView> cancellations(UUID readerId, List<UUID> ids) {
            return cancellation == null ? Map.of() : Map.of(APPOINTMENT_ID, cancellation);
        }

        @Override
        public Optional<AppointmentRecord> cancel(UUID appointmentId, long expectedVersion) {
            if (current.isEmpty() || current.get().version() != expectedVersion) {
                return Optional.empty();
            }
            AppointmentRecord appointment = current.get();
            current = Optional.of(new AppointmentRecord(
                    appointment.id(),
                    appointment.firestoreId(),
                    appointment.publicCode(),
                    appointment.patientUserId(),
                    appointment.guardianUserId(),
                    appointment.managerUserId(),
                    appointment.requesterUserId(),
                    appointment.requesterRole(),
                    appointment.patient(),
                    appointment.guardian(),
                    appointment.hospitalName(),
                    appointment.departmentName(),
                    appointment.hospitalLatitude(),
                    appointment.hospitalLongitude(),
                    appointment.appointmentAt(),
                    appointment.hospitalAppointmentAt(),
                    appointment.meetingPlace(),
                    appointment.specialNotes(),
                    appointment.patientConditionSummary(),
                    appointment.medicationSummary(),
                    appointment.mobilitySupportCode(),
                    appointment.tripTypeCode(),
                    appointment.managerGenderPreferenceCode(),
                    "CANCELED",
                    appointment.basePrice(),
                    appointment.optionSurchargePrice(),
                    appointment.couponDiscountPrice(),
                    appointment.finalPrice(),
                    appointment.paymentMethodCode(),
                    appointment.couponCode(),
                    appointment.paymentStatusCode(),
                    appointment.paymentApprovalCode(),
                    appointment.paymentApprovedAt(),
                    appointment.paymentProviderLabel(),
                    appointment.previewPaymentUntil(),
                    expectedVersion + 1));
            return current;
        }

        @Override
        public boolean cancelActiveSession(UUID appointmentId) {
            sessionCanceled = true;
            return true;
        }

        @Override
        public Optional<Instant> findCancellationBoundary(UUID appointmentId) {
            return current.filter(appointment -> appointment.id().equals(appointmentId))
                    .filter(appointment -> "CANCELED".equals(appointment.status()))
                    .map(appointment -> NOW);
        }

        @Override
        public Optional<AppointmentFollowUpRecord> findFollowUpByAppointmentId(UUID appointmentId) {
            return followUp.filter(value -> value.appointmentId().equals(appointmentId));
        }

        @Override
        public Optional<AppointmentFollowUpRecord> insertFollowUp(AppointmentFollowUpMutation mutation) {
            if (followUp.isPresent() || mutation.expectedVersion() != 0) {
                return Optional.empty();
            }
            followUp = Optional.of(new AppointmentFollowUpRecord(
                    mutation.appointmentId(),
                    valueOrEmpty(mutation.reviewRatingCode()),
                    mutation.reviewRatingCode() == null ? null : NOW,
                    valueOrEmpty(mutation.settlementStatus()),
                    valueOrEmpty(mutation.settlementNote()),
                    mutation.settlementStatus() == null ? null : NOW,
                    "",
                    null,
                    mutation.reviewStars(),
                    1));
            return followUp;
        }

        @Override
        public Optional<AppointmentFollowUpRecord> updateFollowUp(AppointmentFollowUpMutation mutation) {
            if (followUp.isEmpty() || followUp.get().version() != mutation.expectedVersion()) {
                return Optional.empty();
            }
            AppointmentFollowUpRecord currentFollowUp = followUp.get();
            followUp = Optional.of(new AppointmentFollowUpRecord(
                    mutation.appointmentId(),
                    mutation.reviewRatingCode() == null
                            ? currentFollowUp.reviewRatingCode()
                            : mutation.reviewRatingCode(),
                    mutation.reviewRatingCode() == null ? currentFollowUp.reviewSavedAt() : NOW,
                    mutation.settlementStatus() == null
                            ? currentFollowUp.settlementStatus()
                            : mutation.settlementStatus(),
                    mutation.settlementStatus() == null
                            ? currentFollowUp.settlementNote()
                            : valueOrEmpty(mutation.settlementNote()),
                    mutation.settlementStatus() == null ? currentFollowUp.settlementSavedAt() : NOW,
                    currentFollowUp.supportEscalationStatus(),
                    currentFollowUp.supportEscalatedAt(),
                    mutation.reviewStars() == null ? currentFollowUp.reviewStars() : mutation.reviewStars(),
                    currentFollowUp.version() + 1));
            return followUp;
        }

        private String valueOrEmpty(String value) {
            return value == null ? "" : value;
        }

        private AppointmentRecord fromMutation(
                AppointmentMutation mutation,
                String publicCode,
                String status,
                long version) {
            return new AppointmentRecord(
                    APPOINTMENT_ID,
                    null,
                    publicCode,
                    mutation.patientUserId(),
                    mutation.guardianUserId(),
                    null,
                    mutation.requesterUserId(),
                    mutation.requesterRole(),
                    mutation.patient(),
                    mutation.guardian(),
                    mutation.hospitalName(),
                    mutation.departmentName(),
                    mutation.hospitalLatitude(),
                    mutation.hospitalLongitude(),
                    mutation.appointmentAt(),
                    mutation.hospitalAppointmentAt(),
                    mutation.meetingPlace(),
                    mutation.specialNotes(),
                    mutation.patientConditionSummary(),
                    mutation.medicationSummary(),
                    mutation.mobilitySupportCode(),
                    mutation.tripTypeCode(),
                    mutation.managerGenderPreferenceCode(),
                    status,
                    mutation.basePrice(),
                    mutation.optionSurchargePrice(),
                    mutation.couponDiscountPrice(),
                    mutation.finalPrice(),
                    mutation.paymentMethodCode(),
                    mutation.couponCode(),
                    mutation.paymentStatusCode(),
                    "",
                    null,
                    "",
                    null,
                    version);
        }
    }

    private static final class FakeAppUserProfileRepository implements AppUserProfileRepository {
        private final Map<UUID, AppUserProfile> profiles = new HashMap<>();
        private int lookupCount;

        void add(AppUserProfile profile) {
            profiles.put(profile.id(), profile);
        }

        @Override
        public Optional<AppUserProfile> findById(UUID userId) {
            lookupCount++;
            return Optional.ofNullable(profiles.get(userId));
        }

        @Override
        public List<AppUserProfile> findByEmail(AppUserRole role, String email) {
            lookupCount++;
            return matching(role, email, true);
        }

        @Override
        public List<AppUserProfile> findByPhone(AppUserRole role, String phone) {
            lookupCount++;
            return matching(role, phone, false);
        }

        private List<AppUserProfile> matching(AppUserRole role, String value, boolean email) {
            List<AppUserProfile> matches = new ArrayList<>();
            for (AppUserProfile profile : profiles.values()) {
                String profileValue = email ? profile.email() : profile.phone();
                if (profile.role() == role && profileValue.equals(value)) {
                    matches.add(profile);
                }
            }
            return matches;
        }
    }

    private static final class RecordingConsentAccess implements GuardianSharingConsentAccess {
        private UUID finalizedAppointmentId;
        private Instant careEndedAt;

        @Override
        public boolean isAllowed(
                AppUserRepository.AppUser appUser,
                UUID appointmentRequestId,
                UUID patientUserId,
                UUID guardianUserId,
                InformationScope scope) {
            return true;
        }

        @Override
        public void finalizeExpiryAfterCareBoundary(
                UUID appointmentRequestId,
                Instant careEndedAt) {
            this.finalizedAppointmentId = appointmentRequestId;
            this.careEndedAt = careEndedAt;
        }
    }
}
