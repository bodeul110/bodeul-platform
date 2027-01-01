package com.example.bodeul.ui.manager;

import android.content.Context;
import android.os.Build;
import android.view.View;
import android.widget.NumberPicker;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.ManagerMatchOffer;
import com.google.android.material.slider.RangeSlider;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** 적용 전에는 시트 안에서만 값을 바꾼다. 닫기·뒤로 가기는 원래 필터를 유지한다. */
final class ManagerMatchFilter {
    // 두 손잡이 사이에 최소 한 구간을 남겨 단일 연령대도 다시 넓힐 수 있게 한다.
    record People(String sex, int from, int until) {
        static final People ALL = new People(null, 0, 90);

        Integer minAge() { return from == 0 ? null : from; }
        Integer maxAge() { return until == 90 ? null : until - 1; }

        String ages(Context context) {
            if (minAge() == null && maxAge() == null) return context.getString(R.string.match_filter_all_ages);
            String first = decade(context, from);
            return from + 10 == until ? first
                    : context.getString(R.string.match_filter_range, first, decade(context, until - 10));
        }

        private static String decade(Context context, int lower) {
            return switch (lower) {
                case 0 -> context.getString(R.string.match_filter_under_ten);
                case 80 -> context.getString(R.string.match_filter_elder);
                default -> context.getString(R.string.match_filter_decade, lower);
            };
        }
    }

    record Selection(Set<String> days, String time, Set<String> regions, People people) {
        static final Selection ALL = new Selection(Collections.emptySet(), null, Collections.emptySet(), People.ALL);

        Selection {
            days = Collections.unmodifiableSet(new TreeSet<>(days));
            regions = Collections.unmodifiableSet(new TreeSet<>(regions));
        }

        String firstDay() { return days.isEmpty() ? null : days.iterator().next(); }

        List<ManagerMatchOffer> select(ManagerMatchSchedule schedule, ManagerMatchPlaces places) {
            List<ManagerMatchOffer> results = schedule.select(null, time);
            if (!days.isEmpty()) results.removeIf(offer -> !days.contains(offer.getMeetingAt().substring(0, 10)));
            if (!regions.isEmpty()) results.removeIf(offer -> regions.stream()
                    .noneMatch(region -> places.matches(offer.getHospital(), region)));
            return results;
        }

        String summary(Context context) {
            List<String> labels = new ArrayList<>();
            if (regions.size() > 1) labels.add(context.getString(R.string.match_filter_regions, regions.size()));
            else if (!regions.isEmpty()) labels.add(regions.contains("")
                    ? context.getString(R.string.match_region_unknown) : regions.iterator().next());
            if (days.size() > 1) labels.add(context.getString(R.string.match_filter_dates, days.size()));
            else if (!days.isEmpty()) labels.add(ManagerMatchSchedule.display(firstDay(), context.getString(R.string.match_date_format)));
            if (time != null) labels.add(time);
            if (people.sex() != null) labels.add(context.getString("FEMALE".equals(people.sex())
                    ? R.string.match_filter_female : R.string.match_filter_male));
            if (people.minAge() != null || people.maxAge() != null) labels.add(people.ages(context));
            return android.text.TextUtils.join(" · ", labels);
        }
    }

    private final View root;
    private final TabLayout tabs;
    private final Set<String> regions;
    private final Set<String> days;
    private final Selection original;
    private String time;
    private People people;

