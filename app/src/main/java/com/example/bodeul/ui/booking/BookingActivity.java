package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.MainActivity;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingVisitDraft;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.data.coreapi.CoreApiVisitPlaceSearch;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPaymentApproval;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.example.bodeul.domain.model.BookingRequestDraft;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.AuthFlowRouter;
import com.example.bodeul.ui.auth.ProfileCompletionActivity;
import com.example.bodeul.ui.auth.RoleSelectionActivity;
import com.example.bodeul.ui.navigation.ClientBottomNavigationBinder;
import com.example.bodeul.ui.navigation.ClientBottomNavigationRouter;
import com.example.bodeul.ui.navigation.ClientBottomNavigationTab;
import com.example.bodeul.util.EnvironmentModeBadgeHelper;
import com.example.bodeul.util.StatePanelHelper;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * 환자와 보호자의 예약 신청 화면에서 흐름 제어만 담당한다.
 */
public class BookingActivity extends AppCompatActivity {
    public enum HomeEntry { LOCATION, APPOINTMENT, CONTINUE }
    private static final String EXTRA_HOME_ENTRY = "homeEntry";
    private boolean homeEntryConsumed;

    public static Intent createHomeEntryIntent(Context context, HomeEntry entry) {
        return new Intent(context, BookingActivity.class).putExtra(EXTRA_HOME_ENTRY, entry.name());
    }
    private static final String EXTRA_EDIT_REQUEST_ID = "editRequestId";

    private AuthRepository authRepository;
    private BookingRepository bookingRepository;
    private final BookingCancelDialog cancellation = new BookingCancelDialog();
    private BookingCoordinator bookingCoordinator;
    private BookingDashboardBinder dashboardBinder;
    private BookingFormBinder formBinder;
    @Nullable private BookingCareForm careForm;
    private BookingMainScreenBinder mainScreenBinder;
    private BookingWizardBinder wizard;
    private BookingPharmacyBinder pharmacy;
    private BookingSelectionResults selectionResults;
    private BookingSubmissionViewModel submission;
    private Bundle restoredState;
    private boolean formInitialized;
    private boolean contentReady;
    private boolean loading;
    private int loadGeneration;

    private View bookingStatePanel;
    private View bookingContentContainer;
    private ProgressBar progressBooking;
    private TextView textBookingMode;
    private BottomNavigationView bottomNavigation;

    private User currentUser;
    private BookingDashboard currentDashboard;
    private AppointmentRequest editingRequest;
    private String pendingEditRequestId;
    private ActivityResultLauncher<Intent> healthProfileLauncher;
    private ActivityResultLauncher<Intent> appointmentSelectorLauncher;
    private ActivityResultLauncher<Intent> hospitalSelectorLauncher;
    private ActivityResultLauncher<Intent> locationSelectorLauncher;
    private ActivityResultLauncher<Intent> paymentApprovalLauncher;
    @Nullable
    private BookingRequestDraft pendingSubmissionDraft;

    public static Intent createEditIntent(Context context, String requestId) {
        Intent intent = new Intent(context, BookingActivity.class);
        intent.putExtra(EXTRA_EDIT_REQUEST_ID, requestId);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        setTheme(R.style.Theme_Bodeul_FinalBooking);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_booking);
        pendingEditRequestId = getIntent().getStringExtra(EXTRA_EDIT_REQUEST_ID);
        homeEntryConsumed = savedInstanceState != null && savedInstanceState.getBoolean(EXTRA_HOME_ENTRY);
        restoredState = savedInstanceState == null ? null : savedInstanceState.getBundle("bookingState");

