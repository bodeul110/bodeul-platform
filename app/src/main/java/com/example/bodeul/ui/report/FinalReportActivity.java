package com.example.bodeul.ui.report;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.PopupMenu;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.FinalReportRepository;
import com.example.bodeul.data.ReportExportAccess;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.RoleScopedFinalReportRepository;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.data.coreapi.CoreApiReportExportAccess;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.AuthFlowRouter;
import com.example.bodeul.util.StatePanelHelper;

/** 화면 복귀마다 인증과 조회를 다시 수행하고 의료 내용을 Intent나 저장 상태에 담지 않는다. */
public class FinalReportActivity extends AppCompatActivity {
    private static final String EXTRA_REQUEST_ID = "requestId";
    private AuthRepository auth;
    private FinalReportRepository reports;
    private GuardianReportCoordinator coordinator;
    private FinalReportBinder binder;
    private ReportExportController exports;
    private int generation;
    private boolean started;

    public static Intent createIntent(Context context, String requestId) {
        return new Intent(context, FinalReportActivity.class).putExtra(EXTRA_REQUEST_ID, requestId);
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_final_report);
        View root = findViewById(R.id.finalReportRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
        auth = provideAuthRepository();
        reports = provideFinalReportRepository();
        coordinator = new GuardianReportCoordinator(this, new GuardianReportPresentationFormatter(this));
        binder = new FinalReportBinder(findViewById(R.id.finalReportContent));
        exports = new ReportExportController(this, provideExportAccess(), this::reload,
                () -> fail(getString(R.string.final_report_export_access_error)));
        findViewById(R.id.buttonFinalReportBack).setOnClickListener(view -> finish());
        findViewById(R.id.buttonFinalReportRefresh).setOnClickListener(view -> {
            PopupMenu menu = new PopupMenu(this, view);
            menu.getMenu().add(R.string.final_report_refresh).setOnMenuItemClickListener(item -> {
                reload();
                return true;
            });
            menu.show();
        });
    }

    protected AuthRepository provideAuthRepository() { return ServiceLocator.provideAuthRepository(this); }

    protected ReportExportAccess provideExportAccess() {
        return new CoreApiReportExportAccess(getApplicationContext());
    }

    protected FinalReportRepository provideFinalReportRepository() {
        return new RoleScopedFinalReportRepository(ServiceLocator.provideBookingRepository(this),
                ServiceLocator.provideGuardianReportRepository(this), ServiceLocator.provideManagerRepository(this));
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (!exports.pickingDocument()) reload();
    }

    @Override protected void onStop() {
        started = false;
        generation++;
        exports.reset();
        findViewById(R.id.finalReportScroll).setVisibility(View.GONE);
        super.onStop();
    }

    private void reload() {
        reload(null);
    }

    private void reload(@Nullable ReportExportController.Request export) {
        int requestGeneration = ++generation;
        exports.reset();
        findViewById(R.id.finalReportScroll).setVisibility(View.GONE);
        findViewById(R.id.finalReportStateScroll).setVisibility(View.GONE);
        loading(true);
        String requestId = getIntent().getStringExtra(EXTRA_REQUEST_ID);
        if (requestId == null || requestId.trim().isEmpty()) {
            fail(getString(R.string.final_report_missing));
            return;
        }
        auth.getCurrentUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User user) {
                if (!active(requestGeneration)) return;
                if (user == null || AuthFlowRouter.requiresProfileCompletion(user)
                        || (user.getRole() != UserRole.PATIENT && user.getRole() != UserRole.GUARDIAN
                        && user.getRole() != UserRole.MANAGER)) {
                    fail(getString(R.string.state_permission_body));
                    return;
                }
                if (export != null && (user.getRole() != UserRole.PATIENT
                        || !export.target().uid().equals(user.getId()))) {
                    fail(getString(R.string.final_report_export_access_error));
                    return;
                }
                reports.getReport(user, requestId, new RepositoryCallback<GuardianReportEntry>() {
                    @Override public void onSuccess(GuardianReportEntry entry) {
                        if (!active(requestGeneration)) return;
                        if (entry == null || entry.getAppointmentRequest() == null
                                || !requestId.equals(entry.getAppointmentRequest().getId())
                                || entry.getAppointmentRequest().getStatus()
                                != AppointmentStatus.COMPLETED) {
                            fail(getString(R.string.final_report_missing));
                            return;
                        }
                        boolean managerView = user.getRole() == UserRole.MANAGER;
                        GuardianReportEntryCardModel model = coordinator.createEntryCardModel(entry, managerView);
                        binder.bind(model, managerView);
                        if (export == null) {
                            if (!managerView && model.isFinalReportReady()) {
                                loadVisitInfo(user, entry, requestGeneration);
                            }
                            loading(false);
                            findViewById(R.id.finalReportScroll).setVisibility(View.VISIBLE);
                        }
                        exports.bind(user, entry, model, export);
                    }
                    @Override public void onError(String message) {
                        if (active(requestGeneration)) fail(getString(R.string.final_report_missing));
                    }
                });
            }
            @Override public void onError(String message) {
                if (active(requestGeneration)) fail(getString(R.string.state_auth_body));
            }
        });
    }

    private void loadVisitInfo(User viewer, GuardianReportEntry entry, int requestGeneration) {
        var booking = ServiceLocator.provideBookingRepository(this);
        var appointment = entry.getAppointmentRequest();
        if (booking.isManagerProfileEnabled()) {
            booking.getManagerProfile(viewer, appointment.getId(), new RepositoryCallback<>() {
                @Override public void onSuccess(ManagerPublicProfile profile) {
                    if (active(requestGeneration) && profile != null) binder.portrait(profile.portrait());
                }
                @Override public void onError(String message) { /* 사진이 없어도 리포트는 유지한다. */ }
            });
        }
        var search = new KakaoLocalPlaceSearchClient(this);
        String hospital = appointment.getHospitalName();
        double lat = appointment.getHospitalLatitude();
        double lon = appointment.getHospitalLongitude();
        if (hospital == null || hospital.isEmpty() || !search.isConfigured()
                || !(lat >= 33 && lat <= 39 && lon >= 124 && lon <= 132)) return;
        search.searchHospitalWithAddress(hospital, new KakaoLocalPlaceSearchClient.KeywordCallback() {
            @Override public void onSuccess(java.util.List<KakaoPlaceCoordinate> places) {
                if (active(requestGeneration)) binder.address(FinalReportFacts.verifiedAddress(hospital, lat, lon, places));
            }
            @Override public void onError(String message) { /* 주소는 일치하는 결과가 있을 때만 노출한다. */ }
        });
    }

    private boolean active(int requestGeneration) {
        return started && requestGeneration == generation && !isFinishing() && !isDestroyed();
    }

    private void loading(boolean loading) {
        findViewById(R.id.progressFinalReport).setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.buttonFinalReportRefresh).setEnabled(!loading);
    }

    private void fail(String message) {
        exports.reset();
        loading(false);
        findViewById(R.id.finalReportScroll).setVisibility(View.GONE);
        findViewById(R.id.finalReportStateScroll).setVisibility(View.VISIBLE);
        StatePanelHelper.show(findViewById(R.id.finalReportStatePanel), StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_notice), getString(R.string.final_report_title), message,
                getString(R.string.state_action_retry), view -> reload(), null, null);
    }
}
