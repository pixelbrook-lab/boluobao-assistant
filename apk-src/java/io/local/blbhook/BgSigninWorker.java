package io.local.blbhook;

import android.app.AlarmManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.local.blbhook.sfacg.BgScheduleMath;
import io.local.blbhook.sfacg.SigninEngine;

/**
 * Silent daily background sign-in scheduler and hook handler running inside {@code com.sfacg}.
 * Reuses host-declared main-process {@code JobInfoSchedulerService} and
 * {@code AlarmManagerSchedulerBroadcastReceiver} with private job ID / intent flag so host
 * datatransport jobs are never disturbed, no Activity is ever launched, and host signing +
 * CookieJar are reused 100% natively.
 */
public final class BgSigninWorker {
    private static final String TAG = "BLBHook";
    private static final String HOST_PACKAGE = "com.sfacg";
    private static final String JOB_SERVICE_CLASS =
            "com.google.android.datatransport.runtime.scheduling.jobscheduling.JobInfoSchedulerService";
    private static final String ALARM_RECEIVER_CLASS =
            "com.google.android.datatransport.runtime.scheduling.jobscheduling.AlarmManagerSchedulerBroadcastReceiver";

    public static final int JOB_ID = 0x424C4201; // 1112293889
    private static final int ALARM_REQUEST_CODE = 0x424C4202;
    private static final int NOTIFY_ID = 0x424C4203;
    private static final String NOTIFY_CHANNEL_ID = "blbhook_bg_signin";
    public static final String EXTRA_BG_SIGNIN = "blbhook_bg_signin";
    public static final String EXTRA_BG_FORCE_STATUS = "blbhook_bg_force_status";
    private static final long JOB_WINDOW_MS = 30L * 60L * 1000L;
    private static final long RECEIVER_TIMEOUT_MS = 8_500L;

    private static final AtomicBoolean JOB_HOOKED = new AtomicBoolean(false);
    private static final AtomicBoolean ALARM_HOOKED = new AtomicBoolean(false);
    private static final AtomicBoolean READY_LOGGED = new AtomicBoolean(false);
    private static final AtomicBoolean STARTUP_SYNC_POSTED = new AtomicBoolean(false);
    private static final AtomicBoolean SCHEDULED_IN_PROCESS = new AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Random RANDOM = new Random();

    private BgSigninWorker() {
    }

