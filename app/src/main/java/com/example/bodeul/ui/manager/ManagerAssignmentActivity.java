package com.example.bodeul.ui.manager;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.ManagerSchedule.Action;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.chat.CompanionChatActivity;
import com.example.bodeul.ui.profile.SettingsDetailActivity;
import com.example.bodeul.ui.report.FinalReportActivity;
import com.example.bodeul.util.StatePanelHelper;

public class ManagerAssignmentActivity extends SettingsDetailActivity {
    private static final String REQUEST_ID = "assignment.requestId";
    private static final String FROM_CHAT = "assignment.fromChat";
    private final ManagerMatchPlaces places = new ManagerMatchPlaces(this::searchMatchHospital);
    private ManagerMatchOverlays overlays;
    private View actions;

    public static Intent createIntent(Context context, String requestId) {
        return new Intent(context, ManagerAssignmentActivity.class).putExtra(REQUEST_ID, requestId);
    }

    public static Intent fromChat(Context context, String requestId) {
        return createIntent(context, requestId).putExtra(FROM_CHAT, true);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        overlays = new ManagerMatchOverlays(this, places);
    }

    @Override protected int titleResource() { return R.string.match_detail; }

    protected ManagerRepository provideManagerRepository() { return ServiceLocator.provideManagerRepository(this); }

    protected void searchMatchHospital(String hospital, KakaoLocalPlaceSearchClient.KeywordCallback callback) {
        new KakaoLocalPlaceSearchClient(this).searchHospitalWithAddress(hospital, callback);
    }

    @Override protected void showUser(User account, int attempt) {
        String id = getIntent().getStringExtra(REQUEST_ID);
        if (account.getRole() != UserRole.MANAGER || id == null || id.trim().isEmpty()) {
            unavailable(R.string.assignment_missing);
            return;
        }
        ManagerRepository repository = provideManagerRepository();
        repository.getManagerSchedule(account.getId(), new RepositoryCallback<ManagerSchedule>() {
            @Override public void onSuccess(ManagerSchedule schedule) {
                if (!isCurrent(attempt)) return;
                if (schedule == null || schedule.actionsUnavailable) {
                    unavailable(R.string.manager_schedule_retry);
                    return;
                }
                AppointmentRequest row = selected(schedule, id, repository);
                if (row == null) {
                    unavailable(R.string.assignment_missing);
                    return;
                }
                Action action = schedule.actionFor(row.getId());
                if (action == Action.NONE && row.getStatus() != AppointmentStatus.CANCELED
                        && row.getStatus() != AppointmentStatus.COMPLETED) {
                    unavailable(R.string.manager_schedule_retry);
                    return;
                }
                showAssignment(row, action, attempt);
            }

            @Override public void onError(String ignored) {
                if (isCurrent(attempt)) unavailable(R.string.match_unavailable);
            }
        });
    }

    // 현재 계정에 인가된 예약 목록만 사용한다. 서버의 담당자 ID와 인증 UID는 서로 다른 키다.
    private static AppointmentRequest selected(ManagerSchedule schedule, String id, ManagerRepository repository) {
        AppointmentRequest selected = null;
        for (AppointmentRequest row : schedule.appointments) {
            if (row == null || (!id.equals(row.getId()) && !repository.isKnownAppointmentAlias(id, row.getId()))) continue;
            if (selected != null || row.getStatus() == null || row.getStatus() == AppointmentStatus.REQUESTED) return null;
            selected = row;
        }
        return selected;
    }

    private void showAssignment(AppointmentRequest row, Action action, int attempt) {
        ready();
        View detail = getLayoutInflater().inflate(R.layout.manager_assignment_detail, content, false);
        content.addView(detail);
        LinearLayout root = findViewById(R.id.settingsDetailRoot);
        LinearLayout bar = (LinearLayout) getLayoutInflater().inflate(R.layout.manager_assignment_actions, root, false);
        actions = bar;
        root.addView(bar);
        String id = row.getId();
        ManagerAssignmentBinder.bind(detail, bar, row, action, places, overlays,
                v -> showInstructions(v, row, attempt),
                v -> {
                    if (!isCurrent(attempt)) return;
                    // 같은 방을 다시 쌓지 않고 작성하던 메시지와 첨부로 돌아간다.
                    if (getIntent().getBooleanExtra(FROM_CHAT, false)) finish();
                    else startActivity(CompanionChatActivity.createIntent(this, id));
                },
                v -> {
                    if (!isCurrent(attempt)) return;
                    startActivity(action == Action.NONE ? FinalReportActivity.createIntent(this, id)
                            : ManagerGuideActivity.forAppointment(this, id));
                });
    }

    private void showInstructions(View button, AppointmentRequest row, int attempt) {
        if (!isCurrent(attempt) || !button.isEnabled()) return;
        if (!BuildConfig.CARE_DETAILS_PREVIEW) {
            overlays.notes(row);
            return;
        }
        // 목록에는 질문과 비상 연락처가 없다. 열 때마다 현재 배정 권한으로 상세를 다시 조회한다.
        button.setEnabled(false);
        provideManagerRepository().getAssignedInstructions(user.getId(), row.getId(), new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest detail) {
                if (!isCurrent(attempt)) return;
                if (detail == null || !row.getId().equals(detail.getId()) || row.getStatus() != detail.getStatus()) {
                    reload();
                    return;
                }
                button.setEnabled(true);
                overlays.notes(detail);
            }

            @Override public void onError(String ignored) {
                if (!isCurrent(attempt)) return;
                button.setEnabled(true);
                message(R.string.match_message, R.string.instructions_unavailable);
            }
        });
    }

    private void unavailable(int reason) {
        ready();
        StatePanelHelper.show(findViewById(R.id.settingsDetailState), StatePanelHelper.Tone.WARNING,
                getString(R.string.state_badge_error), getString(R.string.match_detail), getString(reason),
                getString(R.string.state_action_retry), v -> reload(), null, null);
    }

    @Override protected void onPrivateStateCleared() {
        places.clear();
        overlays.clear();
        if (actions != null) {
            ((LinearLayout) findViewById(R.id.settingsDetailRoot)).removeView(actions);
            actions = null;
        }
    }
}
