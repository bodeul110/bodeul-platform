package com.example.bodeul.ui.profile;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.data.NotificationSettingsRepository;

final class NotificationSettingsBinder {
    interface Actions { void reminder(); void match(); void arrival(); void chat(); void system(); void unavailable(int title); }
    private final LinearLayout parent;
    private final View reminderRow;
    private final View matchRow;
    private final View arrivalRow;
    private final View chatRow;

    NotificationSettingsBinder(LinearLayout parent, boolean homeAlerts, Actions actions) {
        this.parent = parent;
        if (homeAlerts) {
            reminderRow = addRow(R.string.final_settings_notification_reminder, R.string.home_alert_reminder_description);
            reminderRow.findViewById(R.id.notificationSettingSwitch).setOnClickListener(v -> actions.reminder());
            matchRow = addRow(R.string.final_settings_notification_matching, R.string.home_alert_match_description);
            matchRow.findViewById(R.id.notificationSettingSwitch).setOnClickListener(v -> actions.match());
        } else {
            reminderRow = matchRow = null;
            addPending(R.string.final_settings_notification_reminder, R.string.final_settings_notification_reminder_body, actions);
            addPending(R.string.final_settings_notification_matching, R.string.final_settings_notification_matching_body, actions);
        }
        arrivalRow = addRow(R.string.final_settings_notification_progress, R.string.final_settings_notification_progress_body);
        arrivalRow.findViewById(R.id.notificationSettingSwitch).setOnClickListener(v -> actions.arrival());
        chatRow = addRow(R.string.final_settings_notification_chat, R.string.final_settings_notification_chat_body);
        chatRow.findViewById(R.id.notificationSettingSwitch).setOnClickListener(v -> actions.chat());
        addPending(R.string.final_settings_notification_marketing, R.string.final_settings_notification_marketing_body, actions);
        View footer = LayoutInflater.from(parent.getContext()).inflate(R.layout.include_notification_settings_footer, parent, false);
        footer.findViewById(R.id.buttonSystemNotifications).setOnClickListener(view -> actions.system());
        parent.addView(footer);
    }
    void bindChannels(NotificationSettingsRepository settings) {
        if (reminderRow != null) {
            bindChannel(reminderRow, R.string.final_settings_notification_reminder, settings.isReminderEnabled());
            bindChannel(matchRow, R.string.final_settings_notification_matching, settings.isMatchEnabled());
        }
        bindChannel(arrivalRow, R.string.final_settings_arrival_channel, settings.isArrivalEnabled());
        bindChannel(chatRow, R.string.final_settings_notification_chat, settings.isChatEnabled());
    }
    private void bindChannel(View row, int label, boolean enabled) {
        int state = enabled ? R.string.final_settings_notification_on : R.string.final_settings_notification_off;
        ImageButton button = row.findViewById(R.id.notificationSettingSwitch);
        button.setImageResource(enabled ? R.drawable.final_settings_switch_on : R.drawable.final_settings_switch_off);
        button.setContentDescription(parent.getContext().getString(R.string.final_settings_notification_action,
                parent.getContext().getString(label), parent.getContext().getString(state)));
        ((TextView) row.findViewById(R.id.notificationSettingState)).setText(state);
    }
    private void addPending(int title, int description, Actions actions) {
        View row = addRow(title, description);
        ((TextView) row.findViewById(R.id.notificationSettingState)).setText(R.string.final_settings_link_pending);
        ImageButton button = row.findViewById(R.id.notificationSettingSwitch);
        button.setAlpha(0.45f);
        button.setContentDescription(parent.getContext().getString(R.string.final_settings_notification_pending_action,
                parent.getContext().getString(title)));
        button.setOnClickListener(view -> actions.unavailable(title));
    }
    private View addRow(int title, int description) {
        View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_notification_setting, parent, false);
        ((TextView) row.findViewById(R.id.notificationSettingTitle)).setText(title);
        ((TextView) row.findViewById(R.id.notificationSettingDescription)).setText(description);
        parent.addView(row);
        return row;
    }
}
