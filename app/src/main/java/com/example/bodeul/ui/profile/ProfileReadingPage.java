package com.example.bodeul.ui.profile;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import java.util.Collections;
import java.util.List;

/** 역할이 바뀌면 이전 글을 비우고, 같은 역할에서는 목록과 본문의 위치를 따로 복원한다. */
abstract class ProfileReadingPage<T> extends OnBackPressedCallback {
    final ProfileInfoActivity host;
    final LinearLayout content;
    private final ScrollView scroll;
    List<T> articles = Collections.emptyList();
    private String role;
    private int selected;
    private int listOffset;
    private int articleOffset;

    ProfileReadingPage(ProfileInfoActivity host, @Nullable Bundle state) {
        super(false);
        this.host = host;
        content = host.content;
        scroll = host.findViewById(R.id.settingsDetailScroll);
        scroll.setSaveEnabled(false);
        host.getOnBackPressedDispatcher().addCallback(host, this);
        host.findViewById(R.id.buttonSettingsDetailBack).setOnClickListener(v -> {
            if (isEnabled()) handleOnBackPressed();
            else host.finish();
        });
        role = state == null ? "" : state.getString("reading.role", "");
        selected = state == null ? -1 : state.getInt("reading.article", -1);
        listOffset = state == null ? 0 : state.getInt("reading.listOffset");
        articleOffset = state == null ? 0 : state.getInt("reading.articleOffset");
    }

    final void show(UserRole current) {
        articles = load(current);
        if (!role.equals(current.name())) {
            role = current.name();
            resetFilter();
            selected = -1;
            listOffset = 0;
            articleOffset = 0;
        }
        if (selected >= 0 && selected < articles.size()) showArticle(articles.get(selected));
        else showList();
    }

    void save(Bundle state) {
        rememberPosition();
        state.putString("reading.role", role);
        state.putInt("reading.article", selected);
        state.putInt("reading.listOffset", listOffset);
        state.putInt("reading.articleOffset", articleOffset);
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

    abstract List<T> load(UserRole role);
    abstract void renderList();
    abstract String renderArticle(T article);
    void resetFilter() {}

    private void showList() {
        selected = -1;
        setEnabled(false);
        content.removeAllViews();
        renderList();
        restorePosition(listOffset, host.getString(host.titleResource()));
    }

    final void open(T article) {
        if (isEnabled() || !articles.contains(article)) return;
        listOffset = scroll.getScrollY();
        articleOffset = 0;
        showArticle(article);
    }

    private void showArticle(T article) {
        selected = articles.indexOf(article);
        setEnabled(true);
        content.removeAllViews();
        restorePosition(articleOffset, renderArticle(article));
    }

    private void restorePosition(int offset, String title) {
        ViewCompat.setAccessibilityPaneTitle(content, title);
        View current = content.getChildAt(0);
        OneShotPreDrawListener.add(content, () -> {
            if (content.getChildAt(0) == current) scroll.scrollTo(0, offset);
        });
    }
}
