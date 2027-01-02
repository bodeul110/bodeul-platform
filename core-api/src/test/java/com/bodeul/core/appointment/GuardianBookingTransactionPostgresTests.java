package com.bodeul.core.appointment;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import com.bodeul.core.account.BookingInventoryPostgresConfiguration;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseAccountStatus;
import com.bodeul.core.auth.ManagerDocumentApproval;
import com.bodeul.core.consent.GuardianBookingApprovalService;
import com.bodeul.core.consent.GuardianBookingApprovalService.ApprovalView;
import com.bodeul.core.consent.GuardianBookingException;
import com.bodeul.core.consent.GuardianBookingPostgresConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** localhost의 일회용 테스트 DB에서 운영 코드와 Core role의 트랜잭션 경계를 검증한다. */
@Tag("postgres-booking-approval")
class GuardianBookingTransactionPostgresTests {
    private static final AppUser PATIENT = new AppUser(UUID.fromString("a1910000-0000-0000-0000-000000000001"), "api-test-patient", AppUserRole.PATIENT);
    private static final AppUser GUARDIAN = new AppUser(UUID.fromString("a1910000-0000-0000-0000-000000000002"), "api-test-guardian", AppUserRole.GUARDIAN);
    private JdbcTemplate owner;
    private AnnotationConfigApplicationContext context;
    private GuardianBookingService service;
    private GuardianBookingApprovalService approvals;
    private GuardianBookingDraftService drafts;
    private AppointmentService appointments;
    private TransactionTemplate transaction;
    private AppointmentService.CreateAppointmentCommand command;
    private final Set<String> inactiveAccounts = new HashSet<>();
    private final Map<String, Integer> listAccountLookups = new HashMap<>();
    private boolean checkingListAccounts;