    ManagerMatchFilter(ManagerMatchSheet sheet, ManagerMatchSchedule schedule, ManagerMatchPlaces places,
            Selection initial, boolean allowPeople, Consumer<Selection> apply) {
        original = initial;
        days = new TreeSet<>(initial.days());
        regions = new TreeSet<>(initial.regions());
        time = initial.time();
        people = initial.people();
        root = sheet.root;
        tabs = root.findViewById(R.id.tabsMatchFilter);
        if (!allowPeople) tabs.removeTabAt(3);
        sheet.dialog.getBehavior().setMaxHeight(Math.round(650 * root.getResources().getDisplayMetrics().density));

        int[] panels = {R.id.layoutMatchRegion, R.id.calendarMatchFilter, R.id.layoutMatchTime, R.id.layoutMatchPeople};
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                for (int i = 0; i < panels.length; i++) {
                    root.findViewById(panels[i]).setVisibility(tab.getPosition() == i ? View.VISIBLE : View.GONE);
                }
                root.findViewById(R.id.scrollMatchFilter).scrollTo(0, 0);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        ManagerMatchRegionPicker picker = new ManagerMatchRegionPicker(root.findViewById(R.id.layoutMatchRegion),
                schedule, places, regions, this::update);
        ManagerMatchCalendar calendar = ManagerMatchCalendar.filter(
                root.findViewById(R.id.calendarMatchFilter), schedule, days, this::update);
        bindClock(schedule);
        if (allowPeople) bindPeople();
        root.findViewById(R.id.buttonMatchReset).setOnClickListener(v -> {
            days.clear();
            regions.clear();
            time = null;
            people = People.ALL;
            picker.render();
            calendar.render();
            bindClock(schedule);
            if (allowPeople) bindPeople();
            root.findViewById(R.id.scrollMatchFilter).scrollTo(0, 0);
            update();
        });
        root.findViewById(R.id.buttonMatchApply).setOnClickListener(v -> {
            sheet.dialog.dismiss();
            apply.accept(new Selection(days, time, regions, people));
        });
        update();
    }

    private void update() {
        boolean[] active = {!regions.isEmpty(), !days.isEmpty(), time != null, !People.ALL.equals(people)};
        boolean any = false;
        for (int i = 0; i < tabs.getTabCount(); i++) {
            TabLayout.Tab tab = tabs.getTabAt(i);
            if (active[i]) {
                any = true;
                tab.getOrCreateBadge().setBackgroundColor(root.getContext().getColor(R.color.match_filter_dot));
            } else tab.removeBadge();
        }
        View reset = root.findViewById(R.id.buttonMatchReset);
        reset.setEnabled(any);
        reset.setAlpha(any ? 1f : .35f);
        root.findViewById(R.id.buttonMatchApply).setEnabled(any || !Selection.ALL.equals(original));
        TextView ages = root.findViewById(R.id.textMatchAges);
        ages.setText(people.ages(root.getContext()));
    }

    private void bindPeople() {
        RadioGroup sex = root.findViewById(R.id.groupMatchSex);
        RangeSlider ages = root.findViewById(R.id.sliderMatchAge);
        sex.setOnCheckedChangeListener(null);
        ages.clearOnChangeListeners();
        sex.check("FEMALE".equals(people.sex()) ? R.id.buttonMatchFemale
                : "MALE".equals(people.sex()) ? R.id.buttonMatchMale : R.id.buttonMatchAnySex);
        ages.setCustomThumbDrawable(R.drawable.match_filter_thumb);
        ages.setMinSeparationValue(10f);
        ages.setValues((float) people.from(), (float) people.until());
        sex.setOnCheckedChangeListener((group, id) -> {
            String value = id == R.id.buttonMatchFemale ? "FEMALE" : id == R.id.buttonMatchMale ? "MALE" : null;
            people = new People(value, people.from(), people.until());
            update();
        });
        ages.addOnChangeListener((slider, value, fromUser) -> {
            List<Float> values = slider.getValues();
            people = new People(people.sex(), Math.round(values.get(0)), Math.round(values.get(1)));
            update();
        });
    }

    private void bindClock(ManagerMatchSchedule schedule) {
        NumberPicker period = root.findViewById(R.id.pickMatchPeriod);
        NumberPicker hour = root.findViewById(R.id.pickMatchHour);
        NumberPicker minute = root.findViewById(R.id.pickMatchMinute);
        String initial = time == null ? "06:00" : time;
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
        minute.setDisplayedValues(null);
        minute.setMaxValue(choices.length - 1);
        minute.setDisplayedValues(choices);
        minute.setValue(Arrays.asList(choices).indexOf(initial.substring(3)));
        Runnable choose = () -> {
            time = ManagerMatchSchedule.clock(period.getValue(), hour.getValue(), choices[minute.getValue()]);
            update();
        };
        for (NumberPicker wheel : new NumberPicker[]{period, hour, minute}) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                wheel.setTextSize(18 * root.getResources().getDisplayMetrics().scaledDensity);
                wheel.setTextColor(root.getContext().getColor(R.color.final_text_primary));
                wheel.setSelectionDividerHeight(0);
            }
            wheel.setOnValueChangedListener((view, before, after) -> choose.run());
            wheel.setOnClickListener(v -> choose.run());
        }
    }
}
