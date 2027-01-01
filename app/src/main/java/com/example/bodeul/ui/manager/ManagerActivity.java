package com.example.bodeul.ui.manager;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.CalendarView;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.example.bodeul.MainActivity;
import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.ManagerHomeProfile;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.AuthFlowRouter;
import com.example.bodeul.ui.auth.ProfileCompletionActivity;
import com.example.bodeul.ui.profile.ProfileInfoActivity;
import com.example.bodeul.ui.auth.RoleSelectionActivity;
import com.example.bodeul.ui.chat.ChatRoomsActivity;
import com.example.bodeul.ui.chat.CompanionChatActivity;
import com.example.bodeul.ui.home.ClientHomeInsets;
import com.example.bodeul.ui.notifications.AppointmentInboxActivity;
import com.example.bodeul.firebase.HomeAppointmentAlerts;
import com.example.bodeul.util.EnvironmentModeBadgeHelper;
import com.example.bodeul.util.StatePanelHelper;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** 완성본 홈의 인증·조회·이동을 연결하고 표시와 집계는 전용 객체에 위임한다. */
public class ManagerActivity extends AppCompatActivity {
    private final HomeAppointmentAlerts appointmentAlerts = new HomeAppointmentAlerts();
    private static final String EXTRA_INITIAL_TAB = "managerInitialTab";

    private static final String EXTRA_CALENDAR_DAY = "managerCalendarDayMillis";

    public static Intent createCalendarIntent(android.content.Context context, long appointmentAtMillis) {
        return createTabIntent(context, R.id.navManagerCalendar).putExtra(EXTRA_CALENDAR_DAY, appointmentAtMillis);
    }

