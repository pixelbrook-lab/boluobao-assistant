package io.local.blbhook.ui;

import java.util.List;
import java.util.Set;

import io.local.blbhook.purify.PurifySpec;
import io.local.blbhook.sfacg.BgScheduleMath;

public final class PanelText {
    private PanelText() {
    }

    public static String signinSummary(StatusSnapshot snapshot, boolean backgroundActive, int minutes) {
        StatusSnapshot snap = snapshot == null ? StatusSnapshot.UNKNOWN : snapshot;
        StringBuilder text = new StringBuilder();
        if (!snap.known) {
            text.append("未登录");
        } else if (snap.signedToday) {
            text.append("今日已签到 · 连续 ").append(Math.max(0, snap.continueDays)).append(" 天");
        } else {
            text.append("今日未签到");
        }
        text.append(" · 后台定时 ").append(BgScheduleMath.formatHm(minutes))
                .append(backgroundActive ? " 已开启" : " 未开启");
        return text.toString();
    }

    public static int countEnabled(String groupId, Set<String> enabledKeys) {
        if (enabledKeys == null) {
            return 0;
        }
        List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(groupId);
        int count = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (enabledKeys.contains(rules.get(i).key)) {
                count++;
            }
        }
        return count;
    }

    public static String groupSummary(int enabled, int total) {
        return "已启用 " + Math.max(0, enabled) + " / " + Math.max(0, total);
    }

    public static String aboutSummary(String moduleVersion, String hostVersion) {
        return "菠萝包助手 v" + moduleVersion + " · 宿主 " + hostVersion;
    }
}
