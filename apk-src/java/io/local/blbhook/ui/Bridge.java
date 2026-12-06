package io.local.blbhook.ui;

/**
 * Engine surface the settings sheet reads and writes.
 * {@link #refresh(Runnable)} and {@link #signNow(Runnable)} are asynchronous and must invoke
 * {@code onDone} on the main thread when the operation finishes, including on failure.
 * Callers must not retain {@code onDone} after invoking it.
 */
public interface Bridge {
    boolean isAutoSigninEnabled();

    void setAutoSigninEnabled(boolean v);

    boolean isClaimRewardsEnabled();

    void setClaimRewardsEnabled(boolean v);

    boolean isBgSigninEnabled();

    void setBgSigninEnabled(boolean v);

    int getBgSigninMinutes();

    void setBgSigninMinutes(int minutesFromMidnight);

    boolean isBgJitterEnabled();

    void setBgJitterEnabled(boolean v);

    int getBgRetryCount();

    void setBgRetryCount(int v);

    String getNextBgScheduleSummary();

    boolean isBgNotifyEnabled();

    void setBgNotifyEnabled(boolean v);

    boolean isPurifyMasterEnabled();

    void setPurifyMasterEnabled(boolean v);

    boolean isPurifyRuleEnabled(String key);

    void setPurifyRuleEnabled(String key, boolean v);

    void setPurifyGroupEnabled(String groupId, boolean v);

    void resetPurifyDefaults();

    boolean isBusy();

    StatusSnapshot snapshot();

    void refresh(Runnable onDone);

    void signNow(Runnable onDone);

    void testBgSignin(Runnable onDone);
}
