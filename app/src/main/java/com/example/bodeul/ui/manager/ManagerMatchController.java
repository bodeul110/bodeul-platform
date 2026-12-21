package com.example.bodeul.ui.manager;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.ManagerMatchOffer;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** 매니저가 직접 맡을 수 있는 요청만 관리한다. 관리자 배정을 포함한 내역·집계는 홈에서 유지한다. */
final class ManagerMatchController {
    private final View board;
    private final View navigation;
    private final ManagerRepository repository;
    private final ManagerMatchDetail detail;
    private final ManagerMatchPlaces places;
    private final ListView list;
    private final ScrollView calendar;
    private final TextView state;
    private final ImageButton toggle;
    private final OfferAdapter adapter = new OfferAdapter();
    private String uid;
    private int generation;
    private ManagerMatchSchedule schedule;
    private boolean calendarMode;
    private ManagerMatchFilter.Selection selection = ManagerMatchFilter.Selection.ALL;
    private String calendarDay;
    private ManagerMatchSheet filter;

    ManagerMatchController(View board, View details, View navigation, ManagerRepository repository,
            ManagerMatchPlaces.Search search, Runnable support, Runnable history, Consumer<Boolean> refresh) {
        this.board = board;
        this.navigation = navigation;
        this.repository = repository;
        insets(board, false);
        insets(details, true);
        places = new ManagerMatchPlaces(search);
        detail = new ManagerMatchDetail(details, repository, places, this::toggleDetail, refresh);
        list = board.findViewById(R.id.listMatchOffers);
        calendar = board.findViewById(R.id.scrollMatchCalendar);
        state = board.findViewById(R.id.textMatchState);
        toggle = board.findViewById(R.id.buttonMatchCalendar);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> detail.open(uid, adapter.getItem(position)));
        board.findViewById(R.id.buttonMatchHistory).setOnClickListener(v -> history.run());
        board.findViewById(R.id.buttonMatchDayHistory).setOnClickListener(v -> history.run());
        board.findViewById(R.id.buttonMatchSupport).setOnClickListener(v -> support.run());
        board.findViewById(R.id.buttonMatchRefresh).setOnClickListener(v -> refresh());
        board.findViewById(R.id.buttonMatchFilter).setOnClickListener(v -> filter());
        toggle.setOnClickListener(v -> {
            calendarMode = !calendarMode;
            render();
        });
    }

    private static void insets(View root, boolean fullHeight) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, window) -> {
            var bars = window.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, fullHeight ? bars.bottom : 0);
            return window;
        });
    }

    void show(String managerId) {
        if (managerId.equals(uid)) return;
        clear();
        uid = managerId;
        board.setVisibility(View.VISIBLE);
        ViewCompat.requestApplyInsets(board);
        refresh();
    }

    private void toggleDetail(boolean show) {
        board.setVisibility(show ? View.GONE : View.VISIBLE);
        navigation.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    boolean back() {
        if (detail.back()) return true;
        if (!calendarMode) return false;
        calendarMode = false;
        render();
        return true;
    }

    void clear() {
        if (uid == null) return;
        generation++;
        detail.clear();
        if (filter != null) filter.dialog.dismiss();
        filter = null;
        uid = null;
        schedule = null;
        places.clear();
        selection = ManagerMatchFilter.Selection.ALL;
        calendarDay = null;
        calendarMode = false;
        adapter.bind(Collections.emptyList());
        ManagerMatchCalendar.clear(calendar);
        showDay(null, null);
        calendar.scrollTo(0, 0);
        board.setVisibility(View.GONE);
    }

    void refresh() {
        if (uid == null) return;
        int attempt = ++generation;
        schedule = null;
        calendarMode = false;
        render();
        repository.getMatchOffers(uid, new RepositoryCallback<List<ManagerMatchOffer>>() {
            @Override public void onSuccess(List<ManagerMatchOffer> result) {
                if (attempt != generation) return;
                if (result == null) { onError(""); return; }
                schedule = new ManagerMatchSchedule(result);
                render();
            }
            @Override public void onError(String message) {
                if (attempt != generation) return;
                state.setText(ManagerRepository.MESSAGE_MATCH_APPROVAL.equals(message)
                        ? R.string.match_approved_only : R.string.match_unavailable);
                board.findViewById(R.id.buttonMatchRefresh).setEnabled(true);
            }
        });
    }

    private void filter() {
        if (schedule == null || filter != null) return;
        filter = new ManagerMatchSheet(board.getContext(), R.layout.sheet_match_filter);
        new ManagerMatchFilter(filter, schedule, places, selection, updated -> {
            selection = updated;
            calendarDay = updated.day();
            render();
        });
        filter.dialog.setOnDismissListener(dialog -> filter = null);
        filter.dialog.show();
    }

    private void render() {
        boolean ready = schedule != null;
        toggle.setEnabled(ready);
        toggle.setImageResource(calendarMode ? R.drawable.bodeul_final_match_list : R.drawable.bodeul_final_match_calendar);
        toggle.setContentDescription(board.getResources().getString(calendarMode ? R.string.match_list : R.string.match_calendar));
        boolean filtered = !ManagerMatchFilter.Selection.ALL.equals(selection);
        board.findViewById(R.id.layoutMatchFilter).setVisibility(calendarMode && !filtered ? View.GONE : View.VISIBLE);
        board.findViewById(R.id.buttonMatchFilter).setEnabled(ready);
        board.findViewById(R.id.buttonMatchRefresh).setEnabled(ready);
        list.setVisibility(calendarMode ? View.GONE : View.VISIBLE);
        calendar.setVisibility(calendarMode ? View.VISIBLE : View.GONE);
        if (!calendarMode) board.findViewById(R.id.buttonMatchHistory).setVisibility(View.VISIBLE);
        state.setVisibility(View.GONE);
        String label = ManagerMatchSchedule.display(selection.day(), board.getResources().getString(R.string.match_date_format));
        if (selection.time() != null) label = (label + " " + selection.time()).trim();
        if (selection.region() != null) {
            String area = selection.region().isEmpty() ? board.getResources().getString(R.string.match_region_unknown)
                    : selection.region();
            label = (area + " " + label).trim();
        }
        TextView activeFilter = board.findViewById(R.id.textMatchFilter);
        activeFilter.setText(label);
        activeFilter.setContentDescription(label.isEmpty() ? null
                : board.getResources().getString(R.string.match_filter_label, label));
        List<ManagerMatchOffer> visible = ready ? schedule.select(selection.day(), selection.time()) : Collections.emptyList();
        if (ready && selection.region() != null) {
            visible.removeIf(offer -> !places.matches(offer.getHospital(), selection.region()));
        }
        if (calendarMode && ready) {
            ManagerMatchSchedule dates = filtered ? new ManagerMatchSchedule(visible) : schedule;
            new ManagerMatchCalendar(calendar, dates, calendarDay, day -> showDay(day, dates));
            showDay(calendarDay, dates);
            return;
        }
        adapter.bind(visible);
        list.setSelection(0);
        if (visible.isEmpty()) {
            state.setText(!ready ? R.string.match_loading : schedule.offers.isEmpty()
                    ? R.string.match_empty : R.string.match_filtered_none);
            state.setVisibility(View.VISIBLE);
        }
    }

    private void showDay(String selection, ManagerMatchSchedule dates) {
        calendarDay = selection;
        // 선택한 날에는 내역 버튼이 일정 위를 가리지 않도록 날짜 표와 일정 사이에 둔다.
        board.findViewById(R.id.buttonMatchHistory).setVisibility(selection == null ? View.VISIBLE : View.GONE);
        calendar.findViewById(R.id.buttonMatchDayHistory).setVisibility(selection == null ? View.GONE : View.VISIBLE);
        LinearLayout rows = calendar.findViewById(R.id.layoutMatchDay);
        rows.removeAllViews();
        rows.setVisibility(selection == null ? View.GONE : View.VISIBLE);
        if (selection == null) return;
        var context = board.getContext();
        TextView title = new TextView(context, null, 0, R.style.MatchHeading);
        title.setText(ManagerMatchSchedule.display(selection, context.getString(R.string.match_date_format)));
        rows.addView(title);
        List<ManagerMatchOffer> offers = dates.select(selection, null);
        if (offers.isEmpty()) ManagerMatchBinder.note(rows, R.string.match_day_none);
        for (ManagerMatchOffer offer : offers) {
            View row = LayoutInflater.from(context).inflate(R.layout.item_match_schedule, rows, false);
            ManagerMatchBinder.hospital(row, offer);
            ((TextView) row.findViewById(R.id.textMatchClock)).setText(offer.getMeetingAt().substring(11));
            TextView visit = row.findViewById(R.id.textMatchTime);
            if (offer.getHospitalAt().isEmpty()) visit.setText(R.string.match_tag_offer);
            else visit.setText(context.getString(R.string.match_tag_hospital, offer.getHospitalAt().substring(11)));
            row.setOnClickListener(v -> detail.open(uid, offer));
            rows.addView(row);
        }
        calendar.post(() -> {
            if (!calendarMode || !selection.equals(calendarDay)) return;
            View preview = rows.getChildAt(Math.min(2, rows.getChildCount() - 1));
            int target = rows.getTop() + preview.getBottom() + rows.getPaddingBottom() - calendar.getHeight();
            calendar.smoothScrollTo(0, Math.max(0, target));
        });
    }

    private static final class OfferAdapter extends BaseAdapter {
        private List<ManagerMatchOffer> items = Collections.emptyList();

        void bind(List<ManagerMatchOffer> items) {
            this.items = items;
            notifyDataSetChanged();
        }
        @Override public int getCount() { return items.size(); }
        @Override public ManagerMatchOffer getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            View row = recycled != null ? recycled
                    : LayoutInflater.from(parent.getContext()).inflate(R.layout.item_manager_match_offer, parent, false);
            ManagerMatchBinder.hospital(row, getItem(position));
            return row;
        }
    }
}
