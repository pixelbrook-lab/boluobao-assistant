package io.local.blbhook.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.local.blbhook.purify.PurifyConfig;
import io.local.blbhook.purify.PurifySpec;

/**
 * Pure-Java model for the beautified bottom navigation capsule: determines activation,
 * ordered visible tabs (omitting center promo slot and hidden host tabs), and active-tab detection.
 */
public final class NavBarSpec {
    public enum TabId {
        SHELF("书架", "main_tab_container1", "main_tab_tv1", PurifySpec.KEY_NAV_TAB_SHELF),
        LIBRARY("书库", "main_tab_container2", "main_tab_tv2", PurifySpec.KEY_NAV_TAB_LIBRARY),
        COMMUNITY("菠萝圈", "main_tab_container3", "main_tab_tv3", PurifySpec.KEY_NAV_TAB_COMMUNITY),
        MINE("我的", "main_tab_container5", "main_tab_tv5", PurifySpec.KEY_NAV_TAB_MINE);

        public final String title;
        public final String containerIdName;
        public final String labelIdName;
        public final String hideRuleKey;

        TabId(String title, String containerIdName, String labelIdName, String hideRuleKey) {
            this.title = title;
            this.containerIdName = containerIdName;
            this.labelIdName = labelIdName;
            this.hideRuleKey = hideRuleKey;
        }
    }

    public static final class TabItem {
        public final TabId id;
        public final String title;
        public final String containerIdName;
        public final String labelIdName;

        TabItem(TabId id) {
            this.id = id;
            this.title = id.title;
            this.containerIdName = id.containerIdName;
            this.labelIdName = id.labelIdName;
        }
    }

    private NavBarSpec() {
    }

    public static boolean shouldShowBeautifyBar(PurifyConfig cfg) {
        return cfg != null
                && cfg.isMasterEnabled()
                && !cfg.isEffective(PurifySpec.KEY_NAV_ENTIRE_BAR)
                && cfg.isEffective(PurifySpec.KEY_NAV_BEAUTIFY);
    }

    public static List<TabItem> visibleTabs(PurifyConfig cfg) {
        if (cfg == null || !cfg.isMasterEnabled()) {
            return visibleTabs(false, false, false, false);
        }
        return visibleTabs(
                cfg.isEffective(PurifySpec.KEY_NAV_TAB_SHELF),
                cfg.isEffective(PurifySpec.KEY_NAV_TAB_LIBRARY),
                cfg.isEffective(PurifySpec.KEY_NAV_TAB_COMMUNITY),
                cfg.isEffective(PurifySpec.KEY_NAV_TAB_MINE));
    }

    public static List<TabItem> visibleTabs(boolean hideShelf, boolean hideLibrary,
                                            boolean hideCommunity, boolean hideMine) {
        ArrayList<TabItem> items = new ArrayList<TabItem>(4);
        if (!hideShelf) {
            items.add(new TabItem(TabId.SHELF));
        }
        if (!hideLibrary) {
            items.add(new TabItem(TabId.LIBRARY));
        }
        if (!hideCommunity) {
            items.add(new TabItem(TabId.COMMUNITY));
        }
        if (!hideMine) {
            items.add(new TabItem(TabId.MINE));
        }
        return Collections.unmodifiableList(items);
    }

    public static boolean containsTab(List<TabItem> items, TabId id) {
        if (items == null || id == null) {
            return false;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == id) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the previous ({@code towardNext == false}) or next ({@code towardNext == true})
     * visible main tab in host order without wrapping around ends, or {@code null} if at an edge.
     */
    public static TabId adjacentVisibleTab(PurifyConfig cfg, TabId current, boolean towardNext) {
        return adjacentVisibleTab(visibleTabs(cfg), current, towardNext);
    }

    public static TabId adjacentVisibleTab(List<TabItem> visible, TabId current, boolean towardNext) {
        if (visible == null || visible.isEmpty() || current == null) {
            return null;
        }
        int idx = -1;
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).id == current) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return null;
        }
        int nextIdx = towardNext ? idx + 1 : idx - 1;
        if (nextIdx < 0 || nextIdx >= visible.size()) {
            return null;
        }
        return visible.get(nextIdx).id;
    }

    public static boolean isMainSwipeGesture(float dx, float dy, long durationMs, float minDistancePx) {
        float absDx = Math.abs(dx);
        float absDy = Math.abs(dy);
        return absDx >= minDistancePx
                && absDx >= 2f * absDy
                && durationMs >= 0L
                && durationMs <= 600L;
    }

    /**
     * Host tab labels use warm orange/coral colors ({@code #FF5D46} / {@code #FF403A}) when selected
     * and achromatic grey ({@code #999999} / {@code #666666}) when idle.
     */
    public static boolean isWarmHighlightColor(int argb) {
        int alpha = (argb >>> 24) & 0xFF;
        if (alpha < 0x80) {
            return false;
        }
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        return r >= 0xC0 && (r - b) >= 0x40 && (r - g) >= 0x20;
    }

    public static TabId resolveSelectedTab(boolean shelfShown, boolean libraryShown,
                                           boolean communityShown, boolean mineShown,
                                           boolean c1Selected, boolean c2Selected,
                                           boolean c3Selected, boolean c5Selected,
                                           int label1Color, int label2Color,
                                           int label3Color, int label5Color,
                                           TabId fallback) {
        int shownCount = (shelfShown ? 1 : 0)
                + (libraryShown ? 1 : 0)
                + (communityShown ? 1 : 0)
                + (mineShown ? 1 : 0);
        if (shownCount == 1) {
            if (shelfShown) {
                return TabId.SHELF;
            }
            if (libraryShown) {
                return TabId.LIBRARY;
            }
            if (communityShown) {
                return TabId.COMMUNITY;
            }
            return TabId.MINE;
        }

        int selCount = (c1Selected ? 1 : 0)
                + (c2Selected ? 1 : 0)
                + (c3Selected ? 1 : 0)
                + (c5Selected ? 1 : 0);
        if (selCount == 1) {
            if (c1Selected) {
                return TabId.SHELF;
            }
            if (c2Selected) {
                return TabId.LIBRARY;
            }
            if (c3Selected) {
                return TabId.COMMUNITY;
            }
            return TabId.MINE;
        }

        boolean w1 = isWarmHighlightColor(label1Color);
        boolean w2 = isWarmHighlightColor(label2Color);
        boolean w3 = isWarmHighlightColor(label3Color);
        boolean w5 = isWarmHighlightColor(label5Color);
        int warmCount = (w1 ? 1 : 0) + (w2 ? 1 : 0) + (w3 ? 1 : 0) + (w5 ? 1 : 0);
        if (warmCount == 1) {
            if (w1) {
                return TabId.SHELF;
            }
            if (w2) {
                return TabId.LIBRARY;
            }
            if (w3) {
                return TabId.COMMUNITY;
            }
            return TabId.MINE;
        }

        return fallback != null ? fallback : TabId.SHELF;
    }
}
