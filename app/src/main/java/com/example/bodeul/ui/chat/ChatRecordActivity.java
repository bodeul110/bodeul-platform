package com.example.bodeul.ui.chat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.manager.GuideDisplayGroups;
import com.example.bodeul.ui.manager.GuideRecordDialog;
import com.example.bodeul.ui.profile.SettingsDetailActivity;

/** 채팅에서 열린 단계는 새로 확인한 본인 동행만 보여 주고 입력·저장 동작은 제공하지 않는다. */
public class ChatRecordActivity extends SettingsDetailActivity {
    private static final String OWNER = "chatRecordOwner", REQUEST = "chatRecordBooking", GROUP = "chatRecordStep";
    private Runnable detach;
    private PlaceContent displayedPlace;
    private ChatEvidenceContent displayedEvidence;

    // 같은 예약의 주기적인 재조회가 진행 중인 지도 요청을 취소하지 않도록 표시 데이터만 비교한다.
    private record PlaceContent(String name, String place, String time, String hospital, String department,
                                double lat, double lon, String sex, int age, int height, int weight, String condition) {
        static PlaceContent from(AppointmentRequest request, CompanionSession session) {
            var details = request.getCareDetails();
            return new PlaceContent(request.getPatientName(), request.getMeetingPlace(), request.getAppointmentAt(),
                    request.getHospitalName(), request.getDepartmentName(), request.getHospitalLatitude(),
                    request.getHospitalLongitude(), details == null ? "" : details.sex(), details == null ? 0 : details.age(),
                    details == null ? 0 : details.heightCm(), details == null ? 0 : details.weightKg(),
                    session.getStepNotes().getFinalCondition());
        }
        @Override public String toString() { return "PlaceContent[비공개]"; }
    }
    private int group;

    static Intent intent(Context context, CompanionChatScreenModel screen, int group) {
        return new Intent(context, ChatRecordActivity.class).putExtra(OWNER, screen.getOwnerKey())
                .putExtra(REQUEST, screen.getRequestId()).putExtra(GROUP, group);
    }

    @Override protected void onCreate(@Nullable Bundle state) {
        group = getIntent().getIntExtra(GROUP, 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onCreate(state);
        if (group < 1 || group > 9) { finish(); return; }
        TextView title = findViewById(R.id.settingsDetailTitle);
        title.setTextSize(14);
        title.setTextColor(ContextCompat.getColor(this, R.color.final_text_accent_accessible));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, DetailViews.dp(this, 40), 0);
    }

    @Override protected int titleResource() {
        return group >= 1 && group <= 9 ? GuideDisplayGroups.title(group) : R.string.batch_progress;
    }

    @Override protected void onPrivateStateCleared() {
        displayedPlace = null;
        displayedEvidence = null;
        Runnable unsubscribe = detach;
        detach = null;
        if (unsubscribe != null) unsubscribe.run();
    }

    protected BookingRepository bookings() { return ServiceLocator.provideBookingRepository(this); }
    protected ManagerRepository managers() { return ServiceLocator.provideManagerRepository(this); }

    @Override protected void showUser(User current, int attempt) {
        String id = getIntent().getStringExtra(REQUEST);
        if (id == null || id.trim().isEmpty()) { unavailable(); return; }
        if (current.getRole() == UserRole.MANAGER) {
            managers().forAppointment(id).getManagerDashboard(current.getId(), new RepositoryCallback<>() {
                @Override public void onSuccess(ManagerDashboard item) {
                    if (!isCurrent(attempt)) return;
                    if (ChatRoomDirectory.manager(item).isEmpty()) { unavailable(); return; }
                    if (!display(id, item.getAppointmentRequest(), item.getSession(), item.getHospitalGuide())) unavailable();
                }
                @Override public void onError(String ignored) { if (isCurrent(attempt)) unavailable(); }
            });
            return;
        }
        if (current.getRole() != UserRole.PATIENT && current.getRole() != UserRole.GUARDIAN) {
            unavailable();
            return;
        }
        boolean[] closed = {false};
        Runnable subscription = bookings().observeAppointmentRequestDetail(current, id, new RepositoryCallback<>() {
            @Override public void onSuccess(AppointmentRequestDetail item) {
                if (!isCurrent(attempt) || closed[0]) return;
                if (item == null || !display(id, item.getAppointmentRequest(), item.getSession(),
                        item.getHospitalGuide())) onError("");
            }
            @Override public void onError(String ignored) {
                if (!isCurrent(attempt) || closed[0]) return;
                closed[0] = true;
                onPrivateStateCleared();
                unavailable();
            }
        });
        if (!closed[0] && isCurrent(attempt)) detach = subscription;
        else if (subscription != null) subscription.run();
    }

    private boolean display(String id, AppointmentRequest request, CompanionSession session, HospitalGuide guide) {
        if (user == null || request == null || session == null || !id.equals(request.getId())
                || !(user.getId() + ":" + id + ":" + session.getId()).equals(getIntent().getStringExtra(OWNER))
                || !ChatMilestones.finished(request, session, guide).contains(group)) return false;
        if (group == 1 || group == 2 || group == 9) {
            PlaceContent current = PlaceContent.from(request, session);
            if (current.equals(displayedPlace)) return true;
            displayedPlace = current;
        } else if (group == 7 || group == 8) {
            ChatEvidenceContent current = ChatEvidenceContent.from(group, request, session);
            if (current.equals(displayedEvidence)) return true;
            displayedEvidence = current;
        }
        ready();
        content.removeAllViews();
        DetailViews.space(content, 16);
        GuideRecordDialog.bindReadOnly(content, group, request, session, user.getRole());
        return true;
    }

    private void unavailable() {
        ready();
        content.removeAllViews();
        DetailViews.text(content, getText(R.string.chat_milestone_unavailable), R.style.FinalProfileBody);
        DetailViews.action(content, R.string.final_profile_retry, this::reload);
    }
}