    public static void install(XposedModule module, Application app) {
        if (module == null || app == null) {
            return;
        }
        Prefs.init(app);
        ClassLoader loader = app.getClassLoader();
        hookJobService(module, loader, app);
        hookAlarmReceiver(module, loader, app);
        if ((JOB_HOOKED.get() || ALARM_HOOKED.get()) && READY_LOGGED.compareAndSet(false, true)) {
            Log.i(TAG, "Background sign-in worker ready");
        }
        if (STARTUP_SYNC_POSTED.compareAndSet(false, true)) {
            final Application hostApp = app;
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!SCHEDULED_IN_PROCESS.get() && !SigninService.get().isBusy()) {
                        syncSchedule(hostApp);
                    }
                }
            }, 1200L);
        }
    }

    private static void hookJobService(XposedModule module, ClassLoader loader, final Application app) {
        if (!JOB_HOOKED.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> serviceType = Class.forName(JOB_SERVICE_CLASS, false, loader);
            Method onStartJob = resolveMethod(serviceType, "onStartJob", JobParameters.class);
            module.hook(onStartJob).setId("blbhook-bg-job-start").intercept(chain -> {
                Object arg0 = chain.getArg(0);
                if (arg0 instanceof JobParameters && ((JobParameters) arg0).getJobId() == JOB_ID) {
                    final JobParameters params = (JobParameters) arg0;
                    final JobService service = (chain.getThisObject() instanceof JobService)
                            ? (JobService) chain.getThisObject() : null;
                    Log.i(TAG, "Background sign-in triggered (job)");
                    SigninService.get().runBackgroundSignin(app, false, new SigninService.BgCallback() {
                        @Override
                        public void onFinished(boolean shouldRetry, String notifyTitle, String notifyText) {
                            if (notifyTitle != null && notifyText != null) {
                                postNotification(app, notifyTitle, notifyText);
                            }
                            if (shouldRetry) {
                                scheduleRetry(app);
                            } else {
                                syncSchedule(app);
                            }
                            if (service != null) {
                                try {
                                    service.jobFinished(params, false);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    });
                    return Boolean.TRUE;
                }
                return chain.proceed();
            });

            Method onStopJob = resolveMethod(serviceType, "onStopJob", JobParameters.class);
            module.hook(onStopJob).setId("blbhook-bg-job-stop").intercept(chain -> {
                Object arg0 = chain.getArg(0);
                if (arg0 instanceof JobParameters && ((JobParameters) arg0).getJobId() == JOB_ID) {
                    return Boolean.TRUE;
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            JOB_HOOKED.set(false);
            Log.e(TAG, "Failed to hook JobInfoSchedulerService", error);
        }
    }

    private static void hookAlarmReceiver(XposedModule module, ClassLoader loader, final Application app) {
        if (!ALARM_HOOKED.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> receiverType = Class.forName(ALARM_RECEIVER_CLASS, false, loader);
            Method onReceive = resolveMethod(receiverType, "onReceive", Context.class, Intent.class);
            module.hook(onReceive).setId("blbhook-bg-alarm-receive").intercept(chain -> {
                Object arg1 = chain.getArg(1);
                if (arg1 instanceof Intent && ((Intent) arg1).getBooleanExtra(EXTRA_BG_SIGNIN, false)) {
                    Intent intent = (Intent) arg1;
                    boolean forceStatus = intent.getBooleanExtra(EXTRA_BG_FORCE_STATUS, false);
                    final BroadcastReceiver receiver = (chain.getThisObject() instanceof BroadcastReceiver)
                            ? (BroadcastReceiver) chain.getThisObject() : null;
                    final BroadcastReceiver.PendingResult pending = receiver != null ? safeGoAsync(receiver) : null;
                    final AtomicBoolean finished = new AtomicBoolean(false);
                    final Runnable finishPending = new Runnable() {
                        @Override
                        public void run() {
                            if (finished.compareAndSet(false, true) && pending != null) {
                                try {
                                    pending.finish();
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    };
                    if (pending != null) {
                        MAIN.postDelayed(finishPending, RECEIVER_TIMEOUT_MS);
                    }
                    Log.i(TAG, "Background sign-in triggered (alarm, forceStatus=" + forceStatus + ")");
                    SigninService.get().runBackgroundSignin(app, forceStatus, new SigninService.BgCallback() {
                        @Override
                        public void onFinished(boolean shouldRetry, String notifyTitle, String notifyText) {
                            if (notifyTitle != null && notifyText != null) {
                                postNotification(app, notifyTitle, notifyText);
                            }
                            if (shouldRetry) {
                                scheduleRetry(app);
                            } else {
                                syncSchedule(app);
                            }
                            MAIN.removeCallbacks(finishPending);
                            finishPending.run();
                        }
                    });
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            ALARM_HOOKED.set(false);
            Log.e(TAG, "Failed to hook AlarmManagerSchedulerBroadcastReceiver", error);
        }
    }

    public static void syncSchedule(Context context) {
        Context base = context != null ? context : Prefs.context();
        if (base == null) {
            return;
        }
        Context app = base.getApplicationContext();
        if (app == null) {
            app = base;
        }
        SCHEDULED_IN_PROCESS.set(true);
        boolean enabled = Prefs.getBoolean(Prefs.AUTO_SIGNIN, true)
                && Prefs.getBoolean(Prefs.BG_SIGNIN, true);
        if (!enabled) {
            cancelAll(app);
            return;
        }
        int minutes = BgScheduleMath.sanitizeMinutes(
                Prefs.getInt(Prefs.BG_SIGNIN_MINUTES, BgScheduleMath.DEFAULT_MINUTES));
        boolean doneToday = isDoneToday();
        long now = System.currentTimeMillis();
        boolean jitter = Prefs.getBoolean(Prefs.BG_JITTER, false);
        int jitterMinutes = jitter ? RANDOM.nextInt(BgScheduleMath.MAX_JITTER_MINUTES + 1) : 0;
        long triggerAt = BgScheduleMath.nextTriggerMillis(now, minutes, doneToday, jitter, jitterMinutes);
        long delayMs = Math.max(60_000L, triggerAt - now);
        scheduleJobAndAlarm(app, triggerAt, delayMs, "daily(" + BgScheduleMath.formatHm(minutes)
                + (jitter ? "+random(" + jitterMinutes + "m)" : "") + ")");
    }

    public static void scheduleRetry(Context context) {
        Context base = context != null ? context : Prefs.context();
        if (base == null) {
            return;
        }
        Context app = base.getApplicationContext();
        if (app == null) {
            app = base;
        }
        SCHEDULED_IN_PROCESS.set(true);
        String today = SigninEngine.todayUtc8();
        int retries = today.equals(Prefs.getString(Prefs.BG_RETRY_DATE, ""))
                ? Prefs.getInt(Prefs.BG_RETRY_COUNT, 0) : 0;
        int maximum = BgScheduleMath.sanitizeRetryCount(Prefs.getInt(Prefs.BG_RETRY_MAX, 1));
        long now = System.currentTimeMillis();
        long triggerAt = BgScheduleMath.nextRetryMillis(now, retries, maximum,
                Prefs.getString(Prefs.LAST_OUTCOME, ""));
        if (triggerAt < 0L) {
            syncSchedule(app);
            return;
        }
        Prefs.putString(Prefs.BG_RETRY_DATE, today);
        Prefs.putInt(Prefs.BG_RETRY_COUNT, retries + 1);
        long delayMs = Math.max(BgScheduleMath.MIN_RETRY_GAP_MS, triggerAt - now);
        scheduleJobAndAlarm(app, triggerAt, delayMs, "retry#" + (retries + 1) + "/" + maximum);
    }

    public static void resetRetryCount() {
        Prefs.putInt(Prefs.BG_RETRY_COUNT, 0);
    }

    private static void scheduleJobAndAlarm(Context app, long triggerAtMillis, long delayMs, String reason) {
        try {
            JobScheduler scheduler = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) {
                ComponentName component = new ComponentName(HOST_PACKAGE, JOB_SERVICE_CLASS);
                JobInfo.Builder builder = new JobInfo.Builder(JOB_ID, component)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setMinimumLatency(delayMs)
                        .setOverrideDeadline(delayMs + JOB_WINDOW_MS);
                if (hasBootPermission(app)) {
                    builder.setPersisted(true);
                }
                int code = scheduler.schedule(builder.build());
                if (code != JobScheduler.RESULT_SUCCESS) {
                    Log.w(TAG, "JobScheduler schedule returned " + code);
                }
            }
        } catch (Throwable error) {
            Log.w(TAG, "JobScheduler schedule failed: " + error.getClass().getSimpleName());
        }

        try {
            AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (alarmManager != null) {
                PendingIntent pi = buildAlarmIntent(app, false);
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            }
        } catch (Throwable error) {
            Log.w(TAG, "AlarmManager schedule failed: " + error.getClass().getSimpleName());
        }
        Log.i(TAG, "Background sign-in scheduled [" + reason + "] in " + (delayMs / 60_000L) + " min");
    }

    public static void cancelAll(Context app) {
        if (app == null) {
            return;
        }
        SCHEDULED_IN_PROCESS.set(true);
        try {
            JobScheduler scheduler = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) {
                scheduler.cancel(JOB_ID);
            }
        } catch (Throwable ignored) {
        }
        try {
            AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (alarmManager != null) {
                PendingIntent pi = buildAlarmIntent(app, true);
                if (pi != null) {
                    alarmManager.cancel(pi);
                    pi.cancel();
                }
            }
        } catch (Throwable ignored) {
        }
        Log.i(TAG, "Background sign-in schedule cancelled");
    }

    public static boolean isDoneToday() {
        String today = SigninEngine.todayUtc8();
        if (today.equals(Prefs.getString(Prefs.LAST_SUCCESS_DATE, ""))) {
            return true;
        }
        if (today.equals(Prefs.getString(Prefs.SIGNED_DATE, ""))
                && Prefs.getBoolean(Prefs.SIGNED_TODAY, false)) {
            return true;
        }
        return today.equals(Prefs.getString(Prefs.LAST_ATTEMPT_DATE, ""))
                && !"NETWORK_ERROR".equals(Prefs.getString(Prefs.LAST_OUTCOME, ""));
    }

    public static void postNotification(Context context, String title, String content) {
        if (context == null || !Prefs.getBoolean(Prefs.BG_NOTIFY, true)) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(
                        NOTIFY_CHANNEL_ID, "菠萝包助手 后台自动签到", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("菠萝包轻小说后台静默签到结果通知");
                nm.createNotificationChannel(channel);
            }
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, NOTIFY_CHANNEL_ID)
                    : new Notification.Builder(context);
            int icon = context.getApplicationInfo().icon;
            if (icon == 0) {
                icon = android.R.drawable.ic_dialog_info;
            }
            builder.setSmallIcon(icon)
                    .setContentTitle(title)
                    .setContentText(content)
                    .setAutoCancel(true);
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(HOST_PACKAGE);
            if (launch != null) {
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                builder.setContentIntent(PendingIntent.getActivity(context, NOTIFY_ID, launch, flags));
            }
            nm.notify(NOTIFY_ID, builder.build());
        } catch (Throwable ignored) {
            // Missing POST_NOTIFICATIONS on Android 13+ or OEM restriction: ignore quietly.
        }
    }

    private static PendingIntent buildAlarmIntent(Context app, boolean noCreate) {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(HOST_PACKAGE, ALARM_RECEIVER_CLASS));
        intent.putExtra(EXTRA_BG_SIGNIN, true);
        int flags = noCreate ? PendingIntent.FLAG_NO_CREATE : PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(app, ALARM_REQUEST_CODE, intent, flags);
    }

    private static boolean hasBootPermission(Context app) {
        try {
            return app.checkSelfPermission("android.permission.RECEIVE_BOOT_COMPLETED")
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static BroadcastReceiver.PendingResult safeGoAsync(BroadcastReceiver receiver) {
        try {
            return receiver.goAsync();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method resolveMethod(Class<?> type, String name, Class<?>... params)
            throws NoSuchMethodException {
        try {
            return type.getMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return type.getDeclaredMethod(name, params);
        }
    }
}
