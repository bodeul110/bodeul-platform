package com.example.bodeul.ui.manager;

import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.concurrent.atomic.AtomicBoolean;

/** 서버 저장 없이 화면 표시용 현재 위치를 한 번만 읽는다. */
final class ManagerCurrentLocationReader {
    private static final long TIMEOUT_MILLIS = 10_000L;
    private static final long MAX_FALLBACK_AGE_MILLIS = 5 * 60_000L;

    enum Failure {
        PERMISSION_REQUIRED,
        LOCATION_SERVICE_DISABLED,
        TIMED_OUT,
        UNAVAILABLE
    }

    interface Callback {
        void onSuccess(@NonNull Location location);

        void onFailure(@NonNull Failure failure);
    }

    interface LegacyListenerCallback {
        void onLocationChanged(@NonNull LocationListener listener, @NonNull Location location);

        void onProviderDisabled(@NonNull LocationListener listener);
    }

    /** API 24~29에서도 모든 추상 콜백을 직접 구현하는 단발 위치 리스너다. */
    static final class LegacySingleUpdateListener implements LocationListener {
        private final LegacyListenerCallback callback;

        LegacySingleUpdateListener(@NonNull LegacyListenerCallback callback) {
            this.callback = callback;
        }

        @Override
        public void onLocationChanged(@NonNull Location location) {
            callback.onLocationChanged(this, location);
        }

        @Override
        public void onProviderDisabled(@NonNull String provider) {
            callback.onProviderDisabled(this);
        }

        @Override
        public void onProviderEnabled(@NonNull String provider) {
            // 단발 조회는 provider 활성화 이후 다음 위치 콜백을 그대로 기다린다.
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onStatusChanged(String provider, int status, Bundle extras) {
            // API 29 이하에서 호출될 수 있으므로 호환성을 위해 명시적으로 구현한다.
        }
    }

    private ManagerCurrentLocationReader() {
    }

