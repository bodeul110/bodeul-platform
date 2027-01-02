package com.example.bodeul.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.activity.result.ActivityResultLauncher;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.CoreApiAndroidRelease;
import com.example.bodeul.ui.health.HealthInfoActivity;
import com.example.bodeul.ui.manager.ManagerSupportActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;

/** 앱 정보·안내 화면. 원문이나 사용자 변경을 제공할 수 없는 경우 그 상태를 명시한다. */
public class ProfileInfoActivity extends SettingsDetailActivity {
    public enum Page {
        GUIDEBOOK(R.string.final_home_book), VERSION(R.string.batch_version), NOTICE(R.string.final_profile_notice),
        REPORTS(R.string.final_profile_report),
        TERMS(R.string.final_profile_terms), EDIT(R.string.batch_edit);
        final int title;
        Page(int title) { this.title = title; }
    }
    private static final String PAGE = "profile_info_page", TAB = "filter_index";
    private static final String MANAGER_ACCOUNT = "manager_profile_account";
    private static final int[] TERMS = {R.string.batch_policy_privacy, R.string.batch_policy_terms};
    private Page page;
    private ProfileActionRouter accountActions;
    private ProfileReadingPage<?> reading;
    private ManagerIntroductionViewModel introduction;
    private PortraitDraft portrait;
    private android.app.Dialog nameVerification;
    private final ActivityResultLauncher<String> album =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (introduction != null) introduction.picked(getApplicationContext().getContentResolver(), uri);
                else if (portrait != null) portrait.picked(uri);
            });
    @Override protected void onPrivateStateCleared() {
        if (nameVerification != null) nameVerification.dismiss();
        nameVerification = null;
        if (accountActions != null) accountActions.dismiss();
        if (introduction != null) introduction.status().removeObservers(this);
        if (portrait != null) portrait.changes.removeObservers(this);
    }
    @Override protected void onAccessRejected() {
        if (introduction != null) introduction.clear();
        if (portrait != null) portrait.clear();
    }
    private int tab;
    public static Intent createIntent(Context c, Page page) {
        return new Intent(c, ProfileInfoActivity.class).putExtra(PAGE, page.name());
    }
    static Intent createManagerEditIntent(Context context, String uid) {
        return createIntent(context, Page.EDIT).putExtra(MANAGER_ACCOUNT, uid);
    }
    protected ManagerRepository provideManagerRepository() { return ServiceLocator.provideManagerRepository(this); }
    @Override protected void onCreate(@Nullable Bundle state) {
        for (Page candidate : Page.values()) if (candidate.name().equals(getIntent().getStringExtra(PAGE))) page = candidate;
        super.onCreate(state);
        if (page == null) { finish(); return; }
        tab = state == null ? 0 : state.getInt(TAB);
        if (page == Page.GUIDEBOOK) reading = new GuidebookPage(this, state);
        if (page == Page.NOTICE) reading = new NoticePage(this, state);
        if (page == Page.EDIT && getIntent().hasExtra(MANAGER_ACCOUNT)) {
            introduction = new ViewModelProvider(this).get(ManagerIntroductionViewModel.class);
        } else if (page == Page.EDIT && BuildConfig.INTEGRATED_PREVIEW) {
            portrait = new ViewModelProvider(this).get(PortraitDraft.class);
        }
    }
    @Override protected int titleResource() { return page == null ? R.string.final_profile_settings : page.title; }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(TAB, tab);
        if (reading != null) reading.save(out);
    }
    @Override protected void onStop() {
        if (reading != null) reading.pause();
        super.onStop();
    }
    @Override protected void showUser(User current, int attempt) {
        if (page == null) return;
        if (page == Page.REPORTS) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            new ManagerReportsPage(this, attempt).load(provideManagerRepository());
            return;
        }
        if (introduction != null) {
            if (current.getRole() != UserRole.MANAGER || !current.getId().equals(getIntent().getStringExtra(MANAGER_ACCOUNT))) {
                showError();
                return;
            }
            ManagerRepository repository = provideManagerRepository();
            if (repository == null || !repository.isManagerProfileEnabled()) { showError(); return; }
            new ManagerIntroductionEditor(this, repository, current.getId(), attempt, introduction).load();
            return;
        }
        ready();
        if (reading != null) {
            reading.show(current.getRole());
            return;
        }
        if (page == Page.EDIT) {
            showProfile(current);
            return;
        }
        if (page == Page.VERSION) {
            showVersion(current, attempt);
            return;
        }
        int[] options = TERMS;
        if (tab < 0 || tab >= options.length) tab = 0;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        DetailViews.filters(content, options, tab, index -> { tab = index; renderPage(body, options, current); });
        DetailViews.space(content, 20);
        content.addView(body, -1, -2);
        renderPage(body, options, current);
    }
    protected void checkVersion(String uid, RepositoryCallback<CoreApiAndroidRelease.Release> callback) {
        if (BuildConfig.INTEGRATED_PREVIEW && auth.isFirebaseBacked()) CoreApiAndroidRelease.load(this, uid, callback);
        else callback.onSuccess(null);
    }

    private void showVersion(User current, int attempt) {
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        content.addView(center, new LinearLayout.LayoutParams(-1, -2, 1));
        DetailViews.image(center, R.drawable.bodeul_final_version_mark, 60);
        TextView label = DetailViews.text(center, getString(R.string.batch_installed_version, BuildConfig.VERSION_NAME),
                R.style.FinalSettingsLabel);
        label.setTextSize(13);
        label.setGravity(Gravity.CENTER);
        checkVersion(current.getId(), new RepositoryCallback<>() {
            @Override public void onSuccess(CoreApiAndroidRelease.Release release) {
                if (!isCurrent(attempt) || release == null || !release.newerThan(BuildConfig.VERSION_CODE)) return;
                label.setText(getString(R.string.finish_version_older, BuildConfig.VERSION_NAME));
                DetailViews.action(content, R.string.finish_update, () -> {
                    if (isCurrent(attempt)) openUpdate(release.channel());
                });
            }

            @Override public void onError(String ignored) {
                if (!isCurrent(attempt)) return;
                DetailViews.space(center, 16);
                var notice = DetailViews.text(center, getString(R.string.finish_version_unavailable), R.style.FinalProfileBody);
                DetailViews.muted(notice);
                notice.setGravity(Gravity.CENTER);
                DetailViews.action(content, R.string.final_profile_retry, ProfileInfoActivity.this::reload);
            }
        });
    }

    private void openUpdate(CoreApiAndroidRelease.Channel channel) {
        if (channel == CoreApiAndroidRelease.Channel.TEAM) {
            message(R.string.batch_version, R.string.finish_team_update);
            return;
        }
        String link = channel == CoreApiAndroidRelease.Channel.PLAY
                ? "https://play.google.com/store/apps/details?id=" + getPackageName()
                : "https://appdistribution.firebase.google.com/testerapps/";
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            message(R.string.batch_version, R.string.finish_update_no_app);
        }
    }

    private void showProfile(User current) {
        getLayoutInflater().inflate(R.layout.content_final_profile_edit, content, true);
        TextView name = content.findViewById(R.id.batchEditName);
        name.setText(current.getName() == null || current.getName().trim().isEmpty()
                ? getString(R.string.final_profile_unknown) : current.getName());
        bindNameVerification(name);
        View photo = content.findViewById(R.id.batchEditPhoto);
        photo.setClipToOutline(true);
        View submit = content.findViewById(R.id.batchEditAction);
        if (portrait == null) {
            photo.setOnClickListener(v -> message(R.string.batch_edit_photo, R.string.portrait_unavailable));
            submit.setOnClickListener(v -> finish());
        } else {
            int attempt = currentAttempt();
            portrait.bind(current.getId(), auth);
            portrait.changes.observe(this, ignored -> {
                if (!isCurrent(attempt)) return;
                if (portrait.saved) { finish(); return; }
                ClientProfileActivity.displayPortrait(content.findViewById(R.id.ownPortrait), portrait.photo, 18);
                photo.setEnabled(!portrait.busy);
                submit.setEnabled(!portrait.busy);
                if (portrait.error != 0) {
                    Toast.makeText(this, portrait.error, Toast.LENGTH_LONG).show();
                    portrait.error = 0;
                }
            });
            photo.setOnClickListener(v -> choosePortrait(attempt));
            submit.setOnClickListener(v -> {
                if (!isCurrent(attempt)) return;
                if (portrait.edited) portrait.save(current.getId(), auth);
                else finish();
            });
        }
        accountActions = new ProfileActionRouter(this);
        bindLink(content.findViewById(R.id.batchEditAccount), R.string.final_profile_account,
                R.drawable.bodeul_final_profile_account, () -> accountActions.showAccount(current, false));
        View health = content.findViewById(R.id.batchEditHealth);
        if (current.getRole() == UserRole.MANAGER) health.setVisibility(View.GONE);
        else bindLink(health, R.string.final_profile_health, R.drawable.bodeul_final_profile_report,
                () -> startActivity(HealthInfoActivity.createIntent(this)));
    }
    // 번호 소유 확인만으로 실명을 바꾸지 않는다. 실명 제공자가 없으면 번호도 받지 않는다.
    void bindNameVerification(TextView name) {
        int attempt = currentAttempt();
        name.setOnClickListener(view -> {
            if (nameVerification != null || !isCurrent(attempt) || user == null) return;
            var sheet = new android.app.Dialog(this, R.style.Theme_Bodeul_SurfaceWindow);
            nameVerification = sheet;
            sheet.setContentView(R.layout.dialog_step_records);
            sheet.findViewById(R.id.stepRecordBack).setOnClickListener(v -> sheet.dismiss());
            LinearLayout body = sheet.findViewById(R.id.stepRecordContent);
            TextView title = DetailViews.text(body, getText(R.string.final_profile_name_verify), R.style.FinalHomeTitle);
            title.setTextSize(20);
            androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
            DetailViews.space(body, 10);
            DetailViews.muted(DetailViews.text(body, getText(R.string.final_profile_name_verify_body), R.style.FinalProfileBody));
            DetailViews.space(body, 30);
            TextView state = DetailViews.text(body, getText(R.string.final_profile_edit_unavailable), R.style.FinalProfileBody);
            state.setBackgroundResource(R.drawable.bg_final_guide_input);
            int inset = DetailViews.dp(this, 15);
            state.setPadding(inset, inset, inset, inset);
            DetailViews.space(body, 20);
            DetailViews.action(body, R.string.final_profile_support, () -> {
                if (nameVerification != sheet || !isCurrent(attempt) || user == null) return;
                sheet.dismiss();
                openSupport(user);
            });
            sheet.setOnDismissListener(ignored -> {
                if (nameVerification == sheet) nameVerification = null;
            });
            sheet.show();
            sheet.getWindow().setLayout(-1, -1);
        });
    }

    private void openSupport(User current) {
        startActivity(current.getRole() == UserRole.MANAGER
                ? ManagerSupportActivity.createIntent(this) : ClientSupportActivity.createIntent(this));
    }

    void chooseSignupPortrait(int attempt, String uid) {
        dismissDialog();
        dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.signup_portrait_reuse).setMessage(R.string.public_portrait_scope)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.optional_proof_apply, (d, w) -> {
                    if (isCurrent(attempt)) introduction.loadSignupPhoto(getApplicationContext(), uid);
                }).show();
    }

    void choosePublicPortrait(int attempt) {
        showPortraitChoices(attempt, true);
    }

    private void choosePortrait(int attempt) {
        showPortraitChoices(attempt, false);
    }

    private void showPortraitChoices(int attempt, boolean shared) {
        dismissDialog();
        // 좁은 화면과 확대 글자에서도 선택과 초기화를 각각 온전히 표시한다.
        View content = DialogContent.inflate(getLayoutInflater(), R.layout.dialog_portrait_choices);
        TextView scope = content.findViewById(R.id.portraitChoiceScope);
        scope.setText(shared ? R.string.public_portrait_scope : R.string.portrait_scope);
        TextView select = content.findViewById(R.id.portraitChoiceSelect);
        select.setText(shared ? R.string.public_portrait_choose : R.string.portrait_choose);
        var choices = new MaterialAlertDialogBuilder(this)
                .setTitle(shared ? R.string.public_portrait_edit : R.string.batch_edit_photo)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        content.findViewById(R.id.portraitChoiceReset).setOnClickListener(v -> {
            if (dialog != choices || !isCurrent(attempt)) return;
            dismissDialog();
            if (shared) introduction.replace("");
            else portrait.replace(null);
        });
        select.setOnClickListener(v -> {
            if (dialog != choices || !isCurrent(attempt)) return;
            dismissDialog();
            if (shared) introduction.choose();
            else portrait.picking();
            try {
                album.launch("image/*");
            } catch (android.content.ActivityNotFoundException unavailable) {
                if (shared) introduction.picked(getContentResolver(), null);
                else portrait.picked(null);
                message(R.string.batch_edit_photo, R.string.portrait_failure);
            }
        });
        dialog = choices;
        choices.show();
    }

    private static void bindLink(View row, int title, int icon, Runnable action) {
        ((TextView) row.findViewById(R.id.textProfileMenuLabel)).setText(title);
        ((ImageView) row.findViewById(R.id.imageProfileMenuIcon)).setImageResource(icon);
        row.setOnClickListener(v -> action.run());
    }
    private void renderPage(LinearLayout body, int[] options, User current) {
        body.removeAllViews();
        String title = getString(options[tab]);
        DetailViews.text(body, title, R.style.FinalHomeTitle);
        DetailViews.space(body, 10);
        boolean preview = com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW
                || com.example.bodeul.BuildConfig.PHONE_SIGNUP_EMULATOR;
        String description = preview ? getString(R.string.preview_term_detail,
                getString(tab == 0 ? R.string.preview_privacy_body : R.string.preview_service_body))
                : getString(R.string.batch_policy_missing, title);
        DetailViews.muted(DetailViews.text(body, description, R.style.FinalProfileBody));
        DetailViews.space(body, 20);
        DetailViews.action(body, R.string.final_profile_support, () -> openSupport(current));
    }
}
