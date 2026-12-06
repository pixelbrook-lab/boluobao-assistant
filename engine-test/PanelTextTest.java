import io.local.blbhook.purify.PurifySpec;
import io.local.blbhook.ui.PanelText;
import io.local.blbhook.ui.StatusSnapshot;

import java.util.HashSet;
import java.util.Set;

public final class PanelTextTest {
    public static void main(String[] args) {
        testSigninSummary();
        testGroupSummaryAndCounts();
        testAboutSummary();
        System.out.println("PASS PanelTextTest: sign-in states/schedule, group counts/summary, about");
    }

    private static void testSigninSummary() {
        StatusSnapshot signed = new StatusSnapshot(true, true, 12, null, null, 0L);
        assertEquals("今日已签到 · 连续 12 天 · 后台定时 08:00 已开启",
                PanelText.signinSummary(signed, true, 480), "signed and scheduled");
        StatusSnapshot unsigned = new StatusSnapshot(true, false, 4, null, null, 0L);
        assertEquals("今日未签到 · 后台定时 07:30 未开启",
                PanelText.signinSummary(unsigned, false, 450), "unsigned and unscheduled");
        assertEquals("未登录 · 后台定时 08:00 已开启",
                PanelText.signinSummary(StatusSnapshot.UNKNOWN, true, 480), "unknown login state");
        assertEquals("今日已签到 · 连续 0 天 · 后台定时 08:00 已开启",
                PanelText.signinSummary(new StatusSnapshot(true, true, -3, null, null, 0L), true, 480),
                "negative streak is clamped");
    }

    private static void testGroupSummaryAndCounts() {
        assertEquals("已启用 3 / 9", PanelText.groupSummary(3, 9), "group summary");
        assertEquals("已启用 1 / 7", PanelText.groupSummary(1, PurifySpec.rulesInGroup(PurifySpec.GROUP_NAV).size()),
                "nav group total");
        assertEquals("已启用 1 / 2", PanelText.groupSummary(1, PurifySpec.rulesInGroup(PurifySpec.GROUP_BEAUTY).size()),
                "beauty group total");
        assertEquals("已启用 0 / 0", PanelText.groupSummary(-1, -2), "invalid counts clamped");
        Set<String> enabled = new HashSet<String>();
        enabled.add(PurifySpec.KEY_LIB_CAROUSEL);
        enabled.add(PurifySpec.KEY_LIB_SEARCH);
        enabled.add(PurifySpec.KEY_NAV_CENTER_ACT);
        enabled.add(PurifySpec.KEY_NAV_BEAUTIFY);
        assertEquals(2, PanelText.countEnabled(PurifySpec.GROUP_LIBRARY, enabled), "library count");
        assertEquals(1, PanelText.countEnabled(PurifySpec.GROUP_NAV, enabled), "nav count");
        assertEquals(1, PanelText.countEnabled(PurifySpec.GROUP_BEAUTY, enabled), "beauty count");
        assertEquals(0, PanelText.countEnabled("missing", enabled), "unknown group");
        assertEquals(0, PanelText.countEnabled(PurifySpec.GROUP_NAV, null), "null set");
    }

    private static void testAboutSummary() {
        assertEquals("菠萝包助手 v0.6.3 · 宿主 5.2.96",
                PanelText.aboutSummary("0.6.3", "5.2.96"), "about summary");
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + ": expected=" + expected + ", actual=" + actual);
        }
    }
}
