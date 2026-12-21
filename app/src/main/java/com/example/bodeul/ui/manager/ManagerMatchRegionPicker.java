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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 실제 요청이 있는 시도와 시군구만 표시한다. 이름이 모호한 병원은 미확인으로 분리한다. */
final class ManagerMatchRegionPicker {
    private static final int BATCH_SIZE = 8;
    private final ManagerMatchPlaces places;
    private final LinearLayout root;
    private final Context context;
    private final Set<String> hospitals = new LinkedHashSet<>();
    private final ArrayDeque<String> pending = new ArrayDeque<>();
    private String selected;
    private Chip checked;

    ManagerMatchRegionPicker(LinearLayout root, ManagerMatchSchedule schedule, ManagerMatchPlaces places, String initial) {
        this.root = root;
        this.context = root.getContext();
        this.places = places;
        selected = initial;
        for (var offer : schedule.offers) {
            String name = offer.getHospital();
            if (hospitals.add(name) && !places.checked(name)) pending.add(name);
        }
        root.post(this::start);
    }

    String selection() {
        return selected;
    }

    private void start() {
        if (!root.isAttachedToWindow()) return;
        root.removeAllViews();
        if (hospitals.isEmpty()) {
            ManagerMatchBinder.note(root, R.string.match_empty);
            return;
        }
        if (!pending.isEmpty()) ManagerMatchBinder.note(root, R.string.match_region_loading);
        load(BATCH_SIZE);
    }

    private void load(int remaining) {
        if (!root.isAttachedToWindow()) return;
        if (remaining == 0 || pending.isEmpty()) {
            render();
            return;
        }
        String name = pending.remove();
        places.resolve(name, result -> {
            // 통신 오류가 나면 요청을 이어서 보내지 않는다. 확인 불가와 실제 조회 실패는 다르다.
            if (!places.checked(name)) pending.addFirst(name);
            load(places.checked(name) ? remaining - 1 : 0);
        });
    }

    private void render() {
        root.removeAllViews();
        checked = null;
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        boolean unknown = false;
        for (String name : hospitals) {
            String area = places.region(name);
            if (area.isEmpty()) {
                unknown = true;
                continue;
            }
            String[] parts = area.split(" ", 2);
            Set<String> districts = groups.computeIfAbsent(parts[0], ignored -> new LinkedHashSet<>());
            if (parts.length == 2) districts.add(parts[1]);
        }
        for (var entry : groups.entrySet()) {
            String province = entry.getKey();
            TextView heading = new TextView(context, null, 0, R.style.MatchHeading);
            heading.setText(province);
            root.addView(heading);
            ChipGroup group = group();
            String all = context.getString(R.string.match_region_all);
            option(group, all, province, context.getString(R.string.match_region_choice, province, all));
            for (String district : entry.getValue()) {
                String area = province + " " + district;
                option(group, district, area, area);
            }
        }
        if (unknown) {
            String label = context.getString(R.string.match_region_unknown);
            option(group(), label, "", label);
        }
        if (!pending.isEmpty()) {
            TextView more = new TextView(context, null, 0, R.style.MatchText);
            more.setText(R.string.match_region_more);
            more.setTextColor(context.getColor(R.color.final_text_accent_accessible));
            more.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
            more.setOnClickListener(v -> start());
            root.addView(more);
        }
    }

    private ChipGroup group() {
        ChipGroup group = new ChipGroup(context);
        group.setPadding(0, 0, 0, Math.round(16 * context.getResources().getDisplayMetrics().density));
        root.addView(group);
        return group;
    }

    private void option(ChipGroup group, String label, String key, String description) {
        Chip chip = (Chip) LayoutInflater.from(context).inflate(R.layout.item_match_region, group, false);
        chip.setText(label);
        chip.setContentDescription(description);
        if (key.equals(selected)) {
            chip.setChecked(true);
            checked = chip;
        }
        chip.setOnClickListener(v -> {
            if (checked != null && checked != chip) checked.setChecked(false);
            checked = chip.isChecked() ? chip : null;
            selected = checked == null ? null : key;
        });
        group.addView(chip);
    }
}