        selectionResults = new BookingSelectionResults(savedInstanceState == null
                ? null : savedInstanceState.getBundle("bookingSelection"));
        submission = new ViewModelProvider(this, new BookingSubmissionViewModel.Factory(
                this, provideAuthRepository(), provideBookingRepository())).get(BookingSubmissionViewModel.class);
        authRepository = submission.authRepository();
        bookingRepository = submission.bookingRepository();
        bookingCoordinator = new BookingCoordinator(bookingRepository);
        healthProfileLauncher = registerSelectionResult(BookingSelectionResults.Kind.HEALTH);
        appointmentSelectorLauncher = registerSelectionResult(BookingSelectionResults.Kind.APPOINTMENT);
        hospitalSelectorLauncher = registerSelectionResult(BookingSelectionResults.Kind.HOSPITAL);
        locationSelectorLauncher = registerSelectionResult(BookingSelectionResults.Kind.LOCATION);
        paymentApprovalLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> handlePaymentApprovalResult(result.getResultCode(), result.getData())
        );

        bookingStatePanel = findViewById(R.id.bookingStatePanel);
        bookingContentContainer = findViewById(R.id.bookingContentContainer);
        progressBooking = findViewById(R.id.progressBooking);
        textBookingMode = findViewById(R.id.textBookingMode);
        bottomNavigation = findViewById(R.id.clientBottomNavigation);
        wizard = new BookingWizardBinder(findViewById(R.id.bookingRoot));

        mainScreenBinder = new BookingMainScreenBinder(
                this,
                findViewById(R.id.buttonBookingSelectHospital),
                findViewById(R.id.textBookingVisitDateSummary),
                findViewById(R.id.textBookingVisitTimeSummary)
        );

        BookingPresentationFormatter formatter = new BookingPresentationFormatter(this);
        BookingAppointmentSelector appointmentSelector = new BookingAppointmentSelector(
                this,
                findViewById(R.id.layoutBookingAppointmentAt),
                findViewById(R.id.inputBookingAppointmentAt),
                findViewById(R.id.buttonBookingAppointmentSummary),
                findViewById(R.id.textBookingAppointmentError),
                findViewById(R.id.buttonBookingQuickToday),
                findViewById(R.id.buttonBookingQuickTomorrow),
                findViewById(R.id.buttonBookingQuickDayAfterTomorrow),
                findViewById(R.id.buttonBookingQuickMorning),
                findViewById(R.id.buttonBookingQuickAfternoon),
                findViewById(R.id.buttonBookingQuickLateAfternoon),
                this::openAppointmentSelector
        );
        appointmentSelector.setOnAppointmentChangedListener(mainScreenBinder::bindAppointment);

        dashboardBinder = new BookingDashboardBinder(
                this,
                getLayoutInflater(),
                formatter,
                findViewById(R.id.textBookingRequesterName),
                findViewById(R.id.textBookingRequesterRole),
                findViewById(R.id.textBookingRequesterPhone),
                findViewById(R.id.cardBookingLatest),
                findViewById(R.id.textBookingLatestStatus),
                findViewById(R.id.textBookingLatestTitle),
                findViewById(R.id.textBookingLatestBody),
                findViewById(R.id.bookingRequestsContainer)
        );

        if (BuildConfig.CARE_DETAILS_PREVIEW && bookingRepository.isMatchPaymentPreviewEnabled()) {
            careForm = new BookingCareForm(this, authRepository, bookingRepository);
        }
        formBinder = new BookingFormBinder(
                this,
                bookingRepository.isMatchPaymentPreviewEnabled(),
                careForm,
                formatter,
                new BookingPriceEstimator(),
                appointmentSelector,
                findViewById(R.id.textBookingFormTitle),
                findViewById(R.id.textBookingFormBadge),
                findViewById(R.id.textBookingFormHelper),
                findViewById(R.id.textBookingLinkedSection),
                findViewById(R.id.textBookingLinkedHelper),
                findViewById(R.id.textBookingEstimateBase),
                findViewById(R.id.textBookingEstimateOption),
                findViewById(R.id.textBookingEstimateDiscount),
                findViewById(R.id.textBookingEstimateFinal),
                findViewById(R.id.textBookingPaymentHelper),
                findViewById(R.id.textBookingHealthProfileSummary),
                findViewById(R.id.textBookingHealthProfileError),
                findViewById(R.id.textBookingHospitalSelectionError),
                findViewById(R.id.layoutBookingHealthSummary),
                findViewById(R.id.layoutBookingMedicationSummary),
                findViewById(R.id.layoutBookingLinkedName),
                findViewById(R.id.layoutBookingLinkedPhone),
                findViewById(R.id.layoutBookingLinkedEmail),
                findViewById(R.id.layoutBookingHospitalName),
                findViewById(R.id.layoutBookingDepartmentName),
                findViewById(R.id.layoutBookingMeetingPlace),
                findViewById(R.id.layoutBookingSpecialNotes),
                findViewById(R.id.inputBookingHealthSummary),
                findViewById(R.id.inputBookingMedicationSummary),
                findViewById(R.id.inputBookingLinkedName),
                findViewById(R.id.inputBookingLinkedPhone),
                findViewById(R.id.inputBookingLinkedEmail),
                findViewById(R.id.inputBookingHospitalName),
                findViewById(R.id.inputBookingDepartmentName),
                findViewById(R.id.inputBookingMeetingPlace),
                findViewById(R.id.inputBookingSpecialNotes),
                findViewById(R.id.buttonBookingSelectHospital),
                findViewById(R.id.buttonBookingSelectMeetingPlace),
                findViewById(R.id.buttonSubmitBooking),
                findViewById(R.id.buttonCancelBookingEdit),
                findViewById(R.id.buttonBookingHealthProfile),
                findViewById(R.id.buttonBookingMobilityIndependent),
                findViewById(R.id.buttonBookingMobilityWalkingAid),
                findViewById(R.id.buttonBookingMobilityWheelchair),
                findViewById(R.id.buttonBookingTripOneWay),
                findViewById(R.id.buttonBookingTripRoundTrip),
                findViewById(R.id.buttonBookingManagerGenderAny),
                findViewById(R.id.buttonBookingManagerGenderFemale),
                findViewById(R.id.buttonBookingManagerGenderMale),
                findViewById(R.id.buttonBookingPaymentBankTransfer),
                findViewById(R.id.buttonBookingPaymentCard),
                findViewById(R.id.buttonBookingPaymentEasyPay),
                findViewById(R.id.buttonBookingPaymentOnSite),
                findViewById(R.id.buttonBookingCouponNone),
                findViewById(R.id.buttonBookingCouponFirstVisit),
                findViewById(R.id.buttonBookingCouponFamily)
        );

        findViewById(R.id.buttonBackBooking).setOnClickListener(view -> goBack());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { goBack(); }
        });
        findViewById(R.id.buttonBookingSelf).setOnClickListener(view -> {
            if (currentUser != null && currentUser.getRole() == UserRole.PATIENT) wizard.selectPatient();
            else showGuardianMutationBlockedDialog();
        });
        findViewById(R.id.buttonBookingGuardian).setOnClickListener(view -> {
            if (contentReady && currentUser != null && editingRequest == null
                    && supportsBookingRole(currentUser.getRole()) && authRepository.isFirebaseBacked()
                    && GuardianBookingAvailability.enabled(this)) {
                startActivity(new Intent(this, GuardianBookingInboxActivity.class));
            } else showGuardianMutationBlockedDialog();
        });
        findViewById(R.id.buttonBookingNext).setOnClickListener(view -> {
            if (!contentReady || loading || !wizard.hasParticipant()) return;
            if (formBinder.validateStep(wizard.step())) wizard.showStep(wizard.step().next());
        });
        formBinder.setOnHealthProfileSelectorClickListener(view -> openHealthProfile());
        formBinder.setOnHospitalSelectorClickListener(view -> openHospitalSelector());
        formBinder.setOnMeetingPlaceSelectorClickListener(view -> openLocationSelector());
        pharmacy = new BookingPharmacyBinder(this);
        formBinder.setOnHospitalSelectionChangedListener((selection, centerChanged) -> {
            if (centerChanged) pharmacy.clearSelection();
            pharmacy.bind(selection, currentUser == null ? null : provideVisitPlaceSearch());
            mainScreenBinder.bindHospitalSelection(selection);
        });
        ((MaterialButton) findViewById(R.id.buttonSubmitBooking)).setOnClickListener(view -> submitAppointmentRequest());
        ((MaterialButton) findViewById(R.id.buttonCancelBookingEdit)).setOnClickListener(view -> exitEditMode());
        findViewById(R.id.buttonCloseBooking).setOnClickListener(view -> wizard.showHistory(!wizard.isHistory()));

        bottomNavigation.setVisibility(View.GONE);
        ClientBottomNavigationBinder.bind(
                bottomNavigation,
                ClientBottomNavigationTab.SCHEDULE_HISTORY,
                tab -> ClientBottomNavigationRouter.open(
                        this,
                        ClientBottomNavigationTab.SCHEDULE_HISTORY,
                        tab
                )
        );
        configureSystemBars();

        EnvironmentModeBadgeHelper.bind(
                textBookingMode,
                EnvironmentModeBadgeHelper.resolveUserFacingLabel(
                        this,
                        bookingCoordinator.isFirebaseBacked()
                )
        );
        bookingContentContainer.setVisibility(View.GONE);
        submission.changes().observe(this, ignored -> renderSubmission());
    }

    @Override
    protected void onStart() {
        super.onStart();
        reloadDashboard();
    }

    @Override
    protected void onStop() {
        if (careForm != null) careForm.onStop();
        cancellation.dismiss();
        pharmacy.close();
        // 복귀 시 계정을 다시 확인하기 전에는 이전 계정의 저장 결과를 화면에 적용하지 않는다.
        contentReady = false;
        loadGeneration++;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        loadGeneration++;
        super.onDestroy();
    }

    @Nullable protected VisitPlaceSearch provideVisitPlaceSearch() {
        return authRepository.isFirebaseBacked() ? CoreApiVisitPlaceSearch.available(this) : null;
    }

    private void reloadDashboard() {
        cancellation.dismiss();
        final int generation = ++loadGeneration;
        contentReady = false;
        setLoading(true);
        hideBlockingState();
        bookingContentContainer.setVisibility(View.GONE);
        authRepository.getCurrentUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User result) {
                if (generation != loadGeneration || isDestroyed()) return;
                if (AuthFlowRouter.requiresProfileCompletion(result)) {
                    clearAccountState();
                    openProfileCompletion();
                    return;
                }
                if (!supportsBookingRole(result.getRole())) {
                    clearAccountState();
                    setLoading(false);
                    showPermissionState();
                    return;
                }
                if (currentUser != null && (!TextUtils.equals(currentUser.getId(), result.getId())
                        || currentUser.getRole() != result.getRole())) clearAccountState();
                currentUser = result;
                bookingCoordinator.loadDashboard(result, new RepositoryCallback<BookingDashboard>() {
                    @Override public void onSuccess(BookingDashboard dashboard) {
                        if (generation != loadGeneration || isDestroyed()) return;
                        currentDashboard = dashboard;
                        hideBlockingState();
                        dashboardBinder.bindDashboard(dashboard, new BookingRequestCardBinder.ActionListener() {
                            @Override public void onOpenRequest(AppointmentRequest request) { openRequestDetail(request); }
                            @Override public void onEditRequest(AppointmentRequest request) { startEditingRequest(request); }
                            @Override public void onCancelRequest(AppointmentRequest request) { cancelRequest(request); }
                        });
                        bindFormState(dashboard);
                        contentReady = true;
                        setLoading(false);
                        bookingContentContainer.setVisibility(View.VISIBLE);
                        renderSubmission();
                        openHomeEntryOnce();
                    }
                    @Override public void onError(String message) {
                        if (generation != loadGeneration || isDestroyed()) return;
                        setLoading(false);
                        showLoadErrorState(message);
                    }
                });
            }
            @Override public void onError(String message) {
                if (generation != loadGeneration || isDestroyed()) return;
                clearAccountState();
                setLoading(false);
                showAuthState();
            }
        });
    }

    private void bindFormState(BookingDashboard dashboard) {
        if (currentUser == null) return;
        Bundle form = formInitialized ? formBinder.saveInputState() : null;
        boolean hasPharmacy = formInitialized && pharmacy.hasSelection();
        Bundle flow = null;
        boolean restore = restoredState != null
                && TextUtils.equals(currentUser.getId(), restoredState.getString("owner"))
                && currentUser.getRole().name().equals(restoredState.getString("role"));
        if (restore) {
            form = restoredState.getBundle("form");
            hasPharmacy = restoredState.getBoolean("pharmacy");
            flow = restoredState.getBundle("wizard");
            pendingEditRequestId = restoredState.getString("edit");
        }
        String editingId = editingRequest == null ? pendingEditRequestId : editingRequest.getId();
        pendingEditRequestId = null;
        if (!TextUtils.isEmpty(editingId)) {
            AppointmentRequest refreshed = findRequestById(dashboard, editingId);
            if (!BookingMutationPolicy.canEdit(currentUser.getRole(), refreshed)) {
                editingRequest = null;
                form = null;
                flow = null;
                pendingSubmissionDraft = null;
                wizard.reset();
                wizard.showHistory(true);
                Toast.makeText(this, R.string.final_booking_edit_unavailable, Toast.LENGTH_LONG).show();
            } else {
                editingRequest = refreshed;
                wizard.selectPatient();
            }
        }
        if (editingRequest == null) formBinder.bindCreateMode(currentUser, form != null);
        else formBinder.bindEditMode(currentUser, editingRequest);
        if (form != null) formBinder.restoreInputState(form);
        pharmacy.restoreSelection(form != null && hasPharmacy);
        if (flow != null) wizard.restoreState(flow);
        restoredState = null;
        formInitialized = true;
        selectionResults.applyTo(formBinder, currentUser, editingRequest == null ? null : editingRequest.getId());
    }

    private void clearAccountState() {
        if (careForm != null) careForm.bind(null, false);
        BookingVisitDraft.clear();
        pharmacy.restoreSelection(false);
        currentUser = null;
        currentDashboard = null;
        editingRequest = null;
        pendingEditRequestId = null;
        pendingSubmissionDraft = null;
        restoredState = null;
        selectionResults.clear();
        formInitialized = false;
        contentReady = false;
        wizard.reset();
    }

    private void openHomeEntryOnce() {
        if (homeEntryConsumed || editingRequest != null || currentUser == null || submission.isBusy()) return;
        homeEntryConsumed = true;
        String entry = getIntent().getStringExtra(EXTRA_HOME_ENTRY);
        if (entry == null || currentUser.getRole() != UserRole.PATIENT || !contentReady) return;
        BookingVisitDraft draft = BookingVisitDraft.forUser(currentUser);
        if (draft != null) formBinder.restoreVisit(draft);
        if (HomeEntry.CONTINUE.name().equals(entry)) return;
        if (HomeEntry.APPOINTMENT.name().equals(entry) || HomeEntry.LOCATION.name().equals(entry)) {
            wizard.selectPatient();
            wizard.showStep(BookingStep.VISIT);
        }
        if (HomeEntry.APPOINTMENT.name().equals(entry)) {
            findViewById(R.id.buttonBookingAppointmentSummary).performClick();
        } else if (HomeEntry.LOCATION.name().equals(entry)) {
            if (formBinder.getHospitalSelection().isComplete()) openLocationSelector();
            else openHospitalSelector();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(EXTRA_HOME_ENTRY, homeEntryConsumed);
        outState.putBundle("bookingSelection", selectionResults.saveState());
        if (currentUser != null && formInitialized) {
            Bundle state = new Bundle();
            state.putString("owner", currentUser.getId());
            state.putString("role", currentUser.getRole().name());
            state.putString("edit", editingRequest == null ? null : editingRequest.getId());
            state.putBundle("form", formBinder.saveInputState());
            state.putBoolean("pharmacy", pharmacy.hasSelection());
            state.putBundle("wizard", wizard.saveState());
            outState.putBundle("bookingState", state);
        } else if (restoredState != null) {
            outState.putBundle("bookingState", restoredState);
        }
        super.onSaveInstanceState(outState);
    }

    @Nullable
    private AppointmentRequest findRequestById(BookingDashboard dashboard, String requestId) {
        for (AppointmentRequest request : dashboard.getRequests()) {
            if (request.getId().equals(requestId)) {
                return request;
            }
        }
        return null;
    }

    private void submitAppointmentRequest() {
        if (!contentReady || loading || submission.isBusy() || pendingSubmissionDraft != null) return;
        if (currentUser == null) {
            showAuthState();
            return;
        }
        BookingMutationPolicy.Operation operation = editingRequest == null
                ? BookingMutationPolicy.Operation.CREATE
                : BookingMutationPolicy.Operation.UPDATE;
        if (!BookingMutationPolicy.isAllowed(currentUser.getRole(), operation)) {
            showGuardianMutationBlockedDialog();
            return;
        }

        for (BookingStep step : BookingStep.values()) {
            if (!formBinder.validateStep(step)) {
                wizard.showStep(step);
                return;
            }
        }

        BookingRequestDraft bookingRequestDraft = formBinder.buildDraft();
        if (bookingRequestDraft == null) {
            return;
        }

        pendingSubmissionDraft = bookingRequestDraft;
        setLoading(true);
        openPaymentApproval(bookingRequestDraft);
    }

    protected void openPaymentApproval(BookingRequestDraft bookingRequestDraft) {
        boolean preview = editingRequest == null && bookingRepository.isMatchPaymentPreviewEnabled();
        Intent intent = BookingPaymentApprovalActivity.createIntent(
                this, BookingPaymentCheckoutSnapshot.fromDraft(bookingRequestDraft), preview);
        if (preview && bookingRequestDraft.getPaymentMethod() == BookingPaymentMethod.CARD) {
            BookingPaymentApprovalActivity.attachCards(intent, PreviewCardWallet.open(this, currentUser));
        }
        paymentApprovalLauncher.launch(intent);
    }

    protected void handlePaymentApprovalResult(int resultCode, @Nullable Intent data) {
        if (submission.isBusy()) return;
        if (resultCode != RESULT_OK || data == null || pendingSubmissionDraft == null) {
            // 프로세스 재생성 뒤에는 작성 내용만 복원하고 이전 결제 결과로 자동 제출하지 않는다.
            if (resultCode == RESULT_OK && pendingSubmissionDraft == null) {
                Toast.makeText(this, R.string.final_booking_payment_retry, Toast.LENGTH_LONG).show();
            }
            pendingSubmissionDraft = null;
            setLoading(false);
            return;
        }
        BookingPaymentApproval paymentApproval = BookingPaymentApprovalActivity.parseResult(data);
        if (paymentApproval == null || !paymentApproval.isCompleted()) {
            pendingSubmissionDraft = null;
            setLoading(false);
            return;
        }
        BookingRequestDraft draft = pendingSubmissionDraft.withPaymentApproval(paymentApproval);
        pendingSubmissionDraft = null;
        if (currentUser == null) {
            setLoading(false);
            showAuthState();
            return;
        }
        setLoading(false);
        String cardId = data.getStringExtra(BookingPaymentApprovalActivity.CARD_ID);
        PreviewCardWallet wallet = PreviewCardWallet.open(this, currentUser);
        PreviewCardWallet.Card card = wallet == null ? null : wallet.find(cardId);
        if (cardId != null && card == null) {
            Toast.makeText(this, R.string.preview_card_stale, Toast.LENGTH_SHORT).show();
            return;
        }
        submission.submit(currentUser, editingRequest == null ? null : editingRequest.getId(), draft, request -> {
            if (wallet != null && card != null && "CARD".equals(request.getPaymentMethodCode())
                    && ("PREVIEW_MATCHING".equals(request.getPaymentStatusCode())
                    || "PREVIEW_CARD_SIMULATED".equals(request.getPaymentStatusCode()))) {
                wallet.record(request.getId(), card);
            }
        });
    }

    private void renderSubmission() {
        setLoading(loading);
        if (!contentReady || currentUser == null || isDestroyed()
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
        submission.discardRecoveryForOtherOwner(currentUser);
        if (submission.requiresRecovery()) {
            showBlockingState(StatePanelHelper.Tone.WARNING, getString(R.string.final_booking_submission_unknown_badge),
                    getString(R.string.final_booking_submission_unknown_title),
                    getString(R.string.final_booking_submission_unknown_body),
                    getString(R.string.final_booking_history), view -> {
                        restoredState = null;
                        pendingSubmissionDraft = null;
                        editingRequest = null;
                        selectionResults.clear();
                        formBinder.bindCreateMode(currentUser);
                        wizard.reset();
                        wizard.showHistory(true);
                        submission.acknowledgeRecovery();
                        reloadDashboard();
                    }, null, null);
            return;
        }
        BookingSubmissionViewModel.Result result = submission.consumeResult(currentUser);
        if (result == null) return;
        setLoading(false);
        if (result.authFailed) {
            clearAccountState();
            showAuthState();
        } else if (result.request != null) {
            if (!result.updated && currentUser.getRole() == UserRole.PATIENT) BookingVisitDraft.clear();
            editingRequest = null;
            restoreAfterSubmission();
            openBookingCompletion(result.request, result.updated);
        } else {
            Toast.makeText(this, result.error, Toast.LENGTH_LONG).show();
        }
    }

    private void startEditingRequest(AppointmentRequest request) {
        if (submission.isBusy() || pendingSubmissionDraft != null) return;
        if (currentUser == null) {
            return;
        }
        if (!BookingMutationPolicy.isAllowed(
                currentUser.getRole(), BookingMutationPolicy.Operation.UPDATE)) {
            showGuardianMutationBlockedDialog();
            return;
        }
        if (!BookingMutationPolicy.canEdit(currentUser.getRole(), request)) return;
        editingRequest = request;
        pharmacy.restoreSelection(false);
        formBinder.bindEditMode(currentUser, request);
        wizard.selectPatient();
        wizard.showStep(BookingStep.PARTICIPANT);
    }

    protected void openRequestDetail(AppointmentRequest request) {
        startActivity(BookingStatusActivity.createIntent(this, request.getId()));
    }

    private void exitEditMode() {
        if (submission.isBusy() || pendingSubmissionDraft != null) return;
        editingRequest = null;
        if (currentUser != null) {
            formBinder.bindCreateMode(currentUser);
        }
        wizard.reset();
    }

    private void cancelRequest(AppointmentRequest request) {
        if (!contentReady || loading || submission.isBusy() || pendingSubmissionDraft != null) return;
        if (currentUser == null || !BookingMutationPolicy.isAllowed(
                currentUser.getRole(), BookingMutationPolicy.Operation.CANCEL)) {
            showGuardianMutationBlockedDialog();
            return;
        }
        if (!BookingCancellation.available(currentUser.getRole(), request)) {
            Toast.makeText(this, R.string.booking_cancel_changed, Toast.LENGTH_LONG).show();
            reloadDashboard();
            return;
        }
        cancellation.open(this, currentUser, request, this::performCancelRequest);
    }

    private void performCancelRequest(BookingCancellation shown) {
        if (!contentReady || loading || submission.isBusy() || pendingSubmissionDraft != null) return;
        if (currentDashboard == null || !shown.matches(currentUser, findRequestById(currentDashboard, shown.requestId()))
                || !BookingMutationPolicy.isAllowed(currentUser.getRole(), BookingMutationPolicy.Operation.CANCEL)) {
            Toast.makeText(this, R.string.booking_cancel_changed, Toast.LENGTH_LONG).show();
            reloadDashboard();
            return;
        }
        int generation = ++loadGeneration;
        setLoading(true);
        bookingRepository.cancelAppointmentRequest(currentUser, shown, new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest result) {
                if (generation != loadGeneration || isDestroyed()) return;
                if (editingRequest != null && TextUtils.equals(editingRequest.getId(), shown.requestId())) {
                    editingRequest = null;
                }
                Toast.makeText(BookingActivity.this, R.string.toast_booking_canceled, Toast.LENGTH_SHORT).show();
                reloadDashboard();
            }
            @Override public void onError(String message) {
                if (generation != loadGeneration || isDestroyed()) return;
                Toast.makeText(BookingActivity.this, message, Toast.LENGTH_LONG).show();
                reloadDashboard();
            }
        });
    }

    private void showGuardianMutationBlockedDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.booking_guardian_creation_blocked_title)
                .setMessage(R.string.booking_guardian_creation_blocked_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private boolean supportsBookingRole(UserRole role) {
        return role == UserRole.PATIENT || role == UserRole.GUARDIAN;
    }

    private void setLoading(boolean loading) {
        this.loading = loading;
        boolean busy = loading || submission.isBusy() || pendingSubmissionDraft != null;
        progressBooking.setVisibility(busy ? View.VISIBLE : View.GONE);
        formBinder.setLoading(busy);
        wizard.setAvailable(contentReady, busy);
    }

    private void showPermissionState() {
        showBlockingState(
                StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_permission),
                getString(R.string.state_permission_title, getString(R.string.feature_booking_title)),
                getString(R.string.state_permission_body),
                getString(R.string.state_action_open_home),
                view -> openHome(),
                getString(R.string.state_action_open_login),
                view -> openRoleSelection()
        );
    }

    private void showAuthState() {
        showBlockingState(
                StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_auth),
                getString(R.string.state_auth_title),
                getString(R.string.state_auth_body),
                getString(R.string.state_action_open_login),
                view -> openRoleSelection(),
                null,
                null
        );
    }

    private void showLoadErrorState(String message) {
        String body = getString(R.string.state_load_error_body);
        if (!TextUtils.isEmpty(message)) {
            body = body + "\n\n" + message;
        }
        showBlockingState(
                StatePanelHelper.Tone.ERROR,
                getString(R.string.state_badge_error),
                getString(R.string.state_load_error_title, getString(R.string.feature_booking_title)),
                body,
                getString(R.string.state_action_retry),
                view -> reloadDashboard(),
                getString(R.string.state_action_open_home),
                view -> openHome()
        );
    }

    private void showBlockingState(
            StatePanelHelper.Tone tone,
            CharSequence badge,
            CharSequence title,
            CharSequence body,
            @Nullable CharSequence primaryText,
            @Nullable View.OnClickListener primaryListener,
            @Nullable CharSequence secondaryText,
            @Nullable View.OnClickListener secondaryListener
    ) {
        StatePanelHelper.show(
                bookingStatePanel,
                tone,
                badge,
                title,
                body,
                primaryText,
                primaryListener,
                secondaryText,
                secondaryListener
        );
        bookingContentContainer.setVisibility(View.GONE);
        contentReady = false;
        wizard.setAvailable(false, false);
        bottomNavigation.setVisibility(View.GONE);
    }

    private void hideBlockingState() {
        StatePanelHelper.hide(bookingStatePanel);
    }

    protected void openHospitalSelector() {
        launchSelection(BookingSelectionResults.Kind.HOSPITAL, hospitalSelectorLauncher, BookingHospitalSelectorActivity.createIntent(
                this,
                formBinder.getHospitalSelection()
        ));
    }

    protected void openHealthProfile() {
        launchSelection(BookingSelectionResults.Kind.HEALTH, healthProfileLauncher, BookingHealthProfileActivity.createIntent(
                this,
                formBinder.getHealthProfileSelection()
        ));
    }

    protected void openLocationSelector() {
        BookingHospitalSelection hospitalSelection = formBinder.getHospitalSelection();
        if (!hospitalSelection.isComplete()) {
            Toast.makeText(this, R.string.booking_location_selector_hospital_required, Toast.LENGTH_SHORT).show();
            return;
        }
        launchSelection(BookingSelectionResults.Kind.LOCATION, locationSelectorLauncher, BookingLocationSelectorActivity.createIntent(
                this,
                hospitalSelection,
                formBinder.getMeetingLocationSelection()
        ));
    }

    protected void openAppointmentSelector() {
        Bundle state = formBinder.saveInputState();
        launchSelection(BookingSelectionResults.Kind.APPOINTMENT, appointmentSelectorLauncher,
                BookingAppointmentSelectorActivity.createIntent(this, state.getString("appointment"), state.getString("hospitalAt")));
    }

    private ActivityResultLauncher<Intent> registerSelectionResult(BookingSelectionResults.Kind kind) {
        return registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            selectionResults.accept(kind, result.getResultCode(), result.getData());
            if (contentReady && formInitialized && currentUser != null && !submission.isBusy()) {
                selectionResults.applyTo(formBinder, currentUser, editingRequest == null ? null : editingRequest.getId());
            }
        });
    }

    private void launchSelection(BookingSelectionResults.Kind kind, ActivityResultLauncher<Intent> launcher, Intent intent) {
        if (!contentReady || loading || currentUser == null || submission.isBusy() || pendingSubmissionDraft != null) return;
        selectionResults.begin(kind, currentUser, editingRequest == null ? null : editingRequest.getId());
        launcher.launch(intent);
    }

    private void restoreAfterSubmission() {
        if (currentUser != null) {
            formBinder.bindCreateMode(currentUser);
        }
        wizard.reset();
        reloadDashboard();
    }

    protected void openBookingCompletion(AppointmentRequest request, boolean isUpdated) {
        startActivity(BookingCompletionActivity.createIntent(this, request, isUpdated));
    }

    private void openHome() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private void openRoleSelection() {
        Intent intent = new Intent(this, RoleSelectionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void openProfileCompletion() {
        Intent intent = ProfileCompletionActivity.createIntent(this);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    protected AuthRepository provideAuthRepository() {
        return ServiceLocator.provideAuthRepository(this);
    }

    protected BookingRepository provideBookingRepository() {
        return ServiceLocator.provideBookingRepository(this);
    }

    private void configureSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(ContextCompat.getColor(this, R.color.final_surface));
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(true);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(true);
        BookingMainScreenInsets.apply(
                findViewById(R.id.bookingRoot)
        );
    }

    private void goBack() {
        if (submission.isBusy() || pendingSubmissionDraft != null) return;
        if (wizard.isHistory()) {
            wizard.showHistory(false);
        } else if (wizard.step() != BookingStep.PARTICIPANT) {
            wizard.showStep(wizard.step().previous());
        } else if (wizard.hasParticipant()) {
            int generation = loadGeneration;
            BookingVisitDraft visit = contentReady && editingRequest == null && currentUser != null
                    && currentUser.getRole() == UserRole.PATIENT ? formBinder.visitDraft(currentUser) : null;
            new MaterialAlertDialogBuilder(this).setTitle(R.string.final_booking_leave_title)
                    .setMessage(visit == null ? R.string.final_booking_leave_body : R.string.visit_leave_body)
                    .setPositiveButton(R.string.final_booking_leave, (dialog, which) -> {
                        if (generation == loadGeneration && contentReady && visit != null) {
                            BookingVisitDraft.save(currentUser, visit);
                        }
                        finish();
                    })
                    .setNegativeButton(R.string.final_booking_stay, null).show();
        } else finish();
    }
}
