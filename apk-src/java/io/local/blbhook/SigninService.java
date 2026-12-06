package io.local.blbhook;

import android.app.Activity;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

import io.local.blbhook.purify.PurifyConfig;
import io.local.blbhook.purify.ViewSweeper;
import io.local.blbhook.sfacg.BgScheduleMath;
import io.local.blbhook.sfacg.HostTransport;
import io.local.blbhook.sfacg.SfClient;
import io.local.blbhook.sfacg.SigninEngine;
import io.local.blbhook.ui.Bridge;
import io.local.blbhook.ui.StatusSnapshot;
import io.local.blbhook.ui.Toasts;

public final class SigninService implements Bridge {
    public interface BgCallback {
        void onFinished(boolean shouldRetry, String notifyTitle, String notifyText);
    }

    private static final String TAG = "BLBHook";
    private static final boolean DEBUG_DEFAULT = false;
    private static final SigninService INSTANCE = new SigninService();

    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "BLBHook-Signin");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicBoolean automaticPending = new AtomicBoolean(false);

    private volatile Application application;
    private volatile SigninEngine engine;
    private volatile SigninEngine.SignStatus lastStatus;

    private SigninService() {
    }

    public static SigninService get() {
        return INSTANCE;
    }

    public void initialize(Application app) {
        if (app == null) {
            return;
        }
        Prefs.init(app);
        application = app;
        if (engine != null) {
            return;
        }
        synchronized (this) {
            if (engine != null) {
                return;
            }
            try {
                HostTransport transport = new HostTransport(app.getClassLoader(), new EngineLogger());
                engine = new SigninEngine(transport);
                info("Sign-in engine ready");
            } catch (Throwable error) {
                Log.e(TAG, "Sign-in engine initialization failed", error);
            }
        }
    }

    public void onMainActivity(Activity activity, boolean hasFocus) {
        if (activity == null) {
            return;
        }
        Application app = activity.getApplication();
        initialize(app);
        if (!Prefs.getBoolean(Prefs.HINT_SHOWN, false)) {
            Prefs.putBoolean(Prefs.HINT_SHOWN, true);
            toast("菠萝包助手已启用：长按底栏「我的」可打开设置");
        }
        if (!hasFocus || !canAttemptAutomatically()) {
            return;
        }
        if (!automaticPending.compareAndSet(false, true)) {
            return;
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                automaticPending.set(false);
                if (canAttemptAutomatically() && busy.compareAndSet(false, true)) {
                    worker.execute(new Runnable() {
                        @Override
                        public void run() {
                            runAutomatic();
                        }
                    });
                }
            }
        }, 2500L);
    }

    @Override
    public boolean isAutoSigninEnabled() {
        return Prefs.getBoolean(Prefs.AUTO_SIGNIN, true);
    }

    @Override
    public void setAutoSigninEnabled(boolean value) {
        Prefs.putBoolean(Prefs.AUTO_SIGNIN, value);
        BgSigninWorker.syncSchedule(application);
    }

    @Override
    public boolean isClaimRewardsEnabled() {
        return Prefs.getBoolean(Prefs.CLAIM_REWARDS, false);
    }

    @Override
    public void setClaimRewardsEnabled(boolean value) {
        Prefs.putBoolean(Prefs.CLAIM_REWARDS, value);
    }

    @Override
    public boolean isBgSigninEnabled() {
        return Prefs.getBoolean(Prefs.BG_SIGNIN, true);
    }

    @Override
    public void setBgSigninEnabled(boolean value) {
        Prefs.putBoolean(Prefs.BG_SIGNIN, value);
        BgSigninWorker.syncSchedule(application);
    }

    @Override
    public int getBgSigninMinutes() {
        return BgScheduleMath.sanitizeMinutes(
                Prefs.getInt(Prefs.BG_SIGNIN_MINUTES, BgScheduleMath.DEFAULT_MINUTES));
    }

    @Override
    public void setBgSigninMinutes(int minutesFromMidnight) {
        Prefs.putInt(Prefs.BG_SIGNIN_MINUTES, BgScheduleMath.sanitizeMinutes(minutesFromMidnight));
        BgSigninWorker.syncSchedule(application);
    }

    @Override
    public boolean isBgJitterEnabled() {
        return Prefs.getBoolean(Prefs.BG_JITTER, false);
    }

    @Override
    public void setBgJitterEnabled(boolean value) {
        Prefs.putBoolean(Prefs.BG_JITTER, value);
        BgSigninWorker.syncSchedule(application);
    }

    @Override
    public int getBgRetryCount() {
        return BgScheduleMath.sanitizeRetryCount(Prefs.getInt(Prefs.BG_RETRY_MAX, 1));
    }

    @Override
    public void setBgRetryCount(int value) {
        Prefs.putInt(Prefs.BG_RETRY_MAX, BgScheduleMath.sanitizeRetryCount(value));
        BgSigninWorker.syncSchedule(application);
    }

    @Override
    public String getNextBgScheduleSummary() {
        if (!isAutoSigninEnabled() || !isBgSigninEnabled()) {
            return "已暂停后台定时签到";
        }
        String summary = "下次计划：" + BgScheduleMath.describeNextTrigger(
                System.currentTimeMillis(), getBgSigninMinutes(), BgSigninWorker.isDoneToday());
        return isBgJitterEnabled() ? summary + " · 随机延迟0–30分钟" : summary;
    }

    @Override
    public boolean isBgNotifyEnabled() {
        return Prefs.getBoolean(Prefs.BG_NOTIFY, true);
    }

    @Override
    public void setBgNotifyEnabled(boolean value) {
        Prefs.putBoolean(Prefs.BG_NOTIFY, value);
    }

    @Override
    public boolean isPurifyMasterEnabled() {
        return PurifyConfig.shared().isMasterEnabled();
    }

    @Override
    public void setPurifyMasterEnabled(boolean value) {
        PurifyConfig.shared().setMasterEnabled(value);
        ViewSweeper.get().reapplyActive();
    }

    @Override
    public boolean isPurifyRuleEnabled(String key) {
        return PurifyConfig.shared().isRuleEnabled(key);
    }

    @Override
    public void setPurifyRuleEnabled(String key, boolean value) {
        PurifyConfig.shared().setRuleEnabled(key, value);
        ViewSweeper.get().reapplyActive();
    }

    @Override
    public void setPurifyGroupEnabled(String groupId, boolean value) {
        PurifyConfig.shared().setGroupEnabled(groupId, value);
        ViewSweeper.get().reapplyActive();
    }

    @Override
    public void resetPurifyDefaults() {
        PurifyConfig.shared().resetDefaults();
        ViewSweeper.get().reapplyActive();
    }

    @Override
    public boolean isBusy() {
        return busy.get();
    }

    @Override
    public StatusSnapshot snapshot() {
        boolean known = SigninEngine.todayUtc8().equals(Prefs.getString(Prefs.SIGNED_DATE, ""));
        boolean signed = known && Prefs.getBoolean(Prefs.SIGNED_TODAY, false);
        return new StatusSnapshot(known, signed, Prefs.getInt(Prefs.CONTINUE_DAYS, 0),
                Prefs.getString(Prefs.LAST_OUTCOME, null), Prefs.getString(Prefs.LAST_MESSAGE, null),
                Prefs.getLong(Prefs.LAST_UPDATE_TIME, 0L));
    }

    @Override
    public void refresh(final Runnable onDone) {
        if (engine == null || !busy.compareAndSet(false, true)) {
            finishCallback(onDone);
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    SigninEngine.SignStatus status = engine.fetchStatus();
                    recordStatus(status);
                    if (status.signedTodayKnown() && status.signedToday()) {
                        BgSigninWorker.resetRetryCount();
                        BgSigninWorker.syncSchedule(application);
                    }
                } catch (SigninEngine.SigninException error) {
                    SigninEngine.Outcome outcome = outcomeFor(error);
                    recordResult(outcome, safeMessage(error.getMessage()));
                    if (outcome == SigninEngine.Outcome.SESSION_INVALID) {
                        toast("未登录或登录已失效，请在菠萝包中登录");
                    }
                } catch (Throwable error) {
                    recordResult(SigninEngine.Outcome.NETWORK_ERROR, "状态刷新失败");
                    Log.e(TAG, "Status refresh failed", error);
                } finally {
                    busy.set(false);
                    finishCallback(onDone);
                }
            }
        });
    }

    @Override
    public void signNow(final Runnable onDone) {
        if (engine == null || !busy.compareAndSet(false, true)) {
            finishCallback(onDone);
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                runManualSignin(onDone);
            }
        });
    }

    @Override
    public void testBgSignin(final Runnable onDone) {
        if (engine == null || busy.get()) {
            finishCallback(onDone);
            return;
        }
        final Application app = application;
        info("Background sign-in triggered (manual test, forceStatus=true)");
        runBackgroundSignin(app, true, new BgCallback() {
            @Override
            public void onFinished(boolean shouldRetry, String notifyTitle, String notifyText) {
                if (notifyTitle != null && notifyText != null) {
                    BgSigninWorker.postNotification(app, notifyTitle, notifyText);
                }
                if (shouldRetry) {
                    BgSigninWorker.scheduleRetry(app);
                } else {
                    BgSigninWorker.syncSchedule(app);
                }
                toast(bgTestSummaryMessage());
                if (onDone != null) {
                    onDone.run();
                }
            }
        });
    }

    private String bgTestSummaryMessage() {
        StatusSnapshot snap = snapshot();
        String outcome = snap.lastOutcome == null ? "" : snap.lastOutcome;
        if ("SUCCESS".equals(outcome)) {
            return snap.continueDays > 0
                    ? "后台签到测试完成：签到成功（连续 " + snap.continueDays + " 天）"
                    : "后台签到测试完成：签到成功";
        }
        if ("ALREADY_SIGNED".equals(outcome)) {
            return snap.continueDays > 0
                    ? "后台签到测试完成：今日已签到（连续 " + snap.continueDays + " 天）"
                    : "后台签到测试完成：今日已签到";
        }
        if ("SESSION_INVALID".equals(outcome)) {
            return "后台签到测试：登录已失效，请重新登录";
        }
        if ("MAINTENANCE".equals(outcome)) {
            return "后台签到测试：维护时段（0–1 点）";
        }
        if ("NETWORK_ERROR".equals(outcome)) {
            return "后台签到测试失败：网络请求失败";
        }
        return "后台签到测试完成：" + (snap.lastMessage != null && !snap.lastMessage.isEmpty()
                ? snap.lastMessage : "状态已刷新");
    }

    private void runManualSignin(Runnable onDone) {
        try {
            SigninEngine.SignResult result = engine.signin();
            recordResult(result.outcome(), result.message());
            if (result.outcome() == SigninEngine.Outcome.SUCCESS) {
                Prefs.putString(Prefs.SIGNED_DATE, SigninEngine.todayUtc8());
                Prefs.putBoolean(Prefs.SIGNED_TODAY, true);
            }
            if (result.outcome() == SigninEngine.Outcome.SUCCESS
                    || result.outcome() == SigninEngine.Outcome.ALREADY_SIGNED) {
                BgSigninWorker.resetRetryCount();
                Long days = null;
                try {
                    SigninEngine.SignStatus status = engine.fetchStatus();
                    recordStatus(status);
                    days = status.totalContinueDays();
                } catch (Throwable error) {
                    Log.w(TAG, "Post-sign-in status refresh failed: "
                            + error.getClass().getSimpleName());
                }
                claimEligibleRewards(days);
                BgSigninWorker.syncSchedule(application);
            }
            toast(manualMessage(result));
            info("Manual sign-in: " + result.outcome() + " http=" + result.httpCode()
                    + " error=" + result.errorCode());
        } catch (SigninEngine.SigninException error) {
            SigninEngine.Outcome outcome = outcomeFor(error);
            recordResult(outcome, safeMessage(error.getMessage()));
            toast(outcome == SigninEngine.Outcome.SESSION_INVALID
                    ? "未登录或登录已失效，请在菠萝包中登录"
                    : "签到失败：" + displayMessage(outcome, error.getMessage()));
        } catch (Throwable error) {
            recordResult(SigninEngine.Outcome.NETWORK_ERROR, "模块调用失败");
            Log.e(TAG, "Manual sign-in failed", error);
            toast("签到失败：模块调用失败");
        } finally {
            busy.set(false);
            finishCallback(onDone);
        }
    }

    public void runBackgroundSignin(Application app, final boolean forceStatus, final BgCallback callback) {
        initialize(app);
        if (engine == null) {
            finishBg(callback, true, null, null);
            return;
        }
        if (!forceStatus) {
            if (!isAutoSigninEnabled() || !isBgSigninEnabled()) {
                info("Background sign-in skipped (disabled)");
                finishBg(callback, false, null, null);
                return;
            }
            if (SigninEngine.isInMaintenanceWindow()) {
                info("Background sign-in skipped (maintenance window)");
                finishBg(callback, true, null, null);
                return;
            }
            if (BgSigninWorker.isDoneToday()) {
                info("Background sign-in skipped (already done today)");
                finishBg(callback, false, null, null);
                return;
            }
        }
        if (!busy.compareAndSet(false, true)) {
            info("Background sign-in skipped (busy)");
            finishBg(callback, false, null, null);
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String today = SigninEngine.todayUtc8();
                boolean shouldRetry = false;
                boolean attemptedSignin = false;
                String notifyTitle = null;
                String notifyText = null;
                try {
                    SigninEngine.SignStatus status = engine.fetchStatus();
                    recordStatus(status);
                    if (status.signedTodayKnown() && status.signedToday()) {
                        BgSigninWorker.resetRetryCount();
                        recordResult(SigninEngine.Outcome.ALREADY_SIGNED, "今日已签到");
                        info("Background sign-in: ALREADY_SIGNED continueDays=" + status.totalContinueDays());
                        claimEligibleRewards(status.totalContinueDays());
                        return;
                    }
                    if (!status.signedTodayKnown()) {
                        recordResult(SigninEngine.Outcome.BUSINESS_ERROR, "无法确认今日签到状态");
                        shouldRetry = true;
                        return;
                    }
                    if (SigninEngine.isInMaintenanceWindow()) {
                        info("Background sign-in deferred (maintenance window)");
                        shouldRetry = true;
                        return;
                    }
                    attemptedSignin = true;
                    Prefs.putString(Prefs.LAST_ATTEMPT_DATE, today);
                    SigninEngine.SignResult result = engine.signin();
                    recordResult(result.outcome(), result.outcome() == SigninEngine.Outcome.SUCCESS
                            ? "已后台自动签到" : result.message());
                    info("Background sign-in: " + result.outcome() + " http=" + result.httpCode()
                            + " error=" + result.errorCode());
                    if (result.outcome() == SigninEngine.Outcome.SUCCESS) {
                        BgSigninWorker.resetRetryCount();
                        Prefs.putString(Prefs.SIGNED_DATE, today);
                        Prefs.putBoolean(Prefs.SIGNED_TODAY, true);
                        Long nextDays = status.totalContinueDays() != null
                                ? status.totalContinueDays() + 1L : null;
                        if (nextDays != null) {
                            Prefs.putInt(Prefs.CONTINUE_DAYS,
                                    (int) Math.min(nextDays, Integer.MAX_VALUE));
                        }
                        claimEligibleRewards(nextDays);
                        notifyTitle = "菠萝包助手 后台自动签到成功";
                        notifyText = nextDays != null
                                ? "今日已完成签到 · 连续签到 " + nextDays + " 天"
                                : "今日已完成每日签到";
                    } else if (result.outcome() == SigninEngine.Outcome.ALREADY_SIGNED) {
                        BgSigninWorker.resetRetryCount();
                        Prefs.putString(Prefs.SIGNED_DATE, today);
                        Prefs.putBoolean(Prefs.SIGNED_TODAY, true);
                        claimEligibleRewards(status.totalContinueDays());
                    } else if (result.outcome() == SigninEngine.Outcome.SESSION_INVALID) {
                        notifyTitle = "菠萝包助手 自动签到需要登录";
                        notifyText = "登录状态已失效，请打开菠萝包重新登录";
                    } else if (result.outcome() == SigninEngine.Outcome.RISK_CONTROL) {
                        notifyTitle = "菠萝包助手 自动签到已暂停";
                        notifyText = "触发接口风控，请打开菠萝包手动签到";
                    } else if (result.outcome() == SigninEngine.Outcome.NETWORK_ERROR
                            || result.outcome() == SigninEngine.Outcome.HTTP_ERROR
                            || result.outcome() == SigninEngine.Outcome.MAINTENANCE) {
                        Prefs.putString(Prefs.LAST_ATTEMPT_DATE, "");
                        shouldRetry = true;
                    }
                } catch (SigninEngine.SigninException error) {
                    SigninEngine.Outcome outcome = outcomeFor(error);
                    recordResult(outcome, safeMessage(error.getMessage()));
                    info("Background sign-in failed: " + outcome + " http=" + error.httpCode()
                            + " error=" + error.errorCode());
                    if (outcome == SigninEngine.Outcome.NETWORK_ERROR
                            || outcome == SigninEngine.Outcome.HTTP_ERROR) {
                        if (attemptedSignin) {
                            Prefs.putString(Prefs.LAST_ATTEMPT_DATE, "");
                        }
                        shouldRetry = true;
                    } else if (outcome == SigninEngine.Outcome.SESSION_INVALID) {
                        notifyTitle = "菠萝包助手 自动签到需要登录";
                        notifyText = "登录状态已失效，请打开菠萝包重新登录";
                    }
                } catch (Throwable error) {
                    recordResult(SigninEngine.Outcome.NETWORK_ERROR, "后台签到异常");
                    Log.e(TAG, "Background sign-in failed", error);
                    if (attemptedSignin) {
                        Prefs.putString(Prefs.LAST_ATTEMPT_DATE, "");
                    }
                    shouldRetry = true;
                } finally {
                    busy.set(false);
                    finishBg(callback, shouldRetry, notifyTitle, notifyText);
                }
            }
        });
    }

    private void finishBg(final BgCallback callback, final boolean shouldRetry,
                          final String notifyTitle, final String notifyText) {
        if (callback == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                callback.onFinished(shouldRetry, notifyTitle, notifyText);
            }
        });
    }

    private void finishCallback(final Runnable onDone) {
        if (onDone == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                onDone.run();
            }
        });
    }

    private String manualMessage(SigninEngine.SignResult result) {
        switch (result.outcome()) {
            case SUCCESS:
                return "签到成功";
            case ALREADY_SIGNED:
                return "今日已签到";
            case MAINTENANCE:
                return "签到系统维护中（0–1 点）";
            case SESSION_INVALID:
                return "未登录或登录已失效，请在菠萝包中登录";
            default:
                return "签到失败：" + displayMessage(result.outcome(), result.message());
        }
    }

    private boolean canAttemptAutomatically() {
        String today = SigninEngine.todayUtc8();
        return engine != null
                && Prefs.getBoolean(Prefs.AUTO_SIGNIN, true)
                && !SigninEngine.isInMaintenanceWindow()
                && !today.equals(Prefs.getString(Prefs.LAST_ATTEMPT_DATE, ""))
                && !busy.get();
    }

    private void runAutomatic() {
        String today = SigninEngine.todayUtc8();
        Prefs.putString(Prefs.LAST_ATTEMPT_DATE, today);
        try {
            SigninEngine.SignStatus status = engine.fetchStatus();
            recordStatus(status);
            if (status.signedTodayKnown() && status.signedToday()) {
                BgSigninWorker.resetRetryCount();
                recordResult(SigninEngine.Outcome.ALREADY_SIGNED, "今日已签到");
                info("Automatic sign-in: ALREADY_SIGNED");
                claimEligibleRewards(status.totalContinueDays());
                BgSigninWorker.syncSchedule(application);
                return;
            }
            if (!status.signedTodayKnown()) {
                recordResult(SigninEngine.Outcome.BUSINESS_ERROR, "无法确认今日签到状态");
                toast("自动签到失败：无法确认今日签到状态");
                return;
            }
            SigninEngine.SignResult result = engine.signin();
            recordResult(result.outcome(), result.outcome() == SigninEngine.Outcome.SUCCESS
                    ? "已自动完成签到" : result.message());
            if (result.outcome() == SigninEngine.Outcome.SUCCESS) {
                Prefs.putString(Prefs.SIGNED_DATE, today);
                Prefs.putBoolean(Prefs.SIGNED_TODAY, true);
                if (status.totalContinueDays() != null) {
                    Prefs.putInt(Prefs.CONTINUE_DAYS,
                            (int) Math.min(status.totalContinueDays() + 1L, Integer.MAX_VALUE));
                }
            }
            toast(automaticMessage(result, status.totalContinueDays()));
            info("Automatic sign-in: " + result.outcome() + " http=" + result.httpCode()
                    + " error=" + result.errorCode());
            if (result.outcome() == SigninEngine.Outcome.SUCCESS
                    || result.outcome() == SigninEngine.Outcome.ALREADY_SIGNED) {
                BgSigninWorker.resetRetryCount();
                Long days = status.totalContinueDays();
                if (days != null && result.outcome() == SigninEngine.Outcome.SUCCESS) {
                    days = days + 1L;
                }
                claimEligibleRewards(days);
                BgSigninWorker.syncSchedule(application);
            }
        } catch (SigninEngine.SigninException error) {
            SigninEngine.Outcome outcome = outcomeFor(error);
            recordResult(outcome, safeMessage(error.getMessage()));
            info("Automatic status/sign-in failed: " + outcome + " http=" + error.httpCode()
                    + " error=" + error.errorCode());
            if (outcome == SigninEngine.Outcome.SESSION_INVALID) {
                toast("未登录或登录已失效，请在菠萝包中登录");
            } else {
                toast("自动签到失败：" + displayMessage(outcome, error.getMessage()));
            }
        } catch (Throwable error) {
            recordResult(SigninEngine.Outcome.NETWORK_ERROR, "模块调用失败");
            Log.e(TAG, "Automatic sign-in failed", error);
            toast("自动签到失败：模块调用失败");
        } finally {
            busy.set(false);
        }
    }

    private void recordStatus(SigninEngine.SignStatus status) {
        lastStatus = status;
        Prefs.putString(Prefs.SIGNED_DATE, status.signedTodayKnown() ? status.today() : "");
        Prefs.putBoolean(Prefs.SIGNED_TODAY, status.signedTodayKnown() && status.signedToday());
        Long days = status.totalContinueDays();
        Prefs.putInt(Prefs.CONTINUE_DAYS, days == null ? 0 : (int) Math.min(days, Integer.MAX_VALUE));
        Prefs.putLong(Prefs.LAST_UPDATE_TIME, System.currentTimeMillis());
        if (status.signedTodayKnown()) {
            boolean todaySuccess = status.today().equals(Prefs.getString(Prefs.LAST_SUCCESS_DATE, ""));
            String prevOutcome = Prefs.getString(Prefs.LAST_OUTCOME, "");
            if (status.signedToday()) {
                if (!todaySuccess) {
                    Prefs.putString(Prefs.LAST_SUCCESS_DATE, status.today());
                }
                if (!(todaySuccess && ("SUCCESS".equals(prevOutcome) || "ALREADY_SIGNED".equals(prevOutcome)))) {
                    Prefs.putString(Prefs.LAST_OUTCOME, "ALREADY_SIGNED");
                    Prefs.putString(Prefs.LAST_MESSAGE, "今日已完成签到");
                }
            } else {
                Prefs.putString(Prefs.LAST_OUTCOME, "REFRESHED");
                Prefs.putString(Prefs.LAST_MESSAGE, "状态已同步");
            }
        }
        info("Status: today=" + status.today() + " known=" + status.signedTodayKnown()
                + " signed=" + status.signedToday() + " continueDays=" + days);
        if (Prefs.getBoolean(Prefs.DEBUG, DEBUG_DEFAULT)) {
            info("Status JSON keys=" + status.rawKeys());
        }
    }

    private void recordResult(SigninEngine.Outcome outcome, String message) {
        String safe = safeMessage(message);
        Prefs.putString(Prefs.LAST_OUTCOME, outcome.name());
        Prefs.putString(Prefs.LAST_MESSAGE, safe);
        Prefs.putLong(Prefs.LAST_UPDATE_TIME, System.currentTimeMillis());
        if (outcome == SigninEngine.Outcome.SUCCESS || outcome == SigninEngine.Outcome.ALREADY_SIGNED) {
            Prefs.putString(Prefs.LAST_SUCCESS_DATE, SigninEngine.todayUtc8());
        }
    }

    private void claimEligibleRewards(Long totalContinueDays) {
        if (!Prefs.getBoolean(Prefs.CLAIM_REWARDS, false)) {
            return;
        }
        try {
            List<SigninEngine.Reward> rewards = engine.fetchRewards();
            for (SigninEngine.Reward reward : rewards) {
                if (reward.isFinish()) {
                    continue;
                }
                boolean claimable = reward.status() != null
                        ? reward.status() == 1L
                        : reward.day() != null && totalContinueDays != null
                        && reward.day() <= totalContinueDays;
                if (!claimable) {
                    continue;
                }
                SigninEngine.ClaimResult result = engine.claimReward(reward.configId());
                info("Reward claim configId=" + reward.configId() + " outcome=" + result.outcome()
                        + " http=" + result.httpCode() + " error=" + result.errorCode());
            }
        } catch (Throwable error) {
            Log.w(TAG, "Reward processing failed: " + error.getClass().getSimpleName());
        }
    }

    private String automaticMessage(SigninEngine.SignResult result, Long previousDays) {
        switch (result.outcome()) {
            case SUCCESS:
                String text = "自动签到成功";
                if (previousDays != null) {
                    text += "，连续 " + (previousDays + 1L) + " 天";
                }
                return text;
            case ALREADY_SIGNED:
                return "今日已签到";
            case MAINTENANCE:
                return "签到系统维护中（0–1 点）";
            case SESSION_INVALID:
                return "未登录或登录已失效，请在菠萝包中登录";
            default:
                return "自动签到失败：" + displayMessage(result.outcome(), result.message());
        }
    }

    private static SigninEngine.Outcome outcomeFor(SigninEngine.SigninException error) {
        if (error.httpCode() == 401) {
            return error.errorCode() == 507
                    ? SigninEngine.Outcome.DEVICE_UNREGISTERED : SigninEngine.Outcome.SESSION_INVALID;
        }
        if (error.httpCode() == 417 || error.errorCode() == 782) {
            return SigninEngine.Outcome.VERSION_BLOCKED;
        }
        if (error.httpCode() == 422 && error.errorCode() == 1146) {
            return SigninEngine.Outcome.RISK_CONTROL;
        }
        if (error.httpCode() == 0) {
            return SigninEngine.Outcome.NETWORK_ERROR;
        }
        return error.httpCode() >= 400 ? SigninEngine.Outcome.HTTP_ERROR
                : SigninEngine.Outcome.BUSINESS_ERROR;
    }

    private static String displayMessage(SigninEngine.Outcome outcome, String message) {
        if (outcome == SigninEngine.Outcome.NETWORK_ERROR) {
            return "网络请求失败";
        }
        if (outcome == SigninEngine.Outcome.SESSION_INVALID) {
            return "登录已失效";
        }
        String safe = safeMessage(message);
        return safe.isEmpty() ? outcome.name() : safe;
    }

    private static String safeMessage(String value) {
        if (value == null) {
            return "";
        }
        String clean = value.replace('\n', ' ').replace('\r', ' ').trim();
        return clean.length() > 300 ? clean.substring(0, 300) + "…" : clean;
    }

    private void toast(String text) {
        Toasts.show(application, text);
    }

    private static void info(String message) {
        Log.i(TAG, message);
    }

    private static final class EngineLogger implements SfClient.Logger {
        @Override
        public void debug(String message) {
            if (Prefs.getBoolean(Prefs.DEBUG, DEBUG_DEFAULT)) {
                info(message);
            }
        }

        @Override
        public void warn(String message) {
            Log.w(TAG, message);
        }
    }
}
