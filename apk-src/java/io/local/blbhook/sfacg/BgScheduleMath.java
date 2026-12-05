package io.local.blbhook.sfacg;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure Java UTC+8 scheduling math for background daily sign-in.
 * Guarantees scheduled triggers never fall inside the 00:00–00:59 CST maintenance window.
 */
public final class BgScheduleMath {
    private static final TimeZone UTC8 = TimeZone.getTimeZone("GMT+08:00");
    public static final int DEFAULT_MINUTES = 8 * 60; // 08:00
    public static final int[] PRESET_MINUTES = new int[] {
            1 * 60 + 15,  // 01:15
            7 * 60 + 30,  // 07:30
            8 * 60,       // 08:00
            9 * 60,       // 09:00
            12 * 60,      // 12:00
            20 * 60       // 20:00
    };
    private static final long MIN_LEAD_MS = 60_000L;

    private BgScheduleMath() {
    }

    /** Clamps invalid or maintenance-window (00:00–00:59) minutes to safe 01:15..23:55. */
    public static int sanitizeMinutes(int minutesFromMidnight) {
        if (minutesFromMidnight < 60 || minutesFromMidnight >= 24 * 60) {
            return 75; // 01:15
        }
        return minutesFromMidnight;
    }

    public static int nextPresetMinutes(int currentMinutes) {
        int clean = sanitizeMinutes(currentMinutes);
        for (int i = 0; i < PRESET_MINUTES.length; i++) {
            if (PRESET_MINUTES[i] == clean) {
                return PRESET_MINUTES[(i + 1) % PRESET_MINUTES.length];
            }
        }
        return DEFAULT_MINUTES;
    }

    public static String formatHm(int minutesFromMidnight) {
        int clean = sanitizeMinutes(minutesFromMidnight);
        int h = clean / 60;
        int m = clean % 60;
        return String.format(Locale.ROOT, "%02d:%02d", h, m);
    }

    /**
     * Computes the next UTC+8 trigger epoch millis.
     * If {@code doneToday} is true or today's slot is less than 60s away / already passed,
     * rolls forward to tomorrow at the same hour/minute.
     */
    public static long nextTriggerMillis(long nowMillis, int minutesFromMidnight, boolean doneToday) {
        int clean = sanitizeMinutes(minutesFromMidnight);
        int hour = clean / 60;
        int minute = clean % 60;

        Calendar cal = Calendar.getInstance(UTC8);
        cal.setTimeInMillis(nowMillis);
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        if (doneToday || cal.getTimeInMillis() < nowMillis + MIN_LEAD_MS) {
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        return cal.getTimeInMillis();
    }

    public static String describeNextTrigger(long nowMillis, int minutesFromMidnight, boolean doneToday) {
        long target = nextTriggerMillis(nowMillis, minutesFromMidnight, doneToday);
        Calendar nowCal = Calendar.getInstance(UTC8);
        nowCal.setTimeInMillis(nowMillis);
        Calendar targetCal = Calendar.getInstance(UTC8);
        targetCal.setTimeInMillis(target);

        boolean sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
                && nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR);
        String prefix = sameDay ? "今天 " : "明天 ";
        return prefix + formatHm(minutesFromMidnight);
    }
}
