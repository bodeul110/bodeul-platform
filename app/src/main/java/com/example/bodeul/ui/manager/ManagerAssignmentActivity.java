package com.example.bodeul.ui.manager;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.Toast;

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
import com.example.bodeul.ui.booking.BookingCancelDialog;
import com.example.bodeul.ui.chat.CompanionChatActivity;
import com.example.bodeul.ui.profile.SettingsDetailActivity;
import com.example.bodeul.ui.report.FinalReportActivity;
import com.example.bodeul.util.StatePanelHelper;

public class ManagerAssignmentActivity extends SettingsDetailActivity {
    private static final String REQUEST_ID = "assignment.requestId";
    private static final String FROM_CHAT = "assignment.fromChat";
    private final ManagerMatchPlaces places = new ManagerMatchPlaces(this::searchMatchHospital);
    private final BookingCancelDialog cancellation = new BookingCancelDialog();
    private ManagerMatchOverlays overlays;
    private View actions;
    private boolean releasing;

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
        if (releasing) return;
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
                if (BuildConfig.CARE_DETAILS_PREVIEW && repository.supportsAppointmentSelection() && action.allowsChat()) {
                    loadAssignedDetail(repository, account.getId(), row, action, attempt);
                } else {
                    showAssignment(repository, row, action, attempt);
                }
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

    private void loadAssignedDetail(ManagerRepository repository, String uid, AppointmentRequest row,
                                    Action action, int attempt) {
        // 목록에는 신체정보가 없다. 배정이 유지된 동일 버전의 상세만 표시한다.
        repository.getAssignedInstructions(uid, row.getId(), new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest detail) {
                if (!isCurrent(attempt)) return;
                if (detail == null || !row.getId().equals(detail.getId()) || row.getStatus() != detail.getStatus()
                        || row.getServerVersion() != detail.getServerVersion()
                        || !java.util.Objects.equals(row.getManagerUserId(), detail.getManagerUserId())) {
                    unavailable(R.string.manager_schedule_retry);
                    return;
                }
                showAssignment(repository, detail, action, attempt);
            }

            @Override public void onError(String ignored) {
                if (isCurrent(attempt)) unavailable(R.string.match_unavailable);
            }
        });
    }

    private void showAssignment(ManagerRepository repository, AppointmentRequest row, Action action, int attempt) {
        ready();
        View detail = getLayoutInflater().inflate(R.layout.manager_assignment_detail, content, false);
        content.addView(detail);
        LinearLayout root = findViewById(R.id.settingsDetailRoot);
        LinearLayout bar = (LinearLayout) getLayoutInflater().inflate(R.layout.manager_assignment_actions, root, false);
        actions = bar;
        root.addView(bar);
        String id = row.getId();
        ManagerAssignmentBinder.bind(detail, bar, row, action, places, overlays,
                v -> showInstructions(repository, v, row, attempt),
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
        if (repository.supportsAssignmentRelease()
                && ManagerMatchingOverview.canRelease(row, action, System.currentTimeMillis())) {
            View button = detail.findViewById(R.id.buttonAssignmentRelease);
            button.setVisibility(View.VISIBLE);
            button.setOnClickListener(v -> {
                if (!isCurrent(attempt) || releasing) return;
                cancellation.showManager(this, (reason, memo) -> {
                    if (!isCurrent(attempt) || releasing) return;
                    if (!ManagerMatchingOverview.canRelease(row, action, System.currentTimeMillis())) {
                        reload();
                        return;
                    }
                    release(repository, id, row.getServerVersion(), reason, memo);
                });
            });
        }
    }

    private void release(ManagerRepository repository, String id, long version, String reason, String memo) {
        String uid = user.getId();
        releasing = true;
        clearAssignment();
        findViewById(R.id.settingsDetailProgress).setVisibility(View.VISIBLE);
        repository.releaseAssignment(uid, id, version, reason, memo, new RepositoryCallback<Void>() {
            @Override public void onSuccess(Void unused) { complete(true); }
            @Override public void onError(String ignored) { complete(false); }

            private void complete(boolean success) {
                releasing = false;
                if (user == null || isFinishing() || isDestroyed()) return;
                if (!uid.equals(user.getId())) {
                    reload();
                    return;
                }
                Toast.makeText(ManagerAssignmentActivity.this, success ? R.string.assignment_released
                        : R.string.assignment_release_retry, Toast.LENGTH_LONG).show();
                if (success) finish();
                else reload();
            }
        });
    }

    private void showInstructions(ManagerRepository repository, View button, AppointmentRequest row, int attempt) {
        if (!isCurrent(attempt) || !button.isEnabled() || releasing) return;
        if (!BuildConfig.CARE_DETAILS_PREVIEW) {
            overlays.notes(row);
            return;
        }
        // 질문과 비상 연락처를 열 때마다 현재 배정 권한으로 다시 조회한다.
        button.setEnabled(false);
        View release = findViewById(R.id.buttonAssignmentRelease);
        release.setEnabled(false);
        repository.getAssignedInstructions(user.getId(), row.getId(), new RepositoryCallback<AppointmentRequest>() {
            @Override public void onSuccess(AppointmentRequest detail) {
                if (!isCurrent(attempt)) return;
                if (detail == null || !row.getId().equals(detail.getId()) || row.getStatus() != detail.getStatus()) {
                    reload();
                    return;
                }
                button.setEnabled(true);
                release.setEnabled(true);
                overlays.notes(detail);
            }

            @Override public void onError(String ignored) {
                if (!isCurrent(attempt)) return;
                button.setEnabled(true);
                release.setEnabled(true);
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
        clearAssignment();
    }

    private void clearAssignment() {
        cancellation.dismiss();
        content.removeAllViews();
        places.clear();
        overlays.clear();
        if (actions != null) {
            ((LinearLayout) findViewById(R.id.settingsDetailRoot)).removeView(actions);
            actions = null;
        }
    }
}
