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

    boolean isBusy();

    StatusSnapshot snapshot();

    void refresh(Runnable onDone);

    void signNow(Runnable onDone);
}
