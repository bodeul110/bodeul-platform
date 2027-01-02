package com.example.bodeul.data;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.annotation.WorkerThread;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.EnumMap;

/** 본인 기기의 추가 자격 검수용 축소본. 실제 심사·공개 사진 저장소와 공유하지 않는다. */
public final class QualificationSamples {
    public enum Kind { CARE, PRIVATE, DEMENTIA }
    public static final int MAX_EDGE = 192;
    private static final DevicePreviewStore FILES = new DevicePreviewStore("bodeul-preview-qualification-v1", MAX_EDGE);
    private static QualificationSamples active;
    private final String owner;
    private final EnumMap<Kind, Bitmap> samples = new EnumMap<>(Kind.class);

    private QualificationSamples(String owner) { this.owner = owner; }

    public static synchronized QualificationSamples forOwner(String uid) {
        if (uid == null || uid.trim().isEmpty()) throw new IllegalArgumentException("매니저 로그인이 필요합니다.");
        if (active == null || !uid.equals(active.owner)) {
            clear();
            active = new QualificationSamples(uid);
        }
        return active;
    }

    public static synchronized void clear() {
        if (active != null) active.samples.clear();
        active = null;
    }

    public Bitmap get(Kind key) {
        synchronized (QualificationSamples.class) { return this == active ? samples.get(key) : null; }
    }

    @WorkerThread
    public void load(Context context) throws GeneralSecurityException, IOException {
        synchronized (FILES) {
            synchronized (QualificationSamples.class) { if (this != active) return; }
            EnumMap<Kind, Bitmap> restored = new EnumMap<>(Kind.class);
            for (Kind item : Kind.values()) {
                Bitmap sample = FILES.load(context, owner, item.name());
                if (sample != null) restored.put(item, sample);
            }
            synchronized (QualificationSamples.class) {
                if (this != active) return;
                samples.clear();
                samples.putAll(restored);
            }
        }
    }

    @WorkerThread
    public void set(Context context, Kind item, Bitmap image) throws GeneralSecurityException, IOException {
        synchronized (FILES) {
            synchronized (QualificationSamples.class) { if (this != active) return; }
            FILES.save(context, owner, item.name(), image);
            synchronized (QualificationSamples.class) {
                if (this != active) return;
                if (image == null) samples.remove(item);
                else samples.put(item, image);
            }
        }
    }
}
