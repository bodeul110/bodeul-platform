package com.example.bodeul.debug;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.AuthRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.realtime.CompanionRealtimeSubscriber;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.ui.booking.BookingLocationMapView;
import com.example.bodeul.ui.manager.ManagerGuideActivity;

/** 운영 서버 저장소와 realtime을 사용하지 않는 debug 가이드 미리보기다. */
public final class ManagerGuidePreviewActivity extends ManagerGuideActivity {
    static final String PREVIEW_BANNER_TAG = "manager-guide-preview-banner";
    static final String EXTRA_STEP_CODE =
            "com.example.bodeul.debug.extra.MANAGER_GUIDE_STEP_CODE";
    static final String EXTRA_START_TIMELINE =
            "com.example.bodeul.debug.extra.START_GUIDE_TIMELINE";
    static final String EXTRA_BEFORE_FIRST_STEP = "previewBeforeFirstStep";
    static final String EXTRA_DEVICE_MAP = "com.example.bodeul.debug.extra.DEVICE_LOCATION_QA_MAP";
    private static final String EXTRA_SEED_PAYMENT_EVIDENCE =
            "com.example.bodeul.debug.extra.SEED_PAYMENT_EVIDENCE";
    private static final String EXTRA_LEGACY_MODE =
            "com.example.bodeul.debug.extra.LEGACY_GUIDE_MODE";

    private static final CompanionRealtimeSubscriber NO_OP_REALTIME =
            new CompanionRealtimeSubscriber() {
                @Override
                public void subscribe(String companionSessionId, Runnable changedCallback) {
                    // 미리보기는 외부 realtime 채널을 열지 않는다.
                }

                @Override
                public void stop() {
                    // 열린 채널이 없다.
                }
            };

    @Nullable
    private ManagerGuidePreviewDependencies dependencies;

    @Nullable com.google.android.gms.tasks.Task<android.graphics.Bitmap> nextTicketPhoto;
    @Override protected com.google.android.gms.tasks.Task<android.graphics.Bitmap> readTicketPhoto(boolean camera) {
        if (nextTicketPhoto == null) return super.readTicketPhoto(camera);
        var photo = nextTicketPhoto;
        nextTicketPhoto = null;
        return photo;
    }

    @Nullable com.google.android.gms.tasks.Task<String> nextTicket;

    @Override protected com.google.android.gms.tasks.Task<String> scanReceptionTicket() {
        if (nextTicket == null) return super.scanReceptionTicket();
        var ticket = nextTicket;
        nextTicket = null;
        return ticket;
    }

    static com.example.bodeul.data.guide.RouteVideoDelivery testDelivery;

    @Override
    protected com.example.bodeul.data.guide.RouteVideoDelivery provideRouteVideoDelivery() {
        return testDelivery;
    }

    public static Intent createIntent(Context context, String stepCode) {
        return createIntent(context, stepCode, false);
    }

    static Intent createIntent(
            Context context,
            String stepCode,
            boolean seedPaymentEvidence
    ) {
        return new Intent(context, ManagerGuidePreviewActivity.class)
                .putExtra(EXTRA_STEP_CODE, stepCode)
                .putExtra(EXTRA_SEED_PAYMENT_EVIDENCE, seedPaymentEvidence);
    }

    static Intent createLegacyIntent(Context context, String stepCode) {
        return createIntent(context, stepCode, false)
                .putExtra(EXTRA_LEGACY_MODE, true);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreviewBanner();
        if (!shouldInitializeGuideMap()) replaceExternalMapWithLocalPreview();
        disableServerBackedDestinations();
    }

    @Override
    protected boolean shouldOpenGuideDetailsInitially() {
        return !getIntent().getBooleanExtra(EXTRA_START_TIMELINE, false);
    }

    @Override
    protected AuthRepository provideAuthRepository() {
        return dependencies().authRepository;
    }

    @Override
    protected ManagerRepository provideManagerRepository() {
        return dependencies().managerRepository;
    }

