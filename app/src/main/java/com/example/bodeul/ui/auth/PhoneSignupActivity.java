package com.example.bodeul.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.auth.SignupViewModel.Step;
import com.example.bodeul.util.SafeEnumParser;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class PhoneSignupActivity extends AppCompatActivity {
    private static final String ROLE = "signup.role";
    private UserRole role;
    private SignupViewModel model;
    private Step rendered;
    private SignupSheet sheet;
    private SignupImages images;
    private EditText input, repeat;
    private TextView title, error, timer, next, retry;
    private final Runnable tick = this::refresh;

    public static Intent intent(Context host, UserRole role) {
        return new Intent(host, PhoneSignupActivity.class).putExtra(ROLE, role.name());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        role = SafeEnumParser.parseOrDefault(UserRole.class, getIntent().getStringExtra(ROLE), UserRole.ADMIN);
        if ((!BuildConfig.PHONE_SIGNUP_EMULATOR && !BuildConfig.INTEGRATED_PREVIEW) || role == UserRole.ADMIN) {
            finish();
            return;
        }
        if (role == UserRole.MANAGER) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_phone_signup);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.signupRoot), (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            // 직전 입력란의 지연된 키보드 요청이 사진·서류 단계로 넘어오지 않게 한다.
            if (insets.isVisible(WindowInsetsCompat.Type.ime())
                    && (rendered == Step.PORTRAIT || rendered == Step.QUALIFICATION)) {
                view.post(() -> {
                    if (!isFinishing() && !isDestroyed() && (rendered == Step.PORTRAIT || rendered == Step.QUALIFICATION)) {
                        WindowCompat.getInsetsController(getWindow(), view).hide(WindowInsetsCompat.Type.ime());
                    }
                });
            }
            return insets;
        });
        model = new ViewModelProvider(this).get(SignupViewModel.class);
        if (role == UserRole.MANAGER) images = new SignupImages(this, model);
        input = findViewById(R.id.signupInput);
        repeat = findViewById(R.id.signupRepeat);
        title = findViewById(R.id.signupTitle);
        error = findViewById(R.id.signupError);
        timer = findViewById(R.id.signupTimer);
        next = findViewById(R.id.signupNext);
        retry = findViewById(R.id.signupRetry);
        ViewCompat.setAccessibilityHeading(title, true);
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                model.error = 0;
                refresh();
            }
        };
        input.addTextChangedListener(watcher);
        repeat.addTextChangedListener(watcher);
        TextView.OnEditorActionListener action = (field, id, event) -> {
            if (id == EditorInfo.IME_ACTION_NEXT && field == input && repeat.isShown()) {
                repeat.requestFocus();
            } else if (id == EditorInfo.IME_ACTION_DONE) {
                advance();
            } else return false;
            return true;
        };
        input.setOnEditorActionListener(action);
        repeat.setOnEditorActionListener(action);
        findViewById(R.id.signupBack).setOnClickListener(v -> back());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { back(); }
        });
        retry.setOnClickListener(v -> model.send(this, ""));
        next.setOnClickListener(v -> advance());
        // 회전으로 입력란이 사라졌을 때 약관에서 빈 비밀번호로 제출하지 않는다.
        if (model.step.getValue() == Step.TERMS && !model.busy()) model.back();
        model.step.observe(this, this::render);
    }

    private void advance() {
        if (model.busy()) return;
        String value = input.getText().toString();
        switch (rendered) {
            case PHONE:
                if (value.isEmpty() || model.waitSeconds() > 0) return;
                if (BuildConfig.INTEGRATED_PREVIEW || SignupForm.phone(value).isEmpty()) {
                    model.send(this, value);
                    return;
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.signup_local_title).setMessage(R.string.signup_local_notice)
                        .setPositiveButton(R.string.signup_send, (dialog, which) -> model.send(this, value))
                        .setNegativeButton(android.R.string.cancel, null).show();
                break;
            case CODE: model.verify(value); break;
            case EMAIL: if (!value.isEmpty()) model.email(value); break;
            case PASSWORD: model.password(role, value, repeat.getText().toString()); break;
            case PORTRAIT:
            case QUALIFICATION: model.nextImage(!value.isEmpty() && repeat.length() > 0); break;
            default: break;
        }
    }

    private void back() {
        if (model.busy()) return;
        if (rendered == Step.PHONE) finish();
        else if (rendered == Step.COMPLETE) complete();
        else model.back();
    }

    private void complete() {
        setResult(RESULT_OK);
        finish();
    }

    private void render(Step page) {
        int message = model.error;
        if (page != rendered) {
            if (sheet != null) sheet.dismiss();
            sheet = null;
            Step previous = rendered;
            rendered = page;
            boolean imageStep = page == Step.PORTRAIT || page == Step.QUALIFICATION;
            if (imageStep) {
                WindowCompat.getInsetsController(getWindow(), input).hide(WindowInsetsCompat.Type.ime());
                input.clearFocus();
                repeat.clearFocus();
                findViewById(R.id.signupField).setVisibility(View.GONE);
                repeat.setVisibility(View.GONE);
                boolean photo = page == Step.PORTRAIT;
                title.setText(photo ? R.string.manager_signup_photo_title : R.string.final_documents_registration_heading);
                TextView subtitle = findViewById(R.id.signupSubtitle);
                subtitle.setVisibility(View.VISIBLE);
                subtitle.setText(photo ? R.string.manager_signup_photo_body : R.string.final_documents_registration_body);
                findViewById(R.id.signupScroll).scrollTo(0, 0);
            } else if (page == Step.TERMS || page == Step.COMPLETE) {
                WindowCompat.getInsetsController(getWindow(), input).hide(WindowInsetsCompat.Type.ime());
                if (page == Step.COMPLETE) {
                    if (images != null) images.bind(page);
                    input.setText(null);
                    repeat.setText(null);
                    model.error = message;
                }
                sheet = new SignupSheet(this, model, () -> model.register(role,
                        input.getText().toString(), repeat.getText().toString()), this::complete);
            } else if (page == Step.PASSWORD && (previous == Step.PORTRAIT || previous == Step.TERMS)
                    && input.length() > 0) {
                findViewById(R.id.signupField).setVisibility(View.VISIBLE);
                repeat.setVisibility(View.VISIBLE);
                title.setText(R.string.signup_password_title);
                findViewById(R.id.signupSubtitle).setVisibility(View.GONE);
            } else {
                bindFields(page);
            }
        } else if (page == Step.CODE && !model.busy() && message == 0) {
            input.setText(null);
        }
        model.error = message;
        if (images != null && page != Step.TERMS && page != Step.COMPLETE) images.bind(page);
        if (sheet != null) sheet.update();
        refresh();
    }

    private void bindFields(Step page) {
        findViewById(R.id.signupField).setVisibility(View.VISIBLE);
        ((TextView) findViewById(R.id.signupSubtitle)).setText(BuildConfig.INTEGRATED_PREVIEW
                ? R.string.preview_contact_subtitle : R.string.signup_phone_subtitle);
        input.setText(null);
        repeat.setText(null);
        boolean code = page == Step.CODE;
        boolean phone = page == Step.PHONE;
        boolean password = page == Step.PASSWORD;
        title.setText(password ? R.string.signup_password_title
                : page == Step.EMAIL ? R.string.signup_email_title
                : BuildConfig.INTEGRATED_PREVIEW ? R.string.preview_contact_title : R.string.signup_phone_title);
        findViewById(R.id.signupSubtitle).setVisibility(code || phone ? View.VISIBLE : View.GONE);
        findViewById(R.id.signupHelp).setVisibility(code ? View.VISIBLE : View.GONE);
        timer.setVisibility(code ? View.VISIBLE : View.GONE);
        retry.setVisibility(code ? View.VISIBLE : View.GONE);
        repeat.setVisibility(password ? View.VISIBLE : View.GONE);
        input.setHint(phone ? R.string.signup_phone_hint : code ? R.string.signup_code_hint
                : password ? R.string.signup_password_hint : R.string.signup_email_hint);
        input.setFilters(code ? new InputFilter[]{new InputFilter.LengthFilter(6)} : new InputFilter[0]);
        input.setInputType(phone ? InputType.TYPE_CLASS_PHONE : code ? InputType.TYPE_CLASS_NUMBER
                : InputType.TYPE_CLASS_TEXT | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                        : InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS));
        input.setTypeface(repeat.getTypeface());
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | (password ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE));
        input.setText(model.value());
        input.setSelection(input.length());
        findViewById(R.id.signupScroll).scrollTo(0, 0);
        if (!model.busy()) {
            input.requestFocus();
            WindowCompat.getInsetsController(getWindow(), input).show(WindowInsetsCompat.Type.ime());
        }
    }

    private void refresh() {
        timer.removeCallbacks(tick);
        if (rendered == null || rendered == Step.TERMS || rendered == Step.COMPLETE) return;
        boolean code = rendered == Step.CODE;
        boolean phone = rendered == Step.PHONE;
        boolean waiting = (phone || code) && model.waitSeconds() > 0;
        boolean busy = model.busy();
        if (code) {
            timer.setText(model.countdown());
            retry.setEnabled(!waiting && !busy);
            retry.setText(waiting ? getString(R.string.signup_wait, model.waitSeconds())
                    : getString(R.string.signup_resend));
        }
        if ((waiting || code && !model.expired()) && !isFinishing()) timer.postDelayed(tick, 500);
        int message = code && model.expired() && !busy ? R.string.signup_code_expired : model.error;
        error.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) error.setText(message);

        input.setEnabled(!busy);
        repeat.setEnabled(!busy);
        findViewById(R.id.signupBack).setEnabled(!busy);
        if (rendered == Step.PORTRAIT || rendered == Step.QUALIFICATION) {
            next.setVisibility(View.VISIBLE);
            next.setEnabled(!busy && model.preview(rendered) != null);
            next.setText(busy ? R.string.manager_signup_processing : rendered == Step.PORTRAIT
                    ? R.string.signup_next : R.string.manager_signup_finish);
            return;
        }
        boolean visible = input.length() > 0 && (rendered != Step.PASSWORD || repeat.length() > 0);
        next.setVisibility(visible || busy ? View.VISIBLE : View.GONE);
        next.setText(busy ? getString(R.string.signup_busy)
                : phone && waiting ? getString(R.string.signup_wait, model.waitSeconds())
                : getString(phone && !BuildConfig.INTEGRATED_PREVIEW ? R.string.signup_send : R.string.signup_next));
        next.setEnabled(!busy && !(phone && waiting) && (!code || input.length() == 6 && !model.expired()));
    }

    @Override protected void onStart() {
        super.onStart();
        if (model != null) refresh();
    }

    @Override protected void onStop() {
        super.onStop();
        if (model != null) {
            timer.removeCallbacks(tick);
            model.stopSending();
        }
    }

    @Override protected void onDestroy() {
        if (images != null) images.dismiss();
        if (sheet != null) sheet.dismiss();
        super.onDestroy();
    }
}
