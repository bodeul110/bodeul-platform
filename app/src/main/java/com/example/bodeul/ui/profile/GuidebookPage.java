package com.example.bodeul.ui.profile;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.FinalHomeNoticeBinder;
import com.example.bodeul.ui.home.ClientHomeNotice;
import com.example.bodeul.ui.home.ClientHomeNoticeProvider;
import com.example.bodeul.ui.manager.ManagerSupportActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;
import java.util.List;

final class GuidebookPage extends ProfileReadingPage<ClientHomeNotice> {
    GuidebookPage(ProfileInfoActivity host, @Nullable Bundle state) {
        super(host, state);
        host.findViewById(R.id.guidebookDivider).setVisibility(View.VISIBLE);
        content.setPadding(0, DetailViews.dp(host, 10), 0, 0);
    }

    @Override List<ClientHomeNotice> load(UserRole role) {
        return new ClientHomeNoticeProvider().createGuidebook(role);
    }

    @Override void renderList() {
        FinalHomeNoticeBinder.bind(host, content, articles, this::open);
    }

    @Override String renderArticle(ClientHomeNotice article) {
        String title = host.getString(article.getTitleResId());
        TextView heading = (TextView) host.getLayoutInflater().inflate(
                R.layout.item_guidebook_title, content, false);
        heading.setText(title);
        ViewCompat.setAccessibilityHeading(heading, true);
        content.addView(heading);
        DetailViews.space(content, 8);
        DetailViews.muted(DetailViews.text(content, host.getString(article.getEyebrowResId()), R.style.FinalSettingsValue));
        DetailViews.space(content, 20);
        DetailViews.line(content);
        DetailViews.space(content, 20);
        DetailViews.text(content, host.getString(article.getBodyResId()), R.style.FinalProfileBody);
        boolean manager = host.user.getRole() == UserRole.MANAGER;
        if (article.getBodyResId() == R.string.client_home_notice_prepare_body
                || article.getBodyResId() == R.string.final_manager_notice_prepare_body) {
            DetailViews.space(content, 16);
            DetailViews.text(content, host.getString(manager ? R.string.final_manager_overview_body
                    : R.string.client_home_service_intro_dialog_body), R.style.FinalProfileBody);
        }
        DetailViews.space(content, 28);
        DetailViews.action(content, R.string.final_home_support, () -> host.startActivity(manager
                ? ManagerSupportActivity.createIntent(host) : ClientSupportActivity.createIntent(host, null)));
        return title;
    }
}
