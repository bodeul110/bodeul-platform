package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.example.bodeul.MainActivity;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentFollowUpRecord;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.BookingCancellation;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.data.MemberViewPreferences;
import com.example.bodeul.ui.common.CompanionChoice;
import com.example.bodeul.domain.model.BookingPaymentStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.AuthFlowRouter;
import com.example.bodeul.ui.auth.ProfileCompletionActivity;
import com.example.bodeul.ui.auth.RoleSelectionActivity;
import com.example.bodeul.ui.common.AppointmentProgressComposer;
import com.example.bodeul.ui.profile.ManagerProfileSheet;
import com.example.bodeul.ui.report.GuardianReportActivity;
import com.example.bodeul.ui.report.FinalReportActivity;
import com.example.bodeul.util.LegacyManagerLocationSharingPolicy;
import com.example.bodeul.util.StatePanelHelper;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 환자와 보호자가 예약 상세와 매칭 대기 상태를 확인하는 공용 화면이다.
 */
public class BookingStatusActivity extends AppCompatActivity {
    private static final String EXTRA_REQUEST_ID = "requestId";
    private static final String EXTRA_REVIEW = "openReviewStars";
    private BookingReviewController reviews;
    private BookingInstructionsController instructions;

    private AuthRepository authRepository;
    private BookingRepository bookingRepository;
    private final BookingHospitalMapDialog hospitalMap = new BookingHospitalMapDialog();
    private final ManagerProfileSheet managerProfile = new ManagerProfileSheet();
    private AlertDialog hideHistoryDialog;
    private final BookingCancelDialog cancellation = new BookingCancelDialog();
    private BookingStatusCoordinator bookingStatusCoordinator;
    private BookingStatusBinder bookingStatusBinder;

    private View bookingStatusStatePanel;
    private View bookingStatusContentContainer;
    private ProgressBar progressBookingStatus;
    private MaterialButton buttonPrimary;
    private MaterialButton buttonSecondary;
    private MaterialButton buttonBankTransferPayment;
    private AlertDialog previewDialog;
    private MaterialButton buttonGuardianSharingConsent;

    private User currentUser;
    private AppointmentRequestDetail currentDetail;
    private BookingStatusScreenModel currentScreenModel;
    private String requestId;
    @Nullable
    private Runnable detailObserverRegistration;
    private boolean detailObservationActive;
    private boolean hasRenderedDetail;
    private boolean refreshFailed;
    private boolean loading;
    private int detailLoadGeneration;

    public static Intent createIntent(Context context, String requestId) {
        Intent intent = new Intent(context, BookingStatusActivity.class);
        intent.putExtra(EXTRA_REQUEST_ID, requestId);
        return intent;
    }

    public static Intent createReviewIntent(Context context, String requestId) {
        return createIntent(context, requestId).putExtra(EXTRA_REVIEW, true);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_booking_status);
        View root = findViewById(R.id.bookingStatusRoot);
        BookingCompletionInsets.apply(root);
        WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightNavigationBars(true);

        requestId = getIntent().getStringExtra(EXTRA_REQUEST_ID);
        authRepository = provideAuthRepository();
        bookingRepository = provideBookingRepository();

        BookingPresentationFormatter formatter = new BookingPresentationFormatter(this);
        bookingStatusCoordinator = new BookingStatusCoordinator(
                this,
                formatter,
                new AppointmentProgressComposer(this)
        );
        bookingStatusStatePanel = findViewById(R.id.bookingStatusStatePanel);
        bookingStatusContentContainer = findViewById(R.id.bookingStatusContentContainer);
        progressBookingStatus = findViewById(R.id.progressBookingStatus);
        buttonPrimary = findViewById(R.id.buttonBookingStatusPrimary);
        buttonSecondary = findViewById(R.id.buttonBookingStatusSecondary);
        buttonBankTransferPayment = findViewById(
                R.id.buttonBookingStatusBankTransferPayment);
        buttonGuardianSharingConsent = findViewById(
                R.id.buttonBookingStatusGuardianSharingConsent);

        bookingStatusBinder = new BookingStatusBinder(root, savedInstanceState);
        instructions = new BookingInstructionsController(root, bookingRepository, this::reloadDetail);
        findViewById(R.id.buttonBookingManagerDetail).setOnClickListener(view -> openManagerProfile());
        reviews = new BookingReviewController(root, bookingRepository, this::reloadDetail, this::openManagerProfile,
                getIntent().getBooleanExtra(EXTRA_REVIEW, false), savedInstanceState);