    public static Intent createTabIntent(android.content.Context context, int tab) {
        return new Intent(context, ManagerActivity.class).putExtra(EXTRA_INITIAL_TAB, tab)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }
    private AuthRepository authRepository;
    private ManagerRepository managerRepository;
    private ManagerHomeDashboardBinder binder;
    private ManagerHomeCoordinator coordinator;
    private ManagerQuickNoteDialogController quickNote;
    private BottomNavigationView navigation;
    private OnBackPressedCallback homeBack;
    private User currentUser;
    private ManagerDashboard dashboard;
    private ManagerMatchingOverview overview;
    private ManagerSchedule schedule;
    private ManagerMatchController matching;
    private boolean showingHistory;
    private ManagerHomeProfile profile;
    private boolean appointmentsFailed;
    private boolean sessionLoaded;
    private boolean sessionFailed;
    private boolean profileFailed;
    private int generation;
    private int selectedTab = R.id.navManagerHome;
    private ManagerMatchingOverview.Filter filter = ManagerMatchingOverview.Filter.ALL;
    private ManagerMatchingOverview.Filter historyFilter = ManagerMatchingOverview.Filter.ONGOING;
    private String selectedDate;
    private AlertDialog activeDialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_manager_home);
        authRepository = provideAuthRepository();
        managerRepository = provideManagerRepository();
        binder = new ManagerHomeDashboardBinder(this, findViewById(android.R.id.content));
        coordinator = new ManagerHomeCoordinator(this, new ManagerHomePresentationFormatter(this));
        quickNote = new ManagerQuickNoteDialogController(this, getLayoutInflater());
        navigation = findViewById(R.id.layoutManagerHomeBottomNav);
        matching = new ManagerMatchController(findViewById(R.id.panelMatchBoard), findViewById(R.id.panelMatchDetail),
                navigation, managerRepository, this::searchMatchHospital, this::openSupport, this::openMatchingHistory, history -> {
                    showingHistory = history;
                    reload();
                });
        ClientHomeInsets.apply(findViewById(R.id.scrollManagerHome), findViewById(R.id.layoutManagerHomeTopBar), navigation);
        EnvironmentModeBadgeHelper.bind(findViewById(R.id.textManagerMode),
                EnvironmentModeBadgeHelper.resolveUserFacingLabel(this, managerRepository.isFirebaseBacked()));

        Calendar today = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"), Locale.KOREA);
        long calendarDay = getIntent().getLongExtra(EXTRA_CALENDAR_DAY, 0);
        if (calendarDay > 0) today.setTimeInMillis(calendarDay);
        selectedDate = dateKey(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH));
        int initialTab = getIntent().getIntExtra(EXTRA_INITIAL_TAB, R.id.navManagerHome);
        if (initialTab == R.id.navManagerCalendar || initialTab == R.id.navManagerMatching) selectedTab = initialTab;
        if (state != null) {
            selectedTab = state.getInt("managerTab", R.id.navManagerHome);
            showingHistory = state.getBoolean("managerHistory", false);
            selectedDate = state.getString("managerDate", selectedDate);
            filter = restoredFilter(state, "managerFilter", ManagerMatchingOverview.Filter.ALL);
            historyFilter = restoredFilter(state, "managerHistoryFilter", ManagerMatchingOverview.Filter.ONGOING);
        }
        CalendarView calendar = findViewById(R.id.calendarManagerAppointments);
        Calendar selected = Calendar.getInstance();
        String[] parts = selectedDate.split("-");
        selected.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]), 12, 0, 0);
        calendar.setDate(selected.getTimeInMillis());
        calendar.setOnDateChangeListener((view, year, month, day) -> {
            selectedDate = dateKey(year, month, day);
            render();
        });
        RadioGroup chips = findViewById(R.id.chipsManagerMatching);
        chips.setOnCheckedChangeListener((group, id) -> {
            if (id == View.NO_ID) return;
            ManagerMatchingOverview.Filter next = id == R.id.chipManagerOngoing ? ManagerMatchingOverview.Filter.ONGOING
                    : id == R.id.chipManagerCompleted ? ManagerMatchingOverview.Filter.COMPLETED
                    : id == R.id.chipManagerCanceled ? ManagerMatchingOverview.Filter.CANCELED
                    : ManagerMatchingOverview.Filter.ALL;
            if (next == selectedFilter()) return;
            if (selectedTab == R.id.navManagerCalendar) filter = next;
            else historyFilter = next;
            render();
        });
        click(R.id.buttonManagerMatchingAll, () -> {
            historyFilter = ManagerMatchingOverview.Filter.ALL;
            render();
            ((ScrollView) findViewById(R.id.scrollManagerHome)).scrollTo(0, 0);
        });
        homeBack = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                if (selectedTab == R.id.navManagerMatching && managerRepository.supportsDirectMatching()) {
                    if (showingHistory) { showMatchBoard(); return; }
                    if (matching.back()) return;
                }
                navigation.setSelectedItemId(R.id.navManagerHome);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, homeBack);
        navigation.setOnItemSelectedListener(item -> {
            if (currentUser == null) return false;
            if (item.getItemId() == R.id.navManagerChat) {
                startActivity(ChatRoomsActivity.createIntent(this));
                return false;
            }
            if (item.getItemId() == R.id.navManagerProfile) {
                openProfile();
                return false;
            }
            showingHistory = false;
            selectedTab = item.getItemId();
            render();
            ((ScrollView) findViewById(R.id.scrollManagerHome)).scrollTo(0, 0);
            return true;
        });
        navigation.setOnItemReselectedListener(item -> {
            if (currentUser == null) return;
            if (item.getItemId() == R.id.navManagerHome) reload();
            if (item.getItemId() == R.id.navManagerMatching) {
                if (!managerRepository.supportsDirectMatching()) reload();
                else if (showingHistory) showMatchBoard();
                else matching.refresh();
            }
        });
        navigation.getMenu().findItem(selectedTab).setChecked(true);
        bindHistoryShortcut(R.id.buttonManagerMatchingHistory, ManagerMatchingOverview.Filter.ONGOING);
        bindHistoryShortcut(R.id.buttonManagerOngoingHistory, ManagerMatchingOverview.Filter.ONGOING);
        bindHistoryShortcut(R.id.buttonManagerCompletedHistory, ManagerMatchingOverview.Filter.COMPLETED);
        bindHistoryShortcut(R.id.buttonManagerCanceledHistory, ManagerMatchingOverview.Filter.CANCELED);
        click(R.id.buttonMatchReturn, this::showMatchBoard);
        click(R.id.buttonManagerProfile, this::openProfile);
        click(R.id.buttonManagerDocuments, () -> startActivity(ManagerDocumentRegistrationActivity.createIntent(this)));
        click(R.id.buttonManagerSupport, () -> startActivity(AppointmentInboxActivity.createIntent(this)));
        click(R.id.buttonManagerFooterSupport, this::openSupport);
        click(R.id.buttonManagerHistory, this::openHistory);
        click(R.id.buttonManagerAppointmentsHistory, this::openHistory);
        click(R.id.buttonManagerCountRetry, this::reload);
        click(R.id.buttonManagerAppointmentsRefresh, this::reload);
        click(R.id.buttonManagerHeroPrimary, () -> {
            if (dashboard != null) openGuide(dashboard.getAppointmentRequest().getId());
            else reload();
        });
        click(R.id.buttonManagerScheduleNote, this::editSchedule);
        click(R.id.buttonManagerNoticeMore, () ->
                startActivity(ProfileInfoActivity.createIntent(this, ProfileInfoActivity.Page.GUIDEBOOK)));
        click(R.id.buttonManagerLogout, () -> {
            generation++;
            authRepository.signOut();
            clearPrivateState();
            openRoleSelection();
        });
    }

    protected AuthRepository provideAuthRepository() { return ServiceLocator.provideAuthRepository(this); }
    protected ManagerRepository provideManagerRepository() { return ServiceLocator.provideManagerRepository(this); }

    protected void searchMatchHospital(String hospital, KakaoLocalPlaceSearchClient.KeywordCallback callback) {
        new KakaoLocalPlaceSearchClient(this).searchHospitalWithAddress(hospital, callback);
    }

    @Override protected void onStart() { super.onStart(); reload(); }

    @Override protected void onStop() {
        appointmentAlerts.stop();
        generation++;
        matching.clear();
        if (activeDialog != null) { activeDialog.dismiss(); activeDialog = null; }
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("managerTab", selectedTab);
        state.putBoolean("managerHistory", showingHistory);
        state.putString("managerDate", selectedDate);
        state.putString("managerFilter", filter.name());
        state.putString("managerHistoryFilter", historyFilter.name());
        super.onSaveInstanceState(state);
    }

    private static ManagerMatchingOverview.Filter restoredFilter(Bundle state, String key, ManagerMatchingOverview.Filter fallback) {
        try { return ManagerMatchingOverview.Filter.valueOf(state.getString(key, fallback.name())); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }

    private ManagerMatchingOverview.Filter selectedFilter() {
        return selectedTab == R.id.navManagerCalendar ? filter : historyFilter;
    }

    private void reload() {
        int attempt = ++generation;
        clearPrivateState();
        showBlocking(StatePanelHelper.Tone.INFO, R.string.manager_home_loading_badge,
                R.string.manager_home_loading_title, R.string.manager_home_loading_body, null, null);
        authRepository.getCurrentUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User user) {
                if (attempt != generation) return;
                if (user == null) { showAuth(); return; }
                if (AuthFlowRouter.requiresProfileCompletion(user)) {
                    Intent intent = ProfileCompletionActivity.createIntent(ManagerActivity.this);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                    return;
                }
                if (user.getRole() != UserRole.MANAGER) {
                    showBlocking(StatePanelHelper.Tone.WARNING, R.string.state_badge_permission,
                            R.string.feature_manager_home_title, R.string.state_permission_body,
                            getString(R.string.state_action_open_home), view -> {
                                startActivity(new Intent(ManagerActivity.this, MainActivity.class));
                                finish();
                            });
                    return;
                }
                currentUser = user;
                StatePanelHelper.hide(findViewById(R.id.managerStatePanel));
                navigation.setVisibility(View.VISIBLE);
                findViewById(R.id.buttonManagerSupport).setEnabled(true);
                render();
                loadProfile(user, attempt);
                loadAppointments(user, attempt);
                loadSession(user, attempt);
            }
            @Override public void onError(String message) { if (attempt == generation) showAuth(); }
        });
    }

    private void loadProfile(User user, int attempt) {
        managerRepository.getManagerHomeProfile(user.getId(), new RepositoryCallback<ManagerHomeProfile>() {
            @Override public void onSuccess(ManagerHomeProfile result) {
                if (attempt != generation) return;
                profile = result;
                profileFailed = result == null;
                render();
            }
            @Override public void onError(String message) {
                if (attempt != generation) return;
                profileFailed = true;
                render();
            }
        });
    }

    private void loadAppointments(User user, int attempt) {
        managerRepository.getManagerSchedule(user.getId(), new RepositoryCallback<ManagerSchedule>() {
            @Override public void onSuccess(ManagerSchedule result) {
                if (attempt != generation) return;
                if (result == null) { onError(""); return; }
                schedule = result;
                overview = new ManagerMatchingOverview(result.appointments);
                render();
            }
            @Override public void onError(String message) {
                if (attempt != generation) return;
                appointmentsFailed = true;
                render();
            }
        });
    }

    private void loadSession(User user, int attempt) {
        managerRepository.getManagerDashboard(user.getId(), new RepositoryCallback<ManagerDashboard>() {
            @Override public void onSuccess(ManagerDashboard result) {
                if (attempt != generation) return;
                dashboard = result;
                sessionLoaded = true;
                render();
            }
            @Override public void onError(String message) {
                if (attempt != generation) return;
                sessionLoaded = true;
                sessionFailed = !ManagerRepository.MESSAGE_NO_ACTIVE_SESSION.equals(message);
                render();
            }
        });
    }

    private void bindHistoryShortcut(int id, ManagerMatchingOverview.Filter target) {
        click(id, () -> {
            historyFilter = target;
            openMatchingHistory();
        });
    }

    private void openMatchingHistory() {
        selectedTab = R.id.navManagerMatching;
        showingHistory = true;
        navigation.getMenu().findItem(selectedTab).setChecked(true);
        render();
        ((ScrollView) findViewById(R.id.scrollManagerHome)).scrollTo(0, 0);
    }

    private void showMatchBoard() {
        showingHistory = false;
        render();
    }

    private void render() {
        if (currentUser == null) return;
        boolean home = selectedTab == R.id.navManagerHome;
        if (home) appointmentAlerts.start(this, currentUser);
        else appointmentAlerts.stop();
        boolean direct = managerRepository.supportsDirectMatching();
        boolean board = direct && selectedTab == R.id.navManagerMatching && !showingHistory;
        if (board) matching.show(currentUser.getId());
        else matching.clear();
        boolean history = !board && selectedTab == R.id.navManagerMatching;
        findViewById(R.id.managerHomeGradient).setVisibility(board || history ? View.GONE : View.VISIBLE);
        findViewById(R.id.layoutManagerHomeBrand).setVisibility(history ? View.GONE : View.VISIBLE);
        findViewById(R.id.layoutManagerHomeTopBar).setVisibility(board ? View.GONE : View.VISIBLE);
        findViewById(R.id.scrollManagerHome).setVisibility(board ? View.GONE : View.VISIBLE);
        findViewById(R.id.buttonMatchReturn).setVisibility(direct && showingHistory ? View.VISIBLE : View.GONE);
        findViewById(R.id.managerContentContainer).setVisibility(home ? View.VISIBLE : View.GONE);
        findViewById(R.id.managerAppointmentsPanel).setVisibility(home || board ? View.GONE : View.VISIBLE);
        homeBack.setEnabled(!home);
        binder.bindCounts(overview, appointmentsFailed);
        binder.bindUser(currentUser, profile, profileFailed);
        ManagerHomeScreenModel model = dashboard == null ? null : coordinator.createScreenModel(
                currentUser, profile == null ? new ManagerHomeProfile("", "") : profile, dashboard, managerRepository.isFirebaseBacked());
        binder.bindSession(model, sessionLoaded, sessionFailed);
        if (!home && !board) binder.bindAppointments(overview, appointmentsFailed, selectedTab == R.id.navManagerCalendar, selectedDate, selectedFilter(),
                schedule, managerRepository.supportsAppointmentSelection() || dashboard == null ? null
                        : dashboard.getAppointmentRequest().getId(), this::openGuide, this::openChat, this::openAssignment);
        ((TextView) findViewById(R.id.textManagerScheduleNote)).setText(profile != null ? profile.getAvailabilitySummary()
                : getString(profileFailed ? R.string.final_manager_profile_error : R.string.final_manager_schedule_loading));
        findViewById(R.id.buttonManagerScheduleNote).setEnabled(profile != null);
    }

    private void clearPrivateState() {
        appointmentAlerts.stop();
        matching.clear();
        findViewById(R.id.managerHomeGradient).setVisibility(View.VISIBLE);
        findViewById(R.id.layoutManagerHomeBrand).setVisibility(View.VISIBLE);
        findViewById(R.id.layoutManagerHomeTopBar).setVisibility(View.VISIBLE);
        findViewById(R.id.scrollManagerHome).setVisibility(View.VISIBLE);
        currentUser = null;
        dashboard = null;
        overview = null;
        schedule = null;
        profile = null;
        appointmentsFailed = false;
        sessionLoaded = false;
        sessionFailed = false;
        profileFailed = false;
        ((TextView) findViewById(R.id.textManagerGreeting)).setText("");
        ((TextView) findViewById(R.id.textManagerActiveBody)).setText("");
        ((TextView) findViewById(R.id.textManagerActiveTitle)).setText("");
        ((TextView) findViewById(R.id.textManagerScheduleNote)).setText("");
        binder.bindCounts(null, false);
        binder.bindAppointments(null, false, false, selectedDate, selectedFilter(), null, null, this::openGuide, this::openChat, this::openAssignment);
        findViewById(R.id.managerContentContainer).setVisibility(View.GONE);
        findViewById(R.id.managerAppointmentsPanel).setVisibility(View.GONE);
        navigation.setVisibility(View.GONE);
        findViewById(R.id.buttonManagerSupport).setEnabled(false);
        homeBack.setEnabled(false);
    }

    private void editSchedule() {
        if (profile == null || currentUser == null) return;
        activeDialog = quickNote.show(ManagerQuickNoteType.SCHEDULE, profile.getAvailabilitySummary(),
                (type, value, dialog) -> {
                    if (currentUser == null) return;
                    int attempt = generation;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                    managerRepository.saveManagerAvailabilitySummary(currentUser.getId(), value, new RepositoryCallback<ManagerHomeProfile>() {
                        @Override public void onSuccess(ManagerHomeProfile result) {
                            if (attempt != generation) return;
                            profile = result;
                            render();
                            dialog.dismiss();
                            Toast.makeText(ManagerActivity.this, R.string.manager_action_schedule_saved, Toast.LENGTH_SHORT).show();
                        }
                        @Override public void onError(String message) {
                            if (attempt != generation) return;
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            Toast.makeText(ManagerActivity.this, message, Toast.LENGTH_SHORT).show();
                        }
                    });
                });
    }

    private void openAssignment(String id) {
        if (currentUser != null) startActivity(ManagerAssignmentActivity.createIntent(this, id));
    }

    private void openGuide(String id) {
        if (currentUser != null) startActivity(ManagerGuideActivity.forAppointment(this, id));
    }

    private void openChat(String id) {
        if (currentUser != null) startActivity(CompanionChatActivity.createIntent(this, id));
    }
    private void openProfile() { startActivity(new Intent(this, com.example.bodeul.ui.profile.ManagerMyPageActivity.class)); }
    private void openSupport() { startActivity(ManagerSupportActivity.createIntent(this)); }
    private void openHistory() { startActivity(ManagerHistoryActivity.createIntent(this)); }

    private void click(int id, Runnable action) {
        findViewById(id).setOnClickListener(view -> { if (currentUser != null) action.run(); });
    }

    private void showAuth() {
        clearPrivateState();
        showBlocking(StatePanelHelper.Tone.WARNING, R.string.state_badge_auth, R.string.state_auth_title,
                R.string.state_auth_body, getString(R.string.state_action_open_login), view -> openRoleSelection());
    }

    private void showBlocking(StatePanelHelper.Tone tone, int badge, int title, int body,
                              @Nullable String action, @Nullable View.OnClickListener listener) {
        StatePanelHelper.show(findViewById(R.id.managerStatePanel), tone, getString(badge), getString(title),
                getString(body), action, listener, null, null);
    }

    private void openRoleSelection() {
        Intent intent = new Intent(this, RoleSelectionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private static String dateKey(int year, int month, int day) {
        return String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day);
    }
}
