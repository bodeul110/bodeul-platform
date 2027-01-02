package com.example.bodeul.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;


import com.example.bodeul.data.firebase.FirebaseSupport;
import com.example.bodeul.domain.model.BookingHospitalOption;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 백업 대상이 아닌 기기별 보기 설정이다. 예약·동의·심사 원본에는 쓰지 않는다. */
public final class MemberViewPreferences {
    private static final int LIMIT = 5;
    private static final long RECENT_WINDOW = 7L * 24 * 60 * 60 * 1000;
    private final SharedPreferences preferences;
    private final String owner;

    public MemberViewPreferences(Context context) {
        this(context.getSharedPreferences("member_view", Context.MODE_PRIVATE), account(context));
    }

    MemberViewPreferences(SharedPreferences preferences, String owner) {
        this.preferences = preferences;
        this.owner = owner;
    }

    private static String account(Context context) {
        if (!FirebaseSupport.isConfigured(context)) return "";
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    public boolean active(Context context) {
        return !owner.isEmpty() && owner.equals(account(context));
    }

    public boolean belongsTo(String userId) { return !owner.isEmpty() && owner.equals(userId); }

    public boolean cancelledHidden(AppointmentRequest row) {
        return row != null && row.getStatus() == AppointmentStatus.CANCELED && !owner.isEmpty()
                && preferences.getStringSet("cancelled:" + owner, Collections.emptySet()).contains(row.getId());
    }

    public boolean hideCancelled(AppointmentRequest row) {
        if (owner.isEmpty() || row == null || row.getStatus() != AppointmentStatus.CANCELED
                || row.getId() == null || row.getId().trim().isEmpty()) return false;
        String key = "cancelled:" + owner;
        Set<String> hidden = new HashSet<>(preferences.getStringSet(key, Collections.emptySet()));
        hidden.add(row.getId());
        preferences.edit().putStringSet(key, hidden).apply();
        return true;
    }

    public List<BookingHospitalOption> recent(List<BookingHospitalOption> catalog) {
        List<BookingHospitalOption> rows = new ArrayList<>();
        if (owner.isEmpty()) return rows;
        JSONArray saved = recentRows();
        for (int i = 0; i < saved.length(); i++) {
            JSONObject item = saved.optJSONObject(i);
            String name = item.optString("name");
            List<String> departments = Collections.emptyList();
            for (BookingHospitalOption candidate : catalog) {
                if (candidate.getHospitalName().equals(name)) {
                    departments = candidate.getDepartmentNames();
                    break;
                }
            }
            rows.add(new BookingHospitalOption(name, departments, item.optDouble("lat"),
                    item.optDouble("lon"), item.optString("address")));
        }
        return rows;
    }

    private JSONArray recentRows() {
        JSONArray valid = new JSONArray();
        String key = "recent:" + owner;
        long now = System.currentTimeMillis();
        try {
            JSONArray saved = new JSONArray(preferences.getString(key, "[]"));
            for (int i = 0; i < saved.length() && valid.length() < LIMIT; i++) {
                JSONObject row = saved.optJSONObject(i);
                if (row == null || row.optLong("at") <= now - RECENT_WINDOW || row.optLong("at") > now
                        || !(row.opt("name") instanceof String name) || name.trim().isEmpty()
                        || !(row.optDouble("lat") >= 33 && row.optDouble("lat") <= 39)
                        || !(row.optDouble("lon") >= 124 && row.optDouble("lon") <= 132)) continue;
                valid.put(row);
            }
            if (valid.length() != saved.length()) preferences.edit().putString(key, valid.toString()).apply();
        } catch (JSONException malformed) {
            clearRecent();
        }
        return valid;
    }

    public String address(String name, double latitude, double longitude) {
        for (BookingHospitalOption item : recent(Collections.emptyList())) {
            if (name.equals(item.getHospitalName()) && latitude == item.getLatitude()
                    && longitude == item.getLongitude()) return item.getAddress();
        }
        return "";
    }

    public void remember(BookingHospitalOption option) {
        if (owner.isEmpty() || option.getHospitalName().isEmpty() || !option.hasCoordinates()) return;
        try {
            JSONObject item = new JSONObject().put("name", option.getHospitalName())
                    .put("lat", option.getLatitude()).put("lon", option.getLongitude())
                    .put("address", option.getAddress()).put("at", System.currentTimeMillis());
            JSONArray next = new JSONArray().put(item);
            JSONArray previous = recentRows();
            for (int i = 0; i < previous.length() && next.length() < LIMIT; i++) {
                JSONObject row = previous.getJSONObject(i);
                if (row.optString("name").equals(option.getHospitalName())
                        && row.optDouble("lat") == option.getLatitude()
                        && row.optDouble("lon") == option.getLongitude()) continue;
                next.put(row);
            }
            preferences.edit().putString("recent:" + owner, next.toString()).apply();
        } catch (JSONException invalid) {
            // 최근 목록에 저장할 수 없어도 사용자의 병원 선택은 유지한다.
        }
    }

    public void clearRecent() {
        if (!owner.isEmpty()) preferences.edit().remove("recent:" + owner).apply();
    }
}