        findViewById(R.id.buttonBackBookingStatus).setOnClickListener(view -> finish());
        findViewById(R.id.buttonBookingStatusRetry).setOnClickListener(view -> {
            if (detailObservationActive && refreshFailed && !loading) reloadDetail();
        });
        buttonPrimary.setOnClickListener(view -> handleAction(
                currentScreenModel == null ? null : currentScreenModel.getPrimaryAction()
        ));
        findViewById(R.id.buttonBookingStatusEdit).setOnClickListener(view -> handleAction(
                currentScreenModel == null ? null : currentScreenModel.getPrimaryAction()));
        findViewById(R.id.buttonBookingStatusMap).setOnClickListener(view -> openHospitalMap());
        findViewById(R.id.buttonBookingStatusFinalReport).setOnClickListener(view -> openFinalReport());
        findViewById(R.id.buttonBookingStatusTimeline).setOnClickListener(view -> {
            if (!loading && currentUser != null && currentUser.getRole() != UserRole.MANAGER
                    && ClientProgressBinder.hasSession(currentDetail)) {
                startActivity(ClientProgressActivity.createIntent(this,currentDetail.getAppointmentRequest().getId()));
            }
        });
        buttonSecondary.setOnClickListener(view -> handleAction(
                currentScreenModel == null ? null : currentScreenModel.getSecondaryAction()
        ));
        findViewById(R.id.buttonBookingStatusPreviewDeposit).setOnClickListener(v -> confirmPreviewDeposit());
        buttonBankTransferPayment.setOnClickListener(view -> openBankTransferPayment());
        buttonGuardianSharingConsent.setOnClickListener(view -> openGuardianSharingConsent());
        bookingStatusContentContainer.setVisibility(View.GONE);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        bookingStatusBinder.saveState(outState);
        reviews.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onStart() {
        super.onStart();
        detailObservationActive = true;
        reloadDetail();
    }

    @Override
    protected void onStop() {
        dismissDetailDialogs();
        reviews.stop();
        detailObservationActive = false;
        detailLoadGeneration++;
        stopObservingDetail();
        if (isGuardian()) clearDetail();
        super.onStop();
    }

    protected AuthRepository provideAuthRepository() {
        return ServiceLocator.provideAuthRepository(this);
    }

    protected BookingRepository provideBookingRepository() {
        return ServiceLocator.provideBookingRepository(this);
    }

    private boolean isGuardian() {
        return currentUser != null && currentUser.getRole() == UserRole.GUARDIAN;
    }

    private void dismissDetailDialogs() {
        managerProfile.dismiss();
        hospitalMap.dismiss();
        cancellation.dismiss();
        if (hideHistoryDialog != null) hideHistoryDialog.dismiss();
        hideHistoryDialog = null;
        if (previewDialog != null) {
            previewDialog.dismiss();
            previewDialog = null;
        }
        instructions.stop();
    }

    private void clearDetail() {
        dismissDetailDialogs();
        refreshFailed = false;
        findViewById(R.id.buttonBookingStatusRetry).setVisibility(View.GONE);
        hasRenderedDetail = false;
        currentDetail = null;
        currentScreenModel = null;
        bookingStatusContentContainer.setVisibility(View.GONE);
        bookingStatusBinder.clearSharedContent();
    }

