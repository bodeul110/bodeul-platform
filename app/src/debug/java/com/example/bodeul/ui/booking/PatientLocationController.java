package com.example.bodeul.ui.booking;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.PatientLocationRepository;
import com.example.bodeul.data.coreapi.PatientLocationRepository.State;

import java.util.function.Consumer;

/** 화면에 머무르는 동안만 공유한다. 오래된 콜백은 중단 이후에 다시 위치를 요청할 수 없다. */
final class PatientLocationController {
    private static final long SEND_INTERVAL_MS = 61_000;
    private static final long FIX_TIMEOUT_MS = 24_000;
    final boolean patient;
    private final PatientLocationActivity screen;
    private final PatientLocationRepository api;
    private final LocationManager gps;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private boolean open;
    private boolean sharing;
    private boolean starting;
    private boolean ready;
    private int failedReads;
    private LocationListener listener;

    PatientLocationController(PatientLocationActivity screen, boolean patient, PatientLocationRepository api) {
        this.screen = screen;
        this.patient = patient;
        this.api = api;
        gps = (LocationManager) screen.getSystemService(Context.LOCATION_SERVICE);
    }

    void open() {
        open = true;
        refresh();
    }

    boolean canStop() { return sharing || starting; }
    boolean canBegin() { return patient && ready && !canStop(); }

    void refresh() {
        if (!open || starting) return;
        cancelWork();
        failedReads = 0;
        ready = false;
        screen.render(R.string.location_check, null, sharing, false);
        read();
    }

    private void read() {
        api.read(callback(state -> {
            ready = true;
            sharing = patient && state.sharing();
            display(state);
            failedReads = 0;
            scheduleGuardianRead();
        }, () -> {
            handler.removeCallbacks(expire);
            screen.render(R.string.location_unavailable, null, sharing, true);
            failedReads++;
            scheduleGuardianRead();
        }));
    }

    private void scheduleGuardianRead() {
        if (!patient && failedReads <= 2) handler.postDelayed(this::read, 15_000);
    }

    void begin() {
        if (!open || !canBegin()) return;
        cancelWork();
        starting = true;
        screen.render(R.string.location_check, null, true, true);
        api.start(callback(state -> {
            starting = false;
            sharing = state.sharing();
            if (!sharing || state.shareId().isEmpty()) {
                screen.render(R.string.location_unavailable, null, sharing, true);
                return;
            }
            display(state);
            locate(state.shareId(), true);
        }, () -> {
            starting = false;
            ready = false;
            screen.render(R.string.location_unavailable, null, false, true);
        }));
    }

    private void display(State state) {
        handler.removeCallbacks(expire);
        screen.render(state.sharing() ? R.string.location_wait : R.string.location_idle, state, sharing, true);
        if (state.sharing()) {
            long delay = expiryDelayMs(state.expiresAt(), System.currentTimeMillis());
            if (patient || delay > 0) handler.postDelayed(expire, delay);
        }
    }

    static long expiryDelayMs(long expiresAt, long now) {
        return Math.max(0, Math.min(120_000, expiresAt - now));
    }

    private final Runnable expire = this::expirePoint;
    private void expirePoint() {
        if (patient) stop();
        // 만료는 표시만 지운다. 시계 차이로 재요청이 반복되지 않도록 다음 조회는 기존 타이머에 맡긴다.
        else screen.render(R.string.location_idle, null, false, true);
    }

    @SuppressLint("MissingPermission")
    private void locate(String id, boolean firstAttempt) {
        if (!open || !sharing) return;
        listener = new LocationListener() {
            @Override public void onLocationChanged(Location fix) {
                if (listener != this || !sharing || !open) return;
                long age = SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos();
                if (age < 0 || age > 4_000_000_000L) return;
                removeListener();
                api.send(id, fix, callback(state -> {
                    if (!state.sharing() || !id.equals(state.shareId())) { stop(); return; }
                    if (state.latitude() == null || state.longitude() == null) {
                        if (!firstAttempt || state.expiresAt() - System.currentTimeMillis()
                                <= SEND_INTERVAL_MS + FIX_TIMEOUT_MS) {
                            stopWith(R.string.location_unavailable);
                            return;
                        }
                        screen.render(R.string.location_interval_wait, null, true, true);
                    } else {
                        display(state);
                    }
                    // 대기 후에도 이전 좌표를 재사용하지 않고 새 위치를 요청한다.
                    handler.postDelayed(() -> locate(id, false), SEND_INTERVAL_MS);
                }, () -> stopWith(R.string.location_unavailable)));
            }
            @Override public void onProviderEnabled(String provider) {}
            @Override public void onProviderDisabled(String provider) {}
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
        };
        try {
            boolean requested = false;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (gps != null && gps.isProviderEnabled(provider)) {
                    gps.requestLocationUpdates(provider, 1000, 0, listener, Looper.getMainLooper());
                    requested = true;
                }
            }
            if (requested) {
                handler.postDelayed(timeout, FIX_TIMEOUT_MS);
                return;
            }
        } catch (SecurityException | IllegalArgumentException unavailable) {
            // 시스템 설정에서 권한이 회수된 경우에도 이전 위치를 재전송하지 않는다.
        }
        stopWith(R.string.location_retry);
    }

    private final Runnable timeout = () -> stopWith(R.string.location_retry);
    private void removeListener() {
        handler.removeCallbacks(timeout);
        if (listener != null && gps != null) gps.removeUpdates(listener);
        listener = null;
    }

    private void cancelWork() {
        generation++;
        handler.removeCallbacksAndMessages(null);
        removeListener();
    }

    void stop() { stopWith(R.string.location_idle); }

    private void stopWith(int result) {
        if (!patient || !canStop()) return;
        cancelWork();
        starting = false;
        sharing = true;
        if (open) screen.render(R.string.location_check, null, true, false);
        api.stop(callback(state -> {
            sharing = false;
            screen.render(result, null, false, true);
        }, () -> screen.render(R.string.location_stop_pending, null, true, true)));
    }

    void close() {
        open = false;
        cancelWork();
        if (canStop()) stop();
    }

    private RepositoryCallback<State> callback(Consumer<State> success, Runnable failure) {
        int request = generation;
        return new RepositoryCallback<>() {
            @Override public void onSuccess(State result) {
                if (open && request == generation) success.accept(result);
            }
            @Override public void onError(String message) {
                if (open && request == generation) failure.run();
            }
        };
    }
}
