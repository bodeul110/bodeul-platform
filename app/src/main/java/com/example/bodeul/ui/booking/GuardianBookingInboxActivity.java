package com.example.bodeul.ui.booking;

import android.os.Build;
import android.os.Bundle;
import android.content.Intent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.GuardianBookingAccountSession;
import com.example.bodeul.data.GuardianBookingDraftRepository;
import com.example.bodeul.data.coreapi.CoreApiGuardianBookingDraftRepository;
import com.example.bodeul.data.firebase.FirebaseGuardianBookingAccountSession;
import com.example.bodeul.domain.model.BookingHospitalSelection;

import java.time.Clock;
import java.util.Objects;

/** Intent·Bundle에는 원문·참여자·승인 정보를 넣지 않고 재진입마다 서버에서 읽는다. */
public class GuardianBookingInboxActivity extends AppCompatActivity {
    private GuardianBookingAccountSession session;
    private GuardianBookingInboxCoordinator coordinator;
    private GuardianBookingInboxBinder binder;
    private String initialAccount;
    private boolean awaitingPicker;
    private boolean choosingMeeting;
    private ActivityResultLauncher<Intent> meetingPicker;
    private BookingHospitalSelection returnedHospital;
    private ActivityResultLauncher<Intent> hospitalPicker;

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (!isInboxEnabled()) {
            Toast.makeText(this, R.string.guardian_booking_inbox_disabled, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        setContentView(R.layout.activity_guardian_booking_inbox);
        View root = findViewById(R.id.guardianBookingInboxRoot);
        // 자식 뷰의 텍스트와 체크 상태도 Activity의 자동 상태 저장에서 제외한다.
        root.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        findViewById(R.id.buttonGuardianBookingInboxBack).setOnClickListener(view -> finish());
        binder = new GuardianBookingInboxBinder(root, this);
        session = createAccountSession();
        initialAccount = session.currentAccountId();
        meetingPicker = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (!choosingMeeting) return;
            choosingMeeting = false;
            if (coordinator == null || isFinishing() || !Objects.equals(initialAccount, session.currentAccountId())
                    || coordinator.state().phase != GuardianBookingInboxCoordinator.Phase.EDITING) return;
            if (result.getResultCode() == RESULT_OK) {
                var selected = BookingLocationSelectorActivity.parseResult(result.getData());
                if (selected.isComplete()) {
                    android.widget.EditText meeting = findViewById(R.id.guardianFormMeeting);
                    meeting.setText(selected.getMeetingPlace());
                }
            }
        });
        findViewById(R.id.guardianChooseMeeting).setOnClickListener(v -> {
            if (coordinator == null || choosingMeeting) return;
            coordinator.accountChanged();
            var state = coordinator.state();
            if (state.phase != GuardianBookingInboxCoordinator.Phase.EDITING || state.hospital == null) return;
            choosingMeeting = true;
            meetingPicker.launch(BookingLocationSelectorActivity.createIntent(this, state.hospital,
                    new com.example.bodeul.domain.model.BookingMeetingLocationSelection("", "")));
        });
        hospitalPicker = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (!awaitingPicker) return;
            awaitingPicker = false;
            if (result.getResultCode() == RESULT_OK) acceptHospital(BookingHospitalSelectorActivity.parseResult(result.getData()));
        });
        findViewById(R.id.buttonGuardianBookingCompose).setOnClickListener(view -> {
            if (coordinator == null || awaitingPicker) return;
            coordinator.accountChanged();
            var state = coordinator.state();
            if (state.phase != GuardianBookingInboxCoordinator.Phase.LIST || state.identity == null || state.identity.patient) return;
            awaitingPicker = true;
            hospitalPicker.launch(hospitalPickerIntent());
        });
    }

    protected Intent hospitalPickerIntent() {
        return BookingHospitalSelectorActivity.createIntent(this, new BookingHospitalSelection("", ""));
    }

    private void acceptHospital(BookingHospitalSelection choice) {
        if (choice != null && choice.isComplete() && initialAccount != null && initialAccount.equals(session.currentAccountId())) {
            returnedHospital = choice;
            openReturnedHospital();
        }
    }

    private void openReturnedHospital() {
        if (returnedHospital == null || coordinator == null
                || coordinator.state().phase != GuardianBookingInboxCoordinator.Phase.LIST) return;
        BookingHospitalSelection selection = returnedHospital;
        returnedHospital = null;
        coordinator.startCompose(selection);
    }

    @Override protected void onStart() {
        super.onStart();
        if (session == null || isFinishing()) return;
        if (initialAccount == null || !Objects.equals(initialAccount, session.currentAccountId())) {
            closeForAccountChange();
            return;
        }
        if (choosingMeeting && coordinator != null) {
            session.observe(() -> { if (coordinator != null) coordinator.accountChanged(); });
            return;
        }
        coordinator = new GuardianBookingInboxCoordinator(createRepository(), session::currentAccountId,
                Clock.systemUTC(), state -> {
                    binder.render(state);
                    if (state.phase == GuardianBookingInboxCoordinator.Phase.LIST) openReturnedHospital();
                    if (state.phase == GuardianBookingInboxCoordinator.Phase.CLOSED && state.message != 0) {
                        closeForAccountChange();
                    }
                });
        binder.bindActions(coordinator);
        session.observe(() -> { if (coordinator != null) coordinator.accountChanged(); });
        coordinator.refreshList();
    }

    @Override protected void onStop() {
        returnedHospital = null;
        if (session != null) session.stopObserving();
        // 지도에서 복귀할 때만 작성 중인 입력을 메모리에 유지한다. 계정 확인은 onStart에서 다시 한다.
        if (choosingMeeting && !isFinishing() && !isChangingConfigurations()) {
            super.onStop();
            return;
        }
        if (coordinator != null) coordinator.dispose();
        coordinator = null;
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (session != null) session.stopObserving();
        if (coordinator != null) coordinator.dispose();
        super.onDestroy();
    }

    protected boolean isInboxEnabled() { return getResources().getBoolean(R.bool.bodeul_guardian_booking_inbox_enabled); }
    protected GuardianBookingDraftRepository createRepository() { return new CoreApiGuardianBookingDraftRepository(this); }
    protected GuardianBookingAccountSession createAccountSession() { return new FirebaseGuardianBookingAccountSession(this); }

    private void closeForAccountChange() {
        Toast.makeText(this, R.string.guardian_booking_account_changed, Toast.LENGTH_LONG).show();
        finish();
    }
}