    @android.annotation.SuppressLint("MissingPermission")
    static void read(@NonNull AppCompatActivity activity, @NonNull Callback callback) {
        if (!ManagerLocationSupport.hasForegroundLocationPermission(activity)) {
            callback.onFailure(Failure.PERMISSION_REQUIRED);
            return;
        }

        LocationManager locationManager = ContextCompat.getSystemService(activity, LocationManager.class);
        if (locationManager == null) {
            callback.onFailure(Failure.UNAVAILABLE);
            return;
        }

        String provider;
        try {
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            if (!gpsEnabled && !networkEnabled) {
                callback.onFailure(Failure.LOCATION_SERVICE_DISABLED);
                return;
            }
            provider = localProvider(ManagerLocationSupport.hasFineLocationPermission(activity),
                    gpsEnabled, networkEnabled);
        } catch (RuntimeException exception) {
            callback.onFailure(Failure.UNAVAILABLE);
            return;
        }
        if (provider == null) {
            callback.onFailure(Failure.UNAVAILABLE);
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestLegacyCurrentLocation(activity, locationManager, provider, callback);
            return;
        }

        AtomicBoolean completed = new AtomicBoolean(false);
        CancellationSignal cancellationSignal = new CancellationSignal();
        Handler mainHandler = new Handler(Looper.getMainLooper());
        Runnable timeout = () -> {
            if (completed.compareAndSet(false, true)) {
                cancellationSignal.cancel();
                Location fallback = findFreshFallback(activity, locationManager);
                if (fallback != null) {
                    callback.onSuccess(fallback);
                } else {
                    callback.onFailure(Failure.TIMED_OUT);
                }
            }
        };
        mainHandler.postDelayed(timeout, TIMEOUT_MILLIS);

        try {
            locationManager.getCurrentLocation(
                    provider,
                    cancellationSignal,
                    ContextCompat.getMainExecutor(activity),
                    location -> {
                        if (!completed.compareAndSet(false, true)) {
                            return;
                        }
                        mainHandler.removeCallbacks(timeout);
                        if (location != null) {
                            callback.onSuccess(location);
                            return;
                        }
                        Location fallback = findFreshFallback(activity, locationManager);
                        if (fallback != null) {
                            callback.onSuccess(fallback);
                        } else {
                            callback.onFailure(Failure.UNAVAILABLE);
                        }
                    });
        } catch (RuntimeException exception) {
            mainHandler.removeCallbacks(timeout);
            cancellationSignal.cancel();
            if (completed.compareAndSet(false, true)) {
                callback.onFailure(Failure.UNAVAILABLE);
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static void requestLegacyCurrentLocation(
            AppCompatActivity activity,
            LocationManager locationManager,
            String provider,
            Callback callback
    ) {
        AtomicBoolean completed = new AtomicBoolean(false);
        Handler mainHandler = new Handler(Looper.getMainLooper());
        Runnable[] timeoutHolder = new Runnable[1];
        LocationListener listener = new LegacySingleUpdateListener(new LegacyListenerCallback() {
            @Override
            public void onLocationChanged(
                    @NonNull LocationListener source,
                    @NonNull Location location
            ) {
                if (!completed.compareAndSet(false, true)) {
                    return;
                }
                mainHandler.removeCallbacks(timeoutHolder[0]);
                removeLegacyUpdates(locationManager, source);
                callback.onSuccess(location);
            }

            @Override
            public void onProviderDisabled(@NonNull LocationListener source) {
                if (!completed.compareAndSet(false, true)) {
                    return;
                }
                mainHandler.removeCallbacks(timeoutHolder[0]);
                removeLegacyUpdates(locationManager, source);
                callback.onFailure(Failure.LOCATION_SERVICE_DISABLED);
            }
        });
        timeoutHolder[0] = () -> {
            if (!completed.compareAndSet(false, true)) {
                return;
            }
            removeLegacyUpdates(locationManager, listener);
            Location fallback = findFreshFallback(activity, locationManager);
            if (fallback != null) {
                callback.onSuccess(fallback);
            } else {
                callback.onFailure(Failure.TIMED_OUT);
            }
        };
        mainHandler.postDelayed(timeoutHolder[0], TIMEOUT_MILLIS);

        try {
            locationManager.requestSingleUpdate(provider, listener, Looper.getMainLooper());
        } catch (RuntimeException exception) {
            mainHandler.removeCallbacks(timeoutHolder[0]);
            if (completed.compareAndSet(false, true)) {
                callback.onFailure(Failure.UNAVAILABLE);
            }
        }
    }

    private static void removeLegacyUpdates(
            LocationManager locationManager,
            LocationListener listener
    ) {
        try {
            locationManager.removeUpdates(listener);
        } catch (RuntimeException ignored) {
            // 조회 도중 권한이나 provider 상태가 바뀌어도 완료 콜백은 계속 전달한다.
        }
    }

    @Nullable
    static String localProvider(boolean preciseAllowed, boolean gpsEnabled, boolean networkEnabled) {
        if (preciseAllowed && gpsEnabled) return LocationManager.GPS_PROVIDER;
        return networkEnabled ? LocationManager.NETWORK_PROVIDER : null;
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static Location findFreshFallback(
            AppCompatActivity activity,
            LocationManager locationManager
    ) {
        try {
            if (!ManagerLocationSupport.hasForegroundLocationPermission(activity)) return null;
            Location fallback = ManagerLocationSupport.hasFineLocationPermission(activity)
                    ? ManagerLocationSupport.findBestLastKnownLocation(activity, locationManager)
                    : locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            return fallback != null && isFreshFallback(fallback.getTime(), System.currentTimeMillis())
                    ? fallback
                    : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    static boolean isFreshFallback(long locationTimeMillis, long nowMillis) {
        if (locationTimeMillis <= 0L || nowMillis <= 0L) {
            return false;
        }
        return Math.abs(nowMillis - locationTimeMillis) <= MAX_FALLBACK_AGE_MILLIS;
    }
}
