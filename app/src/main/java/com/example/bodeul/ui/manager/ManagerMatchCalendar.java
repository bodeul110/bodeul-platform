package com.example.bodeul.ui.manager;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.GridLayout;
import android.widget.TextView;

import com.example.bodeul.R;

import java.util.Calendar;
import java.util.Date;
import java.util.Set;
import java.util.function.Consumer;

/** 목록의 달력과 날짜 필터에 동일한 월 이동·날짜 선택 규칙을 적용한다. */
final class ManagerMatchCalendar {
    private final Context context;
    private final View root;
    private final ManagerMatchSchedule schedule;
    private final Consumer<String> onDay;
    private final Set<String> filterDays;
    private final Calendar month;
    private String selected;

    ManagerMatchCalendar(View root, ManagerMatchSchedule schedule, String selected, Consumer<String> onDay) {
        this(root, schedule, selected, null, onDay);
    }

    static ManagerMatchCalendar filter(View root, ManagerMatchSchedule schedule, Set<String> days, Runnable changed) {
        return new ManagerMatchCalendar(root, schedule, days.isEmpty() ? null : days.iterator().next(),
                days, ignored -> changed.run());
    }

    private ManagerMatchCalendar(View root, ManagerMatchSchedule schedule, String selected,
            Set<String> filterDays, Consumer<String> onDay) {
        this.root = root;
        this.context = root.getContext();
        this.schedule = schedule;
        this.filterDays = filterDays;
        this.onDay = onDay;
        this.selected = selected;
        month = ManagerMatchSchedule.month(selected);
        root.findViewById(R.id.buttonMatchPrevious).setOnClickListener(v -> move(-1));
        root.findViewById(R.id.buttonMatchNext).setOnClickListener(v -> move(1));
        render();
    }

    private void move(int amount) {
        month.add(Calendar.MONTH, amount);
        selected = null;
        render();
        if (filterDays == null) onDay.accept(null);
    }

    static void clear(View root) {
        root.findViewById(R.id.buttonMatchPrevious).setOnClickListener(null);
        root.findViewById(R.id.buttonMatchNext).setOnClickListener(null);
        ((GridLayout) root.findViewById(R.id.gridMatchDates)).removeAllViews();
    }

    void render() {
        String today = ManagerMatchSchedule.format(new Date(), "yyyy-MM-dd");
        TextView title = root.findViewById(R.id.textMatchMonth);
        title.setText(ManagerMatchSchedule.format(month.getTime(), context.getString(R.string.match_month_format)));
        View prev = root.findViewById(R.id.buttonMatchPrevious);
        prev.setEnabled(ManagerMatchSchedule.day(month).compareTo(today) > 0);
        prev.setAlpha(prev.isEnabled() ? 1f : .35f);
        GridLayout grid = root.findViewById(R.id.gridMatchDates);
        grid.removeAllViews();
        for (String label : context.getResources().getStringArray(R.array.booking_appointment_schedule_weekdays)) {
            View weekday = cell(grid);
            TextView text = weekday.findViewById(R.id.textMatchDate);
            text.setText(label);
            text.setTextColor(context.getColor(R.color.final_text_secondary));
            weekday.setFocusable(false);
            weekday.findViewById(R.id.textMatchCount).setVisibility(View.GONE);
        }
        Calendar day = (Calendar) month.clone();
        for (int i = 1; i < month.get(Calendar.DAY_OF_WEEK); i++) {
            View empty = cell(grid);
            empty.setVisibility(View.INVISIBLE);
        }
        for (int i = 1; i <= month.getActualMaximum(Calendar.DAY_OF_MONTH); i++) {
            day.set(Calendar.DAY_OF_MONTH, i);
            String key = ManagerMatchSchedule.day(day);
            View cell = cell(grid);
            TextView number = cell.findViewById(R.id.textMatchDate);
            TextView count = cell.findViewById(R.id.textMatchCount);
            number.setText(String.valueOf(i));
            int places = schedule.count(key);
            boolean current = key.equals(today);
            boolean chosen = filterDays == null ? key.equals(selected) : filterDays.contains(key);
            boolean past = key.compareTo(today) < 0;
            if (chosen || current) number.setBackgroundResource(chosen
                    ? R.drawable.bodeul_final_calendar_selected : R.drawable.bodeul_final_calendar_today);
            number.setTextColor(context.getColor(chosen ? R.color.final_surface
                    : past ? R.color.final_disabled : R.color.final_text_primary));
            StringBuilder dots = new StringBuilder();
            for (int j = 0; j < Math.min(5, places); j++) dots.append('\u2022');
            if (current && (places == 0 || filterDays != null)) {
                count.setText(R.string.match_today);
                count.setTextColor(context.getColor(R.color.final_text_secondary));
            } else if (filterDays == null) count.setText(dots);
            else count.setVisibility(View.GONE);
            cell.setSelected(chosen);
            cell.setContentDescription(context.getString(R.string.match_day_count, key, places));
            cell.setEnabled(!past);
            if (!past) cell.setOnClickListener(v -> {
                if (filterDays == null) selected = key.equals(selected) ? null : key;
                else if (!filterDays.add(key)) filterDays.remove(key);
                render();
                onDay.accept(selected);
            });
        }
    }

    private View cell(GridLayout grid) {
        View cell = LayoutInflater.from(context).inflate(R.layout.item_match_day, grid, false);
        grid.addView(cell);
        return cell;
    }
}
