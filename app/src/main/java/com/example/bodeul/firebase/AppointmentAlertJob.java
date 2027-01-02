package com.example.bodeul.firebase;

import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.DeviceNotificationSettingsRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.google.firebase.auth.FirebaseAuth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 기기에는 예약 내용 대신 조회 작업만 남긴다. 지연 실행 시에도 서버가 현재 접근을 허용한 결과만 쓴다. */
public final class AppointmentAlertJob extends JobService {
    private static final int PERIODIC = 62001;
    private static final int NEXT = 62002;
    private static final int HINT = 62003;
    private static final String WATERMARK = "appointment_refresh";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Integer, JobParameters> pending = new HashMap<>();
    private static int generation;

    static String currentUid(Context context) {
        if (!HomeAppointmentAlerts.supported(context)) return "";
        var user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    static boolean enabled(Context context) {
        var channels = new DeviceNotificationSettingsRepository(context);
        return channels.isMatchEnabled() || channels.isReminderEnabled() || channels.isArrivalEnabled();
    }

    static void start(Context context) {
        if (!enabled(context)) {
            clear(context);
            return;
        }
        var jobs = context.getSystemService(JobScheduler.class);
        if (jobs != null && jobs.getPendingJob(PERIODIC) == null) schedule(context, PERIODIC, 0);
    }

    static void refresh(Context context) {
        if (!currentUid(context).isEmpty() && enabled(context)) schedule(context, HINT, 0);
    }

    private static void schedule(Context context, int id, long delay) {
        var jobs = context.getSystemService(JobScheduler.class);
        if (jobs == null) return;
        var builder = new JobInfo.Builder(id, new ComponentName(context, AppointmentAlertJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        if (id == PERIODIC) builder.setPeriodic(15 * 60_000L);
        else builder.setMinimumLatency(Math.max(0, delay));
        try {
            jobs.schedule(builder.build());
        } catch (IllegalStateException busy) {
            // 시스템의 작업 한도에 도달해도 홈 조회를 계속한다.
        }
    }

    static void accept(Context context, String uid, List<AppointmentNotice> notices, long requestedAt) {
        if (uid.isEmpty() || !uid.equals(currentUid(context)) || !enabled(context)) return;
        var prefs = context.getSharedPreferences(WATERMARK, MODE_PRIVATE);
        long last = prefs.getLong("last", 0);
        if (last > System.currentTimeMillis()) last = 0;
        if (requestedAt <= last) return;
        var plan = com.example.bodeul.domain.model.AppointmentAlertWindow.plan(notices, last, requestedAt);
        prefs.edit().putLong("last", requestedAt).apply();
        HomeAppointmentAlerts.display(context, plan);
        long next = plan.nextCheckAt();
        if (next != Long.MAX_VALUE && next - requestedAt <= 16 * 60_000L) {
            schedule(context, NEXT, Math.max(1000, next - System.currentTimeMillis()));
        }
    }

    public static void clear(Context context) {
        if (!BuildConfig.INTEGRATED_PREVIEW) return;
        generation++;
        var jobs = context.getSystemService(JobScheduler.class);
        if (jobs != null) {
            jobs.cancel(PERIODIC);
            jobs.cancel(NEXT);
            jobs.cancel(HINT);
        }
        context.getSharedPreferences(WATERMARK, MODE_PRIVATE).edit().clear().apply();
        var notifications = context.getSystemService(NotificationManager.class);
        if (notifications != null) {
            notifications.cancel(HomeAppointmentAlerts.MATCH.hashCode());
            notifications.cancel(HomeAppointmentAlerts.REMINDER.hashCode());
            notifications.cancel(HomeAppointmentAlerts.PROGRESS.hashCode());
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        String account = currentUid(this);
        if (account.isEmpty() || !enabled(this)) {
            clear(this);
            return false;
        }
        int attempt = generation;
        long started = System.currentTimeMillis();
        pending.put(params.getJobId(), params);
        handler.postAtTime(() -> finish(params), params, android.os.SystemClock.uptimeMillis() + 30_000L);
        ServiceLocator.provideBookingRepository(this).getSignedInNotices(account, new RepositoryCallback<>() {
            @Override public void onSuccess(List<AppointmentNotice> notices) {
                if (pending.get(params.getJobId()) != params) return;
                finish(params);
                if (attempt == generation) accept(getApplicationContext(), account, notices, started);
            }
            @Override public void onError(String ignored) { finish(params); }
        });
        return true;
    }

    private void finish(JobParameters params) {
        if (pending.remove(params.getJobId(), params)) {
            handler.removeCallbacksAndMessages(params);
            jobFinished(params, false);
        }
    }

    @Override public boolean onStopJob(JobParameters params) {
        pending.remove(params.getJobId(), params);
        handler.removeCallbacksAndMessages(params);
        return false;
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        pending.clear();
        super.onDestroy();
    }
}
