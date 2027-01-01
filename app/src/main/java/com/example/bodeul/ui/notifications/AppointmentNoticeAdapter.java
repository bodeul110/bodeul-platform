package com.example.bodeul.ui.notifications;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.UserRole;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

final class AppointmentNoticeAdapter extends BaseAdapter {
    private final List<AppointmentNotice> notices;
    private final UserRole role;
    private final SimpleDateFormat day = format("M월 d일 HH:mm");
    private final SimpleDateFormat stamp = format("yy.MM.dd HH:mm");

    AppointmentNoticeAdapter(List<AppointmentNotice> notices, UserRole role) {
        this.notices = notices;
        this.role = role;
    }

    private static SimpleDateFormat format(String pattern) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, Locale.KOREA);
        formatter.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        return formatter;
    }

    @Override public int getCount() { return notices.size(); }
    @Override public AppointmentNotice getItem(int position) { return notices.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View existing, ViewGroup parent) {
        Context context = parent.getContext();
        View row = existing != null ? existing
                : LayoutInflater.from(context).inflate(R.layout.item_appointment_notice, parent, false);
        AppointmentNotice item = getItem(position);
        String when = day.format(new Date(item.appointmentAtMillis()));
        String category = context.getString(switch (item.kind()) {
            case MATCHED, MATCH_HISTORY, RELEASED, PREVIEW_DEPOSIT_DUE,
                 PREVIEW_DEPOSIT_EXPIRED, PREVIEW_MATCH_EXPIRED, CANCELED -> R.string.inbox_match;
            case STARTED, CARE_ENDED, COMPLETED, PREVIEW_SETTLED -> R.string.inbox_care;
        });
        String message = switch (item.kind()) {
            case MATCHED, MATCH_HISTORY -> context.getString(role == UserRole.MANAGER
                    ? R.string.inbox_matched_manager : R.string.inbox_matched, when);
            case RELEASED -> context.getString(R.string.inbox_released, when);
            case PREVIEW_DEPOSIT_EXPIRED -> context.getString(R.string.inbox_deposit_expired, when);
            case PREVIEW_MATCH_EXPIRED -> context.getString(R.string.inbox_match_expired, when);
            case PREVIEW_SETTLED -> context.getString(R.string.inbox_preview_settled, when);
            case PREVIEW_DEPOSIT_DUE -> context.getString(R.string.inbox_deposit_due,
                    when, day.format(new Date(item.deadlineMillis())));
            case CANCELED -> context.getString(R.string.inbox_canceled, when);
            case STARTED -> context.getString(R.string.inbox_started, when);
            case CARE_ENDED -> context.getString(R.string.inbox_ended, when);
            case COMPLETED -> context.getString(R.string.inbox_completed, when);
        };
        String time = stamp.format(new Date(item.occurredAtMillis()));
        ((TextView) row.findViewById(R.id.noticeCategory)).setText(category);
        ((TextView) row.findViewById(R.id.noticeMessage)).setText(message);
        ((TextView) row.findViewById(R.id.noticeTime)).setText(time);
        row.setContentDescription(category + ", " + message + ", " + time);
        return row;
    }
}