    @Test
    void inventoryOnlyCountsOwnedProfileRecordsAndRemainingQualificationImages() {
        new TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource())).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            UUID manager = UUID.randomUUID();
            owner.execute("set local role bodeul_migration");
            owner.update("insert into bodeul.app_users(id,firebase_uid,role) values (?,?,'MANAGER')",
                    manager, manager.toString());
            owner.update("insert into bodeul.preview_manager_introductions(manager_user_id,introduction,version)"
                    + " values (?,'검수',1)", manager);
            owner.update("insert into bodeul.preview_manager_matching_gender values (?, 'FEMALE')", manager);
            owner.update("insert into bodeul.preview_manager_portraits values (?,?)", manager, new byte[6272]);
            owner.update("""
                    insert into bodeul.preview_qualification_reviews(manager_user_id, kind, status, version, pixels)
                    values (?,'CARE','PENDING',1,?), (?,'PRIVATE','REMOVED',2,null)
                    """, manager, new byte[32768], manager);
            owner.execute("set local role bodeul_core_runtime");
            String counts = "select * from bodeul.preview_member_inventory(?)";
            assertThat(owner.queryForMap(counts, manager)).containsOnlyKeys("choice_count", "care_count",
                    "cancellation_count", "introduction_count", "gender_count", "portrait_count",
                    "qualification_count", "qualification_image_count")
                    .containsEntry("introduction_count", 1L).containsEntry("gender_count", 1L)
                    .containsEntry("portrait_count", 1L).containsEntry("qualification_count", 2L)
                    .containsEntry("qualification_image_count", 1L);
            assertThat(owner.queryForMap(counts, GUARDIAN.id()).values()).containsOnly(0L);
            for (String role : List.of("bodeul_admin_runtime", "bodeul_retention_runtime", "anon",
                    "authenticated", "service_role")) {
                assertThat(owner.queryForObject("select has_function_privilege(?, "
                        + "'bodeul.preview_member_inventory(uuid)', 'execute')", Boolean.class, role)).isFalse();
            }
        });
    }

    @Test
    void missingNewInventoryDoesNotReportAnEmptyOrCompleteSource() {
        owner.execute("alter function bodeul.preview_member_inventory(uuid) rename to hidden_preview_member_inventory");
        try {
            assertThat(BookingInventoryPostgresConfiguration.partialCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                    .containsKey("appointments").doesNotContainKeys("previewQualifications", "appointmentCareDetails");
        } finally {
            owner.execute("alter function bodeul.hidden_preview_member_inventory(uuid) rename to preview_member_inventory");
        }
    }

    @Test
    void replacementRequiresFreshQualificationInspectionAndCannotBeReviewedTwice() {
        new TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource())).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            UUID manager = UUID.randomUUID();
            UUID reviewer = UUID.randomUUID();
            owner.execute("set local role bodeul_migration");
            owner.update("insert into bodeul.app_users(id,firebase_uid,role) values (?,?,'ADMIN'),(?,?,'MANAGER')",
                    reviewer, reviewer.toString(), manager, manager.toString());
            owner.update("insert into bodeul.admin_role_assignments(admin_user_id,admin_role,grant_reason)"
                    + " values (?,'OPERATIONS','V46_TEST')", reviewer);
            var write = "select bodeul.write_preview_qualification(?,'CARE',?,?)";
            var inspect = "select bodeul.inspect_pending_qualification(?,?,'CARE',?)";
            var review = """
                    select bodeul.review_preview_qualification(?,id,'CARE',?,'APPROVED','CHECKED')
                    from bodeul.app_users where role='MANAGER'
                    and encode(sha256(convert_to('bodeul-member:' || firebase_uid,'UTF8')),'hex') = ?
                    """;
            byte[] pixels = new byte[32768];
            owner.execute("set local role bodeul_core_runtime");
            assertThat(owner.queryForObject(write, Boolean.class, manager, 0L, pixels)).isTrue();
            assertThat(owner.queryForObject("select has_function_privilege(current_user,"
                    + "'bodeul.inspect_pending_qualification(uuid,text,text,bigint)', 'execute')", Boolean.class)).isFalse();
            owner.execute("set local role bodeul_admin_runtime");
            String key = owner.queryForObject("""
                    select member_key from bodeul.list_preview_member_requests(?,'QUALIFICATION',1)
                    where member_key = encode(sha256(convert_to('bodeul-member:' || ?,'UTF8')),'hex')
                    and version=1 and kind='CARE' and member_role='MANAGER'
                    """, String.class, reviewer, manager.toString());
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 1L)).containsExactly(pixels);
            owner.execute("set local role bodeul_core_runtime");
            pixels[0] = 7;
            assertThat(owner.queryForObject(write, Boolean.class, manager, 1L, pixels)).isTrue();
            owner.execute("set local role bodeul_admin_runtime");
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 1L)).isNull();
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, 1L, key)).isFalse();
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, 2L, key)).isFalse();
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 2L)).containsExactly(pixels);
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, 2L, key)).isTrue();
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, 2L, key)).isFalse();
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 3L)).isNull();
        });
    }

    @Test
    void rejectedSampleCanBeResubmittedButNeedsAnotherInspectionBeforeApproval() {
        new TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource())).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            UUID manager = UUID.randomUUID();
            UUID reviewer = UUID.randomUUID();
            owner.execute("set local role bodeul_migration");
            owner.update("insert into bodeul.app_users(id,firebase_uid,role) values (?,?,'ADMIN'),(?,?,'MANAGER')",
                    reviewer, reviewer.toString(), manager, manager.toString());
            owner.update("insert into bodeul.admin_role_assignments(admin_user_id,admin_role,grant_reason)"
                    + " values (?,'OPERATIONS','V46_TEST')", reviewer);
            String write = "select bodeul.write_preview_qualification(?,'PRIVATE',?,?)";
            String read = "select status from bodeul.read_preview_qualifications(?) where kind='PRIVATE' and version=?";
            String inspect = "select bodeul.inspect_pending_qualification(?,?,'PRIVATE',?)";
            String review = "select bodeul.review_preview_qualification(?,?,'PRIVATE',?,?,?)";
            byte[] sample = new byte[32768];
            owner.execute("set local role bodeul_core_runtime");
            assertThat(owner.queryForObject(write, Boolean.class, manager, 0L, sample)).isTrue();
            owner.execute("set local role bodeul_admin_runtime");
            String key = owner.queryForObject("""
                    select member_key from bodeul.list_preview_member_requests(?,'QUALIFICATION',1)
                    where member_key=encode(sha256(convert_to('bodeul-member:' || ?,'UTF8')),'hex')
                      and kind='PRIVATE' and version=1
                    """, String.class, reviewer, manager.toString());
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 1L)).containsExactly(sample);
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, manager, 1L,
                    "REJECTED", "UNREADABLE")).isTrue();
            owner.execute("set local role bodeul_core_runtime");
            assertThat(owner.queryForObject(read, String.class, manager, 2L)).isEqualTo("REJECTED");
            sample[1] = 3;
            assertThat(owner.queryForObject(write, Boolean.class, manager, 1L, sample)).isFalse();
            assertThat(owner.queryForObject(write, Boolean.class, manager, 2L, sample)).isTrue();
            assertThat(owner.queryForObject(read, String.class, manager, 3L)).isEqualTo("PENDING");
            owner.execute("set local role bodeul_admin_runtime");
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, manager, 3L,
                    "APPROVED", "CHECKED")).isFalse();
            assertThat(owner.queryForObject(inspect, byte[].class, reviewer, key, 3L)).containsExactly(sample);
            assertThat(owner.queryForObject(review, Boolean.class, reviewer, manager, 3L,
                    "APPROVED", "CHECKED")).isTrue();
            owner.execute("set local role bodeul_core_runtime");
            assertThat(owner.queryForObject(read, String.class, manager, 4L)).isEqualTo("APPROVED");
        });
    }

    @Test
    void memberChoicesProtectNewerDecisionsAndSeparateTheReviewQueue() {
        new TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource())).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            UUID reviewer = UUID.randomUUID();
            owner.execute("set local role bodeul_migration");
            owner.update("insert into bodeul.app_users(id,firebase_uid,role) values (?,?,'ADMIN')",
                    reviewer, reviewer.toString());
            owner.update("insert into bodeul.admin_role_assignments(admin_user_id,admin_role,grant_reason)"
                    + " values (?,'OPERATIONS','V46_TEST')", reviewer);
            owner.execute("set local role bodeul_core_runtime");
            var enroll = "select bodeul.enroll_preview_member_with_choices('test_choices','PATIENT',"
                    + "'테스트','choices@example.org','01000000000',true,true)";
            assertThat(owner.queryForObject(enroll, Boolean.class)).isTrue();
            UUID account = owner.queryForObject("select id from bodeul.app_users where firebase_uid='test_choices'", UUID.class);
            var save = "select bodeul.save_preview_member_choice(?,?,?,?)";
            assertThat(owner.queryForObject(save, Boolean.class, account, 0L, "collection", false)).isFalse();
            assertThat(owner.queryForObject(save, Boolean.class, account, 1L, "withdrawal", true)).isTrue();
            assertThat(owner.queryForObject(save, Boolean.class, account, 2L, "promotions", true)).isFalse();
            assertThat(owner.queryForObject("select has_function_privilege(current_user,"
                    + "'bodeul.list_preview_member_requests(uuid,text,int)', 'execute')", Boolean.class)).isFalse();
            assertThat(owner.queryForObject("select has_table_privilege(current_user,"
                    + "'bodeul.preview_member_choices', 'update')", Boolean.class)).isFalse();
            owner.execute("set local role bodeul_admin_runtime");
            assertThat(owner.queryForObject("""
                    select count(*) from bodeul.list_preview_member_requests(?,'WITHDRAWAL',1)
                    where member_key=encode(sha256(convert_to('bodeul-member:test_choices','UTF8')), 'hex')
                      and member_role='PATIENT' and kind='WITHDRAWAL' and version=2
                    """, Integer.class, reviewer)).isEqualTo(1);
            assertThat(owner.queryForObject("select has_table_privilege(current_user,"
                    + "'bodeul.preview_member_choices', 'select')", Boolean.class)).isFalse();
            owner.execute("set local role bodeul_core_runtime");
            assertThat(owner.queryForObject(save, Boolean.class, account, 2L, "withdrawal", false)).isTrue();
            assertThat(owner.queryForObject(enroll, Boolean.class)).isTrue();
            assertThat(owner.queryForObject("""
                    select revision=3 and not promotions and not optional_collection and withdrawal_requested_at is null
                    from bodeul.preview_member_choices where user_id=?
                    """, Boolean.class, account)).isTrue();
            assertThat(owner.queryForObject(save, Boolean.class, GUARDIAN.id(), 0L, "collection", true)).isTrue();
            assertThat(owner.queryForObject(save, Boolean.class, GUARDIAN.id(), 1L, "unknown", true)).isFalse();
        });
    }

    @BeforeEach
    void setUp(TestInfo test) {
        assertThat(System.getenv("BOOKING_TEST_DB_URL"))
                .matches("^jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]{1,5}/bodeul_guardian_booking_test$");
        owner = new JdbcTemplate(dataSource(null));
        assertThat(owner.queryForObject("select current_database()", String.class)).isEqualTo("bodeul_guardian_booking_test");
        clearFixtures();
        owner.update("""
                insert into bodeul.app_users (id, firebase_uid, role, name, phone, email) values
                (?, ?, 'PATIENT', '테스트 환자', '01012345678', 'patient@example.test'),
                (?, ?, 'GUARDIAN', '테스트 보호자', '01055556666', 'guardian@example.test')
                on conflict (id) do nothing
                """, PATIENT.id(), PATIENT.firebaseUid(), GUARDIAN.id(), GUARDIAN.firebaseUid());
        DataSource runtime = dataSource("bodeul_core_runtime");
        JdbcTemplate jdbc = new JdbcTemplate(runtime);
        DataSourceTransactionManager manager = new DataSourceTransactionManager(runtime);
        transaction = new TransactionTemplate(manager);
        transaction.setTimeout(15);
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles("database");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of("bodeul.guardian-booking.enabled", "true")));
        context.registerBean(DataSource.class, () -> runtime);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(NamedParameterJdbcTemplate.class, () -> new NamedParameterJdbcTemplate(runtime));
        context.registerBean(JdbcClient.class, () -> JdbcClient.create(runtime));
        context.registerBean(DataSourceTransactionManager.class, () -> manager);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean(FirebaseAccountStatus.class, () -> uid -> {
            if (checkingListAccounts) {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
                assertThat(TransactionSynchronizationManager.hasResource(runtime)).isFalse();
                listAccountLookups.merge(uid, 1, Integer::sum);
            }
            return !inactiveAccounts.contains(uid);
        });
        context.registerBean(AppUserRepository.class, () -> new AppUserRepository() {
            public Optional<AppUser> findByFirebaseUid(String uid) { return Optional.empty(); }
            public Optional<AppUser> findById(UUID id) {
                return jdbc.query("select id, firebase_uid, role from bodeul.app_users where id = ?",
                        (rs, row) -> new AppUser(rs.getObject("id", UUID.class), rs.getString("firebase_uid"),
                                AppUserRole.valueOf(rs.getString("role"))), id).stream().findFirst();
            }
        });
        context.register(GuardianBookingPostgresConfiguration.class, BookingInventoryPostgresConfiguration.class,
                GuardianBookingService.class, JdbcAppointmentRepository.class, JdbcAppUserProfileRepository.class,
                AppointmentPublicCodeGenerator.class, DefaultAppointmentService.class, AppointmentNotificationService.class,
                GuardianBookingDraftService.class, JdbcGuardianBookingDraftRepository.class);
        if (test.getTestClass().orElse(null) == PreviewPayment.class) {
            context.getEnvironment().addActiveProfile("preview");
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("preview", Map.of(
                    "FIREBASE_PROJECT_ID", "bodeul-dev", "bodeul.manager-matching.enabled", "true",
                    PreviewPaymentService.PROPERTY, "true", PreviewCareDetailsService.PROPERTY, "true")));
            var approval = org.mockito.Mockito.mock(ManagerDocumentApproval.class);
            org.mockito.Mockito.when(approval.approved(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            context.registerBean(ManagerDocumentApproval.class, () -> approval);
            context.register(ManagerMatchRepository.class, ManagerMatchService.class, PreviewPaymentService.class,
                    PreviewCareDetailsRepository.class, PreviewCareDetailsService.class,
                    PreviewManagerRepository.class, PreviewManagerService.class);
        }
        context.refresh();
        service = context.getBean(GuardianBookingService.class);
        approvals = context.getBean(GuardianBookingApprovalService.class);
        drafts = context.getBean(GuardianBookingDraftService.class);
        appointments = context.getBean(AppointmentService.class);
        command = GuardianBookingTestFixtures.command(UUID.randomUUID(), Instant.now().plusSeconds(172800));
    }

    @AfterEach
    void cleanUp() {
        if (context != null) context.close();
        if (owner != null) clearFixtures();
    }

    @Test
    void failedReceptionNoteKeepsOriginalGuardianUpdateAndVersion() {
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "접수 검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        try (var fixture = new GuardianBookingAssignmentFixture(owner, context.getBean(JdbcTemplate.class),
                new JdbcTemplate(dataSource("bodeul_admin_runtime")), create(grant()).appointmentId())) {
            fixture.allowReception();
            fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
            UUID id = fixture.assign(fixture.second);
            com.bodeul.core.session.StepNotePostgresFixture.verifyReception(
                    context.getBean(NamedParameterJdbcTemplate.class), transaction, id,
                    new AppUser(fixture.second, fixture.second.toString(), AppUserRole.MANAGER), GUARDIAN,
                    () -> assertThat(owner.update("""
                            update bodeul.companion_step_notes set legal_hold_until = now() + interval '1 day'
                            where session_id=? and step_code='RECEPTION_QUEUE'
                            """, id)).isEqualTo(1));
        }
    }

    @Test
    void stepNotesKeepMeasurementsAndSeparateConsultationFromSharedAnswers() {
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        try (var fixture = new GuardianBookingAssignmentFixture(owner, context.getBean(JdbcTemplate.class),
                new JdbcTemplate(dataSource("bodeul_admin_runtime")), create(grant()).appointmentId())) {
            fixture.allowStepNotes();
            fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
            UUID id = fixture.assign(fixture.second);
            com.bodeul.core.session.StepNotePostgresFixture.verify(context.getBean(NamedParameterJdbcTemplate.class),
                    transaction, id, new AppUser(fixture.second, fixture.second.toString(), AppUserRole.MANAGER),
                    PATIENT, GUARDIAN);
            assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                    .containsEntry("companionStepNotes", 6L);
            assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, GUARDIAN.id(), GUARDIAN.firebaseUid()))
                    .containsEntry("companionStepNotes", 0L);
            new TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource())).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                for (String role : List.of("anon", "authenticated", "service_role", "bodeul_admin_runtime",
                        "bodeul_retention_runtime")) {
                    assertThat(owner.queryForObject("select has_table_privilege(?,'bodeul.companion_step_notes','select')",
                            Boolean.class, role)).as(role).isFalse();
                }
                owner.update("""
                        update bodeul.companion_step_notes set expires_at = now() - interval '1 hour',
                            legal_hold_until = case when step_code='VITALS_CHECK' then now() + interval '1 day' end
                        where session_id = ?
                        """, id);
                owner.execute("set local role bodeul_retention_runtime");
                UUID job = owner.queryForObject("select bodeul.begin_retention_job('APPLY',now(),now())", UUID.class);
                String run = "select bodeul.process_expired_step_notes(?,?,2)";
                assertThat(owner.queryForObject(run, Long.class, job, false)).isEqualTo(5L);
                for (long count : List.of(2L, 2L, 1L, 0L)) {
                    assertThat(owner.queryForObject(run, Long.class, job, true)).isEqualTo(count);
                }
                owner.execute("reset role");
                assertThat(owner.queryForObject("""
                        select step_code from bodeul.companion_step_notes where session_id=?
                        """, String.class, id)).isEqualTo("VITALS_CHECK");
                assertThat(owner.queryForObject("""
                        select step_note_candidates=5 and step_notes_purged=5 from bodeul.retention_job_runs where id=?
                        """, Boolean.class, job)).isTrue();
            });
        }
    }

    @Test
    void guardianApprovalAndReceiptPreserveBothTimesAndRejectAChangedHospitalTime() {
        Instant meeting = Instant.now().plus(Duration.ofDays(2)).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
        var requestId = command.clientRequestId();
        command = new AppointmentService.CreateAppointmentCommand(requestId,
                GuardianBookingTestFixtures.draft(meeting, meeting.plusSeconds(1200), "검증 병원", "ON_SITE"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        var approved = drafts.get(PATIENT, GUARDIAN.id(), requestId).appointment().draft();
        assertThat(approved.hospitalAppointmentAt()).isEqualTo(command.draft().hospitalAppointmentAt());
        var grant = drafts.grant(PATIENT, GUARDIAN.id(), requestId, 0, true);
        command = new AppointmentService.CreateAppointmentCommand(requestId,
                GuardianBookingTestFixtures.draft(meeting, meeting.plusSeconds(1500), "검증 병원", "ON_SITE"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        assertThatThrownBy(() -> create(grant)).isInstanceOf(GuardianBookingException.class);
        assertThat(bookingCount()).isZero();
        var receipt = drafts.create(GUARDIAN, GUARDIAN.id(), requestId, grant.grantId(), grant.version());
        var view = appointments.getAppointment(PATIENT, receipt.appointmentId());
        assertThat(view.appointmentAt()).isEqualTo(approved.appointmentAt());
        assertThat(view.hospitalAppointmentAt()).isEqualTo(approved.hospitalAppointmentAt());
    }

    @Test
    void starsRoundTripWithTheRuntimeRoleAndKeepLegacyData() throws java.io.IOException {
        UUID id = appointments.createAppointment(PATIENT, command).id();
        owner.update("update bodeul.appointment_requests set status = 'COMPLETED' where id = ?", id);
        var stars = new AppointmentService.ReviewStars(4, 5, 2);
        var initial = new AppointmentService.UpdateAppointmentFollowUpCommand(0, null, null, null, null, stars);
        var saved = appointments.updateAppointmentFollowUp(PATIENT, id, initial);
        assertThat(saved.reviewRatingCode()).isEmpty();
        assertThat(saved.reviewSavedAt()).isNotBlank();
        assertThat(owner.queryForObject(
                "select review_saved_by_user_id from bodeul.appointment_follow_ups where appointment_request_id = ?",
                UUID.class, id)).isEqualTo(PATIENT.id());
        assertThat(appointments.getAppointmentFollowUp(PATIENT, id).reviewStars()).isEqualTo(stars);
        assertThatThrownBy(() -> appointments.updateAppointmentFollowUp(PATIENT, id, initial))
                .isInstanceOfSatisfying(AppointmentException.class,
                        error -> assertThat(error.error()).isEqualTo("appointment_version_conflict"));
        var settlement = appointments.updateAppointmentFollowUp(PATIENT, id,
                new AppointmentService.UpdateAppointmentFollowUpCommand(1, "good", "NEEDS_HELP", "확인", null, null));
        assertThat(settlement.reviewStars()).isEqualTo(stars);
        var revised = new AppointmentService.ReviewStars(5, 2, 1);
        appointments.updateAppointmentFollowUp(PATIENT, id,
                new AppointmentService.UpdateAppointmentFollowUpCommand(2, null, null, null, null, revised));
        var actual = appointments.getAppointmentFollowUp(PATIENT, id);
        assertThat(actual.reviewRatingCode()).isEqualTo("good");
        assertThat(actual.settlementFollowUpNote()).isEqualTo("확인");
        assertThat(actual.reviewStars()).isEqualTo(revised);
        assertThatThrownBy(() -> owner.update("""
                update bodeul.appointment_follow_ups set review_kindness = null where appointment_request_id = ?
                """, id)).hasStackTraceContaining("ck_follow_up_review_stars");
        assertThatThrownBy(() -> owner.update("""
                update bodeul.appointment_follow_ups set review_communication = 6 where appointment_request_id = ?
                """, id)).hasStackTraceContaining("ck_follow_up_review_stars");
        String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                "db/rollback/V31__remove_follow_up_review_stars.sql"));
        assertThatThrownBy(() -> owner.execute(rollback)).hasStackTraceContaining("환자가 저장한 별점");
    }

    @Test
    void priorSchemaKeepsOldRatingsAndSettlementButRejectsThreeStars() throws java.io.IOException {
        UUID id = appointments.createAppointment(PATIENT, command).id();
        owner.update("update bodeul.appointment_requests set status = 'COMPLETED' where id = ?", id);
        String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                "db/rollback/V31__remove_follow_up_review_stars.sql"));
        String migration = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V31__add_follow_up_review_stars.sql"));
        owner.execute(rollback);
        try {
            var old = appointments.updateAppointmentFollowUp(PATIENT, id,
                    new AppointmentService.UpdateAppointmentFollowUpCommand(0, "excellent", null, null, null, null));
            assertThat(old.reviewStars()).isNull();
            var stars = new AppointmentService.ReviewStars(2, 5, 4);
            var command = new AppointmentService.UpdateAppointmentFollowUpCommand(1, null, null, null, null, stars);
            assertThatThrownBy(() -> appointments.updateAppointmentFollowUp(PATIENT, id, command))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            error -> assertThat(error.error()).isEqualTo("appointment_review_stars_unavailable"));
            appointments.updateAppointmentFollowUp(PATIENT, id,
                    new AppointmentService.UpdateAppointmentFollowUpCommand(1, null, "CONFIRMED", "", null, null));
            assertThat(appointments.getAppointmentFollowUp(PATIENT, id).reviewRatingCode()).isEqualTo("excellent");
        } finally {
            owner.execute(migration);
        }
        var migrated = appointments.getAppointmentFollowUp(PATIENT, id);
        assertThat(migrated.reviewStars()).isNull();
        assertThat(migrated.settlementFollowUpStatus()).isEqualTo("CONFIRMED");
        assertThat(migrated.version()).isEqualTo(2);
    }

    @Test
    void instructionsAllowClearingOptionalTextOnAnOrdinaryBooking() {
        var created = appointments.createAppointment(PATIENT, command);
        var populated = appointments.updateInstructions(PATIENT, created.id(),
                new AppointmentService.UpdateInstructionsCommand(created.version(), "환자 상태", "복약", "전달"));
        var cleared = appointments.updateInstructions(PATIENT, created.id(),
                new AppointmentService.UpdateInstructionsCommand(populated.version(), "환자 상태", " ", ""));
        assertThat(cleared.medicationSummary()).isEmpty();
        assertThat(cleared.specialNotes()).isEmpty();
        assertThat(cleared.version()).isEqualTo(created.version() + 2);
        assertThat(cleared).usingRecursiveComparison()
                .ignoringFields("version", "patientConditionSummary", "medicationSummary", "specialNotes")
                .isEqualTo(created);
    }

    @Test
    void twoTimesSurviveLegacyUpdatesAndRollbackCannotDiscardThem() throws java.io.IOException {
        Instant meeting = Instant.now().plus(Duration.ofDays(2)).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
        String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                "db/rollback/V30__remove_hospital_appointment_time.sql"));
        String migration = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V30__add_hospital_appointment_time.sql"));
        var input = new AppointmentService.CreateAppointmentCommand(UUID.randomUUID(),
                GuardianBookingTestFixtures.draft(meeting, meeting.plusSeconds(1200), "검증 병원", "ON_SITE"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        var legacy = GuardianBookingTestFixtures.command(UUID.randomUUID(), meeting);
        var created = appointments.createAppointment(PATIENT, input);
        var preserved = appointments.updateAppointment(PATIENT, created.id(),
                new AppointmentService.UpdateAppointmentCommand(created.version(), legacy.draft()));
        assertThat(preserved.hospitalAppointmentAt()).isEqualTo(input.draft().hospitalAppointmentAt());
        var changed = appointments.updateAppointment(PATIENT, created.id(),
                new AppointmentService.UpdateAppointmentCommand(preserved.version(),
                        GuardianBookingTestFixtures.draft(meeting.plusSeconds(600), meeting.plusSeconds(2400),
                                "검증 병원", "ON_SITE")));
        assertThat(changed.appointmentAt()).endsWith("09:10");
        assertThat(appointments.getAppointment(PATIENT, created.id()).hospitalAppointmentAt()).endsWith("09:40");
        assertThatThrownBy(() -> owner.execute(rollback))
                .hasStackTraceContaining("병원 예약 시각이 저장된 예약");
        assertThatThrownBy(() -> owner.update("""
                update bodeul.appointment_requests set hospital_appointment_at = appointment_at - interval '1 minute'
                where id = ?
                """, created.id())).hasStackTraceContaining("ck_appointment_hospital_time");
        clearFixtures();
        var old = appointments.createAppointment(PATIENT, legacy);
        owner.execute(rollback);
        try {
            assertThat(appointments.getAppointment(PATIENT, old.id()).hospitalAppointmentAt()).isNull();
            assertThatThrownBy(() -> drafts.submit(GUARDIAN, PATIENT.id(), input))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            error -> assertThat(error.error()).isEqualTo("appointment_schedule_unavailable"));
            assertThat(drafts.list(PATIENT)).isEmpty();
            assertThatThrownBy(() -> appointments.createAppointment(PATIENT, input))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            error -> assertThat(error.error()).isEqualTo("appointment_schedule_unavailable"));
            assertThat(appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                    UUID.randomUUID(), meeting)).hospitalAppointmentAt()).isNull();
        } finally {
            owner.execute(migration);
        }
        assertThat(appointments.getAppointment(PATIENT, old.id()).hospitalAppointmentAt()).isNull();
    }

    @Test
    void inboxUsesTheRuntimeRoleAndBookingApprovalAloneDoesNotShareNotifications() {
        var inbox = context.getBean(AppointmentNotificationService.class);
        UUID id = create(grant()).appointmentId();
        assertThat(inbox.list(PATIENT)).isEmpty();
        AppointmentService.AppointmentView initial = appointments.getAppointment(PATIENT, id);
        appointments.cancelAppointment(PATIENT, id, initial.version());
        assertThat(inbox.list(PATIENT)).singleElement().satisfies(notice -> {
            assertThat(notice.appointmentId()).isEqualTo(id);
            assertThat(notice.kind()).isEqualTo(AppointmentNotificationService.Kind.CANCELED);
            assertThat(notice.deadlineMillis()).isNull();
        });
        assertThat(inbox.list(GUARDIAN)).isEmpty();
    }

    @Test
    void approvalAndCreationUseRealRuntimePrivilegesWithoutSharingAccess() {
        ApprovalView grant = grant();
        var receipt = create(grant);
        assertThat(bookingCount()).isEqualTo(1);
        assertThat(owner.queryForObject("select requester_role from bodeul.appointment_requests where id = ?", String.class, receipt.appointmentId())).isEqualTo("GUARDIAN");
        assertThat(owner.queryForObject("select count(*) from bodeul.guardian_sharing_consents where appointment_request_id = ?", Integer.class, receipt.appointmentId())).isZero();
        assertThatThrownBy(() -> appointments.getAppointment(GUARDIAN, receipt.appointmentId())).isInstanceOf(AppointmentException.class);
        assertThat(appointments.getAppointment(PATIENT, receipt.appointmentId()).id()).isEqualTo(receipt.appointmentId());
        assertThatThrownBy(() -> appointments.createAppointment(GUARDIAN, command)).isInstanceOf(AppointmentException.class);
    }

    @Test
    void storedDraftFlowsThroughApprovalAndCreationWithoutClientResubmittingOriginal() {
        var submitted = drafts.submit(GUARDIAN, PATIENT.id(), command);
        var view = drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId());
        assertThat(view.request()).isEqualTo(submitted);
        assertThat(view.appointment().draft().linkedParticipantPhone()).isEqualTo("010-1234-5678");
        assertThat(view.guardian().maskedPhone()).isEqualTo("***-****-6666");
        assertThat(drafts.list(PATIENT)).containsExactly(submitted);
        assertThat(drafts.list(GUARDIAN)).containsExactly(submitted);
        var grant = drafts.grant(PATIENT, GUARDIAN.id(), command.clientRequestId(), 0, true);
        var receipt = drafts.create(GUARDIAN, GUARDIAN.id(), command.clientRequestId(), grant.grantId(), grant.version());
        assertThat(drafts.create(GUARDIAN, GUARDIAN.id(), command.clientRequestId(), null, -1)).isEqualTo(receipt);
        assertThat(bookingCount()).isEqualTo(1);
        assertThat(owner.queryForObject("select count(*) from bodeul.guardian_sharing_consents where appointment_request_id = ?",
                Integer.class, receipt.appointmentId())).isZero();
        assertThatThrownBy(() -> appointments.getAppointment(GUARDIAN, receipt.appointmentId())).isInstanceOf(AppointmentException.class);
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                .containsEntry("guardianBookingDrafts", 1L).containsEntry("activeGuardianBookingDrafts", 1L);
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, GUARDIAN.id(), GUARDIAN.firebaseUid()))
                .containsEntry("guardianBookingDrafts", 1L);
    }

    @Test
    void draftOriginalCannotBeReadByUnrelatedOrInactiveAccounts() {
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        var other = new AppUser(UUID.randomUUID(), "other", AppUserRole.PATIENT);
        assertThatThrownBy(() -> drafts.get(other, GUARDIAN.id(), command.clientRequestId()))
                .isInstanceOfSatisfying(GuardianBookingException.class, error -> assertThat(error.status().value()).isEqualTo(404));
        assertThat(drafts.list(other)).isEmpty();
        inactiveAccounts.add(GUARDIAN.firebaseUid());
        assertThatThrownBy(() -> drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId())).isInstanceOf(GuardianBookingException.class);
        assertThat(drafts.list(PATIENT)).isEmpty();
        assertThatThrownBy(() -> drafts.grant(PATIENT, GUARDIAN.id(), command.clientRequestId(), 0, true)).isInstanceOf(GuardianBookingException.class);
        assertThat(eventCount()).isZero();
    }

    @Test
    void draftListChecksEachFirebaseUidOnceWithoutHoldingDatabaseTransaction() {
        for (int i = 0; i < 20; i++) {
            drafts.submit(GUARDIAN, PATIENT.id(), GuardianBookingTestFixtures.command(UUID.randomUUID(),
                    Instant.now().plusSeconds(172800)));
        }
        checkingListAccounts = true;
        for (AppUser actor : java.util.List.of(PATIENT, GUARDIAN)) {
            listAccountLookups.clear();
            assertThat(drafts.list(actor)).hasSize(20);
            assertThat(listAccountLookups).containsExactlyInAnyOrderEntriesOf(
                    Map.of(PATIENT.firebaseUid(), 1, GUARDIAN.firebaseUid(), 1));
        }
        inactiveAccounts.add(GUARDIAN.firebaseUid());
        listAccountLookups.clear();
        assertThat(drafts.list(PATIENT)).isEmpty();
        assertThat(listAccountLookups).containsExactlyInAnyOrderEntriesOf(
                Map.of(PATIENT.firebaseUid(), 1, GUARDIAN.firebaseUid(), 1));
    }

    @Test
    void draftListRejectsAmbientTransactionsBeforeAnyExternalAccountLookup() {
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        checkingListAccounts = true;
        assertThatThrownBy(() -> transaction.execute(status -> drafts.list(PATIENT)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> transaction.execute(status -> approvals.eligibleParticipants(PATIENT,
                Set.of(new GuardianBookingApprovalService.ParticipantPair(PATIENT.id(), GUARDIAN.id())))))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(listAccountLookups).isEmpty();
    }

    @Test
    void concurrentIdenticalDraftSubmissionsKeepOneOriginalAndOneExpiry() throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { await(start); return drafts.submit(GUARDIAN, PATIENT.id(), command); });
            var second = executor.submit(() -> { await(start); return drafts.submit(GUARDIAN, PATIENT.id(), command); });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(owner.queryForObject("select count(*) from bodeul.guardian_booking_drafts where guardian_user_id = ?",
                Integer.class, GUARDIAN.id())).isEqualTo(1);
        var changed = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plusSeconds(172800), "변경 병원", "ON_SITE"),
                AppointmentPricePolicy.VERSION, 40000);
        assertThatThrownBy(() -> drafts.submit(GUARDIAN, PATIENT.id(), changed))
                .isInstanceOfSatisfying(GuardianBookingException.class, error -> assertThat(error.error()).isEqualTo("guardian_booking_draft_conflict"));
        assertThat(drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId()).appointment().draft().hospitalName()).isEqualTo("검증 병원");
    }

    @Test
    void concurrentDraftSubmissionsCannotExceedGuardianQuota() throws Exception {
        for (int index = 0; index < 19; index++) {
            drafts.submit(GUARDIAN, PATIENT.id(), GuardianBookingTestFixtures.command(UUID.randomUUID(), Instant.now().plusSeconds(172800)));
        }
        var start = new CountDownLatch(1);
        java.util.concurrent.Callable<Boolean> submit = () -> {
            await(start);
            try {
                drafts.submit(GUARDIAN, PATIENT.id(), GuardianBookingTestFixtures.command(UUID.randomUUID(), Instant.now().plusSeconds(172800)));
                return true;
            } catch (GuardianBookingException exception) {
                assertThat(exception.status().value()).isEqualTo(429);
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(submit);
            var second = executor.submit(submit);
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isNotEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(owner.queryForObject("select count(*) from bodeul.guardian_booking_drafts where guardian_user_id = ?",
                Integer.class, GUARDIAN.id())).isEqualTo(20);
    }

    @Test
    void expiredDraftPurgePreservesActiveOriginalApprovalAndReceiptRecovery() {
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        var grant = drafts.grant(PATIENT, GUARDIAN.id(), command.clientRequestId(), 0, true);
        var receipt = drafts.create(GUARDIAN, GUARDIAN.id(), command.clientRequestId(), grant.grantId(), grant.version());
        owner.update("""
                update bodeul.guardian_booking_drafts set created_at = now() - interval '25 hours',
                    expires_at = now() - interval '1 hour' where guardian_user_id = ?
                """, GUARDIAN.id());
        var active = drafts.submit(GUARDIAN, PATIENT.id(), GuardianBookingTestFixtures.command(UUID.randomUUID(), Instant.now().plusSeconds(172800)));
        owner.update("update bodeul.guardian_booking_drafts set expires_at = now() + interval '3 minutes' where guardian_user_id = ? and client_request_id = ?",
                GUARDIAN.id(), active.clientRequestId());
        active = drafts.get(PATIENT, GUARDIAN.id(), active.clientRequestId()).request();
        assertThatThrownBy(() -> drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId()))
                .isInstanceOfSatisfying(GuardianBookingException.class, error -> assertThat(error.status().value()).isEqualTo(404));
        var retention = new JdbcTemplate(dataSource("bodeul_retention_runtime"));
        assertThat(retention.queryForObject("select bodeul.preview_expired_guardian_booking_drafts(now() + interval '1 year')", Long.class)).isEqualTo(1);
        assertThat(owner.queryForObject("select count(*) from bodeul.guardian_booking_drafts where guardian_user_id = ?",
                Integer.class, GUARDIAN.id())).isEqualTo(2);
        UUID jobId = retention.queryForObject("select bodeul.begin_retention_job('APPLY', now() + interval '4 minutes', now())", UUID.class);
        assertThat(retention.queryForObject("select bodeul.purge_expired_guardian_booking_drafts(?, 1)", Long.class, jobId)).isEqualTo(1);
        assertThat(retention.queryForObject("select bodeul.purge_expired_guardian_booking_drafts(?, 500)", Long.class, jobId)).isZero();
        assertThat(owner.queryForObject("select appointment_body is null and purged_at is not null from bodeul.guardian_booking_drafts where guardian_user_id = ? and client_request_id = ?",
                Boolean.class, GUARDIAN.id(), command.clientRequestId())).isTrue();
        assertThat(drafts.list(PATIENT)).containsExactly(active);
        var expected = new GuardianBookingDraftRepository.ReceiptSummary(command.clientRequestId(), receipt.appointmentId(), receipt.publicCode());
        assertThat(drafts.recentReceipts(GUARDIAN, null)).containsExactly(expected);
        assertThat(drafts.recentReceipts(GUARDIAN, command.clientRequestId())).containsExactly(expected);
        assertThat(drafts.recentReceipts(GUARDIAN, UUID.randomUUID())).isEmpty();
        assertThat(drafts.recentReceipts(new AppUser(UUID.randomUUID(), "other-guardian", AppUserRole.GUARDIAN), command.clientRequestId())).isEmpty();
        inactiveAccounts.add(PATIENT.firebaseUid());
        assertThat(drafts.recentReceipts(GUARDIAN, command.clientRequestId())).isEmpty();
        inactiveAccounts.remove(PATIENT.firebaseUid());
        assertThat(drafts.create(GUARDIAN, GUARDIAN.id(), command.clientRequestId(), null, -1)).isEqualTo(receipt);
        assertThat(eventCount()).isEqualTo(1);
        assertThat(bookingCount()).isEqualTo(1);
        assertThatThrownBy(() -> drafts.submit(GUARDIAN, PATIENT.id(), command))
                .isInstanceOfSatisfying(GuardianBookingException.class, error -> assertThat(error.status().value()).isEqualTo(404));
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                .containsEntry("guardianBookingDrafts", 2L).containsEntry("guardianBookingDraftOriginals", 1L)
                .containsEntry("activeGuardianBookingDrafts", 1L);
    }

    @Test
    void runtimeCannotReplaceDeleteOrDirectlyExposeStoredOriginal() {
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        var core = new JdbcTemplate(dataSource("bodeul_core_runtime"));
        assertThatThrownBy(() -> core.update("update bodeul.guardian_booking_drafts set appointment_body = '{}'::jsonb"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> core.update("delete from bodeul.guardian_booking_drafts"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        for (String role : new String[]{"anon", "authenticated", "service_role", "bodeul_admin_runtime", "bodeul_retention_runtime"}) {
            assertThat(owner.queryForObject("select has_table_privilege(?, 'bodeul.guardian_booking_drafts', 'SELECT')", Boolean.class, role)).isFalse();
            assertThat(owner.queryForObject("select has_table_privilege(?, 'bodeul.guardian_booking_drafts', 'INSERT')", Boolean.class, role)).isFalse();
        }
        assertThatThrownBy(() -> core.queryForObject("select bodeul.purge_expired_guardian_booking_drafts(now(), 500)", Long.class))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        var retention = new JdbcTemplate(dataSource("bodeul_retention_runtime"));
        UUID jobId = retention.queryForObject("select bodeul.begin_retention_job('APPLY', now(), now())", UUID.class);
        assertThatThrownBy(() -> retention.queryForList("select * from bodeul.guardian_booking_drafts"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> retention.queryForObject("select bodeul.purge_expired_guardian_booking_drafts(?, 501)", Long.class, jobId))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> retention.queryForObject("select bodeul.purge_expired_guardian_booking_drafts(null::uuid, 1)", Long.class))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> retention.queryForObject("select bodeul.preview_expired_guardian_booking_drafts(null)", Long.class))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void draftInsertRollsBackAndDatabaseRejectsInvalidExpiryAndBodyKey() {
        transaction.executeWithoutResult(status -> {
            drafts.submit(GUARDIAN, PATIENT.id(), command);
            status.setRollbackOnly();
        });
        assertThat(drafts.list(PATIENT)).isEmpty();
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        assertThatThrownBy(() -> owner.update("update bodeul.guardian_booking_drafts set expires_at = created_at + interval '25 hours' where guardian_user_id = ?", GUARDIAN.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> owner.update("update bodeul.guardian_booking_drafts set appointment_body = '{}'::jsonb where guardian_user_id = ?", GUARDIAN.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId()).appointment().clientRequestId()).isEqualTo(command.clientRequestId());
    }

    @Test
    void nonemptyDraftRollbackPreservesOriginalFunctionsAndOtherData() throws Exception {
        drafts.submit(GUARDIAN, PATIENT.id(), command);
        String rollback = java.nio.file.Files.readString(java.nio.file.Path.of("db/rollback/V26__remove_guardian_booking_drafts.sql"));
        assertThatThrownBy(() -> owner.execute(rollback)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(drafts.get(PATIENT, GUARDIAN.id(), command.clientRequestId()).appointment().clientRequestId()).isEqualTo(command.clientRequestId());
        assertThat(owner.queryForObject("select to_regprocedure('bodeul.purge_expired_guardian_booking_drafts(timestamptz,integer)') is not null", Boolean.class)).isTrue();
        assertThat(owner.queryForObject("select to_regclass('bodeul.guardian_booking_approvals') is not null", Boolean.class)).isTrue();
    }

    @Test
    void patientCanReloadAndRevokeInactiveGuardiansApprovalWithRuntimeRole() {
        var grant = grant();
        inactiveAccounts.add(GUARDIAN.firebaseUid());
        var recovered = approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), command.clientRequestId());
        assertThat(recovered.grantId()).isEqualTo(grant.grantId());
        assertThat(recovered.revocationOnly()).isTrue();
        assertThatThrownBy(() -> service.preview(PATIENT, GUARDIAN.id(), command)).isInstanceOf(GuardianBookingException.class);
        assertThatThrownBy(() -> service.grant(PATIENT, GUARDIAN.id(), command, 1, true)).isInstanceOf(GuardianBookingException.class);
        assertThatThrownBy(() -> create(grant)).isInstanceOf(GuardianBookingException.class);

        var revoked = approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), recovered.version());
        assertThat(revoked.version()).isEqualTo(2);
        assertThat(revoked.active()).isFalse();
        var reloaded = approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), command.clientRequestId());
        assertThat(reloaded.revocationOnly()).isTrue();
        assertThat(reloaded.revokedAt()).isNotNull();
        assertThat(reloaded.active()).isFalse();
        assertThat(approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), 2).version()).isEqualTo(2);
        assertThat(eventCount()).isEqualTo(2);
        assertThat(bookingCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void legacyPriceRetryPreservesThePaymentAndAuditTrail(boolean family) {
        // 요금 변경 전 499069e8에서 산출한 합성 요청 지문을 고정해 현재 정규화 코드와 독립적으로 비교한다.
        var request = UUID.fromString("a1910000-0000-0000-0000-000000000027");
        String fingerprint = family
                ? "c472124334a21157d7b99a66aad069d208f622c4e2159c352f4526ad0a278887"
                : "8749afe3a5cb6edf86a3818bc181727ecd2155275b9ed36eec03de0b4221c741";
        int amount = family ? 96_000 : 69_000;
        var draft = legacyBankDraft(family, family ? "FAMILY" : "NONE");
        var retry = new AppointmentService.CreateAppointmentCommand(request, draft);
        var patient = new AppointmentRepository.ParticipantSnapshot("테스트 환자", "010-1234-5678", "patient@example.test");
        var guardian = new AppointmentRepository.ParticipantSnapshot(draft.linkedParticipantName(),
                "010-5555-6666", draft.linkedParticipantEmail());
        Instant at = Instant.parse("2026-10-15T01:00:00Z");
        var original = new AppointmentRepository.AppointmentMutation(
                request, PATIENT.id(), GUARDIAN.id(), PATIENT.id(), PATIENT.role(), patient, guardian, patient,
                draft.hospitalName(), draft.departmentName(), draft.hospitalLatitude(), draft.hospitalLongitude(),
                at, null, at.toEpochMilli(), "2026-10-15", draft.meetingPlace(), draft.specialNotes(),
                draft.patientConditionSummary(), draft.medicationSummary(), draft.mobilitySupportCode(),
                draft.tripTypeCode(), draft.managerGenderPreferenceCode(), 69_000,
                family ? 37_000 : 0, family ? 10_000 : 0, amount, draft.paymentMethodCode(), draft.couponCode(),
                "AWAITING_DEPOSIT");
        var id = context.getBean(AppointmentRepository.class).insert(original,
                context.getBean(AppointmentPublicCodeGenerator.class).nextCode(), fingerprint).orElseThrow().id();

        try (var fixture = new GuardianBookingAssignmentFixture(owner, context.getBean(JdbcTemplate.class),
                new JdbcTemplate(dataSource("bodeul_admin_runtime")), id)) {
            var pending = appointments.getAppointment(PATIENT, id);
            assertThat(pending.finalPrice()).isEqualTo(amount);
            assertThat(pending.couponCode()).isEqualTo(draft.couponCode());
            assertThat(appointments.createAppointment(PATIENT, retry)).isEqualTo(pending);

            fixture.prepareAndConfirm(PATIENT.id(), amount);
            UUID session = fixture.assign(fixture.first);
            var matched = appointments.getAppointment(PATIENT, id);
            assertThat(matched.finalPrice()).isEqualTo(amount);
            assertThat(matched.couponCode()).isEqualTo(draft.couponCode());
            var history = fixture.paymentHistory();
            assertThat(appointments.createAppointment(PATIENT, retry)).isEqualTo(matched);
            var changedCoupon = legacyBankDraft(family, family ? "NONE" : "FAMILY");
            assertThatThrownBy(() -> appointments.createAppointment(PATIENT,
                    new AppointmentService.CreateAppointmentCommand(request, changedCoupon)))
                    .isInstanceOfSatisfying(AppointmentException.class,
                            e -> assertThat(e.error()).isEqualTo("appointment_idempotency_conflict"));
            fixture.assertOnlyAssignment(fixture.first, session, amount);
            assertThat(fixture.paymentHistory()).isEqualTo(history);
            assertThat(appointments.getAppointment(PATIENT, id)).isEqualTo(matched);
        }
    }

    private static AppointmentService.AppointmentDraft legacyBankDraft(boolean family, String coupon) {
        return new AppointmentService.AppointmentDraft("테스트 보호자", "01055556666", "guardian@example.test",
                "검증용 상태", "검증용 복약", "검증 병원", "내과", 37.5, 127.0,
                "2026-10-15 10:00", null, "1층", "검증용 요청",
                family ? "WHEELCHAIR" : "INDEPENDENT", family ? "ROUND_TRIP" : "ONE_WAY",
                "ANY", "BANK_TRANSFER", coupon);
    }

    @Nested
    class PreviewPayment {
        JdbcTemplate core;
        JdbcTemplate admin = new JdbcTemplate(dataSource("bodeul_admin_runtime"));
        ManagerMatchRepository repository;
        ManagerMatchService matches;
        PreviewPaymentService payments;
        // 한국 시간 자정부터 오전 9시 사이에도 취소 가능한 D-3의 만남 09시·진료 10시로 고정한다.
        private final java.time.ZoneId seoul = java.time.ZoneId.of("Asia/Seoul");
        private final Instant start = java.time.LocalDate.now(seoul).plusDays(3).atTime(9, 0).atZone(seoul).toInstant();
        int amount;
        UUID previewGuide;

        @BeforeEach
        void preparePreview() {
            previewGuide = owner.queryForObject("""
                    insert into bodeul.hospital_guides (hospital_name, department_name, step_contract_version, steps)
                    values ('검증 병원', '내과', 1,
                        '[{"order":1,"code":"CARE_COMPLETION","title":"최종 확인","description":"테스트"}]'::jsonb)
                    returning id
                    """, UUID.class);
            core = context.getBean(JdbcTemplate.class);
            amount = command.expectedFinalPrice();
            repository = context.getBean(ManagerMatchRepository.class);
            matches = context.getBean(ManagerMatchService.class);
            payments = context.getBean(PreviewPaymentService.class);
        }

        @AfterEach
        void removePreviewGuide() {
            owner.update("delete from bodeul.hospital_guides where id = ?", previewGuide);
        }

        @Test
        void previewRequiresAnExactGuideBeforeSaving() {
            var input = request("CARD");
            owner.update("update bodeul.hospital_guides set department_name = '외과' where id = ?", previewGuide);
            assertThatThrownBy(() -> payments.create(PATIENT, input))
                    .isInstanceOf(AppointmentException.class).hasMessageContaining("진료과");
            assertThat(appointments.getMyAppointments(PATIENT)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"BANK_TRANSFER", "CARD"})
        void guardianPreviewBindsApprovedCareAndDoesNotGrantReadOrPaymentRights(String method) throws Exception {
            var care = context.getBean(PreviewCareDetailsService.class);
            var input = request(method);
            var requestId = input.clientRequestId();
            var details = new PreviewCareDetails("FEMALE", 62, 160, 55, List.of("검수 질문"), "01000000000");
            var reviewed = new AppointmentService.CreateAppointmentCommand(requestId, input.draft(),
                    input.pricePolicyVersion(), amount, true, details);
            drafts.submit(GUARDIAN, PATIENT.id(), reviewed);
            assertThat(drafts.get(PATIENT, GUARDIAN.id(), requestId).appointment().careDetails()).isEqualTo(details);
            assertThatThrownBy(() -> drafts.grant(PATIENT, GUARDIAN.id(), requestId, 0, true))
                    .isInstanceOf(GuardianBookingException.class);
            var granted = drafts.grant(PATIENT, GUARDIAN.id(), requestId, 0, true, true);
            var changed = new AppointmentService.CreateAppointmentCommand(requestId, input.draft(),
                    input.pricePolicyVersion(), amount, true,
                    new PreviewCareDetails("FEMALE", 62, 160, 55, List.of("다른 질문"), "01000000000"));
            assertThatThrownBy(() -> service.create(GUARDIAN, PATIENT.id(), granted.grantId(), granted.version(), changed))
                    .isInstanceOf(GuardianBookingException.class);
            var receipt = drafts.create(GUARDIAN, GUARDIAN.id(), requestId, granted.grantId(), granted.version());
            var id = receipt.appointmentId();
            assertThat(drafts.create(GUARDIAN, GUARDIAN.id(), requestId, null, -1)).isEqualTo(receipt);
            assertThat(care.get(PATIENT, id).careDetails()).isEqualTo(details);
            assertThatThrownBy(() -> care.get(GUARDIAN, id)).isInstanceOf(AppointmentException.class);
            try (var fixture = actors(id)) {
                var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                matches.claim(manager, id, 0);
                if ("BANK_TRANSFER".equals(method)) {
                    assertThatThrownBy(() -> payments.confirm(GUARDIAN, id, 1, amount))
                            .isInstanceOf(AppointmentException.class);
                    payments.confirm(PATIENT, id, 1, amount);
                }
                assertThat(care.get(manager, id).careDetails()).isEqualTo(details);
                assertThat(appointments.getAppointment(PATIENT, id).status()).isEqualTo("MATCHED");
                assertThatThrownBy(() -> care.get(GUARDIAN, id)).isInstanceOf(AppointmentException.class);
            }
        }

        @Test
        void previewWithoutGuardianDoesNotLinkAnEmergencyContact() {
            var input = request("CARD");
            var d = input.draft();
            var solo = new AppointmentService.AppointmentDraft("", "", "", d.patientConditionSummary(),
                    d.medicationSummary(), d.hospitalName(), d.departmentName(), d.hospitalLatitude(),
                    d.hospitalLongitude(), d.appointmentAt(), d.hospitalAppointmentAt(), d.meetingPlace(),
                    d.specialNotes(), d.mobilitySupportCode(), d.tripTypeCode(), "ANY", "CARD", "NONE");
            var details = new PreviewCareDetails("FEMALE", 62, 160, 55, List.of(), "01000006666");
            var saved = context.getBean(PreviewCareDetailsService.class).create(PATIENT,
                    new AppointmentService.CreateAppointmentCommand(input.clientRequestId(), solo,
                            input.pricePolicyVersion(), amount, true, details));
            assertThat(saved.appointment().guardianUserId()).isNull();
            assertThat(saved.appointment().guardianPhone()).isEmpty();
            assertThatThrownBy(() -> AppointmentDraftNormalizer.normalize(solo))
                    .isInstanceOf(AppointmentException.class);
        }

        @Test
        void guardianGenderFilterChecksAvailabilityAndOnlyOffersToTheApprovedGender() throws Exception {
            var input = request("CARD");
            var d = input.draft();
            var filtered = new AppointmentService.AppointmentDraft(d.linkedParticipantName(), d.linkedParticipantPhone(),
                    d.linkedParticipantEmail(), d.patientConditionSummary(), d.medicationSummary(), d.hospitalName(),
                    d.departmentName(), d.hospitalLatitude(), d.hospitalLongitude(), d.appointmentAt(),
                    d.hospitalAppointmentAt(), d.meetingPlace(), d.specialNotes(), d.mobilitySupportCode(),
                    d.tripTypeCode(), "FEMALE", "CARD", "NONE");
            var requestId = input.clientRequestId();
            var approved = new AppointmentService.CreateAppointmentCommand(requestId, filtered, input.pricePolicyVersion(),
                    amount, true, new PreviewCareDetails("MALE", 62, 160, 55, List.of(), "01000000000"));
            assertThatThrownBy(() -> drafts.submit(GUARDIAN, PATIENT.id(), approved))
                    .isInstanceOf(GuardianBookingException.class);
            UUID sample = UUID.randomUUID();
            owner.update("insert into bodeul.app_users (id, firebase_uid, role, name, phone, email) "
                    + "values (?, ?, 'MANAGER', '조건 확인용', '', '')", sample, sample.toString());
            try {
                owner.update("insert into bodeul.preview_manager_matching_gender values (?, 'FEMALE')", sample);
                drafts.submit(GUARDIAN, PATIENT.id(), approved);
                var grant = drafts.grant(PATIENT, GUARDIAN.id(), requestId, 0, true, true);
                var id = drafts.create(GUARDIAN, GUARDIAN.id(), requestId, grant.grantId(), grant.version()).appointmentId();
                try (var fixture = actors(id)) {
                    owner.update("insert into bodeul.preview_manager_matching_gender values (?, 'FEMALE'), (?, 'MALE')",
                            fixture.first, fixture.second);
                    try {
                        assertThat(repository.list(fixture.second)).isEmpty();
                        assertThat(repository.list(fixture.first)).extracting(ManagerMatchService.Offer::id).contains(id);
                        assertThatThrownBy(() -> repository.claim(id, fixture.second, 0))
                                .isInstanceOf(AppointmentException.class);
                        assertThat(repository.claim(id, fixture.first, 0)).isNotNull();
                    } finally {
                        owner.update("delete from bodeul.preview_manager_matching_gender where manager_user_id in (?,?)",
                                fixture.first, fixture.second);
                    }
                }
            } finally {
                owner.update("delete from bodeul.preview_manager_matching_gender where manager_user_id = ?", sample);
                owner.update("delete from bodeul.app_users where id = ?", sample);
            }
        }

        private AppointmentService.CreateAppointmentCommand request(String method) {
            var draft = GuardianBookingTestFixtures.draft(start, start.plus(Duration.ofHours(1)), "검증 병원", method);
            return new AppointmentService.CreateAppointmentCommand(UUID.randomUUID(), draft,
                    command.pricePolicyVersion(), amount, true);
        }

        private GuardianBookingAssignmentFixture actors(UUID id) {
            var fixture = new GuardianBookingAssignmentFixture(owner, core, admin, id);
            fixture.createActors();
            return fixture;
        }

        private void assertPreviewHolds(UUID userId, long references, long active) {
            assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, userId, userId.toString()))
                    .containsEntry("previewManagerHolds", references)
                    .containsEntry("activePreviewManagerHolds", active);
        }

        @Test
        void matchedBookingOnSecondDayCannotBeCanceledThroughServiceOrWriteQuery() throws Exception {
            Instant meeting = java.time.LocalDate.now(seoul).plusDays(2).atTime(14, 0).atZone(seoul).toInstant();
            var draft = GuardianBookingTestFixtures.draft(meeting, meeting.plus(Duration.ofHours(1)), "검증 병원", "CARD");
            var request = new AppointmentService.CreateAppointmentCommand(UUID.randomUUID(), draft,
                    command.pricePolicyVersion(), amount, true);
            var id = payments.create(PATIENT, request).id();
            try (var fixture = actors(id)) {
                var first = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                matches.claim(first, id, 0);
                assertThatThrownBy(() -> appointments.cancelAppointment(PATIENT, id, 1))
                        .isInstanceOf(AppointmentException.class);
                assertThat(context.getBean(AppointmentRepository.class).cancel(id, 1)).isEmpty();
                var stillMatched = appointments.getAppointment(PATIENT, id);
                assertThat(stillMatched.status()).isEqualTo("MATCHED");
                assertThat(stillMatched.version()).isOne();
                assertThat(stillMatched.managerUserId()).isEqualTo(first.id());
            }
        }

        @ParameterizedTest
        @CsvSource({"CARD,1,PREVIEW_CARD_SIMULATED", "BANK_TRANSFER,2,PREVIEW_DEPOSIT_SIMULATED"})
        void releasedBookingKeepsPaymentAndRestrictsCareAndCancellationNotes(
                String method, long version, String payment) throws Exception {
            var care = context.getBean(PreviewCareDetailsService.class);
            var input = request(method);
            var details = new PreviewCareDetails("FEMALE", 62, 160, 55, List.of("질문"), "01000000000");
            var id = care.create(PATIENT, new AppointmentService.CreateAppointmentCommand(
                    input.clientRequestId(), input.draft(), input.pricePolicyVersion(), amount, true, details))
                    .appointment().id();
            try (var fixture = actors(id); AutoCloseable history = () -> clearRematchHistory(id)) {
                var first = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                var second = new AppUser(fixture.second, fixture.second.toString(), AppUserRole.MANAGER);
                matches.claim(first, id, 0);
                if (method.equals("BANK_TRANSFER")) payments.confirm(PATIENT, id, 1, amount);
                assertThat(care.get(first, id).careDetails()).isEqualTo(details);
                var reason = new CancellationRequest(version, "OTHER", "전 담당자 메모");
                assertThatThrownBy(() -> matches.release(second, id, reason)).isInstanceOf(AppointmentException.class);
                matches.release(first, id, reason);
                var inbox = context.getBean(AppointmentNotificationService.class);
                assertThat(inbox.list(first)).isEmpty();
                assertThat(inbox.list(PATIENT)).extracting(item -> item.kind().name())
                        .containsExactlyInAnyOrder("MATCH_HISTORY", "RELEASED");

                var waiting = appointments.getAppointment(PATIENT, id);
                assertThat(waiting.status()).isEqualTo("REQUESTED");
                assertThat(waiting.version()).isEqualTo(version + 1);
                assertThat(waiting.managerUserId()).isNull();
                assertThat(waiting.paymentStatusCode()).isEqualTo(payment);
                assertThat(waiting.cancellation().actorRole()).isEqualTo("MANAGER");
                assertThat(waiting.cancellation().reasonCode()).isEqualTo("OTHER");
                assertThat(waiting.cancellation().memo()).isNull();
                assertThat(appointments.getMyAppointments(PATIENT)).contains(waiting);
                assertThat(appointments.getMyAppointments(first)).isEmpty();
                assertThatThrownBy(() -> care.get(first, id)).isInstanceOf(AppointmentException.class);
                assertThat(matches.list(first)).extracting(ManagerMatchService.Offer::id).doesNotContain(id);
                assertThat(matches.list(second)).extracting(ManagerMatchService.Offer::id).contains(id);
                assertThatThrownBy(() -> matches.claim(first, id, waiting.version())).isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> appointments.cancelWithReason(PATIENT, id, reason))
                        .isInstanceOf(AppointmentException.class);

                assertThat(matches.claim(second, id, waiting.version())).isNotNull();
                var reassigned = appointments.getAppointment(PATIENT, id);
                assertThat(inbox.list(PATIENT)).extracting(item -> item.kind().name())
                        .containsExactlyInAnyOrder("MATCH_HISTORY", "RELEASED", "MATCHED");
                assertThat(inbox.list(second)).extracting(item -> item.kind().name()).containsExactly("MATCHED");
                assertThat(reassigned.version()).isEqualTo(version + 2);
                assertThat(reassigned.status()).isEqualTo("MATCHED");
                assertThat(reassigned.managerUserId()).isEqualTo(second.id());
                assertThat(reassigned.paymentStatusCode()).isEqualTo(payment);
                assertThat(reassigned.finalPrice()).isEqualTo(amount);
                assertThat(reassigned.cancellation()).isNull();
                assertThat(care.get(second, id).careDetails()).isEqualTo(details);
                assertThatThrownBy(() -> care.get(first, id)).isInstanceOf(AppointmentException.class);

                var canceled = appointments.cancelWithReason(PATIENT, id,
                        new CancellationRequest(reassigned.version(), "OTHER", "환자 메모"));
                assertThat(canceled.status()).isEqualTo("CANCELED");
                assertThat(canceled.paymentStatusCode()).isEqualTo(payment);
                assertThat(canceled.finalPrice()).isEqualTo(amount);
                assertThat(canceled.version()).isEqualTo(version + 3);
                assertThat(canceled.cancellation().actorRole()).isEqualTo("PATIENT");
                assertThat(canceled.cancellation().memo()).isEqualTo("환자 메모");
                assertThat(canceled.cancellation().canceledAt()).isNotBlank();
                assertThat(appointments.getMyAppointments(PATIENT)).contains(canceled);
                assertThat(appointments.getAppointment(PATIENT, id)).isEqualTo(canceled);
                assertThat(appointments.getAppointment(second, id).cancellation().memo()).isNull();
                assertThat(care.get(second, id).careDetails()).isNull();
                assertThatThrownBy(() -> appointments.getAppointment(first, id)).isInstanceOf(AppointmentException.class);
            }
        }

        private void clearRematchHistory(UUID id) {
            // 일반 배정 fixture의 예약 ID 조회로는 분리된 이전 세션을 찾을 수 없다.
            owner.update("delete from bodeul.appointment_cancellations where appointment_id = ?", id);
            owner.update("""
                    with audited as (
                        delete from bodeul.companion_session_assignment_audits
                        where appointment_request_id = ? returning companion_session_id
                    )
                    delete from bodeul.companion_sessions
                    where appointment_request_id is null and id in (select companion_session_id from audited)
                    """, id);
        }

        @Test
        void filteredMatchesOnlyNarrowVisibleOffersAndNeverExposeCareColumns() {
            var profiles = context.getBean(PreviewManagerService.class);
            var input = request("CARD");
            var details = new PreviewCareDetails("FEMALE", 69, 160, 55, List.of(), "01000000000");
            var create = new AppointmentService.CreateAppointmentCommand(input.clientRequestId(), input.draft(),
                    input.pricePolicyVersion(), amount, true, details);
            var id = context.getBean(PreviewCareDetailsService.class).create(PATIENT, create).appointment().id();
            try (var fixture = actors(id)) {
                var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                var original = matches.list(manager);
                assertThat(original).extracting(ManagerMatchService.Offer::id).containsExactly(id);
                assertThat(profiles.filtered(manager, "FEMALE", 60, 69)).isEqualTo(original);
                assertThat(profiles.filtered(manager, null, 70, null)).isEmpty();
                assertThat(profiles.filtered(manager, "MALE", null, null)).isEmpty();
                assertThat(profiles.filtered(manager, null, null, 69)).isEqualTo(original);
                assertThat(profiles.filtered(manager, null, 69, 69)).isEmpty();
                assertThat(profiles.filtered(manager, null, null, null)).isEmpty();
                var sql = "select * from bodeul.filtered_preview_matches(?, 'FEMALE', null, null)";
                assertThat(core.queryForMap(sql, manager.id())).containsOnlyKeys("appointment_id", "version",
                        "hospital_name", "appointment_at", "hospital_appointment_at");
                assertThat(core.queryForList(sql, PATIENT.id())).isEmpty();
                GuardianBookingAssignmentFixture.assertState("42501", () -> admin.queryForList(sql, manager.id()));
                matches.claim(manager, id, 0);
                assertThat(profiles.filtered(manager, "FEMALE", null, null)).isEmpty();
            }
        }

        @Test
        void managerProfileFollowsAssignmentConsentAndTheReviewedSession() throws Exception {
            var profiles = context.getBean(PreviewManagerService.class);
            var storage = context.getBean(PreviewManagerRepository.class);
            var id = payments.create(PATIENT, request("CARD")).id();
            owner.update("update bodeul.appointment_requests set guardian_user_id = ? where id = ?", GUARDIAN.id(), id);
            try (var fixture = actors(id)) {
                var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                var other = new AppUser(fixture.second, fixture.second.toString(), AppUserRole.MANAGER);
                // 실심사와 별개인 격리 검증용 표본. 검토·승인 절차는 preview_qualification_reviews.sql에서 검사한다.
                owner.update("""
                        insert into bodeul.preview_qualification_reviews
                            (manager_user_id,kind,status,version,pixels,badge_submission_version)
                        values (?, 'DEMENTIA','APPROVED',2,?,1), (?, 'PRIVATE','APPROVED',2,?,null)
                        """, manager.id(), new byte[32768], manager.id(), new byte[32768]);
                assertThat(profiles.own(manager).badges()).containsExactly("병원 동행 매니저", "치매교육 수료증");
                assertThat(profiles.own(manager).version()).isZero();
                assertThat(profiles.own(manager).temperature()).isEqualByComparingTo("36.5");
                byte[] pixels = new byte[6272];
                pixels[0] = 123;
                var assignment = Map.of(id, manager.id());
                var edited = profiles.update(manager, 0, " 소개입니다. ", java.util.Base64.getEncoder().encodeToString(pixels));
                assertThat(edited.version()).isEqualTo(1);
                assertThat(edited.portrait()).isEqualTo(pixels);
                assertThat(profiles.allowedPortraits(PATIENT, assignment)).isEmpty();
                assertThatThrownBy(() -> profiles.update(manager, 0, "덮어쓰기")).isInstanceOf(AppointmentException.class);
                assertThat(profiles.own(other).introduction()).isEmpty();
                for (var client : List.of(core, admin)) {
                    GuardianBookingAssignmentFixture.assertState("42501", () ->
                            client.queryForList("select * from bodeul.preview_manager_introductions"));
                }
                GuardianBookingAssignmentFixture.assertState("42501", () -> admin.queryForList(
                        "select * from bodeul.read_preview_manager_profile(?, null, ?)", manager.id(), manager.id()));
                assertThatThrownBy(() -> profiles.assigned(PATIENT, id)).isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> storage.read(manager.id(), null, other.id())).isInstanceOf(AppointmentException.class);
                assertThat(profiles.filtered(manager, "FEMALE", null, null)).isEmpty();
                var session = matches.claim(manager, id, 0);
                var shown = profiles.assigned(PATIENT, id);
                assertThat(shown.introduction()).isEqualTo("소개입니다.");
                assertThat(shown.portrait()).isEqualTo(pixels);
                assertThat(shown.badges()).containsExactly("병원 동행 매니저", "치매교육 수료증");
                assertThat(profiles.allowedPortraits(PATIENT, assignment).get(id)).isEqualTo(pixels);
                assertThat(profiles.allowedPortraits(PATIENT, Map.of(id, other.id()))).isEmpty();
                assertThat(profiles.allowedPortraits(GUARDIAN, assignment)).isEmpty();
                assertThat(shown.completedCount()).isNull();
                assertThat(shown.version()).isNull();
                assertThat(shown.displayName()).isEqualTo("첫 매니저");
                assertThatThrownBy(() -> profiles.assigned(GUARDIAN, id)).isInstanceOf(AppointmentException.class);
                GuardianBookingPostgresConfiguration.shareAppointment(context, PATIENT, id, true);
                awaitDatabaseGrantTime();
                assertThat(profiles.assigned(GUARDIAN, id).displayName()).isEmpty();
                assertThat(profiles.assigned(GUARDIAN, id).portrait()).isEqualTo(pixels);
                assertThat(profiles.assigned(GUARDIAN, id).badges()).isEqualTo(shown.badges());
                assertThat(profiles.allowedPortraits(GUARDIAN, assignment)).isEmpty();
                GuardianBookingPostgresConfiguration.shareChat(context, PATIENT, id);
                awaitDatabaseGrantTime();
                assertThat(profiles.allowedPortraits(GUARDIAN, assignment).get(id)).isEqualTo(pixels);
                GuardianBookingPostgresConfiguration.shareAppointment(context, PATIENT, id, false);
                assertThat(profiles.allowedPortraits(GUARDIAN, assignment)).isEmpty();
                assertThatThrownBy(() -> profiles.assigned(GUARDIAN, id)).isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> storage.read(GUARDIAN.id(), id, manager.id())).isInstanceOf(AppointmentException.class);

                owner.update("update bodeul.appointment_requests set status = 'COMPLETED' where id = ?", id);
                owner.update("""
                        update bodeul.companion_sessions set current_status = 'COMPLETED',
                            care_ended_at = now(), completed_at = now() where id = ?
                        """, session);
                assertThat(profiles.own(manager).completedCount()).isOne();
                assertThat(profiles.assigned(PATIENT, id).portrait()).isNull();
                assertThat(profiles.assigned(PATIENT, id).badges()).containsExactly("병원 동행 매니저");
                assertThat(profiles.allowedPortraits(PATIENT, assignment)).isEmpty();
                assertThat(profiles.own(manager).temperature()).isEqualByComparingTo("36.6");
                appointments.updateAppointmentFollowUp(PATIENT, id,
                        new AppointmentService.UpdateAppointmentFollowUpCommand(0, null, null, null, null,
                                new AppointmentService.ReviewStars(5, 4, 3)));
                assertThat(profiles.own(manager).temperature()).isEqualByComparingTo("36.8");
                appointments.updateAppointmentFollowUp(PATIENT, id,
                        new AppointmentService.UpdateAppointmentFollowUpCommand(1, null, null, null, null,
                                new AppointmentService.ReviewStars(1, 1, 1)));
                assertThat(profiles.assigned(PATIENT, id).temperature()).isEqualByComparingTo("36.2");
                owner.update("update bodeul.appointment_requests set manager_user_id = ? where id = ?", other.id(), id);
                assertThatThrownBy(() -> profiles.assigned(PATIENT, id)).isInstanceOf(AppointmentException.class);
                assertThat(profiles.own(other).temperature()).isEqualByComparingTo("36.5");
                var noIntroduction = profiles.update(manager, 1, "");
                assertThat(noIntroduction.version()).isEqualTo(2);
                assertThat(noIntroduction.portrait()).isEqualTo(pixels);
                assertThat(profiles.update(manager, 2, "", "").portrait()).isNull();
                var rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                        "db/rollback/V37__remove_preview_manager_profiles_and_filters.sql"));
                assertThatThrownBy(() -> owner.execute(rollback)).hasStackTraceContaining("매니저 소개가 남아");
            }
        }

        @Test
        void careDetailsAreVersionedPrivateAndNeverRestoredByRetry() throws Exception {
            var care = context.getBean(PreviewCareDetailsService.class);
            var data = context.getBean(PreviewCareDetailsRepository.class);
            var input = request("CARD");
            var original = new PreviewCareDetails("FEMALE", 62, 160, 55, List.of(), "01000000000");
            var command = new AppointmentService.CreateAppointmentCommand(input.clientRequestId(), input.draft(),
                    input.pricePolicyVersion(), amount, true, original);
            var created = care.create(PATIENT, command);
            var id = created.appointment().id();
            try (var fixture = actors(id)) {
                assertThat(created.careDetails()).isEqualTo(original);
                assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                        .containsEntry("appointmentCareDetails", 1L);
                assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, GUARDIAN.id(), GUARDIAN.firebaseUid()))
                        .containsEntry("appointmentCareDetails", 0L);
                assertThat(data.read(created.appointment(), GUARDIAN.id())).isEmpty();
                assertThat(data.read(created.appointment(), fixture.first)).isEmpty();
                for (var client : List.of(core, admin)) {
                    GuardianBookingAssignmentFixture.assertState("42501", () ->
                            client.queryForList("select * from bodeul.appointment_care_details"));
                }
                GuardianBookingAssignmentFixture.assertState("42501", () -> admin.queryForList(
                        "select * from bodeul.read_preview_care_details(?, ?, 0)", id, PATIENT.id()));

                var instructions = new AppointmentService.UpdateInstructionsCommand(0, "상태", "약", "전달");
                var invalid = new PreviewCareDetails("FEMALE", 63, 160, 55, List.of(), "01000000001");
                assertThatThrownBy(() -> care.update(PATIENT, id, instructions, invalid))
                        .isInstanceOf(AppointmentException.class);
                assertThat(care.get(PATIENT, id)).isEqualTo(created);
                var edited = new PreviewCareDetails("FEMALE", 62, 160, 55,
                        List.of("질문 1", "쉼표, 따옴표 \"와 역슬래시 \\", "질문 3", "질문 4"), "01000000001");
                var changed = care.update(PATIENT, id, instructions, edited);
                assertThat(changed.appointment().version()).isEqualTo(1);
                assertThat(care.get(PATIENT, id)).isEqualTo(changed);
                assertThat(care.create(PATIENT, command)).isEqualTo(changed);
                assertThatThrownBy(() -> care.update(PATIENT, id, instructions, original))
                        .isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> care.create(PATIENT, input)).isInstanceOf(AppointmentException.class);

                var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                var session = matches.claim(manager, id, 1);
                var matched = care.get(manager, id);
                assertThat(matched.careDetails()).isEqualTo(edited);
                assertThat(data.read(matched.appointment(), fixture.second)).isEmpty();
                inactiveAccounts.add(manager.firebaseUid());
                assertThat(care.get(manager, id).careDetails()).isNull();
                inactiveAccounts.clear();
                owner.update("update bodeul.companion_sessions set care_ended_at = now() where id = ?", session);
                assertThat(care.get(manager, id).careDetails()).isNull();
                assertThat(care.get(PATIENT, id).careDetails()).isEqualTo(edited);
                String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                        "db/rollback/V36__remove_appointment_care_details_preview.sql"));
                assertThatThrownBy(() -> owner.execute(rollback)).hasStackTraceContaining("예약 부가 정보가 남아");
            }
        }

        @Test
        void careDetailsCannotBeAddedToAnExistingLegacyBookingByChangingInstructions() {
            var legacy = payments.create(PATIENT, request("CARD"));
            var care = context.getBean(PreviewCareDetailsService.class);
            assertThatThrownBy(() -> care.update(PATIENT, legacy.id(),
                    new AppointmentService.UpdateInstructionsCommand(0, "변경", "", ""),
                    new PreviewCareDetails("MALE", 18, 180, 70, List.of(), "01000000000")))
                    .isInstanceOf(AppointmentException.class);
            assertThat(care.get(PATIENT, legacy.id()).appointment()).isEqualTo(legacy);
            assertThat(care.get(PATIENT, legacy.id()).careDetails()).isNull();
        }

        @Test
        void instructionsKeepTheQuoteAndDeadlineAndStopAfterClaim() {
            var row = payments.create(PATIENT, request("BANK_TRANSFER"));
            var id = row.id();
            try (var fixture = actors(id)) {
                var update = new AppointmentService.UpdateInstructionsCommand(
                        0, "  확인할 내용  ", "약".repeat(2000), "첫 줄\n둘째 줄");
                var changed = appointments.updateInstructions(PATIENT, id, update);
                assertThat(changed.version()).isEqualTo(1);
                assertThat(changed.patientConditionSummary()).isEqualTo("확인할 내용");
                assertThat(changed.medicationSummary()).isEqualTo(update.medicationSummary());
                assertThat(changed.specialNotes()).isEqualTo(update.specialNotes());
                assertThat(changed).usingRecursiveComparison()
                        .ignoringFields("version", "patientConditionSummary", "medicationSummary", "specialNotes")
                        .isEqualTo(row);
                assertThatThrownBy(() -> appointments.updateInstructions(PATIENT, id, update))
                        .isInstanceOfSatisfying(AppointmentException.class,
                                e -> assertThat(e.error()).isEqualTo("appointment_version_conflict"));
                assertThatThrownBy(() -> repository.claim(id, fixture.first, 0)).isInstanceOf(AppointmentException.class);
                assertThat(repository.claim(id, fixture.first, 1)).isNull();
                var due = appointments.getAppointment(PATIENT, id);
                assertThatThrownBy(() -> appointments.updateInstructions(PATIENT, id,
                        new AppointmentService.UpdateInstructionsCommand(due.version(), "변경", "", "")))
                        .isInstanceOfSatisfying(AppointmentException.class,
                                e -> assertThat(e.error()).isEqualTo("appointment_state_conflict"));
                assertThat(appointments.getAppointment(PATIENT, id)).isEqualTo(due);
                assertNoCharge(id, 0);
            }
        }

        private void assertNoCharge(UUID id, int assignments) {
            for (String table : new String[]{"appointment_bank_transfer_payments", "appointment_payment_events",
                    "companion_sessions", "companion_session_assignment_audits"}) {
                assertThat(owner.queryForObject("select count(*) from bodeul." + table
                        + " where appointment_request_id = ?", Integer.class, id))
                        .as(table).isEqualTo(table.startsWith("companion_") ? assignments : 0);
            }
            var view = appointments.getAppointment(PATIENT, id);
            assertThat(view.paymentApprovalCode()).isEmpty();
            assertThat(view.paymentApprovedAt()).isEmpty();
            assertThat(view.paymentProviderLabel()).isEmpty();
            assertThat(view.finalPrice()).isEqualTo(amount);
        }

        @ParameterizedTest
        @ValueSource(strings = {"CARD", "BANK_TRANSFER"})
        void previewIsOptInAndSettlementIsIdempotent(String method) throws Exception {
            var input = request(method);
            var pending = payments.create(PATIENT, input);
            UUID id = pending.id();
            try (var fixture = actors(id)) {
                assertThat(pending.paymentStatusCode()).isEqualTo("PREVIEW_MATCHING");
                assertThat(Instant.parse(pending.previewPaymentUntil())).isBetween(
                        Instant.now().plusSeconds(172740), Instant.now().plusSeconds(172801));
                assertThat(payments.create(PATIENT, input)).isEqualTo(pending);
                assertThatThrownBy(() -> appointments.createAppointment(PATIENT,
                        new AppointmentService.CreateAppointmentCommand(input.clientRequestId(), input.draft(),
                                input.pricePolicyVersion(), amount))).isInstanceOf(AppointmentException.class);
                assertThat(fixture.offered(fixture.first)).isFalse();
                GuardianBookingAssignmentFixture.assertState("P0002", () -> fixture.claim(fixture.first, 0));
                GuardianBookingAssignmentFixture.assertState("42501", () -> admin.queryForObject(
                        "select bodeul.claim_match_with_preview(?, ?, 0)", UUID.class, id, fixture.first));
                GuardianBookingAssignmentFixture.assertState("42501", () -> core.update(
                        "update bodeul.appointment_requests set payment_status_code = 'AUTHORIZED' where id = ?", id));
                var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                assertThat(matches.list(manager)).extracting(ManagerMatchService.Offer::id).contains(id);
                assertNoCharge(id, 0);
                UUID session = matches.claim(manager, id, 0);
                assertThat(matches.claim(manager, id, 0)).isEqualTo(session);
                assertThatThrownBy(() -> repository.claim(id, fixture.second, 0)).isInstanceOf(AppointmentException.class);
                if (method.equals("BANK_TRANSFER")) {
                    assertThat(session).isNull();
                    var due = appointments.getAppointment(PATIENT, id);
                    assertThat(due.paymentStatusCode()).isEqualTo("PREVIEW_DEPOSIT_DUE");
                    assertThat(due.managerUserId()).isNull();
                    assertPreviewHolds(fixture.first, 1L, 1L);
                    assertPreviewHolds(fixture.second, 0L, 0L);
                    assertPreviewHolds(PATIENT.id(), 0L, 0L);
                    assertThat(Instant.parse(due.previewPaymentUntil())).isBetween(
                            Instant.now().plusSeconds(10740), Instant.now().plusSeconds(10801));
                    assertThat(matches.list(manager)).extracting(ManagerMatchService.Offer::id).doesNotContain(id);
                    assertThatThrownBy(() -> appointments.getAppointment(manager, id)).isInstanceOf(AppointmentException.class);
                    assertThatThrownBy(() -> payments.confirm(GUARDIAN, id, 1, amount)).isInstanceOf(AppointmentException.class);
                    var other = new AppUser(UUID.randomUUID(), "other", AppUserRole.PATIENT);
                    assertThatThrownBy(() -> payments.confirm(other, id, 1, amount)).isInstanceOf(AppointmentException.class);
                    assertThatThrownBy(() -> payments.confirm(PATIENT, id, 1, amount + 1)).isInstanceOf(AppointmentException.class);
                    assertThatThrownBy(() -> payments.confirm(PATIENT, id, 0, amount)).isInstanceOf(AppointmentException.class);
                    inactiveAccounts.add(manager.firebaseUid());
                    assertThatThrownBy(() -> payments.confirm(PATIENT, id, 1, amount)).isInstanceOf(AppointmentException.class);
                    inactiveAccounts.clear();
                    assertNoCharge(id, 0);
                    payments.confirm(PATIENT, id, 1, amount);
                    payments.confirm(PATIENT, id, 1, amount);
                } else {
                    assertThat(session).isNotNull();
                    assertThatThrownBy(() -> payments.confirm(PATIENT, id, 1, amount)).isInstanceOf(AppointmentException.class);
                }
                assertPreviewHolds(fixture.first, 0L, 0L);
                var result = appointments.getAppointment(PATIENT, id);
                assertThat(result.paymentStatusCode()).isEqualTo(method.equals("CARD")
                        ? "PREVIEW_CARD_SIMULATED" : "PREVIEW_DEPOSIT_SIMULATED");
                assertThat(result.previewPaymentUntil()).isNull();
                assertThat(result.status()).isEqualTo("MATCHED");
                assertThat(result.managerUserId()).isEqualTo(manager.id());
                assertThat(appointments.getAppointment(manager, id).patientName()).isEqualTo("테스트 환자");
                assertThat(payments.create(PATIENT, input)).isEqualTo(result);
                assertNoCharge(id, 1);
                var rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                        "db/rollback/V33__remove_preview_after_match_payment.sql"));
                assertThatThrownBy(() -> owner.execute(rollback)).hasStackTraceContaining("모의 결제 예약");
            }
        }

        @Test
        void depositReceiptAndFreshDetailUseTheDatabaseVersionNotClientState() throws Exception {
            // 인증 필터는 별도 API 테스트에서 검증한다. 여기서는 실제 컨트롤러와 DB 사이의 계약을 검증한다.
            var mvc = MockMvcBuilders.standaloneSetup(new PreviewPaymentController(payments, ignored -> {}),
                            new ManagerMatchController(matches, ignored -> {}), new AppointmentController(appointments, ignored -> {}))
                    .defaultRequest(get("/").accept("application/json"))
                    .alwaysExpect(content().contentTypeCompatibleWith("application/json"))
                    .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
            var input = request("BANK_TRANSFER");
            var mapper = context.getBean(ObjectMapper.class);
            ObjectNode body = mapper.valueToTree(input.draft());
            body.put("clientRequestId", input.clientRequestId().toString())
                    .put("pricePolicyVersion", input.pricePolicyVersion()).put("expectedFinalPrice", amount);
            String path = "/api/appointments/match-payment-preview";
            var previous = SecurityContextHolder.getContext();
            var auth = SecurityContextHolder.createEmptyContext();
            SecurityContextHolder.setContext(auth);
            try {
                auth.setAuthentication(new TestingAuthenticationToken(PATIENT, null));
                var result = mvc.perform(post(path).contentType("application/json").content(body.toString()))
                        .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.paymentStatusCode").value("PREVIEW_MATCHING"))
                        .andExpect(jsonPath("$.version").value(0)).andReturn();
                var id = UUID.fromString(mapper.readTree(result.getResponse().getContentAsByteArray()).path("id").asText());
                try (var fixture = actors(id)) {
                    var manager = new AppUser(fixture.first, fixture.first.toString(), AppUserRole.MANAGER);
                    auth.setAuthentication(new TestingAuthenticationToken(manager, null));
                    mvc.perform(post("/api/appointments/manager-matches/{id}", id)
                                    .contentType("application/json").content("{\"version\":0}"))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.appointmentId").value(id.toString()))
                            .andExpect(jsonPath("$.sessionId").isEmpty()).andExpect(jsonPath("$.depositPending").value(true));
                    assertNoCharge(id, 0);
                    auth.setAuthentication(new TestingAuthenticationToken(PATIENT, null));
                    var due = mvc.perform(get("/api/appointments/{id}", id)).andExpect(status().isOk())
                            .andExpect(jsonPath("$.paymentStatusCode").value("PREVIEW_DEPOSIT_DUE"))
                            .andExpect(jsonPath("$.managerUserId").isEmpty()).andExpect(jsonPath("$.version").value(1))
                            .andExpect(jsonPath("$.previewPaymentUntil").isNotEmpty()).andReturn();
                    var read = mapper.readTree(due.getResponse().getContentAsByteArray());
                    var confirm = mapper.createObjectNode().put("version", read.get("version").longValue())
                            .put("expectedFinalPrice", read.get("finalPrice").intValue());
                    for (int attempt = 0; attempt < 2; attempt++) {
                        mvc.perform(post(path + "/{id}/deposit", id).contentType("application/json").content(confirm.toString()))
                                .andExpect(status().isOk()).andExpect(jsonPath("$.appointmentId").value(id.toString()));
                    }
                    mvc.perform(get("/api/appointments/{id}", id)).andExpect(status().isOk())
                            .andExpect(jsonPath("$.status").value("MATCHED"))
                            .andExpect(jsonPath("$.paymentStatusCode").value("PREVIEW_DEPOSIT_SIMULATED"))
                            .andExpect(jsonPath("$.previewPaymentUntil").doesNotHaveJsonPath())
                            .andExpect(jsonPath("$.managerUserId").value(fixture.first.toString()));
                    assertNoCharge(id, 1);
                }
            } finally {
                SecurityContextHolder.setContext(previous);
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"CARD", "BANK_TRANSFER"})
        void editsKeepTheSelectedMethodAndInvalidateStaleOffers(String method) {
            var pending = payments.create(PATIENT, request(method));
            var id = pending.id();
            try (var fixture = actors(id)) {
                var changed = request(method.equals("CARD") ? "BANK_TRANSFER" : "CARD").draft();
                assertThatThrownBy(() -> appointments.updateAppointment(PATIENT, id,
                        new AppointmentService.UpdateAppointmentCommand(0, changed))).isInstanceOf(AppointmentException.class);
                var edited = appointments.updateAppointment(PATIENT, id,
                        new AppointmentService.UpdateAppointmentCommand(0, request(method).draft()));
                assertThat(edited.paymentStatusCode()).isEqualTo("PREVIEW_MATCHING");
                assertThat(edited.previewPaymentUntil()).isEqualTo(pending.previewPaymentUntil());
                GuardianBookingAssignmentFixture.assertState("P0001", () -> fixture.assign(fixture.first));
                assertThatThrownBy(() -> repository.claim(id, fixture.first, 0)).isInstanceOf(AppointmentException.class);
                assertNoCharge(id, 0);
                repository.claim(id, fixture.first, edited.version());
                if (method.equals("BANK_TRANSFER")) {
                    var due = appointments.getAppointment(PATIENT, id);
                    assertThatThrownBy(() -> appointments.updateAppointment(PATIENT, id,
                            new AppointmentService.UpdateAppointmentCommand(due.version(), request(method).draft())))
                            .isInstanceOf(AppointmentException.class);
                    payments.confirm(PATIENT, id, due.version(), amount);
                }
                assertNoCharge(id, 1);
            }
        }

        @Test
        void expiredCardOfferCannotBeClaimedOrMovedToASecondDeadline() {
            var input = request("CARD");
            var id = payments.create(PATIENT, input).id();
            try (var fixture = actors(id)) {
                new JdbcTemplate(dataSource("bodeul_migration")).update(
                        "update bodeul.appointment_requests set preview_payment_until = now() where id = ?", id);
                assertThat(repository.list(fixture.first)).extracting(ManagerMatchService.Offer::id).doesNotContain(id);
                assertThatThrownBy(() -> repository.claim(id, fixture.first, 0)).isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> appointments.updateAppointment(PATIENT, id,
                        new AppointmentService.UpdateAppointmentCommand(0, input.draft()))).isInstanceOf(AppointmentException.class);
                assertThatThrownBy(() -> appointments.updateInstructions(PATIENT, id,
                        new AppointmentService.UpdateInstructionsCommand(0, "수정", "", "")))
                        .isInstanceOfSatisfying(AppointmentException.class,
                                e -> assertThat(e.error()).isEqualTo("appointment_state_conflict"));
                var replay = payments.create(PATIENT, input);
                assertThat(replay.status()).isEqualTo("CANCELED");
                assertThat(replay.paymentStatusCode()).isEqualTo("PREVIEW_EXPIRED");
                assertThat(replay.previewPaymentUntil()).isNull();
                assertNoCharge(id, 0);
            }
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void cancelOrExpiryReleasesTheHeldSlotAndCannotBeConfirmed(boolean cancel) {
            var id = payments.create(PATIENT, request("BANK_TRANSFER")).id();
            var other = appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                    UUID.randomUUID(), start.plusSeconds(600))).id();
            try (var fixture = actors(id);
                 var overlapping = new GuardianBookingAssignmentFixture(owner, core, admin, other)) {
                assertThat(repository.claim(id, fixture.first, 0)).isNull();
                assertThat(overlapping.offered(fixture.first)).isFalse();
                assertThat(overlapping.offered(fixture.second)).isTrue();
                assertPreviewHolds(fixture.first, 1L, 1L);
                if (cancel) {
                    appointments.cancelAppointment(PATIENT, id, 1);
                    assertPreviewHolds(fixture.first, 0L, 0L);
                } else {
                    GuardianBookingAssignmentFixture.assertState("42501", () -> core.update(
                            "update bodeul.appointment_requests set preview_payment_until = now() where id = ?", id));
                    new JdbcTemplate(dataSource("bodeul_migration")).update(
                            "update bodeul.appointment_requests set preview_payment_until = now() where id = ?", id);
                    assertPreviewHolds(fixture.first, 1L, 0L);
                    assertThat(appointments.getAppointment(PATIENT, id).paymentStatusCode()).isEqualTo("PREVIEW_EXPIRED");
                }
                assertThat(appointments.getAppointment(PATIENT, id).status()).isEqualTo("CANCELED");
                assertThatThrownBy(() -> payments.confirm(PATIENT, id, 1, amount)).isInstanceOf(AppointmentException.class);
                assertThat(overlapping.offered(fixture.first)).isTrue();
                assertNoCharge(id, 0);
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"CARD", "BANK_TRANSFER"})
        void concurrentManagersCannotBothClaim(String method) throws Exception {
            var id = payments.create(PATIENT, request(method)).id();
            var locked = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var fixture = actors(id); var executor = Executors.newFixedThreadPool(2)) {
                var first = executor.submit(() -> transaction.execute(status -> {
                    UUID session = repository.claim(id, fixture.first, 0);
                    locked.countDown();
                    await(release);
                    return session;
                }));
                await(locked);
                var other = executor.submit(() -> repository.claim(id, fixture.second, 0));
                try {
                    awaitBlockedWriter();
                } finally {
                    release.countDown();
                }
                first.get(15, TimeUnit.SECONDS);
                assertThatThrownBy(() -> other.get(15, TimeUnit.SECONDS)).hasCauseInstanceOf(AppointmentException.class);
                if (method.equals("BANK_TRANSFER")) payments.confirm(PATIENT, id, 1, amount);
                assertThat(appointments.getAppointment(PATIENT, id).managerUserId()).isEqualTo(fixture.first);
                assertNoCharge(id, 1);
            }
        }
    }

    @Test
    void directMatchingRequiresEligibilityAndKeepsAuditAndPaymentBoundaries() throws Exception {
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        var core = context.getBean(JdbcTemplate.class);
        var admin = new JdbcTemplate(dataSource("bodeul_admin_runtime"));
        UUID id = create(grant()).appointmentId();
        try (var fixture = new GuardianBookingAssignmentFixture(owner, core, admin, id)) {
            fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
            assertThat(fixture.offered(fixture.first)).isFalse();
            fixture.allowDirectMatching();
            fixture.verifyDirectAccess(PATIENT.id());
            var repository = new ManagerMatchRepository(core, new MockEnvironment());
            var offer = repository.list(fixture.first).stream().filter(it -> it.id().equals(id)).findFirst().orElseThrow();
            assertThat(offer.hospitalName()).isEqualTo("검증 병원");
            assertThat(offer.hospitalAppointmentAt()).isNull();
            assertThat(offer.appointmentAt()).isEqualTo(command.draft().appointmentAt());
            assertThat(offer.version()).isOne();
            String payment = fixture.paymentHistory();
            UUID session = repository.claim(id, fixture.first, 1);
            assertThat(repository.claim(id, fixture.first, 1)).isEqualTo(session);
            assertThatThrownBy(() -> repository.claim(id, fixture.second, 1))
                    .isInstanceOfSatisfying(AppointmentException.class, e -> assertThat(e.error()).isEqualTo("match_taken"));
            String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V32__remove_manager_direct_matching.sql"));
            assertThatThrownBy(() -> owner.execute(rollback)).hasStackTraceContaining("매니저 직접 매칭 이력");
            assertThat(fixture.paymentHistory()).isEqualTo(payment);
            fixture.assertOnlyAssignment(fixture.first, session, command.expectedFinalPrice(), true);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"past", "canceled", "gender", "applicant", "card-unpaid"})
    void cannotClaimAfterAnOfferStopsBeingEligible(String reason) {
        var core = context.getBean(JdbcTemplate.class);
        var admin = new JdbcTemplate(dataSource("bodeul_admin_runtime"));
        UUID id = appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                UUID.randomUUID(), Instant.now().plus(Duration.ofDays(2)))).id();
        try (var fixture = new GuardianBookingAssignmentFixture(owner, core, admin, id)) {
            fixture.createActors();
            fixture.allowDirectMatching();
            assertThat(fixture.offered(fixture.first)).isTrue();
            switch (reason) {
                case "past" -> owner.update("update bodeul.appointment_requests set appointment_at = now() where id = ?", id);
                case "canceled" -> owner.update("update bodeul.appointment_requests set status = 'CANCELED' where id = ?", id);
                case "gender" -> owner.update("""
                        update bodeul.appointment_requests set manager_gender_preference_code = 'FEMALE' where id = ?
                        """, id);
                case "applicant" -> owner.update("""
                        update bodeul.appointment_requests set requester_user_id = ? where id = ?
                        """, fixture.first, id);
                case "card-unpaid" -> owner.update("""
                        update bodeul.appointment_requests set payment_method_code = 'CARD' where id = ?
                        """, id);
                default -> throw new IllegalArgumentException(reason);
            }
            assertThat(fixture.offered(fixture.first)).isFalse();
            GuardianBookingAssignmentFixture.assertState("P0002", () -> fixture.claim(fixture.first, 0));
            assertThat(core.queryForObject("""
                    select count(*) from bodeul.companion_sessions where appointment_request_id = ?
                    """, Integer.class, id)).isZero();
        }
    }

    @Test
    void hospitalTimeExtendsTheScheduleAndUsesTheSameLocalTimeAsTheBooking() {
        var core = context.getBean(JdbcTemplate.class);
        var admin = new JdbcTemplate(dataSource("bodeul_admin_runtime"));
        var zone = java.time.ZoneId.of("Asia/Seoul");
        var start = java.time.LocalDate.now(zone).plusDays(3).atTime(9, 35).atZone(zone).toInstant();
        var draft = GuardianBookingTestFixtures.draft(start, start.plus(Duration.ofHours(3)), "검증 병원", "ON_SITE");
        UUID id = appointments.createAppointment(PATIENT, new AppointmentService.CreateAppointmentCommand(
                UUID.randomUUID(), draft, command.pricePolicyVersion(), command.expectedFinalPrice())).id();
        UUID overlapping = appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                UUID.randomUUID(), start.plus(Duration.ofMinutes(150)))).id();
        try (var first = new GuardianBookingAssignmentFixture(owner, core, admin, id);
             var next = new GuardianBookingAssignmentFixture(owner, core, admin, overlapping)) {
            first.createActors();
            first.allowDirectMatching();
            var offer = new ManagerMatchRepository(core, new MockEnvironment()).list(first.first).stream()
                    .filter(row -> row.id().equals(id)).findFirst().orElseThrow();
            assertThat(offer.hospitalAppointmentAt()).isEqualTo(draft.hospitalAppointmentAt());
            first.claim(first.first, 0);
            assertThat(next.offered(first.first)).isFalse();
            GuardianBookingAssignmentFixture.assertState("P0002", () -> next.claim(first.first, 0));
            assertThat(next.offered(first.second)).isTrue();
        }
    }

    @Test
    void concurrentOverlappingOffersForOneManagerCannotBothSucceed() throws Exception {
        var core = context.getBean(JdbcTemplate.class);
        var admin = new JdbcTemplate(dataSource("bodeul_admin_runtime"));
        var start = Instant.now().plus(Duration.ofDays(3));
        var firstId = appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                UUID.randomUUID(), start)).id();
        var nextId = appointments.createAppointment(PATIENT, GuardianBookingTestFixtures.command(
                UUID.randomUUID(), start.plus(Duration.ofMinutes(45)))).id();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var first = new GuardianBookingAssignmentFixture(owner, core, admin, firstId);
             var next = new GuardianBookingAssignmentFixture(owner, core, admin, nextId);
             var executor = Executors.newFixedThreadPool(2)) {
            first.createActors();
            first.allowDirectMatching();
            var manager = new AppUser(first.first, first.first.toString(), AppUserRole.MANAGER);
            var other = new AppUser(first.second, first.second.toString(), AppUserRole.MANAGER);
            assertThatThrownBy(() -> appointments.getAppointment(manager, firstId)).isInstanceOf(AppointmentException.class);
            assertThat(next.offered(manager.id())).isTrue();
            var winning = executor.submit(() -> transaction.execute(tx -> {
                UUID result = first.claim(manager.id(), 0);
                locked.countDown();
                await(release);
                return result;
            }));
            await(locked);
            var overlapping = executor.submit(() -> next.claim(manager.id(), 0));
            try {
                awaitBlockedWriter();
            } finally {
                release.countDown();
            }
            assertThat(winning.get(15, TimeUnit.SECONDS)).isNotNull();
            GuardianBookingAssignmentFixture.assertState("P0002", () -> overlapping.get(15, TimeUnit.SECONDS));
            assertThat(next.offered(manager.id())).isFalse();
            assertThat(next.offered(other.id())).isTrue();
            assertThat(appointments.getAppointment(manager, firstId).patientName()).isEqualTo("테스트 환자");
            assertThatThrownBy(() -> appointments.getAppointment(other, firstId)).isInstanceOf(AppointmentException.class);
            assertThat(appointments.getAppointment(PATIENT, firstId).managerUserId()).isEqualTo(manager.id());
        }
    }

    @Test
    void directMatchingRollbackRestoresOriginalAdminGuardAndCanBeReapplied() throws Exception {
        String rollback = java.nio.file.Files.readString(java.nio.file.Path.of(
                "db/rollback/V32__remove_manager_direct_matching.sql"));
        String migration = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V32__enable_manager_direct_matching.sql"));
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        try (var fixture = new GuardianBookingAssignmentFixture(owner, context.getBean(JdbcTemplate.class),
                new JdbcTemplate(dataSource("bodeul_admin_runtime")), create(grant()).appointmentId())) {
            UUID session;
            String payment;
            // 매칭 후보를 교체한 버전을 역순으로 철회하고 최신 정의까지 복원한다.
            owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V45__remove_patient_match_history.sql")));
            owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V43__remove_approved_guardian_preview.sql")));
            owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V40__remove_preview_manager_matching_gender.sql")));
            owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V38__remove_appointment_cancellation_and_rematch.sql")));
            owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                    "db/rollback/V33__remove_preview_after_match_payment.sql")));
            owner.execute(rollback);
            try {
                assertThat(owner.queryForObject("""
                        select to_regprocedure('bodeul.manager_match_offers(uuid)') is null
                            and to_regprocedure('bodeul.claim_manager_match(uuid,uuid,bigint)') is null
                            and exists (select 1 from pg_trigger where tgname = 'companion_assignment_admin_role_guard'
                                and tgqual is null)
                            and exists (select 1 from pg_attribute where attname = 'actor_admin_user_id'
                                and attrelid = 'bodeul.companion_session_assignment_audits'::regclass and attnotnull)
                        """, Boolean.class)).isTrue();
                // 기존 관리자 경로가 남긴 세션·감사·입금 기록도 V32 재적용 후 그대로여야 한다.
                fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
                session = fixture.assign(fixture.first);
                payment = fixture.paymentHistory();
            } finally {
                owner.execute(migration);
                owner.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V33__preview_after_match_payment.sql")));
                // 실제 Flyway와 같은 소유자여야 매칭·보관 집계 함수가 취소 이력을 읽을 수 있다.
                var migrator = new JdbcTemplate(dataSource("bodeul_migration"));
                migrator.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V38__appointment_cancellation_and_rematch.sql")));
                migrator.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V40__preview_manager_matching_gender.sql")));
                migrator.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V43__approved_guardian_preview_booking.sql")));
                migrator.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V45__patient_match_history.sql")));
            }
            fixture.assertOnlyAssignment(fixture.first, session, command.expectedFinalPrice());
            assertThat(fixture.paymentHistory()).isEqualTo(payment);
        }
    }

    @ParameterizedTest(name = "첫 직접 매칭={0}, 둘째 직접 매칭={1}, 첫 요청 롤백={2}")
    @CsvSource({"false,false,false", "false,false,true", "false,true,false", "false,true,true",
            "true,false,false", "true,false,true", "true,true,false", "true,true,true"})
    void competingAssignmentsKeepOneConfirmedPaymentAndSession(
            boolean firstDirect, boolean secondDirect, boolean rollbackFirst) throws Exception {
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        var admin = dataSource("bodeul_admin_runtime");
        var adminTx = new TransactionTemplate(new DataSourceTransactionManager(admin));
        var core = context.getBean(JdbcTemplate.class);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var fixture = new GuardianBookingAssignmentFixture(owner, core, new JdbcTemplate(admin),
                create(grant()).appointmentId());
             var executor = Executors.newFixedThreadPool(2)) {
            if (firstDirect || secondDirect) fixture.allowDirectMatching();
            fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
            if (firstDirect || secondDirect) {
                assertThat(fixture.offered(fixture.first)).isTrue();
                assertThat(fixture.offered(fixture.second)).isTrue();
            }
            var first = executor.submit(() -> (firstDirect ? transaction : adminTx).execute(status -> {
                UUID id = firstDirect ? fixture.claim(fixture.first, 1) : fixture.assign(fixture.first);
                locked.countDown();
                await(release);
                if (rollbackFirst) status.setRollbackOnly();
                return id;
            }));
            await(locked);
            var second = executor.submit(() ->
                    secondDirect ? fixture.claim(fixture.second, 1) : fixture.assign(fixture.second));
            try {
                // 첫 배정의 커밋/롤백 전에 두 번째 요청이 실제 행 잠금까지 도달해야 한다.
                awaitBlockedWriter();
            } finally {
                release.countDown();
            }
            UUID original = first.get(15, TimeUnit.SECONDS);
            if (rollbackFirst) {
                UUID replacement = second.get(15, TimeUnit.SECONDS);
                assertThat(replacement).isNotEqualTo(original);
                fixture.assertOnlyAssignment(fixture.second, replacement, command.expectedFinalPrice(), secondDirect);
            } else {
                GuardianBookingAssignmentFixture.assertState(secondDirect ? "P0003" : "P0001",
                        () -> second.get(15, TimeUnit.SECONDS));
                if (firstDirect) assertThat(fixture.claim(fixture.first, 1)).isEqualTo(original);
                fixture.assertOnlyAssignment(fixture.first, original, command.expectedFinalPrice(), firstDirect);
            }
            assertThat(fixture.offered(fixture.first)).isFalse();
            assertThat(fixture.offered(fixture.second)).isFalse();
        }
    }

    @Test
    void identicalConcurrentCreatesReturnOneReceipt() throws Exception {
        var grant = grant();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { await(start); return create(grant); });
            var second = executor.submit(() -> { await(start); return create(grant); });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(bookingCount()).isEqualTo(1);
        assertThat(eventCount()).isEqualTo(1);
    }

    @Test
    void rollbackRemovesActualAppointmentAndKeepsPriorApproval() {
        var grant = grant();
        transaction.executeWithoutResult(status -> {
            create(grant);
            status.setRollbackOnly();
        });
        assertThat(bookingCount()).isZero();
        assertThat(eventCount()).isEqualTo(1);
        assertThat(approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), command.clientRequestId()).active()).isTrue();
    }

    @Test
    void createLockLastsUntilAppointmentTransactionCommits() throws Exception {
        var grant = grant();
        var inserted = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var creating = executor.submit(() -> transaction.execute(status -> {
                var receipt = create(grant);
                inserted.countDown();
                await(commit);
                return receipt;
            }));
            try {
                assertThat(inserted.await(5, TimeUnit.SECONDS)).isTrue();
                var revoking = executor.submit(() -> approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), 1));
                awaitBlockedWriter();
                assertThat(revoking.isDone()).isFalse();
                assertThat(bookingCount()).isZero();
                commit.countDown();
                assertThat(creating.get(10, TimeUnit.SECONDS)).isNotNull();
                assertThat(revoking.get(10, TimeUnit.SECONDS).active()).isFalse();
            } finally { commit.countDown(); }
        }
        assertThat(bookingCount()).isEqualTo(1);
        assertThat(eventCount()).isEqualTo(2);
    }

    @Test
    void creationWinningAgainstReapprovalRollsBackNewApprovalAndAudit() throws Exception {
        var grant = grant();
        var inserted = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var creating = executor.submit(() -> transaction.execute(status -> {
                var receipt = create(grant);
                inserted.countDown();
                await(commit);
                return receipt;
            }));
            try {
                assertThat(inserted.await(5, TimeUnit.SECONDS)).isTrue();
                var reapproving = executor.submit(() -> {
                    assertThatThrownBy(() -> service.grant(PATIENT, GUARDIAN.id(), command, 1, true))
                            .isInstanceOf(GuardianBookingException.class);
                    return true;
                });
                awaitBlockedWriter();
                commit.countDown();
                assertThat(creating.get(10, TimeUnit.SECONDS)).isNotNull();
                assertThat(reapproving.get(10, TimeUnit.SECONDS)).isTrue();
            } finally { commit.countDown(); }
        }
        assertThat(eventCount()).isEqualTo(1);
        assertThat(bookingCount()).isEqualTo(1);
        assertThat(approvals.get(PATIENT, PATIENT.id(), GUARDIAN.id(), command.clientRequestId()).version()).isEqualTo(1);
    }

    @Test
    void revocationCommittedFirstPreventsWaitingCreation() throws Exception {
        var grant = grant();
        var revoked = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var revoking = executor.submit(() -> transaction.execute(status -> {
                var view = approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), 1);
                revoked.countDown();
                await(commit);
                return view;
            }));
            try {
                assertThat(revoked.await(5, TimeUnit.SECONDS)).isTrue();
                var creating = executor.submit(() -> {
                    assertThatThrownBy(() -> create(grant)).isInstanceOf(GuardianBookingException.class);
                    return true;
                });
                awaitBlockedWriter();
                commit.countDown();
                assertThat(revoking.get(10, TimeUnit.SECONDS).active()).isFalse();
                assertThat(creating.get(10, TimeUnit.SECONDS)).isTrue();
            } finally { commit.countDown(); }
        }
        assertThat(bookingCount()).isZero();
    }

    @Test
    void changedBodyAndSupersededGrantCannotInsert() {
        var first = grant();
        var replacement = service.grant(PATIENT, GUARDIAN.id(), command, 1, true);
        assertThatThrownBy(() -> create(first)).isInstanceOf(GuardianBookingException.class);
        var changed = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plusSeconds(172800), "변경 병원", "ON_SITE"), AppointmentPricePolicy.VERSION, 40000);
        assertThatThrownBy(() -> service.create(GUARDIAN, PATIENT.id(), replacement.grantId(), replacement.version(), changed))
                .isInstanceOf(GuardianBookingException.class);
        assertThat(bookingCount()).isZero();
    }

    @Test
    void retryAfterRevocationDoesNotCreateAgainOrOpenDetails() {
        var grant = grant();
        var receipt = create(grant);
        approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), 1);
        assertThat(create(grant)).isEqualTo(receipt);
        assertThat(bookingCount()).isEqualTo(1);
        assertThatThrownBy(() -> appointments.getAppointment(GUARDIAN, receipt.appointmentId())).isInstanceOf(AppointmentException.class);
    }

    @Test
    void creationGuardRequiresAmbientTransaction() {
        var grant = grant();
        assertThatThrownBy(() -> approvals.lockForCreation(GUARDIAN, PATIENT.id(), command.clientRequestId(), grant.grantId(), 1, "a".repeat(64)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void missingHoldColumnDoesNotHideExistingInventoryOrInventZero() {
        // 격리 DB에서만 V33 열이 없는 상태를 재현한 후 원래 이름으로 돌려놓는다.
        owner.execute("alter table bodeul.appointment_requests rename column preview_payment_until to hidden_hold_until");
        try {
            assertThat(BookingInventoryPostgresConfiguration.partialCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                    .containsKeys("appointments", "companionFinalChecks")
                    .doesNotContainKeys("previewManagerHolds", "activePreviewManagerHolds");
        } finally {
            owner.execute("alter table bodeul.appointment_requests rename column hidden_hold_until to preview_payment_until");
        }
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                .containsEntry("previewManagerHolds", 0L).containsEntry("activePreviewManagerHolds", 0L);
    }

    @Test
    void inventoryDoesNotReportZeroForAnUninstalledFinalCheckTable() {
        // 격리 DB에서만 V29 테이블이 보이지 않는 상태를 재현한다. 행과 Flyway 이력은 건드리지 않는다.
        owner.execute("alter table bodeul.companion_final_checks rename to final_checks_inventory_test");
        try {
            assertThat(BookingInventoryPostgresConfiguration.partialCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                    .containsEntry("voiceReportDrafts", 0L)
                    .containsEntry("guardianBookingDrafts", 0L)
                    .doesNotContainKey("companionFinalChecks");
        } finally {
            owner.execute("alter table bodeul.final_checks_inventory_test rename to companion_final_checks");
        }
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid()))
                .containsEntry("companionFinalChecks", 0L);
    }

    @Test
    void sessionRecordInventoryIsLimitedToThePatientAndActualAuthor() {
        command = new AppointmentService.CreateAppointmentCommand(command.clientRequestId(),
                GuardianBookingTestFixtures.draft(Instant.now().plus(Duration.ofDays(2)), "검증 병원", "BANK_TRANSFER"),
                command.pricePolicyVersion(), command.expectedFinalPrice());
        try (var fixture = new GuardianBookingAssignmentFixture(owner, context.getBean(JdbcTemplate.class),
                new JdbcTemplate(dataSource("bodeul_admin_runtime")), create(grant()).appointmentId())) {
            fixture.prepareAndConfirm(PATIENT.id(), command.expectedFinalPrice());
            UUID session = fixture.assign(fixture.second);
            // 이전 작성자와 현재 담당자가 다른 경우와 작성자 연결이 사라진 행을 함께 확인한다.
            owner.update("""
                    insert into bodeul.voice_report_drafts (
                        companion_session_id, requested_by_user_id, client_request_id, status, expires_at)
                    values (?, ?, ?, 'UPLOADING', now() + interval '1 hour'),
                           (?, null, ?, 'DISCARDED', now() + interval '1 hour')
                    """, session, fixture.first, UUID.randomUUID(), session, UUID.randomUUID());
            owner.update("""
                    insert into bodeul.companion_final_checks (
                        session_id, manager_user_id, revision, condition_code, belongings_checked,
                        notify_guardian, guardian_note, submitted, expires_at)
                    values (?, ?, 1, '', false, false, '검증용 메모', false, now() + interval '1 day')
                    """, session, fixture.first);

            assertSessionCounts(PATIENT.id(), PATIENT.firebaseUid(), 2, 1);
            assertSessionCounts(fixture.first, fixture.first.toString(), 1, 1);
            assertSessionCounts(GUARDIAN.id(), GUARDIAN.firebaseUid(), 0, 0);
            assertSessionCounts(fixture.second, fixture.second.toString(), 0, 0);
            assertSessionCounts(UUID.randomUUID(), "unrelated", 0, 0);
        }
    }

    private void assertSessionCounts(UUID userId, String uid, long drafts, long checks) {
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, userId, uid))
                .containsEntry("voiceReportDrafts", drafts).containsEntry("companionFinalChecks", checks);
    }

    @Test
    void inventoryIncludesBothParticipantsAndRetainedRevocationAudit() {
        grant();
        awaitDatabaseGrantTime();
        for (var user : new AppUser[]{PATIENT, GUARDIAN}) {
            var counts = BookingInventoryPostgresConfiguration.completeCounts(context, user.id(), user.firebaseUid());
            assertThat(counts).containsEntry("guardianBookingApprovals", 1L)
                    .containsEntry("activeGuardianBookingApprovals", 1L).containsEntry("guardianBookingApprovalAudits", 1L);
        }
        approvals.revoke(PATIENT, GUARDIAN.id(), command.clientRequestId(), 1);
        var after = BookingInventoryPostgresConfiguration.completeCounts(context, PATIENT.id(), PATIENT.firebaseUid());
        assertThat(after).containsEntry("guardianBookingApprovals", 1L)
                .containsEntry("activeGuardianBookingApprovals", 0L).containsEntry("guardianBookingApprovalAudits", 2L);
        assertThat(BookingInventoryPostgresConfiguration.completeCounts(context, UUID.randomUUID(), "unrelated"))
                .containsEntry("guardianBookingApprovals", 0L).containsEntry("guardianBookingApprovalAudits", 0L);
    }

    // 승인은 JVM 시각, 집계·사진 권한은 PostgreSQL 시각을 쓴다. 권한 조회 자체를 재시도하지 않는다.
    private void awaitDatabaseGrantTime() {
        var afterGrant = Instant.now().atOffset(java.time.ZoneOffset.UTC);
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250);
        do {
            if (Boolean.TRUE.equals(owner.queryForObject(
                    "select statement_timestamp() >= ?", Boolean.class, afterGrant))) return;
        } while (System.nanoTime() < until);
        throw new AssertionError("격리 DB의 시각이 승인 직후의 애플리케이션 시각에 도달하지 못했습니다.");
    }

    private ApprovalView grant() { return service.grant(PATIENT, GUARDIAN.id(), command, 0, true); }
    private GuardianBookingService.Receipt create(ApprovalView grant) {
        return service.create(GUARDIAN, PATIENT.id(), grant.grantId(), grant.version(), command);
    }
    private int bookingCount() { return owner.queryForObject("select count(*) from bodeul.appointment_requests where requester_user_id = ?", Integer.class, GUARDIAN.id()); }
    private int eventCount() { return owner.queryForObject("select count(*) from bodeul.guardian_booking_approval_events where patient_user_id = ?", Integer.class, PATIENT.id()); }
    private void clearFixtures() {
        owner.update("""
                delete from bodeul.appointment_care_details where appointment_request_id in
                (select id from bodeul.appointment_requests where requester_user_id in (?, ?))
                """, GUARDIAN.id(), PATIENT.id());
        owner.update("""
                delete from bodeul.appointment_follow_ups where appointment_request_id in
                (select id from bodeul.appointment_requests where requester_user_id in (?, ?))
                """, GUARDIAN.id(), PATIENT.id());
        owner.update("delete from bodeul.guardian_booking_drafts where patient_user_id = ?", PATIENT.id());
        owner.update("delete from bodeul.guardian_booking_approval_events where patient_user_id = ?", PATIENT.id());
        owner.update("delete from bodeul.guardian_booking_approvals where patient_user_id = ?", PATIENT.id());
        owner.update("delete from bodeul.appointment_requests where requester_user_id in (?, ?)", GUARDIAN.id(), PATIENT.id());
    }
    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(8, TimeUnit.SECONDS)) throw new IllegalStateException("트랜잭션 검증 대기 시간이 초과되었습니다.");
        } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
    }
    private void awaitBlockedWriter() {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            while (owner.queryForObject("""
                    select count(*) from pg_stat_activity where datname = current_database()
                    and application_name = 'guardian-booking-api-test' and wait_event_type = 'Lock'
                    """, Integer.class) == 0) Thread.sleep(10);
        });
    }
    private DriverManagerDataSource dataSource(String role) {
        var dataSource = new DriverManagerDataSource(System.getenv("BOOKING_TEST_DB_URL"),
                System.getenv().getOrDefault("BOOKING_TEST_DB_USER", "postgres"), System.getenv("BOOKING_TEST_DB_PASSWORD"));
        Properties properties = new Properties();
        properties.setProperty("ApplicationName", "guardian-booking-api-test");
        properties.setProperty("options", "-c statement_timeout=15000 -c lock_timeout=10000" + (role == null ? "" : " -c role=" + role));
        dataSource.setConnectionProperties(properties);
        return dataSource;
    }
}
