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
        testJitterAndRetryPolicy();
        System.out.println("PASS BgScheduleMathTest: sanitize/presets/before/after/doneToday/maintenance-clamp/boundaries/jitter/retry-policy");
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

    private static void testJitterAndRetryPolicy() {
        long now = utc8(2026, 12, 6, 1, 30, 0);
        long base = utc8(2026, 12, 6, 8, 0, 0);
        assertEquals(base, BgScheduleMath.nextTriggerMillis(now, 8 * 60, false, false, 30),
                "jitter disabled ignores supplied random value");
        assertEquals(base, BgScheduleMath.nextTriggerMillis(now, 8 * 60, false, true, 0),
                "zero jitter");
        assertEquals(utc8(2026, 12, 6, 8, 30, 0),
                BgScheduleMath.nextTriggerMillis(now, 8 * 60, false, true, 30),
                "thirty-minute inclusive upper bound");
        assertEquals(utc8(2026, 12, 6, 8, 30, 0),
                BgScheduleMath.nextTriggerMillis(now, 8 * 60, false, true, 99),
                "excess jitter clamped");
        assertEquals(base, BgScheduleMath.nextTriggerMillis(now, 8 * 60, false, true, -5),
                "negative jitter clamped");

        long lateNow = utc8(2026, 12, 6, 22, 0, 0);
        assertEquals(utc8(2026, 12, 7, 1, 0, 0),
                BgScheduleMath.nextTriggerMillis(lateNow, 23 * 60 + 40, false, true, 10),
                "23:50 jitter target moves to next 01:00");
        assertEquals(utc8(2026, 12, 7, 1, 0, 0),
                BgScheduleMath.nextTriggerMillis(lateNow, 23 * 60 + 55, false, false, 0),
                "post-23:50 daily target moves to next 01:00");

        long retryNow = utc8(2026, 12, 6, 12, 0, 0);
        assertEquals(utc8(2026, 12, 6, 12, 2, 0),
                BgScheduleMath.nextRetryMillis(retryNow, 0, 1, "NETWORK_ERROR"),
                "first retry after exactly two minutes");
        assertEquals(utc8(2026, 12, 6, 12, 2, 0),
                BgScheduleMath.nextRetryMillis(retryNow, 0, 3, "HTTP_ERROR"),
                "HTTP failure is retryable");
        assertEquals(-1L, BgScheduleMath.nextRetryMillis(retryNow, 1, 1, "NETWORK_ERROR"),
                "configured retry count respected");
        assertEquals(-1L, BgScheduleMath.nextRetryMillis(retryNow, 0, 0, "NETWORK_ERROR"),
                "zero disables retry");
        assertEquals(-1L, BgScheduleMath.nextRetryMillis(retryNow, 0, 3, "SESSION_INVALID"),
                "session invalid never retries");
        assertEquals(-1L, BgScheduleMath.nextRetryMillis(retryNow, 0, 3, "RISK_CONTROL"),
                "risk control never retries");
        assertEquals(utc8(2026, 12, 7, 1, 0, 0),
                BgScheduleMath.nextRetryMillis(utc8(2026, 12, 6, 23, 48, 30), 0, 1, "NETWORK_ERROR"),
                "late retry moves past forbidden window without short spacing");
        assertEquals(utc8(2026, 12, 6, 1, 0, 0),
                BgScheduleMath.nextRetryMillis(utc8(2026, 12, 6, 0, 10, 0), 0, 1, "NETWORK_ERROR"),
                "maintenance retry moves to 01:00");
        assertEquals(0, BgScheduleMath.sanitizeRetryCount(-1), "negative retry count");
        assertEquals(0, BgScheduleMath.sanitizeRetryCount(0), "zero retry count");
        assertEquals(3, BgScheduleMath.sanitizeRetryCount(3), "three retries");
        assertEquals(3, BgScheduleMath.sanitizeRetryCount(9), "retry count capped");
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
