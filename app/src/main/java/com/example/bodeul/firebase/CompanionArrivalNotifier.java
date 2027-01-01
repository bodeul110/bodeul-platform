package com.example.bodeul.firebase;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import com.example.bodeul.R;
import com.example.bodeul.util.NotificationPermissionSupport;

/** 귀가 알림에는 예약 식별자, 실제 위치, 전달사항을 싣지 않는다. */
public final class CompanionArrivalNotifier {
    public static final String CHANNEL_ID = "bodeul_companion_arrival";
    private CompanionArrivalNotifier() {}

    public static void createChannelIfNeeded(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) return;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.final_settings_arrival_channel), NotificationManager.IMPORTANCE_DEFAULT));
    }

    static void show(Context context) {
        createChannelIfNeeded(context);
        var message = new NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.final_check_arrival_title))
                .setContentText(context.getString(R.string.final_check_arrival_body)).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE);
        Intent home = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (home != null) message.setContentIntent(PendingIntent.getActivity(context, 0, home, PendingIntent.FLAG_IMMUTABLE));
        NotificationPermissionSupport.notifyIfPermitted(context, CHANNEL_ID.hashCode(), message.build());
    }
}
