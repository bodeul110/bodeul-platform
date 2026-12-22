package com.example.bodeul.ui.profile;

import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.manager.ManagerSupportActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;

import java.util.List;

final class NoticePage extends ProfileReadingPage<AppNotice> {
    private static final int[] FILTERS = {R.string.batch_all, R.string.batch_notice, R.string.batch_update,
            R.string.batch_event, R.string.batch_other};
    private int filter;

    NoticePage(ProfileInfoActivity host, @Nullable Bundle state) {
        super(host, state);
        filter = state == null ? 0 : state.getInt("notice.filter", 0);
        if (filter < 0 || filter >= FILTERS.length) filter = 0;
    }

    @Override List<AppNotice> load(UserRole role) { return AppNotice.forRole(role); }

    @Override void resetFilter() { filter = 0; }

    @Override void save(Bundle state) {
        super.save(state);
        state.putInt("notice.filter", filter);
    }

    @Override void pause() {
        super.pause();
        host.findViewById(R.id.settingsDetailTitle).setVisibility(View.VISIBLE);
    }

    @Override void renderList() {
        host.findViewById(R.id.settingsDetailTitle).setVisibility(View.VISIBLE);
        LinearLayout rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        DetailViews.filters(content, FILTERS, filter, index -> {
            filter = index;
            rows.removeAllViews();
            renderRows(rows);
        });
        content.addView(rows, -1, -2);
        renderRows(rows);
        DetailViews.space(content, 20);
        boolean manager = host.user.getRole() == UserRole.MANAGER;
        DetailViews.action(content, R.string.final_profile_support, () -> host.startActivity(manager
                ? ManagerSupportActivity.createIntent(host) : ClientSupportActivity.createIntent(host)));
    }

    private void renderRows(LinearLayout rows) {
        int inset = DetailViews.dp(host, 19);
        for (AppNotice notice : articles) {
            if (filter != 0 && FILTERS[filter] != notice.category()) continue;
            LinearLayout row = DetailViews.column(rows, false);
            row.setPadding(0, inset, 0, inset);
            row.setFocusable(true);
            TypedValue background = new TypedValue();
            if (host.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true)) {
                row.setBackgroundResource(background.resourceId);
            }
            header(row, notice, false);
            row.setOnClickListener(v -> open(notice));
            DetailViews.line(rows);
        }
        if (rows.getChildCount() == 0) {
            DetailViews.space(rows, 28);
            String message = FILTERS[filter] == R.string.batch_event ? host.getString(R.string.notice_event_empty)
                    : host.getString(R.string.notice_empty, host.getString(FILTERS[filter]));
            TextView label = DetailViews.text(rows, message, R.style.FinalProfileBody);
            DetailViews.muted(label);
            label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
    }

    private void header(LinearLayout parent, AppNotice notice, boolean reading) {
        TextView category = DetailViews.text(parent, host.getString(notice.category()), R.style.FinalSettingsValue);
        category.setTextSize(13);
        category.setTextColor(host.getColor(R.color.final_text_accent_accessible));
        DetailViews.space(parent, 4);
        TextView title = DetailViews.text(parent, host.getString(notice.title()), R.style.FinalHomeTitle);
        title.setTextSize(reading ? 20 : 14);
        ViewCompat.setAccessibilityHeading(title, reading);
        if (!notice.date().isEmpty()) {
            DetailViews.space(parent, 10);
            TextView date = DetailViews.text(parent, notice.date(), R.style.FinalSettingsValue);
            date.setTextSize(13);
            DetailViews.muted(date);
        }
    }

    @Override String renderArticle(AppNotice notice) {
        host.findViewById(R.id.settingsDetailTitle).setVisibility(View.INVISIBLE);
        header(content, notice, true);
        DetailViews.space(content, 20);
        DetailViews.line(content);
        DetailViews.space(content, 20);
        ImageView cover = new ImageView(host);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cover.setAdjustViewBounds(true);
        cover.setImageResource(R.drawable.bodeul_final_notice_cover);
        content.addView(cover, -1, -2);
        DetailViews.space(content, 20);
        TextView body = DetailViews.text(content, host.getString(notice.body()), R.style.FinalProfileBody);
        body.setTextSize(15);
        body.setLineSpacing(DetailViews.dp(host, 3), 1);
        return host.getString(notice.title());
    }
}
