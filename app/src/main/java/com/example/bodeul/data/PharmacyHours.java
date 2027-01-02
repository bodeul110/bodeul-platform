package com.example.bodeul.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.example.bodeul.domain.model.BookingPlace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** 공개 운영표와 시간표 기준의 상태만 제공한다. 실제 영업 여부나 약 보유를 보증하지 않는다. */
public final class PharmacyHours {
    private static final long MAX_AGE = 45L * 86_400_000;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static PharmacyHours cached;
    private final long updated;
    private final Map<String, List<Row>> rows = new HashMap<>();

    private record Row(double lat, double lon, String[] hours) {}
    public record Window(int weekday, String interval, boolean within, String holiday) {}

    public static void load(Context context, Consumer<PharmacyHours> done) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            if (cached == null) {
                try (BufferedReader in = new BufferedReader(new InputStreamReader(
                        openSchedule(app.getAssets()), StandardCharsets.UTF_8))) {
                    cached = new PharmacyHours(in);
                } catch (IOException | NumberFormatException missing) {
                    cached = new PharmacyHours();
                }
            }
            new Handler(Looper.getMainLooper()).post(() -> done.accept(cached));
        });
    }

    // Android 패키저는 .gz 자산을 풀어 확장자 없이 저장하기도 한다.
    private static java.io.InputStream openSchedule(android.content.res.AssetManager assets) throws IOException {
        try {
            return assets.open("seoul-pharmacy.tsv");
        } catch (java.io.FileNotFoundException packed) {
            return new GZIPInputStream(assets.open("seoul-pharmacy.tsv.gz"));
        }
    }

    private PharmacyHours() { updated = 0; }

    PharmacyHours(BufferedReader in) throws IOException {
        updated = Long.parseLong(in.readLine());
        for (String line; (line = in.readLine()) != null; ) {
            String[] fields = line.split("\t");
            if (fields.length != 11) continue;
            rows.computeIfAbsent(key(fields[0]), ignored -> new ArrayList<>())
                    .add(new Row(Double.parseDouble(fields[1]), Double.parseDouble(fields[2]), fields));
        }
    }

    public Window at(BookingPlace pharmacy, long now) {
        if (updated > now || now - updated > MAX_AGE) return null;
        Row exact = null;
        for (Row row : rows.getOrDefault(key(pharmacy.name), Collections.emptyList())) {
            if (BookingPlace.meters(row.lat, row.lon, pharmacy.latitude, pharmacy.longitude) > 60) continue;
            if (exact != null) return null;
            exact = row;
        }
        if (exact == null) return null;
        Calendar kst = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"));
        kst.setTimeInMillis(now);
        int day = (kst.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        int time = kst.get(Calendar.HOUR_OF_DAY) * 100 + kst.get(Calendar.MINUTE);
        String slot = exact.hours[day + 3];
        String previous = exact.hours[(day + 6) % 7 + 3];
        if (valid(previous) && end(previous) < start(previous) && time < end(previous)) {
            return new Window((day + 6) % 7, format(previous), true, format(exact.hours[10]));
        }
        if (!valid(slot)) return null;
        boolean within = time >= start(slot) && (time < end(slot) || end(slot) < start(slot));
        return new Window(day, format(slot), within, format(exact.hours[10]));
    }

    private static String key(String name) { return name.replace(" ", ""); }
    private static boolean valid(String slot) { return slot.matches("[0-9]{8}"); }
    private static int start(String slot) { return Integer.parseInt(slot.substring(0, 4)); }
    private static int end(String slot) {
        int value = Integer.parseInt(slot.substring(4));
        return value == 0 ? 2400 : value;
    }
    private static String format(String slot) {
        if (!valid(slot)) return "";
        return slot.substring(0, 2) + ":" + slot.substring(2, 4) + "~"
                + slot.substring(4, 6) + ":" + slot.substring(6);
    }
}
