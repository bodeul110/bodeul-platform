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

/** 통합 검수 앱의 홈이 보일 때만 서버에서 현재 계정에 허용한 알림을 확인한다. */
public final class HomeAppointmentAlerts {
    public static final String MATCH = "bodeul_home_match";
    public static final String REMINDER = "bodeul_home_reminder";
    private static final AppointmentAlertWindow WINDOW = new AppointmentAlertWindow();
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
        activeUid = user.getId();
        load(context.getApplicationContext(), user, generation);
    }

    public void stop() {
        activeUid = null;
        generation++;
        handler.removeCallbacksAndMessages(null);
    }

    private void load(Context context, User user, int attempt) {
        DeviceNotificationSettingsRepository channels = new DeviceNotificationSettingsRepository(context);
        if (!channels.isReminderEnabled() && !channels.isMatchEnabled()) return;
        ServiceLocator.provideBookingRepository(context).getAppointmentNotices(user, new RepositoryCallback<>() {
            @Override public void onSuccess(List<AppointmentNotice> notices) {
                if (attempt != generation) return;
                AppointmentAlertWindow.Alerts alerts = WINDOW.take(user.getId(), notices, System.currentTimeMillis());
                if (alerts.match() && channels.isMatchEnabled()) show(context, MATCH);
                if (alerts.reminder() && channels.isReminderEnabled()) show(context, REMINDER);
                handler.postDelayed(() -> load(context, user, attempt), 60_000L);
            }

            // 연결 실패 또는 계정 변경 시에는 다음 홈 진입 전까지 중단한다.
            @Override public void onError(String ignored) {}
        });
    }

    public static void ensureChannel(Context context, String channel) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(channel) != null) return;
        manager.createNotificationChannel(new NotificationChannel(channel, context.getString(title(channel)),
                NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static int title(String channel) {
        return MATCH.equals(channel) ? R.string.final_settings_notification_matching
                : R.string.final_settings_notification_reminder;
    }

    private static void show(Context context, String channel) {
        ensureChannel(context, channel);
        PendingIntent destination = PendingIntent.getActivity(context, channel.hashCode(),
                AppointmentInboxActivity.createIntent(context), PendingIntent.FLAG_IMMUTABLE);
        var message = new NotificationCompat.Builder(context, channel)
                .setContentTitle(context.getString(title(channel)))
                .setContentText(context.getString(MATCH.equals(channel) ? R.string.home_alert_match : R.string.home_alert_due))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(destination)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000L)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET);
        NotificationPermissionSupport.notifyIfPermitted(context, channel.hashCode(), message.build());
    }
}
