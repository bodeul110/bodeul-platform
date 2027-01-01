package com.example.bodeul.firebase;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import androidx.core.app.NotificationCompat;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.DeviceNotificationSettingsRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.data.firebase.FirebaseSupport;
import com.example.bodeul.domain.model.AppointmentAlertWindow;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.notifications.AppointmentInboxActivity;
import com.example.bodeul.util.NotificationPermissionSupport;
import java.util.List;

/** 홈과 시스템 백그라운드 작업은 같은 신호 처리·중복 제거 기준을 적용한다. */
public final class HomeAppointmentAlerts {
    public static final String MATCH = "bodeul_home_match";
    public static final String REMINDER = "bodeul_home_reminder";
    static final String PROGRESS = "bodeul_inbox_progress";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private String activeUid;

    public static boolean supported(Context context) {
        return BuildConfig.INTEGRATED_PREVIEW && FirebaseSupport.isConfigured(context);
    }

    public void start(Context context, User user) {
        // 같은 홈에서 프로필·일정이 따로 도착해 화면을 다시 그려도 조회 주기는 하나만 유지한다.
        if (activeUid != null && activeUid.equals(user.getId())) return;
        stop();
        if (!supported(context)) return;
        if (!user.getId().equals(AppointmentAlertJob.currentUid(context))) return;
        AppointmentAlertJob.start(context);
        activeUid = user.getId();
        load(context.getApplicationContext(), user, generation);
    }

    public void stop() {
        activeUid = null;
        generation++;
        handler.removeCallbacksAndMessages(null);
    }

    private void load(Context context, User user, int attempt) {
        if (!AppointmentAlertJob.enabled(context) || !user.getId().equals(AppointmentAlertJob.currentUid(context))) return;
        long requestedAt = System.currentTimeMillis();
        ServiceLocator.provideBookingRepository(context).getAppointmentNotices(user, new RepositoryCallback<>() {
            @Override public void onSuccess(List<AppointmentNotice> notices) {
                if (attempt != generation) return;
                AppointmentAlertJob.accept(context, user.getId(), notices, requestedAt);
                handler.postDelayed(() -> load(context, user, attempt), 60_000L);
            }

            @Override public void onError(String ignored) {
                if (attempt == generation) handler.postDelayed(() -> load(context, user, attempt), 120_000L);
            }
        });
    }

    static void display(Context context, AppointmentAlertWindow.Plan plan) {
        var channels = new DeviceNotificationSettingsRepository(context);
        if (plan.match() && channels.isMatchEnabled()) show(context, MATCH);
        if (plan.reminder() && channels.isReminderEnabled()) show(context, REMINDER);
        if (plan.progress() && channels.isArrivalEnabled()) show(context, PROGRESS);
    }

    public static void ensureChannel(Context context, String channel) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(channel) != null) return;
        manager.createNotificationChannel(new NotificationChannel(channel, context.getString(title(channel)),
                NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static int title(String channel) {
        if (PROGRESS.equals(channel)) return R.string.final_settings_notification_progress;
        return MATCH.equals(channel) ? R.string.final_settings_notification_matching
                : R.string.final_settings_notification_reminder;
    }

    private static void show(Context context, String channel) {
        String delivery = PROGRESS.equals(channel) ? CompanionArrivalNotifier.CHANNEL_ID : channel;
        if (PROGRESS.equals(channel)) CompanionArrivalNotifier.createChannelIfNeeded(context);
        else ensureChannel(context, channel);
        PendingIntent destination = PendingIntent.getActivity(context, channel.hashCode(),
                AppointmentInboxActivity.createIntent(context), PendingIntent.FLAG_IMMUTABLE);
        var message = new NotificationCompat.Builder(context, delivery)
                .setContentTitle(context.getString(title(channel)))
                .setContentText(context.getString(PROGRESS.equals(channel) ? R.string.home_alert_progress
                        : MATCH.equals(channel) ? R.string.home_alert_match : R.string.home_alert_due))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(destination)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000L)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET);
        NotificationPermissionSupport.notifyIfPermitted(context, channel.hashCode(), message.build());
    }
}
