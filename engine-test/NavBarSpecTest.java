import io.local.blbhook.purify.PurifyConfig;
import io.local.blbhook.purify.PurifySpec;
import io.local.blbhook.ui.NavBarSpec;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NavBarSpecTest {
    public static void main(String[] args) {
        testActivationRules();
        testVisibleTabs();
        testWarmHighlightAndSelectionResolution();
        System.out.println("NavBarSpecTest PASS");
    }

    private static void testActivationRules() {
        final Map<String, Boolean> storeMap = new HashMap<String, Boolean>();
        PurifyConfig cfg = new PurifyConfig(new PurifyConfig.Store() {
            @Override
            public boolean getBoolean(String key, boolean fallback) {
                Boolean v = storeMap.get(key);
                return v == null ? fallback : v.booleanValue();
            }

            @Override
            public void putBoolean(String key, boolean value) {
                storeMap.put(key, Boolean.valueOf(value));
            }
        });

        assertTrue(!NavBarSpec.shouldShowBeautifyBar(null), "null config off");
        assertTrue(!NavBarSpec.shouldShowBeautifyBar(cfg), "default beautify is off");

        cfg.setRuleEnabled(PurifySpec.KEY_NAV_BEAUTIFY, true);
        assertTrue(NavBarSpec.shouldShowBeautifyBar(cfg), "beautify enabled");

        cfg.setRuleEnabled(PurifySpec.KEY_NAV_ENTIRE_BAR, true);
        assertTrue(!NavBarSpec.shouldShowBeautifyBar(cfg), "entire bar override disables capsule");

        cfg.setRuleEnabled(PurifySpec.KEY_NAV_ENTIRE_BAR, false);
        cfg.setMasterEnabled(false);
        assertTrue(!NavBarSpec.shouldShowBeautifyBar(cfg), "master off disables capsule");
    }

    private static void testVisibleTabs() {
        List<NavBarSpec.TabItem> all = NavBarSpec.visibleTabs(false, false, false, false);
        assertTrue(all.size() == 4, "expected 4 visible tabs by default, got " + all.size());
        assertTrue(all.get(0).id == NavBarSpec.TabId.SHELF && "书架".equals(all.get(0).title), "tab 0 shelf");
        assertTrue(all.get(1).id == NavBarSpec.TabId.LIBRARY && "书库".equals(all.get(1).title), "tab 1 library");
        assertTrue(all.get(2).id == NavBarSpec.TabId.COMMUNITY && "菠萝圈".equals(all.get(2).title), "tab 2 community");
        assertTrue(all.get(3).id == NavBarSpec.TabId.MINE && "我的".equals(all.get(3).title), "tab 3 mine");

        final Map<String, Boolean> map = new HashMap<String, Boolean>();
        PurifyConfig cfg = new PurifyConfig(new PurifyConfig.Store() {
            @Override
            public boolean getBoolean(String key, boolean fallback) {
                Boolean v = map.get(key);
                return v == null ? fallback : v.booleanValue();
            }

            @Override
            public void putBoolean(String key, boolean value) {
                map.put(key, Boolean.valueOf(value));
            }
        });
        cfg.setRuleEnabled(PurifySpec.KEY_NAV_TAB_COMMUNITY, true);
        List<NavBarSpec.TabItem> three = NavBarSpec.visibleTabs(cfg);
        assertTrue(three.size() == 3, "hiding community yields 3 tabs");
        assertTrue(NavBarSpec.containsTab(three, NavBarSpec.TabId.SHELF), "contains shelf");
        assertTrue(NavBarSpec.containsTab(three, NavBarSpec.TabId.LIBRARY), "contains library");
        assertTrue(!NavBarSpec.containsTab(three, NavBarSpec.TabId.COMMUNITY), "excludes community");
        assertTrue(NavBarSpec.containsTab(three, NavBarSpec.TabId.MINE), "contains mine");

        cfg.setRuleEnabled(PurifySpec.KEY_NAV_TAB_SHELF, true);
        cfg.setRuleEnabled(PurifySpec.KEY_NAV_TAB_MINE, true);
        List<NavBarSpec.TabItem> one = NavBarSpec.visibleTabs(cfg);
        assertTrue(one.size() == 1 && one.get(0).id == NavBarSpec.TabId.LIBRARY, "single remaining tab supported");

        List<NavBarSpec.TabItem> none = NavBarSpec.visibleTabs(true, true, true, true);
        assertTrue(none.isEmpty(), "hiding all 4 yields empty list");
    }

    private static void testWarmHighlightAndSelectionResolution() {
        assertTrue(NavBarSpec.isWarmHighlightColor(0xFFFF403A), "brand red warm");
        assertTrue(NavBarSpec.isWarmHighlightColor(0xFFFF5D46), "orange warm");
        assertTrue(!NavBarSpec.isWarmHighlightColor(0xFF999999), "neutral grey not warm");
        assertTrue(!NavBarSpec.isWarmHighlightColor(0xFF181818), "dark charcoal not warm");
        assertTrue(!NavBarSpec.isWarmHighlightColor(0xFFFFFFFF), "white not warm");
        assertTrue(!NavBarSpec.isWarmHighlightColor(0x00FF403A), "transparent not warm");

        // 1. Visible fragment subtree takes highest priority even when containers keep selected=false
        assertTrue(NavBarSpec.resolveSelectedTab(
                false, false, false, true,
                false, false, false, false,
                0xFF999999, 0xFF999999, 0xFF999999, 0,
                NavBarSpec.TabId.SHELF) == NavBarSpec.TabId.MINE, "visible fragment wins");

        // 2. Container selected fallback when fragment signals ambiguous
        assertTrue(NavBarSpec.resolveSelectedTab(
                false, false, false, false,
                false, true, false, false,
                0xFF999999, 0xFF999999, 0xFF999999, 0,
                NavBarSpec.TabId.SHELF) == NavBarSpec.TabId.LIBRARY, "selected container wins");

        // 3. Label color fallback when fragment and selected flags unavailable
        assertTrue(NavBarSpec.resolveSelectedTab(
                true, true, false, false,
                false, false, false, false,
                0xFF999999, 0xFF999999, 0xFFFF5D46, 0,
                NavBarSpec.TabId.SHELF) == NavBarSpec.TabId.COMMUNITY, "warm text color wins");

        // 4. Fallback preserved safely when nothing definitive
        assertTrue(NavBarSpec.resolveSelectedTab(
                false, false, false, false,
                false, false, false, false,
                0xFF999999, 0xFF999999, 0xFF999999, 0,
                NavBarSpec.TabId.LIBRARY) == NavBarSpec.TabId.LIBRARY, "fallback preserved");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
