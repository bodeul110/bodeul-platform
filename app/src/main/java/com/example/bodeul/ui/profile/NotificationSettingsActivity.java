package com.example.bodeul.ui.profile;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import com.example.bodeul.R;
import com.example.bodeul.data.DeviceNotificationSettingsRepository;
import com.example.bodeul.data.NotificationSettingsRepository;
import com.example.bodeul.domain.model.User;
import java.util.function.Function;

public class NotificationSettingsActivity extends SettingsDetailActivity {
    private MemberChoicesFlow choices;
    private NotificationSettingsRepository notifications;
    private NotificationSettingsBinder binder;
    public static Intent createIntent(Context context) { return new Intent(context, NotificationSettingsActivity.class); }
    protected NotificationSettingsRepository provideNotificationSettings() { return new DeviceNotificationSettingsRepository(this); }
    @Override protected int titleResource() { return R.string.final_settings_notifications_title; }
    @Override protected void showUser(User user, int attempt) {
        notifications = provideNotificationSettings();
        ready();
        binder = new NotificationSettingsBinder(content, notifications.supportsHomeAlerts(), new NotificationSettingsBinder.Actions() {
            @Override public void reminder() { openSystem(NotificationSettingsRepository::reminderSettingsIntent); }
            @Override public void match() { openSystem(NotificationSettingsRepository::matchSettingsIntent); }
            @Override public void arrival() { openSystem(NotificationSettingsRepository::arrivalSettingsIntent); }
            @Override public void chat() { openSystem(NotificationSettingsRepository::chatSettingsIntent); }
            @Override public void system() { openSystem(NotificationSettingsRepository::appSettingsIntent); }
            @Override public void unavailable(int title) {
                if (!isCurrent(attempt)) return;
                if (choices != null && title == R.string.final_settings_notification_marketing) {
                    choices.toggle(com.example.bodeul.domain.model.MemberChoices.Field.PROMOTIONS);
                } else message(title, R.string.final_settings_notification_pending);
            }
        });
        if (com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW && auth.isFirebaseBacked()) {
            choices = new MemberChoicesFlow(this, attempt, user.getId(), binder::choices);
            choices.load();
        }
        refreshChannels();
    }
    @Override protected void onResume() { super.onResume(); refreshChannels(); }
    @Override protected void onPrivateStateCleared() { binder = null; notifications = null; choices = null; }
    private void refreshChannels() {
        if (binder != null && notifications != null && user != null) {
            binder.bindChannels(notifications);
        }
    }
    private void openSystem(Function<NotificationSettingsRepository, Intent> destination) {
        if (notifications == null || user == null) return;
        try { startActivity(destination.apply(notifications)); }
        catch (ActivityNotFoundException | SecurityException error) {
            message(R.string.final_settings_notifications_title, R.string.final_profile_notification_unavailable);
        }
    }
}
