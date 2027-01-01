package com.example.bodeul.ui.booking;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.CheckBox;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.PreviewCardWallet;
import com.example.bodeul.domain.model.BookingPaymentMethod;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.example.bodeul.domain.model.BookingPaymentApproval;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 예약 접수 전에 MVP 결제 시뮬레이션 또는 현장 결제 안내를 확인하는 화면이다.
 */
public class BookingPaymentApprovalActivity extends AppCompatActivity {
    private static final String EXTRA_MATCH_PREVIEW = "matchPaymentPreview";
    static final String CARD_ID = "previewCardId";
    private static final String CARD_IDS = "previewCardIds";
    private static final String CARD_LABELS = "previewCardLabels";
    private int selected;
    private androidx.appcompat.app.AlertDialog picker;

    static void attachCards(Intent intent, @Nullable PreviewCardWallet wallet) {
        if (wallet == null) return;
        java.util.List<PreviewCardWallet.Card> cards = wallet.cards();
        String[] ids = new String[cards.size() + 1];
        String[] labels = new String[ids.length];
        for (int i = 0; i < cards.size(); i++) {
            ids[i] = cards.get(i).id();
            labels[i] = wallet.label(cards.get(i));
        }
        intent.putExtra(CARD_IDS, ids).putExtra(CARD_LABELS, labels);
    }
    private static final String EXTRA_PAYMENT_STATUS = "paymentStatus";
    private static final String EXTRA_PAYMENT_PROVIDER = "paymentProvider";
    private static final String EXTRA_PAYMENT_APPROVAL_CODE = "paymentApprovalCode";
    private static final String EXTRA_PAYMENT_APPROVED_AT = "paymentApprovedAt";

    public static Intent createIntent(Context context, BookingPaymentCheckoutSnapshot snapshot) {
        return createIntent(context, snapshot, false);
    }

    static Intent createIntent(Context context, BookingPaymentCheckoutSnapshot snapshot, boolean preview) {
        Intent intent = new Intent(context, BookingPaymentApprovalActivity.class);
        intent.putExtra(EXTRA_MATCH_PREVIEW, preview);
        snapshot.writeToIntent(intent);
        return intent;
    }

    @Nullable
    public static BookingPaymentApproval parseResult(@Nullable Intent data) {
        if (data == null) {
            return null;
        }
        String status = data.getStringExtra(EXTRA_PAYMENT_STATUS);
        String provider = data.getStringExtra(EXTRA_PAYMENT_PROVIDER);
        String approvalCode = data.getStringExtra(EXTRA_PAYMENT_APPROVAL_CODE);
        String approvedAt = data.getStringExtra(EXTRA_PAYMENT_APPROVED_AT);
        if (TextUtils.isEmpty(status)) {
            return null;
        }
        if ("SIMULATED".equals(status)) {
            return BookingPaymentApproval.simulated(provider);
        }
        if ("DEFERRED".equals(status)) {
            return BookingPaymentApproval.deferred(provider, approvedAt);
        }
        if ("AUTHORIZED".equals(status)) {
            return BookingPaymentApproval.authorized(provider, approvalCode, approvedAt);
        }
        return null;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_booking_payment_approval);
        BookingCompletionInsets.apply(findViewById(R.id.bookingPaymentRoot));
        ViewCompat.setAccessibilityHeading(findViewById(R.id.textBookingPaymentHeader), true);
        ViewCompat.setAccessibilityHeading(findViewById(R.id.textBookingPaymentSummaryTitle), true);

        BookingPaymentCheckoutSnapshot snapshot = BookingPaymentCheckoutSnapshot.fromIntent(getIntent());
        BookingPaymentApprovalScreenModel screenModel = new BookingPaymentApprovalCoordinator(
                this,
                new BookingPresentationFormatter(this)
        ).createScreenModel(snapshot, getIntent().getBooleanExtra(EXTRA_MATCH_PREVIEW, false));

        CheckBox checkConsent = findViewById(R.id.checkBookingPaymentConsent);
        new BookingPaymentApprovalBinder(
                findViewById(R.id.textBookingPaymentBadge),
                findViewById(R.id.textBookingPaymentTitle),
                findViewById(R.id.textBookingPaymentBody),
                findViewById(R.id.textBookingPaymentMethod),
                findViewById(R.id.textBookingPaymentCoupon),
                findViewById(R.id.textBookingPaymentAmount),
                findViewById(R.id.textBookingPaymentSchedule),
                findViewById(R.id.textBookingPaymentHospital),
                findViewById(R.id.textBookingPaymentMeetingPlace),
                checkConsent,
                findViewById(R.id.buttonBookingPaymentApprove)
        ).bind(screenModel);
        if (BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW && getIntent().getBooleanExtra(EXTRA_MATCH_PREVIEW, false)
                && snapshot.getPaymentMethod() == BookingPaymentMethod.CARD) {
            showCards(savedInstanceState, checkConsent);
        }

        findViewById(R.id.buttonBackBookingPayment).setOnClickListener(view -> finish());
        findViewById(R.id.buttonBookingPaymentApprove).setOnClickListener(view -> {
            if (!checkConsent.isChecked()) {
                Toast.makeText(
                        this,
                        R.string.booking_payment_approval_consent_required,
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }
            finishWithApproval(screenModel);
        });
    }

    private void showCards(@Nullable Bundle state, CheckBox consent) {
        String[] labels = getIntent().getStringArrayExtra(CARD_LABELS);
        if (labels == null || labels.length == 0) return;
        labels[labels.length - 1] = getString(R.string.preview_card_once);
        selected = state == null ? 0 : state.getInt(CARD_ID, 0);
        android.widget.TextView choice = findViewById(R.id.previewCardChoice);
        choice.setVisibility(android.view.View.VISIBLE);
        if (labels.length == 1) {
            choice.setText(labels[0]);
            return;
        }
        Runnable render = () -> choice.setText(getString(R.string.preview_card_choice,
                labels[selected], getString(R.string.preview_card_change)));
        render.run();
        choice.setFocusable(true);
        choice.setOnClickListener(view -> picker = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.preview_card_checkout)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    if (selected != which) consent.setChecked(false);
                    selected = which;
                    render.run();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt(CARD_ID, selected);
        super.onSaveInstanceState(state);
    }

    @Override protected void onStop() {
        if (picker != null) picker.dismiss();
        super.onStop();
    }

    private void finishWithApproval(BookingPaymentApprovalScreenModel screenModel) {
        if (!screenModel.isConfirmable()) {
            return;
        }
        Intent resultIntent = new Intent();
        String[] ids = getIntent().getStringArrayExtra(CARD_IDS);
        if (ids != null && selected < ids.length && ids[selected] != null) {
            resultIntent.putExtra(CARD_ID, ids[selected]);
        }
        resultIntent.putExtra(
                EXTRA_PAYMENT_STATUS,
                screenModel.isDeferredPayment() ? "DEFERRED" : "SIMULATED"
        );
        resultIntent.putExtra(EXTRA_PAYMENT_PROVIDER, screenModel.getProviderLabel());
        resultIntent.putExtra(EXTRA_PAYMENT_APPROVAL_CODE, "");
        resultIntent.putExtra(
                EXTRA_PAYMENT_APPROVED_AT,
                screenModel.isDeferredPayment() ? currentApprovedAt() : ""
        );
        setResult(RESULT_OK, resultIntent);
        finish();
    }

    private String currentApprovedAt() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date());
    }
}
