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
        System.out.println("PurifySpecTest PASS (" + PurifySpec.groups().size()
                + " groups, " + PurifySpec.rules().size() + " rules)");
    }

    private static void testCatalogIntegrity() {
        List<PurifySpec.Group> groups = PurifySpec.groups();
        assertTrue(groups.size() == 8, "expected 8 groups, got " + groups.size());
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
        }
        assertTrue(PurifySpec.rules().size() >= 55, "expected comprehensive rule set");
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

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
