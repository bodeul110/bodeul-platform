package com.example.bodeul.ui.chat;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import java.util.List;

final class ChatRoomsBinder {
    interface Listener {
        void select(ChatRoomDirectory.Filter filter);
        void search(String query);
        void open(String id);
        void retry();
    }
    private final LinearLayout list;
    private final TextView unreadTab;
    private final boolean available;
    private final UserRole role;
    private final Listener listener;
    ChatRoomsBinder(LinearLayout root, UserRole role, ChatRoomDirectory.Filter filter, String query,
                    boolean available, Listener listener) {
        this.role = role;
        this.available = available;
        this.listener = listener;
        Context c = root.getContext();
        int[] labels = {R.string.batch_all, R.string.batch_chat_unread, R.string.batch_chat_active, R.string.batch_progress_done};
        LinearLayout tabs = DetailViews.filters(root, labels, filter.ordinal(), true,
                i -> listener.select(ChatRoomDirectory.Filter.values()[i]));
        if (compact(c)) {
            for (int i = 0; i < tabs.getChildCount(); i++) {
                tabs.getChildAt(i).setPadding(DetailViews.dp(c, 3), DetailViews.dp(c, 6),
                        DetailViews.dp(c, 3), DetailViews.dp(c, 6));
            }
        }
        unreadTab = (TextView) tabs.getChildAt(ChatRoomDirectory.Filter.UNREAD.ordinal());
        DetailViews.space(root, 16);
        root.setFocusableInTouchMode(true);
        LayoutInflater.from(c).inflate(R.layout.view_chat_room_search, root, true);
        EditText search = root.findViewById(R.id.batchRoomSearch);
        View clear = root.findViewById(R.id.clearChatRoomSearch);
        if (compact(c)) search.setHint(R.string.batch_chat_search_small);
        search.setText(query);
        search.setSelection(query.length());
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        clear.setOnClickListener(v -> search.setText(""));
        DetailViews.space(root, 12);
        list = DetailViews.column(root, false);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void afterTextChanged(Editable s) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                listener.search(s.toString());
            }
        });
    }
    void render(List<ChatRoomDirectory.Room> rooms, ChatRoomDirectory.Filter filter, String query) {
        list.removeAllViews();
        Context c = list.getContext();
        boolean hasUnread = false;
        for (ChatRoomDirectory.Room room : rooms) {
            if (room.unread) { hasUnread = true; break; }
        }
        showUnread(unreadTab, hasUnread);
        if (!available && filter == ChatRoomDirectory.Filter.UNREAD) {
            DetailViews.space(list, 32);
            DetailViews.text(list, c.getString(R.string.batch_chat_unread_unavailable), R.style.FinalProfileBody);
            DetailViews.action(list, R.string.final_profile_retry, listener::retry);
            return;
        }
        List<ChatRoomDirectory.Room> filtered = ChatRoomDirectory.filter(rooms, filter, query);
        if (filtered.isEmpty()) {
            DetailViews.space(list, 32);
            int empty = !query.trim().isEmpty() ? R.string.batch_chat_no_match
                    : filter == ChatRoomDirectory.Filter.UNREAD ? R.string.batch_chat_unread_empty
                    : R.string.batch_chat_no_rooms;
            DetailViews.muted(DetailViews.text(list, c.getString(empty), R.style.FinalProfileBody));
        }
        long now = System.currentTimeMillis();
        for (ChatRoomDirectory.Room room : filtered) {
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = DetailViews.dp(c, 12);
            row.setPadding(0,pad,0,pad);
            list.addView(row,-1,-2);
            ImageView avatar = new ImageView(c);
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            avatar.setBackgroundResource(R.drawable.bg_batch_profile_circle);
            avatar.setImageResource(R.drawable.bodeul_final_profile_avatar);
            int inset = DetailViews.dp(c, 8);
            avatar.setPadding(inset, inset, inset, inset);
            row.addView(avatar, DetailViews.dp(c, 48), DetailViews.dp(c, 48));
            LinearLayout body = new LinearLayout(c);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(pad,0,0,0);
            row.addView(body,new LinearLayout.LayoutParams(0,-2,1));
            String heading = room.counterpart.isEmpty() ? room.hospital : room.counterpart;
            TextView name = DetailViews.text(body, heading.isEmpty() ? c.getString(R.string.batch_reservation) : heading,
                    R.style.FinalSettingsLabel);
            name.setTextSize(16);
            name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
            if (room.unread) {
                name.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
                showUnread(name, true);
            }
            if (!room.hospital.isEmpty() && !room.counterpart.isEmpty())
                DetailViews.muted(DetailViews.text(body, room.hospital, R.style.FinalSettingsValue));
            TextView status = DetailViews.text(body,c.getString(room.status == AppointmentStatus.IN_PROGRESS ? R.string.batch_progress_now :
                    room.status == AppointmentStatus.COMPLETED ? R.string.batch_progress_done : R.string.batch_chat_matched),R.style.FinalSettingsValue);
            if (room.status == AppointmentStatus.IN_PROGRESS) status.setTextColor(ContextCompat.getColor(c, R.color.final_text_accent_accessible));
            else DetailViews.muted(status);
            if (room.lastMessageAtMillis > 0) {
                boolean narrow = compact(c);
                TextView time = DetailViews.text(narrow ? body : row, elapsed(c, now, room.lastMessageAtMillis), R.style.FinalSettingsValue);
                DetailViews.muted(time);
                if (!narrow) {
                    time.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                    time.setPadding(pad, 0, 0, 0);
                }
            }
            if (role == UserRole.GUARDIAN) DetailViews.muted(DetailViews.text(body,c.getString(R.string.batch_chat_guardian),R.style.FinalSettingsValue));
            android.util.TypedValue touch = new android.util.TypedValue();
            if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, touch, true)) {
                row.setForeground(ContextCompat.getDrawable(c, touch.resourceId));
            }
            row.setFocusable(true);
            row.setOnClickListener(v -> listener.open(room.id));
            DetailViews.line(list);
        }
    }

    private static boolean compact(Context c) {
        return c.getResources().getConfiguration().fontScale > 1.3f
                || c.getResources().getConfiguration().screenWidthDp < 360;
    }

    private static void showUnread(TextView label, boolean unread) {
        Context c = label.getContext();
        label.setCompoundDrawablePadding(DetailViews.dp(c, 4));
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, unread ? R.drawable.bg_chat_unread_dot : 0, 0);
        ViewCompat.setStateDescription(label, unread ? c.getString(R.string.batch_chat_unread_new) : null);
    }

    private static String elapsed(Context c, long now, long sent) {
        long minutes = Math.max(0, now - sent) / 60_000;
        if (minutes == 0) return c.getString(R.string.batch_chat_now);
        if (minutes < 60) return c.getString(R.string.batch_chat_minutes, minutes);
        if (minutes < 1440) return c.getString(R.string.batch_chat_hours, minutes / 60);
        return c.getString(R.string.batch_chat_days, minutes / 1440);
    }
}