    @Override
    protected CompanionRealtimeSubscriber provideRealtimeSubscriber() {
        return NO_OP_REALTIME;
    }

    @Override
    protected boolean isLegacyManagerLocationEnabled() {
        return false;
    }

    @Override
    protected boolean isPlaceSearchEnabled() {
        return false;
    }

    @Override
    protected boolean shouldInitializeGuideMap() {
        return getIntent().getBooleanExtra(EXTRA_DEVICE_MAP, false);
    }

    @Override
    protected boolean isGuidePreviewMode() {
        return true;
    }

    @Override
    protected void openManagerHome() {
        finish();
    }

    @Override
    protected void openCompanionChat() {
        showLocalOnlyMessage();
    }

    @Override
    protected void openMapFallback(
            com.example.bodeul.ui.manager.ManagerGuideMapActionModel model
    ) {
        showLocalOnlyMessage();
    }

    private ManagerGuidePreviewDependencies dependencies() {
        if (dependencies == null) {
            dependencies = ManagerGuidePreviewDependencies.create(
                    this,
                    selectedStep().getCode(),
                    getIntent().getBooleanExtra(EXTRA_SEED_PAYMENT_EVIDENCE, false),
                    isLegacyMode(),
                    getIntent().getBooleanExtra(EXTRA_BEFORE_FIRST_STEP, false));
        }
        return dependencies;
    }

    private GuideStep selectedStep() {
        String stepCode = getIntent().getStringExtra(EXTRA_STEP_CODE);
        return isLegacyMode()
                ? ManagerGuideLegacyPreviewCatalog.resolve(stepCode)
                : ManagerGuidePreviewCatalog.resolve(stepCode);
    }

    private boolean isLegacyMode() {
        return getIntent().getBooleanExtra(EXTRA_LEGACY_MODE, false);
    }

    private void addPreviewBanner() {
        ViewGroup content = findViewById(android.R.id.content);
        if (content.getChildCount() == 0 || !(content.getChildAt(0) instanceof LinearLayout)) {
            return;
        }
        TextView banner = new TextView(this);
        banner.setTag(PREVIEW_BANNER_TAG);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(12), dp(8), dp(12), dp(8));
        banner.setText(R.string.debug_manager_guide_preview_banner);
        banner.setTextColor(ContextCompat.getColor(this, R.color.white));
        banner.setTextSize(12f);
        banner.setBackgroundColor(ContextCompat.getColor(this, R.color.bodeul_primary_dark));
        LinearLayout root = (LinearLayout) content.getChildAt(0);
        root.addView(
                banner,
                0,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        // 실제 화면 앞에 추가하는 debug 안내도 상태표시줄과 겹치지 않게 한다.
        ViewCompat.setOnApplyWindowInsetsListener(banner, (view, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(dp(12) + safe.left, dp(8) + safe.top,
                    dp(12) + safe.right, dp(8));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(banner);
    }

    private void disableServerBackedDestinations() {
        findViewById(R.id.buttonGuideOpenChat).setOnClickListener(view -> showLocalOnlyMessage());
        findViewById(R.id.buttonGuideMeetingOpenChat).setOnClickListener(
                view -> showLocalOnlyMessage());
    }

    private void replaceExternalMapWithLocalPreview() {
        View externalMap = findViewById(R.id.mapViewManagerGuide);
        ViewGroup parent = (ViewGroup) externalMap.getParent();
        int index = parent.indexOfChild(externalMap);
        externalMap.setVisibility(View.GONE);

        BookingLocationMapView localMap = new BookingLocationMapView(this);
        localMap.setClickable(false);
        localMap.setContentDescription(getString(R.string.debug_figma_preview_local_map));
        parent.addView(
                localMap,
                index,
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(250)
                )
        );
    }

    private void showLocalOnlyMessage() {
        Toast.makeText(
                this,
                R.string.debug_manager_guide_preview_local_only,
                Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
