package io.local.blbhook.sfacg;

import java.util.Calendar;
import java.util.TimeZone;

public final class BgScheduleMathTest {
    private static final TimeZone UTC8 = TimeZone.getTimeZone("GMT+08:00");

    public static void main(String[] args) {
        testSanitizeAndPresets();
        testNextTriggerBeforeSlot();
        testNextTriggerAfterSlotAndDoneToday();
        testLeadTimeAndBoundaries();
        System.out.println("PASS BgScheduleMathTest: sanitize/presets/before/after/doneToday/maintenance-clamp/boundaries");
    }

    private static void testSanitizeAndPresets() {
        assertEquals(75, BgScheduleMath.sanitizeMinutes(0), "00:00 clamped to 01:15");
        assertEquals(75, BgScheduleMath.sanitizeMinutes(59), "00:59 clamped to 01:15");
        assertEquals(75, BgScheduleMath.sanitizeMinutes(-10), "negative clamped");
        assertEquals(75, BgScheduleMath.sanitizeMinutes(24 * 60), "overflow clamped");
        assertEquals(480, BgScheduleMath.sanitizeMinutes(480), "08:00 preserved");
        assertEquals("08:00", BgScheduleMath.formatHm(480), "format 08:00");
        assertEquals("01:15", BgScheduleMath.formatHm(30), "format clamped 01:15");
        assertEquals(9 * 60, BgScheduleMath.nextPresetMinutes(8 * 60), "08:00 -> 09:00");
        assertEquals(75, BgScheduleMath.nextPresetMinutes(20 * 60), "20:00 wraps to 01:15");
    }

    private static void testNextTriggerBeforeSlot() {
        long now = utc8(2026, 12, 6, 1, 30, 0);
        long target = BgScheduleMath.nextTriggerMillis(now, 8 * 60, false);
        long expected = utc8(2026, 12, 6, 8, 0, 0);
        assertEquals(expected, target, "01:30 not done -> today 08:00");
        assertEquals("今天 08:00", BgScheduleMath.describeNextTrigger(now, 8 * 60, false), "describe today");
    }

    private static void testNextTriggerAfterSlotAndDoneToday() {
        long nowBefore = utc8(2026, 12, 6, 1, 30, 0);
        long targetDone = BgScheduleMath.nextTriggerMillis(nowBefore, 8 * 60, true);
        long expectedTomorrow = utc8(2026, 12, 7, 8, 0, 0);
        assertEquals(expectedTomorrow, targetDone, "01:30 doneToday -> tomorrow 08:00");
        assertEquals("明天 08:00", BgScheduleMath.describeNextTrigger(nowBefore, 8 * 60, true), "describe tomorrow");

        long nowAfter = utc8(2026, 12, 6, 8, 5, 0);
        long targetAfter = BgScheduleMath.nextTriggerMillis(nowAfter, 8 * 60, false);
        assertEquals(expectedTomorrow, targetAfter, "08:05 past slot -> tomorrow 08:00");
    }

    private static void testLeadTimeAndBoundaries() {
        // Exact 60s lead time keeps today's slot; 59s rolls to tomorrow
        long nowExact60s = utc8(2026, 12, 6, 7, 59, 0);
        assertEquals(utc8(2026, 12, 6, 8, 0, 0),
                BgScheduleMath.nextTriggerMillis(nowExact60s, 8 * 60, false),
                "07:59:00 exact 60s lead -> today 08:00");
        assertEquals("今天 08:00", BgScheduleMath.describeNextTrigger(nowExact60s, 8 * 60, false),
                "describe exact 60s lead today");

        long now59s = utc8(2026, 12, 6, 7, 59, 1);
        assertEquals(utc8(2026, 12, 7, 8, 0, 0),
                BgScheduleMath.nextTriggerMillis(now59s, 8 * 60, false),
                "07:59:01 <60s lead -> tomorrow 08:00");
        assertEquals("明天 08:00", BgScheduleMath.describeNextTrigger(now59s, 8 * 60, false),
                "describe <60s lead tomorrow");

        // Maintenance window input clamped to 01:15 even when now is 00:15
        long nowMaintenance = utc8(2026, 12, 6, 0, 15, 0);
        assertEquals(utc8(2026, 12, 6, 1, 15, 0),
                BgScheduleMath.nextTriggerMillis(nowMaintenance, 30, false),
                "00:30 clamped to today 01:15");
        assertEquals("今天 01:15", BgScheduleMath.describeNextTrigger(nowMaintenance, 30, false),
                "describe maintenance clamped 01:15");

        // Year boundary rollover
        long nowNewYearsEve = utc8(2026, 12, 31, 21, 0, 0);
        assertEquals(utc8(2027, 1, 1, 8, 0, 0),
                BgScheduleMath.nextTriggerMillis(nowNewYearsEve, 8 * 60, false),
                "2026-12-31 21:00 -> 2027-01-01 08:00");
        assertEquals("明天 08:00", BgScheduleMath.describeNextTrigger(nowNewYearsEve, 8 * 60, false),
                "year boundary describes tomorrow");

        // Non-preset value snaps to DEFAULT_MINUTES (08:00)
        assertEquals(BgScheduleMath.DEFAULT_MINUTES, BgScheduleMath.nextPresetMinutes(8 * 60 + 30),
                "non-preset snaps to default 08:00");
    }

    private static long utc8(int year, int month, int day, int hour, int minute, int second) {
        Calendar c = Calendar.getInstance(UTC8);
        c.set(year, month - 1, day, hour, minute, second);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static void assertEquals(long expected, long actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }
}
