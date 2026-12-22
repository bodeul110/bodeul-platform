package com.example.bodeul.ui.profile;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.common.FinalHomeNoticeBinder;
import com.example.bodeul.ui.home.ClientHomeNotice;
import com.example.bodeul.ui.home.ClientHomeNoticeProvider;
import com.example.bodeul.ui.manager.ManagerSupportActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;
import java.util.Collections;
import java.util.List;

/** 홈 바로보기와 달리 전체 목록에서는 글을 읽고 같은 위치로 돌아온다. */
final class GuidebookPage extends OnBackPressedCallback {
    private final ProfileInfoActivity host;
    private final LinearLayout content;
    private final ScrollView scroll;
    private List<ClientHomeNotice> articles = Collections.emptyList();
    private String role;
    private int selected;
    private int listOffset;
    private int articleOffset;

    GuidebookPage(ProfileInfoActivity host, @Nullable Bundle state) {
        super(false);
        this.host = host;
        content = host.content;
        scroll = host.findViewById(R.id.settingsDetailScroll);
        scroll.setSaveEnabled(false);
        host.findViewById(R.id.guidebookDivider).setVisibility(View.VISIBLE);
        int inset = DetailViews.dp(host, 10);
        content.setPadding(0, inset, 0, 0);
        host.getOnBackPressedDispatcher().addCallback(host, this);
        host.findViewById(R.id.buttonSettingsDetailBack).setOnClickListener(v -> {
            if (isEnabled()) handleOnBackPressed();
            else host.finish();
        });
        role = state == null ? "" : state.getString("book.role", "");
        selected = state == null ? -1 : state.getInt("book.article", -1);
        listOffset = state == null ? 0 : state.getInt("book.listOffset");
        articleOffset = state == null ? 0 : state.getInt("book.articleOffset");
    }

    void show(UserRole current) {
        articles = new ClientHomeNoticeProvider().createGuidebook(current);
        if (!role.equals(current.name())) {
            role = current.name();
            selected = -1;
            listOffset = 0;
            articleOffset = 0;
        }
        if (selected >= 0 && selected < articles.size()) showArticle(articles.get(selected));
        else showList();
    }

    void save(Bundle state) {
        rememberPosition();
        state.putString("book.role", role);
        state.putInt("book.article", selected);
        state.putInt("book.listOffset", listOffset);
        state.putInt("book.articleOffset", articleOffset);
    }

    void pause() {
        rememberPosition();
        setEnabled(false);
        ViewCompat.setAccessibilityPaneTitle(content, null);
        articles = Collections.emptyList();
    }

    private void rememberPosition() {
        if (articles.isEmpty()) return;
        if (selected < 0) listOffset = scroll.getScrollY();
        else articleOffset = scroll.getScrollY();
    }

    @Override public void handleOnBackPressed() {
        showList();
    }

    private void showList() {
        selected = -1;
        setEnabled(false);
        FinalHomeNoticeBinder.bind(host, content, articles, article -> {
            listOffset = scroll.getScrollY();
            articleOffset = 0;
            showArticle(article);
        });
        restorePosition(listOffset, host.getString(R.string.final_home_book));
    }

    private void showArticle(ClientHomeNotice article) {
        selected = articles.indexOf(article);
        setEnabled(true);
        content.removeAllViews();
        String title = host.getString(article.getTitleResId());
        TextView heading = DetailViews.text(content, title, R.style.FinalHomeTitle);
        heading.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        ViewCompat.setAccessibilityHeading(heading, true);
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
        restorePosition(articleOffset, title);
    }

    private void restorePosition(int offset, String title) {
        ViewCompat.setAccessibilityPaneTitle(content, title);
        View current = content.getChildAt(0);
        OneShotPreDrawListener.add(content, () -> {
            if (content.getChildAt(0) == current) scroll.scrollTo(0, offset);
        });
    }
}
