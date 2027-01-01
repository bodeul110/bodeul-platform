package com.example.bodeul.ui.profile;

import android.widget.Toast;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.MemberChoicesRepository;
import com.example.bodeul.domain.model.MemberChoices;
import com.example.bodeul.domain.model.MemberChoices.Field;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 같은 계정에서만 유효하다. 실패한 변경은 재전송하지 않고 최신 선택부터 다시 읽는다. */
final class MemberChoicesFlow {
    interface View { void render(MemberChoices choices, int status); }
    private final SettingsDetailActivity host;
    private final int generation;
    private final String uid;
    private final View view;
    private final MemberChoicesRepository api;
    private MemberChoices state;
    private boolean busy;

    MemberChoicesFlow(SettingsDetailActivity host, int generation, String uid, MemberChoicesRepository api, View view) {
        this.host = host;
        this.generation = generation;
        this.uid = uid;
        this.view = view;
        this.api = api;
    }

    private boolean current() {
        return host.isCurrent(generation) && host.user != null && uid.equals(host.user.getId());
    }

    void load() {
        if (!current() || busy) return;
        busy = true;
        state = null;
        view.render(null, R.string.preview_choice_loading);
        api.load(uid, callback(false));
    }

    private RepositoryCallback<MemberChoices> callback(boolean writing) {
        return new RepositoryCallback<>() {
            @Override public void onSuccess(MemberChoices result) {
                if (!current()) return;
                busy = false;
                state = result;
                view.render(result, 0);
            }
            @Override public void onError(String message) {
                if (!current()) return;
                busy = false;
                if (writing) {
                    Toast.makeText(host, R.string.preview_choice_failed, Toast.LENGTH_LONG).show();
                    load();
                } else view.render(null, R.string.preview_choice_retry);
            }
        };
    }

    void toggle(Field field) {
        if (!current() || busy) return;
        if (state == null) { load(); return; }
        if (!state.canChange(field)) {
            host.message(R.string.preview_withdraw_request, R.string.preview_choice_pending);
            return;
        }
        if (field == Field.WITHDRAWAL) {
            if (state.withdrawalRequested()) {
                confirm(field, R.string.preview_withdraw_cancel, host.getString(R.string.preview_withdraw_cancel_confirm),
                        R.string.preview_withdraw_cancel);
            } else inspect();
            return;
        }
        int title = field == Field.COLLECTION ? R.string.signup_collection : R.string.signup_promotions;
        int detail = field == Field.COLLECTION ? R.string.preview_collection_body : R.string.preview_promotions_body;
        confirm(field, title, host.getString(R.string.preview_term_detail, host.getString(detail)),
                state.enabled(field) ? R.string.preview_choice_deny : R.string.preview_choice_allow);
    }

    private void inspect() {
        busy = true;
        view.render(state, R.string.preview_choice_loading);
        api.inspect(uid, new RepositoryCallback<>() {
            @Override public void onSuccess(MemberChoicesRepository.Impact result) {
                if (!current()) return;
                busy = false;
                view.render(state, 0);
                String body = host.getString(R.string.preview_withdraw_body);
                if (result.ongoing()) body += "\n\n" + host.getString(R.string.preview_withdraw_ongoing);
                if (result.incomplete()) body += "\n\n" + host.getString(R.string.preview_withdraw_partial);
                confirm(Field.WITHDRAWAL, R.string.preview_withdraw_request, body, R.string.preview_withdraw_request);
            }
            @Override public void onError(String message) {
                if (!current()) return;
                busy = false;
                view.render(state, 0);
                host.message(R.string.preview_withdraw_request, R.string.preview_withdraw_error);
            }
        });
    }

    private void confirm(Field field, int title, String body, int action) {
        MemberChoices before = state;
        host.dismissDialog();
        host.dialog = new MaterialAlertDialogBuilder(host).setTitle(title).setMessage(body)
                .setNegativeButton(R.string.final_settings_cancel, null)
                .setPositiveButton(action, (dialog, which) -> {
                    if (!current() || busy || state != before) return;
                    busy = true;
                    view.render(state, R.string.preview_choice_saving);
                    api.change(uid, before, field, callback(true));
                }).show();
    }
}
