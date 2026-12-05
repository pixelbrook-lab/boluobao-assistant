package io.local.blbhook.ui;

/**
 * Immutable sign-in status prepared by the engine and rendered by {@link SettingsSheet}.
 * {@code lastOutcome} and {@code lastMessage} are display strings; this type does not map codes.
 */
public final class StatusSnapshot {
    /** Placeholder until the first successful status fetch. */
    public static final StatusSnapshot UNKNOWN = new StatusSnapshot(false, false, 0, null, null, 0L);

    public final boolean known;
    public final boolean signedToday;
    /** Zero when the streak is unknown. */
    public final int continueDays;
    /** Null, or a caller-prepared display string such as SUCCESS / ALREADY_SIGNED / FAILED. */
    public final String lastOutcome;
    /** Optional detail. May be null. */
    public final String lastMessage;
    /** Epoch millis. Zero when there is no timestamp. */
    public final long lastUpdateTime;

    public StatusSnapshot(boolean known, boolean signedToday, int continueDays,
                          String lastOutcome, String lastMessage, long lastUpdateTime) {
        this.known = known;
        this.signedToday = signedToday;
        this.continueDays = continueDays;
        this.lastOutcome = lastOutcome;
        this.lastMessage = lastMessage;
        this.lastUpdateTime = lastUpdateTime;
    }
}
