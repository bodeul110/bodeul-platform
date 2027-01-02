package com.example.bodeul.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.domain.model.AppointmentAlertWindow;
import com.google.firebase.messaging.RemoteMessage;

import org.junit.Assume;
import org.junit.Test;

import java.util.LinkedHashMap;

/** 개발 기기에서 명시적으로 실행할 때만 합성 신호를 알림함까지 전달한다. */
public final class PreviewNotificationDisplayTest {
    @Test public void localSignalsReachOnlyTheirExpectedChannels() {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= 26 && BuildConfig.INTEGRATED_PREVIEW);
        Assume.assumeTrue("bodeul-dev".equals(
                InstrumentationRegistry.getArguments().getString("checkLocalNotifications")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        assertNotNull(manager);
        assertTrue("설정에서 보들 알림 허용이 필요합니다.", manager.areNotificationsEnabled());
        assertNotNull("앱 시작 시 문의 채널이 준비되어야 합니다.", manager.getNotificationChannel("clientSupportUpdates"));
        var chat = new CompanionChatPushPayload("qa-chat-only", "", "", "", "보들 검수", "채팅 표시 확인");
        var support = new ClientSupportPushPayload("qa-help-only", "", "보들 검수", "문의 답변 표시 확인");
        var expected = new LinkedHashMap<Integer, String>();
        expected.put(HomeAppointmentAlerts.MATCH.hashCode(), HomeAppointmentAlerts.MATCH);
        expected.put(HomeAppointmentAlerts.REMINDER.hashCode(), HomeAppointmentAlerts.REMINDER);
        expected.put(HomeAppointmentAlerts.PROGRESS.hashCode(), CompanionArrivalNotifier.CHANNEL_ID);
        expected.put(CompanionArrivalNotifier.CHANNEL_ID.hashCode(), CompanionArrivalNotifier.CHANNEL_ID);
        expected.put(chat.toNotificationId(), CompanionChatPushNotifier.CHANNEL_ID);
        expected.put(support.toNotificationId(), "clientSupportUpdates");
        assertEquals(6, expected.size());
        for (StatusBarNotification entry : manager.getActiveNotifications()) {
            assertTrue("기존 알림을 교체할 수 없습니다.", !expected.containsKey(entry.getId()));
        }
        try {
            HomeAppointmentAlerts.display(context, new AppointmentAlertWindow.Plan(true, true, true, Long.MAX_VALUE));
            // 실제 FCM을 발송하지 않고 수신 분기부터 Android 알림 채널까지 확인한다.
            BodeulFirebaseMessagingService receiver = new BodeulFirebaseMessagingService() {
                { attachBaseContext(context); }
            };
            receiver.onMessageReceived(new RemoteMessage.Builder("qa@local")
                    .addData("type", "companion_arrival").build());
            receiver.onMessageReceived(new RemoteMessage.Builder("qa@local")
                    .addData("type", "companion_chat_message")
                    .addData("appointmentRequestId", chat.getAppointmentRequestId())
                    .addData("title", chat.getTitle())
                    .addData("body", chat.getBody()).build());
            receiver.onMessageReceived(new RemoteMessage.Builder("qa@local")
                    .addData("type", "client_support_answered")
                    .addData("supportRequestId", support.getSupportRequestId()).build());
            var missing = new LinkedHashMap<>(expected);
            long until = SystemClock.elapsedRealtime() + 5000;
            do {
                for (StatusBarNotification entry : manager.getActiveNotifications()) {
                    String channel = missing.get(entry.getId());
                    if (channel == null || entry.getTag() != null) continue;
                    Notification notification = entry.getNotification();
                    assertEquals(channel, notification.getChannelId());
                    if (entry.getId() == CompanionArrivalNotifier.CHANNEL_ID.hashCode() || entry.getId() == support.toNotificationId()) {
                        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility);
                    }
                    assertNotNull(notification.contentIntent);
                    assertNotNull(notification.extras.getCharSequence(Notification.EXTRA_TEXT));
                    missing.remove(entry.getId());
                }
                if (missing.isEmpty()) break;
                SystemClock.sleep(100);
            } while (SystemClock.elapsedRealtime() < until);
            assertTrue("미표시 채널: " + missing.values(), missing.isEmpty());
        } finally {
            for (int id : expected.keySet()) manager.cancel(id);
        }
    }
}