    private void reloadDetail() {
        dismissDetailDialogs();
        stopObservingDetail();
        int loadGeneration = ++detailLoadGeneration;
        if (TextUtils.isEmpty(requestId)) {
            showLoadErrorState(getString(R.string.booking_status_request_missing));
            return;
        }

        setLoading(true);
        hideBlockingState();
        // 복귀 시 사용자가 다시 확인되기 전에는 이전 예약 내용을 노출하지 않는다.
        bookingStatusContentContainer.setVisibility(View.GONE);
        authRepository.getCurrentUser(new RepositoryCallback<User>() {
            @Override
            public void onSuccess(User result) {
                if (!isCurrentDetailLoad(loadGeneration)) {
                    return;
                }
                if (AuthFlowRouter.requiresProfileCompletion(result)) {
                    openProfileCompletion();
                    return;
                }
                if (result.getRole() != UserRole.PATIENT && result.getRole() != UserRole.GUARDIAN) {
                    setLoading(false);
                    showPermissionState();
                    return;
                }

                if (result.getRole() == UserRole.GUARDIAN
                        || (currentUser != null && (!TextUtils.equals(currentUser.getId(), result.getId())
                        || currentUser.getRole() != result.getRole()))) {
                    clearDetail();
                }
                currentUser = result;
                if (hasRenderedDetail) bookingStatusContentContainer.setVisibility(View.VISIBLE);
                Runnable observerRegistration = bookingRepository.observeAppointmentRequestDetail(
                        result,
                        requestId,
                        new RepositoryCallback<AppointmentRequestDetail>() {
                            @Override
                            public void onSuccess(AppointmentRequestDetail result) {
                                if (!isCurrentDetailLoad(loadGeneration)) {
                                    return;
                                }
                                if (previewDialog != null && currentDetail != null
                                        && !samePreviewDeposit(currentDetail.getAppointmentRequest(), result.getAppointmentRequest())) {
                                    previewDialog.dismiss();
                                    Toast.makeText(BookingStatusActivity.this,
                                            R.string.match_payment_deposit_changed, Toast.LENGTH_LONG).show();
                                }
                                if (cancellation.closeIfChanged(currentUser, result.getAppointmentRequest())) {
                                    Toast.makeText(BookingStatusActivity.this, R.string.booking_cancel_changed, Toast.LENGTH_LONG).show();
                                }
                                hospitalMap.closeIfChanged(result.getAppointmentRequest());
                                if (!hasManagerProfile(result) || currentDetail == null
                                        || !TextUtils.equals(currentDetail.getAppointmentRequest().getManagerUserId(),
                                        result.getAppointmentRequest().getManagerUserId())) {
                                    managerProfile.dismiss();
                                }
                                currentDetail = result;
                                refreshFailed = false;
                                setLoading(true);
                                loadFollowUpIfNeeded(result, loadGeneration);
                            }

                            @Override
                            public void onError(String message) {
                                if (!isCurrentDetailLoad(loadGeneration)) {
                                    return;
                                }
                                if (!isGuardian() && hasRenderedDetail
                                        && bookingStatusContentContainer.getVisibility() == View.VISIBLE) {
                                    dismissDetailDialogs();
                                    if (!refreshFailed) {
                                        Toast.makeText(
                                                BookingStatusActivity.this,
                                                R.string.booking_status_refresh_delayed,
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }
                                    refreshFailed = true;
                                    setLoading(false);
                                    return;
                                }
                                setLoading(false);
                                showLoadErrorState(message);
                            }
                        });
                if (!isCurrentDetailLoad(loadGeneration)) {
                    observerRegistration.run();
                    return;
                }
                detailObserverRegistration = observerRegistration;
            }

            @Override
            public void onError(String message) {
                if (!isCurrentDetailLoad(loadGeneration)) {
                    return;
                }
                setLoading(false);
                showAuthState();
            }
        });
    }

    private void stopObservingDetail() {
        if (detailObserverRegistration == null) {
            return;
        }
        detailObserverRegistration.run();
        detailObserverRegistration = null;
    }

    private boolean isCurrentDetailLoad(int loadGeneration) {
        return detailObservationActive && loadGeneration == detailLoadGeneration;
    }

    private void loadFollowUpIfNeeded(
            AppointmentRequestDetail detail,
            int loadGeneration
    ) {
        if (currentUser == null) {
            setLoading(false);
            showAuthState();
            return;
        }
        if (isGuardian() || detail.getAppointmentRequest().getStatus() != AppointmentStatus.COMPLETED) {
            renderDetail(detail, null);
            return;
        }

        bookingRepository.getAppointmentFollowUp(
                currentUser,
                detail.getAppointmentRequest().getId(),
                new RepositoryCallback<AppointmentFollowUpRecord>() {
                    @Override
                    public void onSuccess(AppointmentFollowUpRecord result) {
                        if (!isCurrentDetailLoad(loadGeneration) || refreshFailed || currentDetail != detail) {
                            return;
                        }
                        renderDetail(detail, result);
                    }

                    @Override
                    public void onError(String message) {
                        if (!isCurrentDetailLoad(loadGeneration) || refreshFailed || currentDetail != detail) {
                            return;
                        }
                        renderDetail(detail, null);
                    }
                }
        );
    }

    private void renderDetail(
            AppointmentRequestDetail detail,
            @Nullable AppointmentFollowUpRecord followUpRecord
    ) {
        currentScreenModel = bookingStatusCoordinator.createScreenModel(
                currentUser,
                detail,
                bookingRepository.isFirebaseBacked(),
                followUpRecord
        );
        bookingStatusBinder.bindScreen(currentScreenModel);
        bindHistoryDeletion(detail.getAppointmentRequest());
        findViewById(R.id.buttonBookingManagerDetail).setVisibility(hasManagerProfile(detail) ? View.VISIBLE : View.GONE);
        View location = findViewById(R.id.buttonPatientLocation);
        boolean active = com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW
                && currentUser != null && (currentUser.getRole() == UserRole.PATIENT || isGuardian())
                && bookingRepository.isFirebaseBacked() && detail.getSession() != null
                && detail.getAppointmentRequest().getStatus() == AppointmentStatus.IN_PROGRESS
                && detail.getSession().getCareEndedAtMillis() == 0
                && (isGuardian() || detail.getGuardian() != null
                    || !TextUtils.isEmpty(detail.getAppointmentRequest().getGuardianUserId()))
                && !TextUtils.isEmpty(detail.getSession().getRealtimeSessionId());
        location.setVisibility(active ? View.VISIBLE : View.GONE);
        location.setOnClickListener(v -> {
            if (!active || loading || detail != currentDetail) return;
            startActivity(new Intent().setClassName(this,
                    "com.example.bodeul.ui.booking.PatientLocationActivity")
                    .putExtra("patient", !isGuardian()).putExtra("account", currentUser.getId())
                    .putExtra("session", detail.getSession().getRealtimeSessionId()));
        });
        instructions.bind(currentUser, detail.getAppointmentRequest());
        reviews.bind(currentUser, detail.getAppointmentRequest(), currentScreenModel, followUpRecord);
        findViewById(R.id.buttonBookingStatusTimeline).setVisibility(currentUser != null && currentUser.getRole() != UserRole.MANAGER
                && ClientProgressBinder.hasSession(detail) ? View.VISIBLE : View.GONE);
        boolean completed = detail.getAppointmentRequest().getStatus() == AppointmentStatus.COMPLETED;
        boolean showReport = completed && (!isGuardian() || detail.getSessionReport() != null);
        findViewById(R.id.buttonBookingStatusFinalReport).setVisibility(showReport ? View.VISIBLE : View.GONE);
        if (completed) {
            findViewById(R.id.cardBookingStatusReport).setVisibility(showReport ? View.VISIBLE : View.GONE);
        }
        boolean due = currentScreenModel.isPreviewDeposit();
        boolean previewEnabled = due && bookingRepository.isMatchPaymentPreviewEnabled();
        findViewById(R.id.buttonBookingStatusPreviewDeposit).setVisibility(
                previewEnabled && validPreviewDeposit(detail.getAppointmentRequest()) ? View.VISIBLE : View.GONE);
        findViewById(R.id.textBookingStatusDepositReadOnly).setVisibility(due && !previewEnabled ? View.VISIBLE : View.GONE);
        buttonBankTransferPayment.setVisibility(
                currentUser != null && !BookingPaymentStatus.fromValue(detail.getAppointmentRequest()
                        .getPaymentStatusCode()).isPreview() && BankTransferPaymentAccessPolicy.canOpen(
                        currentUser.getRole(),
                        detail.getAppointmentRequest().getPaymentMethodCode())
                        ? View.VISIBLE
                        : View.GONE);
        buttonGuardianSharingConsent.setVisibility(
                currentUser != null && currentUser.getRole() == UserRole.PATIENT
                        ? View.VISIBLE
                        : View.GONE);
        bookingStatusContentContainer.setVisibility(View.VISIBLE);
        hasRenderedDetail = true;
        hideBlockingState();
        setLoading(false);
    }

    private boolean actionEnabled(@Nullable BookingStatusActionModel action) {
        if (loading || action == null || currentDetail == null) return false;
        // 마지막 조회 내용은 유지하되 예약을 변경하는 작업만 새 응답까지 잠근다.
        return !refreshFailed || (action.getActionType() != BookingStatusActionType.EDIT
                && action.getActionType() != BookingStatusActionType.CANCEL);
    }

    private void handleAction(@Nullable BookingStatusActionModel actionModel) {
        if (!actionEnabled(actionModel)) {
            return;
        }
        if (currentUser == null || !BookingMutationPolicy.isStatusActionAllowed(
                currentUser.getRole(), actionModel.getActionType())) {
            showGuardianMutationBlockedDialog();
            return;
        }
        switch (actionModel.getActionType()) {
            case EDIT:
                openEditRequest();
                return;
            case CANCEL:
                confirmCancelRequest();
                return;
            case OPEN_LIVE_TRACKING:
                openLiveTracking();
                return;
            case OPEN_REPORT:
                openGuardianReport();
                return;
            case OPEN_FOLLOW_UP:
                openFollowUp();
                return;
            case OPEN_HISTORY:
                openBookingHistory();
                return;
            case REFRESH:
            default:
                reloadDetail();
        }
    }

    private void openEditRequest() {
        startActivity(BookingActivity.createEditIntent(this, currentDetail.getAppointmentRequest().getId()));
    }

    private void bindHistoryDeletion(AppointmentRequest row) {
        View action = findViewById(R.id.buttonDeleteCancelled);
        MemberViewPreferences preferences = new MemberViewPreferences(this);
        boolean allowed = currentUser != null && (currentUser.getRole() == UserRole.PATIENT || isGuardian())
                && authRepository.isFirebaseBacked() && preferences.belongsTo(currentUser.getId())
                && row.getStatus() == AppointmentStatus.CANCELED && TextUtils.equals(requestId, row.getId())
                && !preferences.cancelledHidden(row);
        action.setVisibility(allowed ? View.VISIBLE : View.GONE);
        if (!allowed) {
            if (hideHistoryDialog != null) hideHistoryDialog.dismiss();
            action.setOnClickListener(null);
            return;
        }
        action.setOnClickListener(v -> {
            if (loading || refreshFailed || !detailObservationActive || !preferences.active(this)) return;
            hideHistoryDialog = CompanionChoice.show(this, R.string.finish_delete_title,
                    R.string.finish_delete_info, R.string.finish_delete_yes, () -> {
                        if (!detailObservationActive || loading || refreshFailed || currentDetail == null
                                || currentUser == null || !preferences.belongsTo(currentUser.getId())
                                || !preferences.active(this)) return;
                        AppointmentRequest latest = currentDetail.getAppointmentRequest();
                        if (TextUtils.equals(requestId, latest.getId()) && preferences.hideCancelled(latest)) finish();
                    });
        });
    }

    private void confirmCancelRequest() {
        if (!detailObservationActive || loading || refreshFailed || currentDetail == null) return;
        if (currentUser == null || !BookingCancellation.available(currentUser.getRole(), currentDetail.getAppointmentRequest())) {
            Toast.makeText(this, R.string.booking_cancel_changed, Toast.LENGTH_LONG).show();
            reloadDetail();
            return;
        }
        cancellation.open(this, currentUser, currentDetail.getAppointmentRequest(), this::performCancelRequest);
    }

    private void performCancelRequest(BookingCancellation shown) {
        if (!detailObservationActive || loading || refreshFailed) return;
        if (currentDetail == null || !shown.matches(currentUser, currentDetail.getAppointmentRequest())
                || !BookingMutationPolicy.isAllowed(currentUser.getRole(), BookingMutationPolicy.Operation.CANCEL)) {
            Toast.makeText(this, R.string.booking_cancel_changed, Toast.LENGTH_LONG).show();
            reloadDetail();
            return;
        }
        int generation = ++detailLoadGeneration;
        stopObservingDetail();
        setLoading(true);
        bookingRepository.cancelAppointmentRequest(currentUser, shown, new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest result) {
                if (isCurrentDetailLoad(generation)) reloadDetail();
            }
            @Override public void onError(String message) {
                if (!isCurrentDetailLoad(generation)) return;
                Toast.makeText(BookingStatusActivity.this, message, Toast.LENGTH_LONG).show();
                reloadDetail();
            }
        });
    }

    private void showGuardianMutationBlockedDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.booking_guardian_creation_blocked_title)
                .setMessage(R.string.booking_guardian_creation_blocked_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void openGuardianReport() {
        if (currentDetail != null && currentDetail.getAppointmentRequest().getStatus()
                == AppointmentStatus.COMPLETED) {
            openFinalReport();
            return;
        }
        startActivity(new Intent(this, GuardianReportActivity.class));
    }

    private void openFinalReport() {
        if (loading || currentDetail == null || currentDetail.getAppointmentRequest().getStatus()
                != AppointmentStatus.COMPLETED || (isGuardian() && currentDetail.getSessionReport() == null)) return;
        startActivity(FinalReportActivity.createIntent(this, currentDetail.getAppointmentRequest().getId()));
    }

    private void openLiveTracking() {
        if (!LegacyManagerLocationSharingPolicy.isEnabled(this)) {
            Toast.makeText(
                    this,
                    R.string.legacy_manager_location_disabled_body,
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        if (currentDetail == null) {
            return;
        }
        startActivity(BookingLiveLocationActivity.createIntent(
                this,
                currentDetail.getAppointmentRequest().getId()
        ));
    }

    private void openFollowUp() {
        if (currentDetail == null) {
            return;
        }
        startActivity(BookingFollowUpActivity.createIntent(
                this,
                currentDetail.getAppointmentRequest().getId()
        ));
    }

    private void openBookingHistory() {
        Intent intent = new Intent(this, ClientBookingHistoryActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private void openGuardianSharingConsent() {
        if (loading || currentDetail == null || currentUser == null
                || currentUser.getRole() != UserRole.PATIENT) {
            return;
        }
        startActivity(GuardianSharingConsentActivity.createIntent(
                this,
                currentDetail.getAppointmentRequest().getId()
        ));
    }

    private static boolean validPreviewDeposit(AppointmentRequest request) {
        // 기기 시계로 입금 만료를 결정하지 않는다. 기한이 누락됐으면 새 조회 전까지 확인을 막는다.
        return request.isPreviewDepositDue() && request.getPreviewPaymentVersion() >= 0
                && request.getFinalPrice() >= 0
                && BankTransferPaymentCoordinator.parseIsoTimestamp(request.getPreviewPaymentUntil()) != null;
    }

    private static boolean samePreviewDeposit(AppointmentRequest shown, AppointmentRequest latest) {
        return validPreviewDeposit(latest) && TextUtils.equals(shown.getId(), latest.getId())
                && shown.getPreviewPaymentVersion() == latest.getPreviewPaymentVersion()
                && shown.getFinalPrice() == latest.getFinalPrice()
                && TextUtils.equals(shown.getPreviewPaymentUntil(), latest.getPreviewPaymentUntil());
    }

    private void confirmPreviewDeposit() {
        if (loading || refreshFailed || previewDialog != null || !detailObservationActive || currentDetail == null
                || currentUser == null || currentUser.getRole() != UserRole.PATIENT
                || !bookingRepository.isMatchPaymentPreviewEnabled()) return;
        AppointmentRequest shown = currentDetail.getAppointmentRequest();
        if (!validPreviewDeposit(shown)) return;
        String amount = new BookingPresentationFormatter(this).formatPrice(shown.getFinalPrice());
        previewDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.match_payment_deposit_prompt, amount))
                .setMessage(R.string.match_payment_deposit_note)
                .setPositiveButton(R.string.match_payment_deposit_button, (dialog, which) -> {
                    if (dialog == previewDialog && previewDialog.isShowing()) submitPreviewDeposit(shown);
                })
                .setNegativeButton(R.string.match_payment_deposit_back, null)
                .setOnDismissListener(dialog -> {
                    if (dialog == previewDialog) previewDialog = null;
                })
                .show();
    }

    private void submitPreviewDeposit(AppointmentRequest shown) {
        if (!detailObservationActive || loading || refreshFailed || currentDetail == null || currentUser == null) return;
        AppointmentRequest latest = currentDetail.getAppointmentRequest();
        if (currentUser.getRole() != UserRole.PATIENT || !bookingRepository.isMatchPaymentPreviewEnabled()
                || !samePreviewDeposit(shown, latest)) {
            Toast.makeText(this, R.string.match_payment_deposit_failure, Toast.LENGTH_LONG).show();
            reloadDetail();
            return;
        }
        // 확인 중 관찰 응답이 버튼을 다시 활성화하지 않게 하고 결과는 서버에서 다시 읽는다.
        int generation = ++detailLoadGeneration;
        stopObservingDetail();
        setLoading(true);
        bookingRepository.confirmPreviewDeposit(currentUser, shown, new RepositoryCallback<Void>() {
            @Override public void onSuccess(Void ignored) {
                finishDeposit(R.string.match_payment_deposit_success);
            }

            @Override public void onError(String message) {
                finishDeposit(R.string.match_payment_deposit_failure);
            }

            private void finishDeposit(int message) {
                if (!isCurrentDetailLoad(generation)) return;
                Toast.makeText(BookingStatusActivity.this, message, Toast.LENGTH_LONG).show();
                reloadDetail();
            }
        });
    }

    private void openBankTransferPayment() {
        if (loading || refreshFailed || currentDetail == null || currentUser == null
                || BookingPaymentStatus.fromValue(currentDetail.getAppointmentRequest().getPaymentStatusCode()).isPreview()
                || !BankTransferPaymentAccessPolicy.canOpen(
                currentUser.getRole(),
                currentDetail.getAppointmentRequest().getPaymentMethodCode())) {
            return;
        }
        startActivity(BankTransferPaymentActivity.createIntent(
                this,
                currentDetail.getAppointmentRequest().getId()));
    }

    private boolean hasManagerProfile(AppointmentRequestDetail detail) {
        if (detail == null || currentUser == null || !bookingRepository.isManagerProfileEnabled()
                || (currentUser.getRole() != UserRole.PATIENT && !isGuardian())
                || !TextUtils.equals(requestId, detail.getAppointmentRequest().getId())
                || BookingStatusCoordinator.isAwaitingDeposit(detail.getAppointmentRequest())) return false;
        AppointmentStatus status = detail.getAppointmentRequest().getStatus();
        // 보호자에게는 동의 범위에 따라 매니저 ID가 내려오지 않는다. 공개 범위는 예약 기준으로 서버가 결정한다.
        return status == AppointmentStatus.MATCHED || status == AppointmentStatus.IN_PROGRESS
                || status == AppointmentStatus.COMPLETED;
    }

    private void openManagerProfile() {
        if (!detailObservationActive || loading || refreshFailed || !hasManagerProfile(currentDetail)) return;
        managerProfile.showBooking(this, bookingRepository, currentUser, requestId);
    }

    private void openHospitalMap() {
        if (!detailObservationActive || loading || currentDetail == null) return;
        hospitalMap.show(this, BookingCompletionSnapshot.fromRequest(currentDetail.getAppointmentRequest()));
    }

    private void setLoading(boolean loading) {
        this.loading = loading;
        progressBookingStatus.setVisibility(loading ? View.VISIBLE : View.GONE);
        boolean ready = !loading && !refreshFailed;
        findViewById(R.id.buttonBookingStatusRetry).setVisibility(refreshFailed && !loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.buttonOpenInstructions).setEnabled(ready);
        findViewById(R.id.buttonBookingManagerDetail).setEnabled(ready);
        buttonPrimary.setEnabled(currentScreenModel != null && actionEnabled(currentScreenModel.getPrimaryAction()));
        buttonSecondary.setEnabled(currentScreenModel != null && actionEnabled(currentScreenModel.getSecondaryAction()));
        buttonBankTransferPayment.setEnabled(ready);
        findViewById(R.id.buttonBookingStatusPreviewDeposit).setEnabled(ready);
        buttonGuardianSharingConsent.setEnabled(!loading);
        findViewById(R.id.buttonBookingStatusEdit).setEnabled(ready);
        findViewById(R.id.buttonDeleteCancelled).setEnabled(ready);
        findViewById(R.id.buttonBookingStatusMap).setEnabled(!loading);
    }

    private void showPermissionState() {
        showBlockingState(
                StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_permission),
                getString(R.string.state_permission_title, getString(R.string.booking_status_title)),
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
                getString(R.string.state_load_error_title, getString(R.string.booking_status_title)),
                body,
                getString(R.string.state_action_retry),
                view -> reloadDetail(),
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
        clearDetail();
        StatePanelHelper.show(
                bookingStatusStatePanel,
                tone,
                badge,
                title,
                body,
                primaryText,
                primaryListener,
                secondaryText,
                secondaryListener
        );
    }

    private void hideBlockingState() {
        StatePanelHelper.hide(bookingStatusStatePanel);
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
}
