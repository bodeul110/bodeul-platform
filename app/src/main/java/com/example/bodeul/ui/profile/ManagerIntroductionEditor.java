package com.example.bodeul.ui.profile;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.ManagerSignupDrafts;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.ui.common.DetailViews;

/** 화면에 다시 진입할 때마다 본인 정보와 현재 버전을 새로 조회한다. */
final class ManagerIntroductionEditor {
    private final ProfileInfoActivity page;
    private final ManagerRepository repository;
    private final String uid;
    private final int attempt;
    private final ManagerIntroductionViewModel draft;

    ManagerIntroductionEditor(ProfileInfoActivity page, ManagerRepository repository, String uid, int attempt,
                              ManagerIntroductionViewModel draft) {
        this.page = page;
        this.repository = repository;
        this.uid = uid;
        this.attempt = attempt;
        this.draft = draft;
    }

    void load() {
        repository.getOwnProfile(uid, new RepositoryCallback<ManagerPublicProfile>() {
            @Override public void onSuccess(ManagerPublicProfile profile) {
                if (!page.isCurrent(attempt)) return;
                if (profile == null) {
                    onError(null);
                    return;
                }
                page.ready();
                bind(profile);
            }

            @Override public void onError(String message) {
                if (!page.isCurrent(attempt)) return;
                if (!ManagerRepository.MESSAGE_PROFILE_CONNECTION_LOST.equals(message)) draft.clear();
                page.ready();
                DetailViews.text(page.content, page.getString(R.string.public_manager_error), R.style.FinalProfileBody);
                DetailViews.action(page.content, R.string.state_action_retry, page::reload);
            }
        });
    }

    private void bind(ManagerPublicProfile profile) {
        page.getLayoutInflater().inflate(R.layout.content_manager_intro, page.content, true);
        TextView name = page.content.findViewById(R.id.managerIntroName);
        name.setText(profile.name().isEmpty() ? page.getString(R.string.final_profile_unknown) : profile.name());
        page.bindNameVerification(name);
        EditText input = page.content.findViewById(R.id.managerIntroInput);
        TextView counter = page.content.findViewById(R.id.managerIntroCounter);
        TextView save = page.content.findViewById(R.id.managerIntroSave);
        View reload = page.content.findViewById(R.id.managerIntroReload);
        View photo = page.content.findViewById(R.id.managerIntroPortrait);
        View editPhoto = page.content.findViewById(R.id.managerIntroEditPortrait);
        View signupPhoto = page.content.findViewById(R.id.managerIntroSignupPortrait);
        if (ManagerSignupDrafts.available(page, uid, ManagerSignupDrafts.Kind.PORTRAIT)) {
            signupPhoto.setVisibility(View.VISIBLE);
            signupPhoto.setOnClickListener(v -> {
                if (page.isCurrent(attempt)) page.chooseSignupPortrait(attempt, uid);
            });
        }
        if (com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW) {
            editPhoto.setVisibility(View.VISIBLE);
            View.OnClickListener select = v -> {
                if (page.isCurrent(attempt)) page.choosePublicPortrait(attempt);
            };
            editPhoto.setOnClickListener(select);
            photo.setOnClickListener(select);
        }
        TextView error = page.content.findViewById(R.id.managerIntroError);
        reload.setOnClickListener(view -> {
            if (!page.isCurrent(attempt) || draft.status().getValue() == ManagerIntroductionViewModel.Status.SAVING) return;
            draft.clear();
            page.reload();
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                if (!page.isCurrent(attempt)) return;
                draft.edit(text.toString());
                // 서버와 동일하게 이모지의 UTF-16 쌍을 한 글자로 센다.
                int length = Character.codePointCount(text, 0, text.length());
                int limit = ManagerPublicProfile.MAX_INTRODUCTION_LENGTH;
                counter.setText(page.getString(R.string.public_manager_count_format, length, limit));
                counter.setTextColor(page.getColor(length > limit ? R.color.final_text_error : R.color.final_text_secondary));
                save.setEnabled(canSubmit(text, profile));
            }
        });
        input.setText(draft.bind(uid, profile));
        input.setSelection(input.length());
        ViewCompat.setOnApplyWindowInsetsListener(page.content, (view, insets) -> {
            int ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            int navigation = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            view.setPadding(0, 0, 0, Math.max(ime - navigation, 0));
            return insets;
        });
        ViewCompat.requestApplyInsets(page.content);
        save.setOnClickListener(v -> {
            if (page.isCurrent(attempt) && save.isEnabled()) draft.submit(repository, page.getApplication());
        });
        draft.status().observe(page, status -> {
            if (!page.isCurrent(attempt)) return;
            if (status == ManagerIntroductionViewModel.Status.SAVED) {
                Toast.makeText(page, R.string.public_manager_saved, Toast.LENGTH_SHORT).show();
                page.finish();
                return;
            }
            if (status == ManagerIntroductionViewModel.Status.DENIED) {
                page.showError();
                return;
            }
            boolean saving = status == ManagerIntroductionViewModel.Status.SAVING;
            boolean stale = status == ManagerIntroductionViewModel.Status.STALE;
            boolean busy = saving || stale || status == ManagerIntroductionViewModel.Status.READING;
            photo.setEnabled(!busy);
            editPhoto.setEnabled(!busy);
            signupPhoto.setEnabled(!busy);
            com.example.bodeul.data.ManagerPortrait.bind(page.content.findViewById(R.id.managerIntroPortrait), draft.photo(), 18);
            if (draft.photoError) {
                draft.photoError = false;
                Toast.makeText(page, R.string.portrait_failure, Toast.LENGTH_SHORT).show();
            }
            boolean failed = stale || status == ManagerIntroductionViewModel.Status.FAILED;
            input.setEnabled(!saving);
            save.setEnabled(canSubmit(input.getText(), profile));
            save.setText(saving ? R.string.instructions_saving : R.string.batch_edit_action);
            error.setText(stale ? R.string.public_manager_stale : R.string.public_manager_save_error);
            error.setVisibility(failed ? View.VISIBLE : View.GONE);
            reload.setVisibility(failed ? View.VISIBLE : View.GONE);
        });
    }

    private boolean canSubmit(Editable text, ManagerPublicProfile profile) {
        var state = draft.status().getValue();
        return (state == ManagerIntroductionViewModel.Status.READY || state == ManagerIntroductionViewModel.Status.FAILED)
                && Character.codePointCount(text, 0, text.length()) <= ManagerPublicProfile.MAX_INTRODUCTION_LENGTH
                && (draft.photoChanged() || !text.toString().trim().equals(profile.introduction()));
    }
}
