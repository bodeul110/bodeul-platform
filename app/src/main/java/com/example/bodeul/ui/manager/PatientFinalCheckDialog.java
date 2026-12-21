package com.example.bodeul.ui.manager;

import android.app.Dialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.PatientFinalCheck;

/** 최종 확인을 저장한 뒤에만 가이드로 돌아간다. 종료 처리는 기존 세션과 같은 서버 경계에서 수행한다. */
public class PatientFinalCheckDialog extends DialogFragment {
    static final String TAG = "patient-final-check";
    private static final String[] CODES = {"GOOD", "NORMAL", "TIRED"};
    private static final int[] IDS = {R.id.finalCheckGood, R.id.finalCheckNormal, R.id.finalCheckTired};
    private ManagerGuideViewModel vm;
    private String manager, session, condition = "";
    private PatientFinalCheck baseline;
    private View root;
    private EditText note;
    private TextView end, count, status;
    private CheckBox belongings, notify;
    private boolean busy, failedLoad, failedWrite;
    private int loadGeneration;

    public PatientFinalCheckDialog() { super(R.layout.manager_patient_final_check); }

    static PatientFinalCheckDialog open(String manager, String session) {
        Bundle args = new Bundle();
        args.putString("manager", manager);
        args.putString("session", session);
        PatientFinalCheckDialog dialog = new PatientFinalCheckDialog();
        dialog.setArguments(args);
        return dialog;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setStyle(STYLE_NO_TITLE, R.style.Theme_Bodeul_FinalAuth);
        setCancelable(false);
        manager = requireArguments().getString("manager", "");
        session = requireArguments().getString("session", "");
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        ComponentDialog dialog = new ComponentDialog(requireContext(), getTheme());
        dialog.getOnBackPressedDispatcher().addCallback(new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { leave(); }
        });
        return dialog;
    }

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        super.onViewCreated(view, state);
        root = view;
        root.setVisibility(View.INVISIBLE);
        baseline = null;
        busy = false;
        failedLoad = false;
        note = view.findViewById(R.id.finalCheckNote);
        count = view.findViewById(R.id.finalCheckCount);
        status = view.findViewById(R.id.finalCheckStatus);
        end = view.findViewById(R.id.finalCheckEnd);
        belongings = view.findViewById(R.id.finalCheckBelongings);
        notify = view.findViewById(R.id.finalCheckNotify);
        // 원문이 뷰 상태 번들/디스크에 남지 않게 하고 미저장 회전 상태만 메모리에 둔다.
        ((ViewGroup) root).setSaveFromParentEnabled(false);
        note.setFilters(new InputFilter[]{(src, start, finish, dest, dstart, dend) -> {
            int room = 500 - Character.codePointCount(dest, 0, dstart) - Character.codePointCount(dest, dend, dest.length());
            if (Character.codePointCount(src, start, finish) <= room) return null;
            if (room <= 0) return "";
            return src.subSequence(start, Character.offsetByCodePoints(src, start, room));
        }});
        note.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int n, int after) {}
            public void afterTextChanged(Editable e) {}
            public void onTextChanged(CharSequence s, int start, int before, int n) { refresh(); }
        });
        for (int i = 0; i < IDS.length; i++) {
            final String code = CODES[i];
            view.findViewById(IDS[i]).setOnClickListener(v -> { condition = code; refresh(); });
        }
        belongings.setOnCheckedChangeListener((v, checked) -> refresh());
        notify.setOnCheckedChangeListener((v, checked) -> refresh());
        view.findViewById(R.id.finalCheckBelongingsRow).setOnClickListener(v -> belongings.performClick());
        view.findViewById(R.id.finalCheckNotifyRow).setOnClickListener(v -> notify.performClick());
        view.findViewById(R.id.finalCheckBack).setOnClickListener(v -> leave());
        end.setOnClickListener(v -> run(failedLoad ? PatientFinalCheck.Action.LOAD : PatientFinalCheck.Action.COMPLETE));
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        refresh();
    }

    @Override public void onStart() {
        super.onStart();
        Dialog dialog = requireDialog();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
        }
    }

    @Override public void onResume() {
        super.onResume();
        // 가이드의 onStart에서 재인증을 시작한 후에만 복원된 창이 배정 정보를 읽는다.
        vm = new ViewModelProvider(requireActivity()).get(ManagerGuideViewModel.class);
        vm.getUiState().observe(getViewLifecycleOwner(), ui -> {
            if (ui.dashboard == null && ui.statePanelType == ManagerGuideViewModel.StatePanelType.NONE
                    && !ui.requireProfileCompletion) {
                root.setVisibility(View.INVISIBLE);
                return;
            }
            if (!vm.isFinalCheckOwner(manager, session) || ui.dashboard == null
                    || !"CARE_COMPLETION".equals(ui.dashboard.getSession().getCurrentStepCode())) {
                if (isAdded()) dismissAllowingStateLoss();
            } else {
                if (root.getVisibility() != View.VISIBLE) {
                    root.setVisibility(View.VISIBLE);
                    root.requestFocus();
                }
                if (baseline == null && !busy && !failedLoad) run(PatientFinalCheck.Action.LOAD);
            }
        });
    }

    @Override public void onPause() {
        vm.getUiState().removeObservers(getViewLifecycleOwner());
        super.onPause();
    }

    @Override public void onStop() {
        root.setVisibility(View.INVISIBLE);
        // 중단 전 조회의 늦은 응답만 버린다. 저장과 종료는 재전송하지 않는다.
        if (busy && baseline == null) {
            loadGeneration++;
            busy = false;
        }
        super.onStop();
    }

    private void leave() {
        if (busy || vm == null || root == null) return;
        if (baseline == null || !changed()) {
            vm.forgetFinalInput(manager, session);
            dismiss();
        } else if (failedWrite) {
            new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                    .setMessage(R.string.final_check_unsaved)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.final_check_discard, (d, w) -> {
                        vm.forgetFinalInput(manager, session);
                        baseline = null;
                        dismiss();
                        vm.loadDashboard();
                    }).show();
        } else run(PatientFinalCheck.Action.SAVE);
    }

    private PatientFinalCheck input() {
        return new PatientFinalCheck(baseline.revision, condition, belongings.isChecked(),
                baseline.notificationAvailable && notify.isChecked(), note.getText().toString(), baseline.notificationAvailable);
    }

    private boolean changed() {
        PatientFinalCheck form = input();
        return !form.condition.equals(baseline.condition) || form.belongings != baseline.belongings
                || form.notifyGuardian != baseline.notifyGuardian || !form.guardianNote.equals(baseline.guardianNote);
    }

    private void run(PatientFinalCheck.Action action) {
        if (busy || (action != PatientFinalCheck.Action.LOAD && baseline == null)) return;
        failedWrite = false;
        final View requestView = root;
        final int generation = loadGeneration;
        PatientFinalCheck value = action == PatientFinalCheck.Action.LOAD ? null : input();
        busy = true;
        failedLoad = false;
        message(action == PatientFinalCheck.Action.LOAD ? getString(R.string.final_check_loading) : "");
        refresh();
        vm.finalCheck(manager, session, action, value, new RepositoryCallback<PatientFinalCheck>() {
            @Override public void onSuccess(PatientFinalCheck result) {
                if (!isAdded() || root != requestView || generation != loadGeneration) return;
                busy = false;
                if (action != PatientFinalCheck.Action.LOAD) {
                    vm.forgetFinalInput(manager, session);
                    baseline = null;
                    dismissAllowingStateLoss();
                    return;
                }
                baseline = result;
                PatientFinalCheck draft = vm.finalInput(manager, session, result.revision);
                PatientFinalCheck shown = draft == null ? result : draft;
                condition = shown.condition;
                belongings.setChecked(shown.belongings);
                notify.setChecked(result.notificationAvailable && shown.notifyGuardian);
                note.setText(shown.guardianNote);
                ((TextView)root.findViewById(R.id.finalCheckNotifyHelper)).setText(result.notificationAvailable
                        ? R.string.final_check_notify_helper : R.string.final_check_notify_unavailable);
                message("");
                refresh();
            }
            @Override public void onError(String error) {
                if (!isAdded() || root != requestView || generation != loadGeneration) return;
                busy = false;
                failedLoad = action == PatientFinalCheck.Action.LOAD;
                failedWrite = !failedLoad;
                message(error);
                refresh();
            }
        });
    }

    private void message(String text) {
        status.setText(text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void refresh() {
        if (root == null) return;
        boolean editable = baseline != null && !busy;
        for (int i = 0; i < IDS.length; i++) {
            FrameLayout tile = root.findViewById(IDS[i]);
            boolean selected = CODES[i].equals(condition);
            tile.setEnabled(editable);
            tile.setSelected(selected);
            tile.getChildAt(1).setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            ((TextView)tile.getChildAt(0)).setTextColor(ContextCompat.getColor(tile.getContext(),
                    selected ? R.color.final_text_accent_accessible : R.color.final_text_primary));
        }
        note.setEnabled(editable);
        belongings.setEnabled(editable);
        notify.setEnabled(editable && baseline.notificationAvailable);
        root.findViewById(R.id.finalCheckBelongingsRow).setEnabled(editable);
        root.findViewById(R.id.finalCheckNotifyRow).setEnabled(notify.isEnabled());
        root.findViewById(R.id.finalCheckNotifyRow).setAlpha(baseline != null && !baseline.notificationAvailable ? .7f : 1f);
        int length = Character.codePointCount(note.getText(), 0, note.length());
        count.setText(getString(R.string.final_check_count, length));
        end.setText(failedLoad ? R.string.final_check_retry : R.string.final_check_end);
        end.setEnabled(!busy && (failedLoad || editable && input().ready()));
    }

    @Override public void onDestroyView() {
        if (baseline != null && vm != null && vm.isFinalCheckOwner(manager, session) && changed()) {
            vm.rememberFinalInput(manager, session, input());
        }
        root = null;
        super.onDestroyView();
    }
}
