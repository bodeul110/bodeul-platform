package com.example.bodeul.ui.manager;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.bodeul.R;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** 서울·경기 외에는 실제 일정의 시도와 시군구를 더한다. 병원명이 모호하면 미확인으로 분리한다. */
final class ManagerMatchRegionPicker {
    private static final int BATCH_SIZE = 8;
    private final ManagerMatchPlaces places;
    private final LinearLayout root;
    private final Context context;
    private final Set<String> hospitals = new LinkedHashSet<>();
    private final ArrayDeque<String> pending;
    private final Set<String> selected;
    private final Runnable changed;

    ManagerMatchRegionPicker(LinearLayout root, ManagerMatchSchedule schedule, ManagerMatchPlaces places,
                             Set<String> selected, Runnable changed) {
        this.root = root;
        this.context = root.getContext();
        this.places = places;
        this.selected = selected;
        this.changed = changed;
        for (var offer : schedule.offers) hospitals.add(offer.getHospital());
        pending = pending(schedule, places);
        root.post(this::start);
    }

    static ArrayDeque<String> pending(ManagerMatchSchedule schedule, ManagerMatchPlaces places) {
        Set<String> names = new LinkedHashSet<>();
        Set<String> failures = new LinkedHashSet<>();
        for (var offer : schedule.offers) {
            String name = offer.getHospital();
            if (places.failed(name)) failures.add(name);
            else if (!places.checked(name)) names.add(name);
        }
        // 실패한 한 곳 때문에 뒤에 있는 병원의 확인까지 계속 막히지 않도록 한다.
        names.addAll(failures);
        return new ArrayDeque<>(names);
    }

    static String remaining(Context context, ArrayDeque<String> pending, ManagerMatchPlaces places) {
        return context.getString(places.failed(pending.peekLast()) ? R.string.match_region_retry
                : R.string.match_region_remaining, pending.size());
    }

    static void refresh(ManagerMatchSchedule schedule, ManagerMatchPlaces places, BooleanSupplier current, Runnable done) {
        load(pending(schedule, places), places, BATCH_SIZE, current, done);
    }

    private void start() {
        if (!root.isAttachedToWindow()) return;
        root.removeAllViews();
        if (!pending.isEmpty()) ManagerMatchBinder.note(root, R.string.match_region_loading);
        load(pending, places, BATCH_SIZE, root::isAttachedToWindow, this::render);
    }

    private static void load(ArrayDeque<String> pending, ManagerMatchPlaces places, int remaining,
                             BooleanSupplier current, Runnable done) {
        if (!current.getAsBoolean()) return;
        if (remaining == 0 || pending.isEmpty()) {
            done.run();
            return;
        }
        String name = pending.remove();
        places.resolve(name, result -> {
            // 통신 오류가 나면 요청을 이어서 보내지 않는다. 확인 불가와 실제 조회 실패는 다르다.
            if (!places.checked(name)) pending.addLast(name);
            load(pending, places, places.checked(name) ? remaining - 1 : 0, current, done);
        });
    }

    void render() {
        root.removeAllViews();
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        groups.put("서울", districts(R.array.match_filter_seoul_districts));
        groups.put("경기", districts(R.array.match_filter_gyeonggi_districts));
        Set<String> areas = new LinkedHashSet<>(selected);
        for (String name : hospitals) if (places.checked(name)) areas.add(places.region(name));
        for (String area : areas) {
            if (area.isEmpty()) {
                continue;
            }
            String[] parts = area.split(" ", 2);
            Set<String> districts = groups.computeIfAbsent(parts[0], ignored -> new LinkedHashSet<>());
            if (parts.length == 2) districts.add(parts[1]);
        }
        for (var entry : groups.entrySet()) {
            String province = entry.getKey();
            TextView heading = new TextView(context, null, 0, R.style.MatchFilterLabel);
            heading.setText("경기".equals(province) ? context.getString(R.string.match_filter_gyeonggi) : province);
            root.addView(heading);
            ChipGroup group = group();
            String all = context.getString(R.string.match_region_all);
            option(group, all, province, context.getString(R.string.match_region_choice, province, all));
            for (String district : entry.getValue()) {
                String area = province + " " + district;
                option(group, district, area, area);
            }
        }
        if (areas.contains("")) {
            String label = context.getString(R.string.match_region_unknown);
            option(group(), label, "", label);
        }
        if (!pending.isEmpty()) {
            TextView more = new TextView(context, null, 0, R.style.MatchText);
            more.setText(remaining(context, pending, places));
            more.setTextColor(context.getColor(R.color.final_text_accent_accessible));
            more.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
            more.setOnClickListener(v -> start());
            root.addView(more);
        }
    }

    private Set<String> districts(int names) {
        return new LinkedHashSet<>(Arrays.asList(context.getResources().getStringArray(names)));
    }

    private ChipGroup group() {
        ChipGroup group = new ChipGroup(context);
        float dp = context.getResources().getDisplayMetrics().density;
        group.setChipSpacingHorizontal(Math.round(5 * dp));
        group.setChipSpacingVertical(0);
        group.setPadding(0, Math.round(10 * dp), 0, Math.round(30 * dp));
        root.addView(group);
        return group;
    }

    private void option(ChipGroup group, String label, String key, String description) {
        Chip chip = (Chip) LayoutInflater.from(context).inflate(R.layout.item_match_region, group, false);
        chip.setText(label);
        chip.setContentDescription(description);
        chip.setTag(key);
        chip.setChecked(selected.contains(key));
        chip.setOnClickListener(v -> {
            toggle(selected, key);
            for (int i = 0; i < group.getChildCount(); i++) {
                Chip sibling = (Chip) group.getChildAt(i);
                sibling.setChecked(selected.contains(sibling.getTag()));
            }
            changed.run();
        });
        group.addView(chip);
    }

    static void toggle(Set<String> selected, String key) {
        if (selected.remove(key)) return;
        int split = key.indexOf(' ');
        if (split < 0) selected.removeIf(previous -> previous.startsWith(key + " "));
        else selected.remove(key.substring(0, split));
        selected.add(key);
    }
}
