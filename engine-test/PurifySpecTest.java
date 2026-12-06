import io.local.blbhook.purify.PurifyConfig;
import io.local.blbhook.purify.PurifySpec;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PurifySpecTest {
    public static void main(String[] args) {
        testCatalogIntegrity();
        testConfigStore();
        testActivityClassifier();
        testLibraryPagerPolicy();
        System.out.println("PurifySpecTest PASS (" + PurifySpec.groups().size()
                + " groups, " + PurifySpec.rules().size() + " rules)");
    }

    private static void testCatalogIntegrity() {
        List<PurifySpec.Group> groups = PurifySpec.groups();
        assertTrue(groups.size() == 9, "expected 9 groups, got " + groups.size());
        Set<String> groupIds = new HashSet<String>();
        for (PurifySpec.Group g : groups) {
            assertTrue(groupIds.add(g.id), "duplicate group id: " + g.id);
            assertTrue(!PurifySpec.rulesInGroup(g.id).isEmpty(), "empty group: " + g.id);
        }
        Set<String> keys = new HashSet<String>();
        for (PurifySpec.Rule r : PurifySpec.rules()) {
            assertTrue(keys.add(r.key), "duplicate rule key: " + r.key);
            assertTrue(groupIds.contains(r.groupId), "unknown group for " + r.key);
            assertTrue(PurifySpec.rule(r.key) == r, "lookup mismatch for " + r.key);
            assertTrue(!r.title.contains("青少年") && !r.title.contains("隐私") && !r.title.contains("水印"),
                    "disallowed compliance/watermark rule: " + r.title);
            assertTrue(!r.title.contains("BLBHook") && !r.subtitle.contains("BLBHook"),
                    "stale BLBHook display name in rule: " + r.key);
        }
        assertTrue(PurifySpec.rules().size() == 73,
                "expected 73 rules, got " + PurifySpec.rules().size());

        // Verify v0.5.0 / v0.6.3 rules and defaults
        assertRule(PurifySpec.KEY_POPUP_SIGN_PROMO, PurifySpec.GROUP_POPUP, true);
        assertRule(PurifySpec.KEY_POPUP_SIGN_DIALOG, PurifySpec.GROUP_POPUP, false);
        assertRule(PurifySpec.KEY_NAV_BEAUTIFY, PurifySpec.GROUP_BEAUTY, false);
        assertRule(PurifySpec.KEY_BEAUTY_TOPBAR_UNIFY, PurifySpec.GROUP_BEAUTY, true);
        assertRule(PurifySpec.KEY_NAV_SWIPE_SWITCH, PurifySpec.GROUP_NAV, true);
        assertRule(PurifySpec.KEY_LIB_REFRESH_AD, PurifySpec.GROUP_LIBRARY, true);
        assertRule(PurifySpec.KEY_READER_SHARE_GUIDE, PurifySpec.GROUP_READER, true);
        assertRule(PurifySpec.KEY_LIB_TAB_NOVEL, PurifySpec.GROUP_LIBRARY, false);
        assertRule(PurifySpec.KEY_LIB_TAB_COMIC, PurifySpec.GROUP_LIBRARY, false);
        assertRule(PurifySpec.KEY_LIB_TAB_AUDIO, PurifySpec.GROUP_LIBRARY, false);
        assertRule(PurifySpec.KEY_LIB_TAB_SHORT, PurifySpec.GROUP_LIBRARY, false);
        assertRule(PurifySpec.KEY_LIB_HIDE_AUDIO_SECTION, PurifySpec.GROUP_LIBRARY, false);
        assertRule(PurifySpec.KEY_LIB_HIDE_COMIC_CARD, PurifySpec.GROUP_LIBRARY, false);

        // Verify v0.5.0+ / v0.6.3 watched layouts & whole-item collapse rule mapping
        String[] watched = new String[] {
                "layout_sign_dialog",
                "sf_item_album_index_ad",
                "sf_item_short_novel_index_ad",
                "sf_item_chatnovel_index_ad",
                "sf_item_recommend_ai_banner",
                "refresh_header_second_floor_view",
                "blb_reader_fragment_menu_click_tips",
                "sf_activity_main",
                "main_page",
                "main_page_normal",
                "main_page_diy",
                "sf_activity_novel_listdetail",
                "dy_cn_activity_chat_novel_detail",
                "sf_novel_detail_item",
                "sf_bookdetail_top_layout",
                "dy_sf_detail_danmaku_item_layout",
                "sf_fragment_feed_view_page",
                "blb_reader_fragment_reading",
                "blb_reader_fragment_layout_page_last",
                "blb_reader_fragment_layout_page_last2",
                "dy_blb_reader_fragment_layout_page_last",
                "sf_comic_reader_layout_page_last",
                "sf_activity_search_book_list",
                "sf_item_recommend_albums_push",
                "sf_item_recommend_comic"
        };
        for (String layout : watched) {
            assertTrue(PurifySpec.isWatchedLayout(layout), "expected watched layout: " + layout);
        }
        assertTrue(PurifySpec.KEY_LIB_CAROUSEL.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_ad")), "carousel collapse map");
        assertTrue(PurifySpec.KEY_LIB_ACT_BANNER.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_act_push")), "act push collapse map");
        assertTrue(PurifySpec.KEY_LIB_ACT_BANNER.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_ai_banner")), "ai banner collapse map");
        assertTrue(PurifySpec.KEY_LIB_HOT_TAGS.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_hot_tags")), "hot tags collapse map");
        assertTrue(PurifySpec.KEY_LIB_HIDE_AUDIO_SECTION.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_albums_push")),
                "audio section collapse map");
        assertTrue(PurifySpec.KEY_LIB_HIDE_COMIC_CARD.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_comic")),
                "comic card collapse map");
        assertTrue(PurifySpec.KEY_DETAIL_ACT_BANNERS.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_detail_act_pushes_layout")), "detail act pushes collapse map");
        assertTrue(PurifySpec.KEY_DETAIL_SUPPORTER_TICKER.equals(
                PurifySpec.collapseRuleForWatchedLayout("sf_detail_danmaku_item_layout")), "detail ticker collapse map");
        assertTrue(PurifySpec.collapseRuleForWatchedLayout("dy_sf_detail_danmaku_item_layout") == null,
                "dy detail danmaku shares lltMenutTab and must NOT collapse root");
        assertTrue(PurifySpec.collapseRuleForWatchedLayout("sf_item_recommend_hot_push") == null,
                "hot push must NOT collapse whole item");
    }

    private static void assertRule(String key, String groupId, boolean defaultEnabled) {
        PurifySpec.Rule r = PurifySpec.rule(key);
        assertTrue(r != null, "missing rule: " + key);
        assertTrue(groupId.equals(r.groupId), "wrong group for " + key + ": " + r.groupId);
        assertTrue(r.defaultEnabled == defaultEnabled,
                "wrong default for " + key + ": " + r.defaultEnabled);
    }

    private static void testConfigStore() {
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
        assertTrue(cfg.isMasterEnabled(), "master should default on");
        assertTrue(cfg.isEffective(PurifySpec.KEY_POPUP_POSTER), "poster popup default on");
        assertTrue(cfg.isEffective(PurifySpec.KEY_POPUP_SIGN_PROMO), "sign promo default on");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_POPUP_SIGN_DIALOG), "sign dialog block default off");
        assertTrue(cfg.isEffective(PurifySpec.KEY_READER_SHARE_GUIDE), "reader share guide default on");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_TAB_NOVEL), "lib tab novel default off");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_TAB_COMIC), "lib tab comic default off");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_TAB_AUDIO), "lib tab audio default off");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_TAB_SHORT), "lib tab short default off");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_SEARCH), "search box default off");

        cfg.setMasterEnabled(false);
        assertTrue(!cfg.isEffective(PurifySpec.KEY_POPUP_POSTER), "master off must disable effective");
        assertTrue(cfg.isRuleEnabled(PurifySpec.KEY_POPUP_POSTER), "master off keeps rule preference");

        cfg.setMasterEnabled(true);
        cfg.setRuleEnabled(PurifySpec.KEY_LIB_SEARCH, true);
        assertTrue(cfg.isEffective(PurifySpec.KEY_LIB_SEARCH), "toggled search box should be effective");

        cfg.setGroupEnabled(PurifySpec.GROUP_DETAIL, false);
        assertTrue(cfg.countEnabledInGroup(PurifySpec.GROUP_DETAIL) == 0, "group disable all failed");
        cfg.setGroupEnabled(PurifySpec.GROUP_DETAIL, true);
        assertTrue(cfg.countEnabledInGroup(PurifySpec.GROUP_DETAIL)
                == PurifySpec.rulesInGroup(PurifySpec.GROUP_DETAIL).size(), "group enable all failed");

        cfg.resetDefaults();
        assertTrue(cfg.isEffective(PurifySpec.KEY_POPUP_POSTER), "reset restores poster default on");
        assertTrue(!cfg.isEffective(PurifySpec.KEY_LIB_SEARCH), "reset restores search default off");
    }

    private static void testActivityClassifier() {
        // Must block as SDK_AD
        String[] sdkBlocked = new String[] {
                "com.sf.ui.ad.SfHotLauncherActivity",
                "com.qq.e.ads.ADActivity",
                "com.qq.e.ads.DialogActivity",
                "com.qq.e.ads.PortraitADActivity",
                "com.beizi.ad.v2.activity.BeiZiNewInterstitialActivity",
                "com.anythink.basead.ui.AdPortraitTranslucentActivity",
                "com.anythink.core.common.inner.ui.activity.ATMixSplashActivity",
                "com.bytedance.sdk.openadsdk.stub.activity.Stub_Standard_Activity_T",
                "cn.vlion.ad.inland.ad.interstitial.VlionCustomInterstitialActivity",
                "com.ja.adx.qiming.ad.activity.InterstitialActivity",
                "com.fl.saas.adx.base.activity.FLInterstitialActivity",
                "cj.mobile.blk.base.activity.PortraitTransparentAdActivity",
                "com.jd.ad.sdk.bl.adinteraction.deeplink.JADTransparentActivity"
        };
        for (String cls : sdkBlocked) {
            assertTrue(PurifySpec.classifyActivity(cls) == PurifySpec.ActivityBlockKind.SDK_AD,
                    "expected SDK_AD for " + cls);
        }

        // Must block as HOST_PROMO
        String[] hostPromo = new String[] {
                "com.sf.ui.redpacket.WelfareRedPacketActivity",
                "com.sf.ui.redpacket.DynamicRedPacketActivity",
                "com.sf.ui.redpacket.RedPacketRewardActivity",
                "com.sf.ui.activity.CardShowActivity"
        };
        for (String cls : hostPromo) {
            assertTrue(PurifySpec.classifyActivity(cls) == PurifySpec.ActivityBlockKind.HOST_PROMO,
                    "expected HOST_PROMO for " + cls);
        }

        assertTrue(PurifySpec.classifyActivity("com.sfacg.ui.SysDialogActivity")
                == PurifySpec.ActivityBlockKind.SYS_DIALOG, "expected SYS_DIALOG");

        // Must NEVER block (reward videos, compliance, payment, login, core app)
        String[] safeAllow = new String[] {
                "com.sf.ui.main.MainActivity",
                "com.sf.ui.launcher.SplashSecondActivity",
                "com.sf.ui.launcher.LauncherActivity",
                "com.sf.ui.novel.detail.NovelDetailListActivity",
                "com.sf.ui.novel.reader.ReaderActivity",
                "com.sf.ui.search.SearchActivity",
                "com.sfacg.wxapi.WXPayEntryActivity",
                "com.alipay.sdk.app.PayResultActivity",
                "com.mobile.auth.gatewayauth.activity.AuthWebVeiwActivity",
                "com.qq.e.ads.RewardvideoPortraitADActivity",
                "com.beizi.ad.v2.activity.BeiZiNewRewardVideoActivity",
                "com.beizi.fusion.asnp.adn.ad.widget.activity.ASNPRewardVideoActivity",
                "cn.vlion.ad.inland.ad.reward.VlionRewardVideoActivity",
                "com.ja.adx.qiming.ad.activity.RewardVodActivity",
                "com.fl.saas.adx.base.activity.S2SRewardVideoActivity",
                "cj.mobile.ad.supply.reward.SupplyVideoActivity",
                "cj.mobile.fw.activity.PtgRewardVideoPortraitActivity",
                "com.leyou.fusionsdk.activity.RewardVideoAdActivity",
                "com.qumeng.advlib.ui.front.InciteADActivity",
                "com.ss.android.downloadlib.addownload.compliance.AppPrivacyPolicyActivity",
                "com.huawei.openalliance.ad.activity.ComplianceActivity",
                "com.huawei.openalliance.ad.activity.AgProtocolActivity",
                "com.anythink.core.activity.AnyThinkGdprAuthActivity"
        };
        for (String cls : safeAllow) {
            assertTrue(PurifySpec.classifyActivity(cls) == PurifySpec.ActivityBlockKind.NONE,
                    "MUST NOT block " + cls);
        }
    }

    private static void testLibraryPagerPolicy() {
        // 1. No hidden tabs -> stock behavior
        boolean[] allVisible = new boolean[] {false, false, false, false};
        assertTrue(!PurifySpec.hasHiddenPagerTab(allVisible), "no hidden tab");
        assertTrue(!PurifySpec.isHorizontalDragBlocked(allVisible, 0, -40f), "all visible left drag ok");
        assertTrue(!PurifySpec.isHorizontalDragBlocked(allVisible, 1, 40f), "all visible right drag ok");
        assertTrue(PurifySpec.resolveVisiblePagerTarget(allVisible, 0, 2) == 2, "all visible target ok");

        // 2. Only 轻小说 [0] visible; 漫画/有声/短篇 [1,2,3] hidden -> block horizontal drags BOTH ways
        boolean[] onlyNovel = new boolean[] {false, true, true, true};
        assertTrue(PurifySpec.hasHiddenPagerTab(onlyNovel), "has hidden");
        assertTrue(PurifySpec.countVisiblePagerTabs(onlyNovel) == 1, "only 1 visible");
        assertTrue(PurifySpec.isHorizontalDragBlocked(onlyNovel, 0, -25f), "single tab blocks swipe left");
        assertTrue(PurifySpec.isHorizontalDragBlocked(onlyNovel, 0, 25f), "single tab blocks swipe right");
        assertTrue(PurifySpec.resolveVisiblePagerTarget(onlyNovel, 0, 1) == 0, "clamps hidden 1 to cur 0");
        assertTrue(PurifySpec.resolveVisiblePagerTarget(onlyNovel, 2, 3) == 0, "clamps hidden 3 & hidden cur 2 to 0");

        // 3. 轻小说 [0] and 漫画 [1] visible; 有声/短篇 [2,3] hidden
        boolean[] novelAndComic = new boolean[] {false, false, true, true};
        assertTrue(PurifySpec.countVisiblePagerTabs(novelAndComic) == 2, "2 visible");
        assertTrue(!PurifySpec.isHorizontalDragBlocked(novelAndComic, 0, -30f), "0 -> 1 swipe left allowed");
        assertTrue(!PurifySpec.isHorizontalDragBlocked(novelAndComic, 0, 30f), "0 left-edge overscroll allowed");
        assertTrue(!PurifySpec.isHorizontalDragBlocked(novelAndComic, 1, 30f), "1 -> 0 swipe right allowed");
        assertTrue(PurifySpec.isHorizontalDragBlocked(novelAndComic, 1, -30f), "1 -> 2 hidden MUST block");
        assertTrue(PurifySpec.resolveVisiblePagerTarget(novelAndComic, 1, 2) == 1, "hidden 2 keeps valid cur 1");
        assertTrue(PurifySpec.resolveVisiblePagerTarget(novelAndComic, 0, 1) == 1, "visible 1 allowed");

        // 4. Non-adjacent visible [0] and [2], [1] hidden -> smooth scroll suppressed to skip flashing [1]
        boolean[] gapHidden = new boolean[] {false, true, false, true};
        assertTrue(PurifySpec.isHorizontalDragBlocked(gapHidden, 0, -20f), "0 -> hidden 1 blocked");
        assertTrue(PurifySpec.isHorizontalDragBlocked(gapHidden, 2, 20f), "2 -> hidden 1 blocked");
        assertTrue(PurifySpec.isHorizontalDragBlocked(gapHidden, 2, -20f), "2 -> hidden 3 blocked");
        assertTrue(PurifySpec.shouldSuppressSmoothScroll(gapHidden, 0, 2), "0 -> 2 skips smooth animation");
        assertTrue(!PurifySpec.canVisiblePagerStep(onlyNovel, 4, 0, -40f), "single visible tab cannot step left");
        assertTrue(!PurifySpec.canVisiblePagerStep(onlyNovel, 4, 0, 40f), "single visible tab cannot step right");
        assertTrue(PurifySpec.canVisiblePagerStep(novelAndComic, 4, 0, -40f), "2 visible tabs step 0 -> 1");
        assertTrue(!PurifySpec.canVisiblePagerStep(novelAndComic, 4, 0, 40f), "2 visible tabs 0 right edge");
        assertTrue(PurifySpec.canVisiblePagerStep(novelAndComic, 4, 1, 40f), "2 visible tabs step 1 -> 0");
        assertTrue(!PurifySpec.canVisiblePagerStep(novelAndComic, 4, 1, -40f), "2 visible tabs 1 -> hidden 2 blocked");
        assertTrue(PurifySpec.canVisiblePagerStep(allVisible, 4, 2, -40f), "all visible step 2 -> 3");
        assertTrue(!PurifySpec.shouldSuppressSmoothScroll(novelAndComic, 0, 1), "0 -> 1 smooth ok");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
