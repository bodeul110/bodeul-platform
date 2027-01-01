package com.example.bodeul.data;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import com.example.bodeul.firebase.CompanionArrivalNotifier;
import com.example.bodeul.firebase.CompanionChatPushNotifier;
import com.example.bodeul.firebase.HomeAppointmentAlerts;
import com.example.bodeul.util.NotificationPermissionSupport;

public final class DeviceNotificationSettingsRepository implements NotificationSettingsRepository {
    private final Context context;
    public DeviceNotificationSettingsRepository(Context context) { this.context = context.getApplicationContext(); }

    @Override public boolean supportsHomeAlerts() { return HomeAppointmentAlerts.supported(context); }
    @Override public boolean isReminderEnabled() { return isEnabled(HomeAppointmentAlerts.REMINDER); }
    @Override public boolean isMatchEnabled() { return isEnabled(HomeAppointmentAlerts.MATCH); }
    @Override public Intent reminderSettingsIntent() { return homeSettingsIntent(HomeAppointmentAlerts.REMINDER); }
    @Override public Intent matchSettingsIntent() { return homeSettingsIntent(HomeAppointmentAlerts.MATCH); }
    private Intent homeSettingsIntent(String channel) {
        return channelSettingsIntent(channel, () -> HomeAppointmentAlerts.ensureChannel(context, channel));
    }

    @Override public boolean isArrivalEnabled() {
        return isEnabled(CompanionArrivalNotifier.CHANNEL_ID);
    }

    @Override public boolean isChatEnabled() {
        return isEnabled(CompanionChatPushNotifier.CHANNEL_ID);
    }

    private boolean isEnabled(String channelId) {
        if (!NotificationPermissionSupport.canPostNotifications(context)) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        NotificationChannel channel = manager.getNotificationChannel(channelId);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    @Override public Intent arrivalSettingsIntent() {
        return channelSettingsIntent(CompanionArrivalNotifier.CHANNEL_ID,
                () -> CompanionArrivalNotifier.createChannelIfNeeded(context));
    }

    @Override public Intent chatSettingsIntent() {
        return channelSettingsIntent(CompanionChatPushNotifier.CHANNEL_ID,
                () -> CompanionChatPushNotifier.createChannelIfNeeded(context));
    }

    private Intent channelSettingsIntent(String channelId, Runnable createIfNeeded) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !NotificationPermissionSupport.canPostNotifications(context)) {
            return appSettingsIntent();
        }
        // 최초 푸시 전에도 같은 채널을 연다. 기존 채널의 사용자 설정은 덮어쓰지 않는다.
        createIfNeeded.run();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(channelId) == null) return appSettingsIntent();
        return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId);
    }
    @Override public Intent appSettingsIntent() { return NotificationPermissionSupport.createNotificationSettingsIntent(context); }
}
