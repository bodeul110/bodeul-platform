package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.NumberPicker;

import com.example.bodeul.R;
import com.google.android.material.tabs.TabLayout;

import java.util.Arrays;
import java.util.function.Consumer;

/** 적용 전에는 시트 안에서만 값을 바꾼다. 닫기·뒤로 가기는 원래 필터를 유지한다. */
final class ManagerMatchFilter {
    record Selection(String day, String time, String region) {
        static final Selection ALL = new Selection(null, null, null);
    }

    private String day;
    private String time;

    ManagerMatchFilter(ManagerMatchSheet sheet, ManagerMatchSchedule schedule, ManagerMatchPlaces places,
            Selection initialFilters, Consumer<Selection> apply) {
        day = initialFilters.day();
        time = initialFilters.time();
        View root = sheet.root;
        View region = root.findViewById(R.id.layoutMatchRegion);
        ManagerMatchRegionPicker picker = new ManagerMatchRegionPicker(
                root.findViewById(R.id.layoutMatchRegion), schedule, places, initialFilters.region());
        View calendar = root.findViewById(R.id.calendarMatchFilter);
        View clock = root.findViewById(R.id.layoutMatchTime);
        new ManagerMatchCalendar(calendar, schedule, day, selected -> this.day = selected);
        TabLayout tabs = root.findViewById(R.id.tabsMatchFilter);
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                region.setVisibility(tab.getPosition() == 0 ? View.VISIBLE : View.GONE);
                calendar.setVisibility(tab.getPosition() == 1 ? View.VISIBLE : View.GONE);
                clock.setVisibility(tab.getPosition() == 2 ? View.VISIBLE : View.GONE);
                root.findViewById(R.id.scrollMatchFilter).scrollTo(0, 0);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        NumberPicker period = root.findViewById(R.id.pickMatchPeriod);
        NumberPicker hour = root.findViewById(R.id.pickMatchHour);
        NumberPicker minute = root.findViewById(R.id.pickMatchMinute);
        String initial = time != null ? time : schedule.offers.isEmpty()
                ? "06:00" : schedule.offers.get(0).getMeetingAt().substring(11);
        int hour24 = Integer.parseInt(initial.substring(0, 2));
        period.setMaxValue(1);
        period.setDisplayedValues(new String[]{root.getResources().getString(R.string.match_period_am),
                root.getResources().getString(R.string.match_period_pm)});
        period.setValue(hour24 / 12);
        hour.setMinValue(1);
        hour.setMaxValue(12);
        hour.setFormatter(ManagerMatchSchedule::two);
        hour.setValue((hour24 + 11) % 12 + 1);
        String[] choices = schedule.minuteOptions(time);
        minute.setMaxValue(choices.length - 1);
        minute.setDisplayedValues(choices);
        minute.setValue(Arrays.asList(choices).indexOf(initial.substring(3)));
        NumberPicker.OnValueChangeListener change = (view, before, after) ->
                this.time = ManagerMatchSchedule.clock(period.getValue(), hour.getValue(), choices[minute.getValue()]);
        period.setOnValueChangedListener(change);
        hour.setOnValueChangedListener(change);
        minute.setOnValueChangedListener(change);
        root.findViewById(R.id.buttonMatchReset).setOnClickListener(v -> {
            sheet.dialog.dismiss();
            apply.accept(Selection.ALL);
        });
        root.findViewById(R.id.buttonMatchApply).setOnClickListener(v -> {
            if (tabs.getSelectedTabPosition() == 2) {
                this.time = ManagerMatchSchedule.clock(period.getValue(), hour.getValue(), choices[minute.getValue()]);
            }
            sheet.dialog.dismiss();
            apply.accept(new Selection(day, time, picker.selection()));
        });
    }
}
