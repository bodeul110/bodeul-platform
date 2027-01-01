package com.example.bodeul.ui.profile;

import android.app.Activity;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerPublicProfile;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.common.DialogContent;
import com.example.bodeul.ui.manager.ManagerHistoryActivity;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.ChipGroup;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;

/** 예약에서 조회하는 공개 정보와 본인만 볼 수 있는 편집·이력 동작을 분리한다. */
public final class ManagerProfileSheet {
    private interface Loader {
        void load(RepositoryCallback<ManagerPublicProfile> callback);
    }

    private BottomSheetDialog profile;
    private BottomSheetDialog explanation;

    public void showBooking(Activity activity, BookingRepository repository, User viewer, String requestId) {
        if (repository.isManagerProfileEnabled()) {
            show(activity, null, callback -> repository.getManagerProfile(viewer, requestId, callback));
        }
    }

    void showOwn(Activity activity, ManagerRepository repository, String uid) {
        if (repository.isManagerProfileEnabled() && !TextUtils.isEmpty(uid)) {
            show(activity, uid, callback -> repository.getOwnProfile(uid, callback));
        }
    }

    private void show(Activity activity, String owner, Loader loader) {
        if (profile != null || activity.isFinishing() || activity.isDestroyed()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        profile = sheet;
        View root = DialogContent.inflate(activity.getLayoutInflater(), R.layout.sheet_public_manager);
        sheet.setOnDismissListener(ignored -> {
            if (sheet == profile) dismiss();
        });
        showSheet(sheet, root);
        root.findViewById(R.id.retryPublicManager).setOnClickListener(v -> load(activity, sheet, root, owner, loader));
        load(activity, sheet, root, owner, loader);
    }

    private void load(Activity activity, BottomSheetDialog sheet, View root, String owner, Loader loader) {
        View loading = root.findViewById(R.id.publicManagerLoading);
        View failure = root.findViewById(R.id.publicManagerFailure);
        loading.setVisibility(View.VISIBLE);
        failure.setVisibility(View.GONE);
        loader.load(new RepositoryCallback<ManagerPublicProfile>() {
            @Override public void onSuccess(ManagerPublicProfile result) {
                if (profile != sheet || !sheet.isShowing() || activity.isDestroyed() || activity.isFinishing()) return;
                loading.setVisibility(View.GONE);
                if (result == null) {
                    failure.setVisibility(View.VISIBLE);
                    return;
                }
                bind(activity, root, result, owner);
                root.findViewById(R.id.publicManagerBody).setVisibility(View.VISIBLE);
            }

            @Override public void onError(String message) { onSuccess(null); }
        });
    }

    private void bind(Activity activity, View root, ManagerPublicProfile result, String owner) {
        com.example.bodeul.data.ManagerPortrait.bind(root.findViewById(R.id.publicManagerPortrait), result.portrait(), 12);
        TextView name = root.findViewById(R.id.publicManagerName);
        name.setText(TextUtils.isEmpty(result.name()) ? activity.getString(R.string.booking_status_line_manager)
                : activity.getString(R.string.final_booking_status_manager_name, result.name()));
        TextView joined = root.findViewById(R.id.publicManagerJoined);
        String date = joinedDate(result.joinedAt());
        if (date == null) joined.setVisibility(View.GONE);
        else joined.setText(activity.getString(R.string.public_manager_joined, date));

        TextView intro = root.findViewById(R.id.publicManagerIntro);
        intro.setText(TextUtils.isEmpty(result.introduction()) ? activity.getString(R.string.public_manager_intro_empty)
                : result.introduction());
        ChipGroup badges = root.findViewById(R.id.publicManagerBadges);
        for (String badge : result.badges()) {
            TextView chip = (TextView) LayoutInflater.from(activity).inflate(R.layout.item_public_manager_badge, badges, false);
            chip.setText(badge);
            badges.addView(chip);
        }
        if (badges.getChildCount() == 0) badges.setVisibility(View.GONE);

        if (owner != null) {
            View identity = root.findViewById(R.id.publicManagerIdentity);
            identity.setBackgroundResource(R.drawable.bg_final_profile_surface);
            identity.setOnClickListener(v -> {
                dismiss();
                activity.startActivity(ProfileInfoActivity.createManagerEditIntent(activity, owner));
            });
        } else {
            root.findViewById(R.id.publicManagerEdit).setVisibility(View.GONE);
        }

        View history = root.findViewById(R.id.publicManagerHistory);
        View info = root.findViewById(R.id.publicManagerTemperatureInfo);
        if (owner != null && result.completedCount() != null) {
            info.setPaddingRelative(info.getPaddingStart(), info.getPaddingTop(), info.getPaddingEnd(), 0);
            TextView completed = root.findViewById(R.id.publicManagerCompleted);
            completed.setText(activity.getString(R.string.public_manager_count, result.completedCount()));
            history.setOnClickListener(v -> {
                dismiss();
                activity.startActivity(ManagerHistoryActivity.createIntent(activity));
            });
        } else {
            history.setVisibility(View.GONE);
        }

        Double value = result.temperature();
        String temperature = value == null ? activity.getString(R.string.public_manager_temperature_unknown)
                : activity.getString(R.string.public_manager_temperature, value);
        ((TextView) root.findViewById(R.id.publicManagerTemperature)).setText(temperature);
        View gauge = root.findViewById(R.id.publicManagerGauge);
        ((LinearLayout.LayoutParams) gauge.getLayoutParams()).weight = gaugeWeight(value);
        info.setContentDescription(activity.getString(R.string.public_manager_temperature_description, temperature));
        info.setOnClickListener(v -> {
            if (explanation != null && explanation.isShowing()) return;
            BottomSheetDialog dialog = new BottomSheetDialog(activity);
            explanation = dialog;
            View body = DialogContent.inflate(activity.getLayoutInflater(), R.layout.sheet_public_temperature);
            body.findViewById(R.id.publicTemperatureConfirm).setOnClickListener(button -> dialog.dismiss());
            showSheet(dialog, body);
        });
    }

    // 완성본의 기준 온도(36.5도) 위치를 유지하며 양쪽 구간을 각각 선형으로 표시한다.
    static float gaugeWeight(Double value) {
        if (value == null || !Double.isFinite(value) || value <= 0) return 0;
        float base = 0.7692f;
        if (value <= 36.5) return (float) (base * value / 36.5);
        return (float) (base + (1 - base) * (Math.min(value, 99.9) - 36.5) / (99.9 - 36.5));
    }

    static String joinedDate(String date) {
        if (date == null || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return null;
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA);
        parser.setLenient(false);
        try {
            return new SimpleDateFormat("yy.MM.dd", Locale.KOREA).format(parser.parse(date));
        } catch (ParseException ignored) {
            return null;
        }
    }

    private static void showSheet(BottomSheetDialog dialog, View body) {
        dialog.setContentView(body);
        body.findViewById(R.id.closePublicManager).setOnClickListener(v -> dialog.dismiss());
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
        View surface = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (surface != null) surface.setBackgroundResource(R.drawable.bg_final_department_sheet);
    }

    public void dismiss() {
        if (explanation != null) explanation.dismiss();
        explanation = null;
        if (profile != null) {
            profile.setOnDismissListener(null);
            profile.dismiss();
            profile = null;
        }
    }
}
