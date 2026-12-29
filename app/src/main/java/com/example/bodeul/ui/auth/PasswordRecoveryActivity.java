package com.example.bodeul.ui.auth;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.bodeul.R;
import com.example.bodeul.data.PasswordRecovery;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.ui.auth.PasswordRecoveryViewModel.Step;

public class PasswordRecoveryActivity extends AppCompatActivity {
    static final String CHANGED = "password_changed";
    static final String EMAIL = "recovery.email";
    private PasswordRecoveryViewModel model;
    private EditText email, code, password, repeat;
    private TextView send, next, countdown, help, error;
    private Step rendered;
    private boolean resending;
    private View resent;
    private final Runnable hideResent = () -> resent.setVisibility(View.GONE);
    private final Runnable tick = this::refresh;

    protected PasswordRecovery provideRecovery() {
        return PasswordRecovery.byLink(ServiceLocator.provideAuthRepository(getApplicationContext()));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_password_recovery);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.recoveryRoot), (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            if (resent != null && resent.isShown()) reveal(resent);
            return insets;
        });
        model = new ViewModelProvider(this).get(PasswordRecoveryViewModel.class);
        model.init(provideRecovery(), getIntent().getStringExtra(EMAIL));
        email = findViewById(R.id.recoveryEmail);
        code = findViewById(R.id.recoveryCode);
        password = findViewById(R.id.recoveryPassword);
        repeat = findViewById(R.id.recoveryRepeat);
        fitHint(email, R.string.recovery_email_short);
        fitHint(code, R.string.recovery_code_short);
        fitHint(password, R.string.recovery_password_short);
        fitHint(repeat, R.string.recovery_repeat_short);
        send = findViewById(R.id.recoverySend);
        next = findViewById(R.id.recoveryNext);
        countdown = findViewById(R.id.recoveryCountdown);
        help = findViewById(R.id.recoveryHelp);
        resent = findViewById(R.id.recoveryResent);
        error = findViewById(R.id.recoveryError);
        ViewCompat.setAccessibilityHeading(findViewById(R.id.recoveryHeading), true);
        email.setText(model.email);
        email.setSelection(email.length());
        findViewById(R.id.recoveryBack).setOnClickListener(v -> finish());
        send.setOnClickListener(v -> request());
        next.setOnClickListener(v -> advance());
        email.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            request();
            return true;
        });
        TextView.OnEditorActionListener done = (v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            advance();
            return true;
        };
        code.setOnEditorActionListener(done);
        repeat.setOnEditorActionListener(done);
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                if (rendered == null || model.busy) return;
                model.error = 0;
                if (value == email.getText()) {
                    model.email = value.toString();
                    if (rendered == Step.CODE || rendered == Step.LINK) model.restart(0);
                }
                refresh();
            }
        };
        for (EditText field : new EditText[]{email, code, password, repeat}) field.addTextChangedListener(watcher);
        model.page.observe(this, this::render);
    }

    // 한 줄 입력 필드의 실제 가용 폭이 좁을 때만 짧은 힌트로 바꾼다.
    private void fitHint(EditText field, int shortHint) {
        String full = field.getHint().toString();
        field.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int available = right - left - field.getCompoundPaddingLeft() - field.getCompoundPaddingRight();
            if (available <= 0) return;
            String label = field.getPaint().measureText(full) <= available ? full : getString(shortHint);
            if (!label.contentEquals(field.getHint())) field.setHint(label);
        });
    }

    private void reveal(View target) {
        OneShotPreDrawListener.add(target, () -> {
            if (target.isShown()) target.requestRectangleOnScreen(
                    new Rect(0, 0, target.getWidth(), target.getHeight()), true);
        });
    }

    private void request() {
        if (!send.isEnabled()) return;
        resending = rendered == Step.CODE;
        model.request(email.getText().toString());
    }

    private void advance() {
        if (rendered == Step.CODE) model.verify(code.getText().toString());
        else if (rendered == Step.PASSWORD) model.change(password.getText().toString(), repeat.getText().toString());
        else if (rendered == Step.LINK && !model.busy) {
            setResult(RESULT_OK, new Intent().putExtra(EMAIL, model.email));
            finish();
        }
    }

    private void render(Step page) {
        resent.removeCallbacks(hideResent);
        resent.setVisibility(View.GONE);
        if (page == Step.COMPLETE) {
            password.setText(null);
            repeat.setText(null);
            if (model.localOnly()) setResult(RESULT_OK);
            else setResult(RESULT_OK, new Intent().putExtra(EMAIL, model.email).putExtra(CHANGED, true));
            finish();
            return;
        }
        if (rendered != page) {
            rendered = page;
            boolean changing = page == Step.PASSWORD;
            ((TextView) findViewById(R.id.recoveryHeading)).setText(
                    changing ? R.string.recovery_password_title : R.string.recovery_email_title);
            findViewById(R.id.recoveryAddress).setVisibility(changing ? View.GONE : View.VISIBLE);
            findViewById(R.id.recoveryChallenge).setVisibility(page == Step.CODE ? View.VISIBLE : View.GONE);
            password.setVisibility(changing ? View.VISIBLE : View.GONE);
            repeat.setVisibility(changing ? View.VISIBLE : View.GONE);
            int hint = page == Step.LINK ? R.string.recovery_link : page == Step.CODE
                    ? R.string.recovery_code_help : page == Step.EMAIL && model.localOnly() ? R.string.recovery_local_only : 0;
            help.setVisibility(hint != 0 ? View.VISIBLE : View.GONE);
            if (hint != 0) help.setText(hint);
            findViewById(R.id.recoveryScroll).scrollTo(0, 0);
            if (page == Step.LINK) {
                email.clearFocus();
                WindowCompat.getInsetsController(getWindow(), email).hide(WindowInsetsCompat.Type.ime());
            } else if (!model.busy) {
                EditText focus = changing ? password : page == Step.CODE ? code : email;
                focus.setEnabled(true);
                focus.requestFocus();
                WindowCompat.getInsetsController(getWindow(), focus).show(WindowInsetsCompat.Type.ime());
            }
        }
        if (!model.busy) {
            int message = model.error;
            if (page != Step.CODE || resending || message != 0) code.setText(null);
            if (page != Step.PASSWORD) {
                password.setText(null);
                repeat.setText(null);
            }
            if (resending && page == Step.CODE && message == 0) {
                code.setEnabled(true);
                resent.setVisibility(View.VISIBLE);
                resent.postDelayed(hideResent, 3500);
                code.requestFocus();
                WindowCompat.getInsetsController(getWindow(), code).show(WindowInsetsCompat.Type.ime());
            }
            resending = false;
            model.error = message;
        }
        refresh();
        if (model.error != 0) reveal(error);
        else if (resent.getVisibility() == View.VISIBLE) reveal(resent);
    }

    private void refresh() {
        countdown.removeCallbacks(tick);
        if (rendered == null) return;
        boolean busy = model.busy;
        boolean challenge = rendered == Step.CODE;
        boolean changing = rendered == Step.PASSWORD;
        int wait = model.waitSeconds();
        boolean expired = challenge && model.expired();
        if (challenge) countdown.setText(model.remaining());
        if ((challenge && !expired || wait > 0 && !changing) && !isFinishing()) countdown.postDelayed(tick, 500);
        int message = expired ? R.string.signup_code_expired : model.error;
        error.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) error.setText(message);
        for (EditText field : new EditText[]{email, code, password, repeat}) field.setEnabled(!busy);
        send.setEnabled(!busy && wait == 0);
        if (wait > 0) send.setText(getString(R.string.recovery_wait, wait));
        else send.setText(busy && !changing ? R.string.signup_busy
                : rendered == Step.EMAIL ? R.string.recovery_request : R.string.recovery_retry);
        send.setAlpha(!busy && wait > 0 ? 0.7f : 1f);
        if (wait > 0) send.setContentDescription(getString(R.string.signup_wait, wait));
        else send.setContentDescription(null);
        boolean visible = rendered == Step.LINK || (challenge && code.length() > 0)
                || (changing && password.length() > 0 && repeat.length() > 0);
        next.setVisibility(visible ? View.VISIBLE : View.GONE);
        next.setText(busy ? R.string.signup_busy : changing ? R.string.recovery_change
                : challenge ? R.string.signup_next : R.string.recovery_login);
        next.setEnabled(!busy && (!challenge || code.length() == 6 && !expired));
    }

    @Override protected void onStart() {
        super.onStart();
        refresh();
    }

    @Override protected void onStop() {
        countdown.removeCallbacks(tick);
        resent.removeCallbacks(hideResent);
        resent.setVisibility(View.GONE);
        super.onStop();
    }
}
