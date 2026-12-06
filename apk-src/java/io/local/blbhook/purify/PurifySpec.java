package io.local.blbhook.purify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java catalog of all purification groups, toggle rules, and activity blocklists.
 * No Android runtime dependencies so every rule and classifier can be unit-tested on JVM.
 */
public final class PurifySpec {
    public static final String GROUP_POPUP = "popup";
    public static final String GROUP_NAV = "nav";
    public static final String GROUP_BEAUTY = "beauty";
    public static final String GROUP_SHELF = "shelf";
    public static final String GROUP_LIBRARY = "library";
    public static final String GROUP_DETAIL = "detail";
    public static final String GROUP_READER = "reader";
    public static final String GROUP_MINE = "mine";
    public static final String GROUP_SOCIAL = "social";

    // Popup & Splash keys
    public static final String KEY_POPUP_POSTER = "popup_poster";
    public static final String KEY_POPUP_SDK_AD = "popup_sdk_ad";
    public static final String KEY_POPUP_HOST_PROMO = "popup_host_promo";
    public static final String KEY_POPUP_SYS_DIALOG = "popup_sys_dialog";
    public static final String KEY_POPUP_SPLASH_SKIP = "popup_splash_skip";
    public static final String KEY_POPUP_BOTTOM_BAR = "popup_bottom_bar";
    public static final String KEY_POPUP_OVERLAY_HOST = "popup_overlay_host";
    public static final String KEY_POPUP_SIGN_PROMO = "popup_sign_promo";
    public static final String KEY_POPUP_SIGN_DIALOG = "popup_sign_dialog";

    // Bottom Nav keys
    public static final String KEY_NAV_CENTER_ACT = "nav_center_act";
    public static final String KEY_NAV_TAB_SHELF = "nav_tab_shelf";
    public static final String KEY_NAV_TAB_LIBRARY = "nav_tab_library";
    public static final String KEY_NAV_TAB_COMMUNITY = "nav_tab_community";
    public static final String KEY_NAV_TAB_MINE = "nav_tab_mine";
    public static final String KEY_NAV_ENTIRE_BAR = "nav_entire_bar";
    public static final String KEY_NAV_BEAUTIFY = "nav_beautify";
    public static final String KEY_BEAUTY_TOPBAR_UNIFY = "beauty_topbar_unify";
    public static final String KEY_NAV_SWIPE_SWITCH = "nav_swipe_switch";

    // Shelf keys
    public static final String KEY_SHELF_EDIT_PUSH = "shelf_edit_push";
    public static final String KEY_SHELF_WANT_LOOK = "shelf_want_look";
    public static final String KEY_SHELF_SIGN_BTN = "shelf_sign_btn";
    public static final String KEY_SHELF_TIPS_BAR = "shelf_tips_bar";
    public static final String KEY_SHELF_TOP_BG = "shelf_top_bg";
    public static final String KEY_SHELF_POCKETS = "shelf_pockets";
    public static final String KEY_SHELF_FILTER = "shelf_filter";

    // Library keys
    public static final String KEY_LIB_CAROUSEL = "lib_carousel";
    public static final String KEY_LIB_REFRESH_AD = "lib_refresh_ad";
    public static final String KEY_LIB_ACT_BANNER = "lib_act_banner";
    public static final String KEY_LIB_HOT_TAGS = "lib_hot_tags";
    public static final String KEY_LIB_TIPS_BUBBLE = "lib_tips_bubble";
    public static final String KEY_LIB_WANT_LOOK = "lib_want_look";
    public static final String KEY_LIB_FIRST_REG = "lib_first_reg";
    public static final String KEY_LIB_QUICK_NAV = "lib_quick_nav";
    public static final String KEY_LIB_DIANYA = "lib_dianya";
    public static final String KEY_LIB_HISTORY = "lib_history";
    public static final String KEY_LIB_SEARCH = "lib_search";
    public static final String KEY_LIB_TABS = "lib_tabs";
    public static final String KEY_LIB_TAB_NOVEL = "lib_tab_novel";
    public static final String KEY_LIB_TAB_COMIC = "lib_tab_comic";
    public static final String KEY_LIB_TAB_AUDIO = "lib_tab_audio";
    public static final String KEY_LIB_TAB_SHORT = "lib_tab_short";
    public static final String KEY_LIB_HIDE_AUDIO_SECTION = "lib_hide_audio_section";
    public static final String KEY_LIB_HIDE_COMIC_CARD = "lib_hide_comic_card";

    // Novel Detail keys
    public static final String KEY_DETAIL_FLOAT_MASCOT = "detail_float_mascot";
    public static final String KEY_DETAIL_TICKET_TIP = "detail_ticket_tip";
    public static final String KEY_DETAIL_REWARD_CARD = "detail_reward_card";
    public static final String KEY_DETAIL_TICKET_CARD = "detail_ticket_card";
    public static final String KEY_DETAIL_SUPPORTER_TICKER = "detail_supporter_ticker";
    public static final String KEY_DETAIL_ACT_BANNERS = "detail_act_banners";
    public static final String KEY_DETAIL_CARD_REWARD = "detail_card_reward";
    public static final String KEY_DETAIL_HONOR_MARQUEE = "detail_honor_marquee";
    public static final String KEY_DETAIL_TAGS = "detail_tags";

    // Reader & Chapter-end keys
    public static final String KEY_READER_SHARE_GUIDE = "reader_share_guide";
    public static final String KEY_READER_FLOAT_OP = "reader_float_op";
    public static final String KEY_READER_CARD_REWARD = "reader_card_reward";
    public static final String KEY_READER_END_ACT = "reader_end_act";
    public static final String KEY_READER_END_GOODS = "reader_end_goods";
    public static final String KEY_READER_END_RECS = "reader_end_recs";
    public static final String KEY_READER_END_SOCIAL = "reader_end_social";
    public static final String KEY_READER_END_ACTIONS = "reader_end_actions";

    // Mine keys
    public static final String KEY_MINE_AD_BANNER = "mine_ad_banner";
    public static final String KEY_MINE_PROMO_ROWS = "mine_promo_rows";
    public static final String KEY_MINE_LOTTERY = "mine_lottery";
    public static final String KEY_MINE_TIPS_ART = "mine_tips_art";
    public static final String KEY_MINE_MEMBER_BANNER = "mine_member_banner";
    public static final String KEY_MINE_AWARD_ROW = "mine_award_row";
    public static final String KEY_MINE_CHANGE_BTN = "mine_change_btn";

    // Search & Community keys
    public static final String KEY_SEARCH_HOT_KEYS = "search_hot_keys";
    public static final String KEY_SEARCH_HOT_RANKS = "search_hot_ranks";
    public static final String KEY_SEARCH_BANNERS_RECS = "search_banners_recs";
    public static final String KEY_FEED_PROMO_CARDS = "feed_promo_cards";
    public static final String KEY_FEED_AUTHOR_REDPACKET = "feed_author_redpacket";
    public static final String KEY_FEED_HOT_TOPICS = "feed_hot_topics";

    public enum ActivityBlockKind {
        NONE,
        SDK_AD,
        HOST_PROMO,
        SYS_DIALOG
    }

    public static final class Group {
        public final String id;
        public final String title;
        public final String subtitle;

        public Group(String id, String title, String subtitle) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    public static final class Rule {
        public final String key;
        public final String groupId;
        public final String title;
        public final String subtitle;
        public final boolean defaultEnabled;

        public Rule(String key, String groupId, String title, String subtitle, boolean defaultEnabled) {
            this.key = key;
            this.groupId = groupId;
            this.title = title;
            this.subtitle = subtitle;
            this.defaultEnabled = defaultEnabled;
        }
    }

    private static final List<Group> GROUPS;
    private static final List<Rule> RULES;
    private static final Map<String, Rule> RULE_BY_KEY;
    private static final Map<String, List<Rule>> RULES_BY_GROUP;

    private static final Set<String> HOST_PROMO_ACTIVITIES;
    private static final Set<String> SYS_DIALOG_ACTIVITIES;
    private static final Set<String> SDK_AD_EXACT_ACTIVITIES;
    private static final String[] SDK_AD_PREFIXES = new String[] {
            "com.anythink.",
            "com.qq.e.ads.",
            "com.beizi.",
            "cj.mobile.",
            "com.qumeng.advlib.",
            "com.smartdigimkt.",
            "com.bytedance.sdk.openadsdk.",
            "com.ss.android.downloadlib.",
            "com.ss.android.socialbase.appdownloader.",
            "cn.vlion.ad.",
            "com.jd.ad.sdk.",
            "com.wangmai.appsdkdex.",
            "com.leyou.fusionsdk.",
            "com.huawei.openalliance.ad.",
            "com.ja.adx.qiming.",
            "com.fl.saas.adx."
    };

    private static final String[] SDK_SAFE_ALLOW_TOKENS = new String[] {
            "rewardvideo",
            "rewardvod",
            "supplyvideo",
            "s2sreward",
            "incitead",
            "privacypolicy",
            "compliance",
            "gdpr",
            "apppermissions",
            "agprotocol"
    };

    private static final Set<String> WATCHED_LAYOUTS;

    static {
        List<Group> groups = new ArrayList<Group>();
        groups.add(new Group(GROUP_POPUP, "弹窗与开屏", "拦截活动海报、广告插屏与自动跳过开屏"));
        groups.add(new Group(GROUP_NAV, "底部导航栏", "隐藏中间活动图标或精简底栏标签；隐藏后仍可长按书架标题栏打开本面板"));
        groups.add(new Group(GROUP_BEAUTY, "美化", "底栏外观与切换动效"));
        groups.add(new Group(GROUP_SHELF, "书架", "精简书架顶部推荐卡片、按钮与横幅"));
        groups.add(new Group(GROUP_LIBRARY, "书库", "精简轮播、活动征文、标签云与顶部入口"));
        groups.add(new Group(GROUP_DETAIL, "书籍详情页", "精简悬浮挂件、催月票提示、打赏/月票卡与弹幕"));
        groups.add(new Group(GROUP_READER, "阅读与章末页", "精简悬浮运营图、章末推广与推荐榜单"));
        groups.add(new Group(GROUP_MINE, "「我的」页面", "精简中部横幅、推广活动行与抽奖入口"));
        groups.add(new Group(GROUP_SOCIAL, "搜索与菠萝圈", "精简热搜词、热门榜单与菠萝圈推广卡片"));
        GROUPS = Collections.unmodifiableList(groups);

        List<Rule> rules = new ArrayList<Rule>();
        // 1. Popup & Splash
        rules.add(new Rule(KEY_POPUP_POSTER, GROUP_POPUP, "拦截启动/书库海报弹窗",
                "拦截居中大图活动弹窗（如上架新作速递）", true));
        rules.add(new Rule(KEY_POPUP_SDK_AD, GROUP_POPUP, "拦截第三方广告 SDK 插屏",
                "拦截国服广告插屏/开屏热启页，保留手动激励视频", true));
        rules.add(new Rule(KEY_POPUP_HOST_PROMO, GROUP_POPUP, "拦截宿主推广与红包弹窗",
                "拦截红包、卡牌、首充/注册、会员与推送引导弹窗", true));
        rules.add(new Rule(KEY_POPUP_SPLASH_SKIP, GROUP_POPUP, "自动跳过开屏广告",
                "隐藏开屏广告图并自动触发跳过按钮", true));
        rules.add(new Rule(KEY_POPUP_BOTTOM_BAR, GROUP_POPUP, "隐藏底部浮动推广条",
                "隐藏底栏上方的全宽浮动运营横幅", true));
        rules.add(new Rule(KEY_POPUP_SIGN_PROMO, GROUP_POPUP, "隐藏签到弹窗内推广内容",
                "隐藏看视频领代券、编辑推荐与连签21天挑战，保留7日签到网格", true));
        rules.add(new Rule(KEY_POPUP_SIGN_DIALOG, GROUP_POPUP, "拦截每日签到弹窗",
                "直接拦截每日签到弹窗（已开自动签到时可选开启）", false));
        rules.add(new Rule(KEY_POPUP_SYS_DIALOG, GROUP_POPUP, "拦截系统公告弹窗",
                "拦截 SysDialogActivity 系统公告提示", false));
        rules.add(new Rule(KEY_POPUP_OVERLAY_HOST, GROUP_POPUP, "强力屏蔽主界面通用浮层",
                "隐藏 pop_container 兜底浮层（可能影响部分活动浮窗）", false));

        // 2. Bottom Navigation
        rules.add(new Rule(KEY_NAV_CENTER_ACT, GROUP_NAV, "隐藏中间活动按钮",
                "隐藏底栏中间图标（如萌神大赛）", true));
        rules.add(new Rule(KEY_NAV_TAB_COMMUNITY, GROUP_NAV, "隐藏「菠萝圈」标签",
                "隐藏底部导航栏的菠萝圈入口", false));
        rules.add(new Rule(KEY_NAV_TAB_LIBRARY, GROUP_NAV, "隐藏「书库」标签",
                "隐藏底部导航栏的书库入口", false));
        rules.add(new Rule(KEY_NAV_TAB_SHELF, GROUP_NAV, "隐藏「书架」标签",
                "隐藏底部导航栏的书架入口", false));
        rules.add(new Rule(KEY_NAV_TAB_MINE, GROUP_NAV, "隐藏「我的」标签",
                "隐藏后可长按书架标题栏打开菠萝包助手", false));
        rules.add(new Rule(KEY_NAV_ENTIRE_BAR, GROUP_NAV, "隐藏整条底部导航栏",
                "彻底隐藏底栏并消除底部空白（长按书架标题打开设置）", false));
        rules.add(new Rule(KEY_NAV_BEAUTIFY, GROUP_BEAUTY, "美化底栏",
                "悬浮液态玻璃胶囊底栏，隐藏什么标签就少几个按钮", false));
        rules.add(new Rule(KEY_BEAUTY_TOPBAR_UNIFY, GROUP_BEAUTY, "统一顶栏风格",
                "书架/书库/我的三页顶栏统一为品牌纵向渐变，「我的」固定栏底边渐隐到页面", true));
        rules.add(new Rule(KEY_NAV_SWIPE_SWITCH, GROUP_NAV, "左右滑动切换主页面",
                "在书架/书库/我的等主页面左右滑动切换底栏标签，不抢占横向控件与书库内分页", true));

        // 3. Shelf
        rules.add(new Rule(KEY_SHELF_EDIT_PUSH, GROUP_SHELF, "隐藏「编辑推荐」卡片",
                "隐藏书架顶部编辑推荐封面与推荐语", true));
        rules.add(new Rule(KEY_SHELF_WANT_LOOK, GROUP_SHELF, "隐藏「为我推荐」按钮",
                "隐藏书架右上方的为我推荐入口", true));
        rules.add(new Rule(KEY_SHELF_SIGN_BTN, GROUP_SHELF, "隐藏书架「签到」按钮",
                "已开自动签到时可隐藏，与上两项同开时自动收起顶部空白", true));
        rules.add(new Rule(KEY_SHELF_TIPS_BAR, GROUP_SHELF, "隐藏书架公告提示条",
                "隐藏书架顶部可关闭的横条提示", true));
        rules.add(new Rule(KEY_SHELF_TOP_BG, GROUP_SHELF, "隐藏顶部装饰背景图",
                "隐藏书架顶部插画背景", false));
        rules.add(new Rule(KEY_SHELF_POCKETS, GROUP_SHELF, "隐藏书架分类标签条",
                "隐藏全部/萌神/最近更新/稍后看横向标签", false));
        rules.add(new Rule(KEY_SHELF_FILTER, GROUP_SHELF, "隐藏「筛选」按钮",
                "隐藏书架右侧筛选按钮", false));

        // 4. Library
        rules.add(new Rule(KEY_LIB_CAROUSEL, GROUP_LIBRARY, "隐藏书库顶部轮播图",
                "隐藏书库首页大图轮播广告位", true));
        rules.add(new Rule(KEY_LIB_REFRESH_AD, GROUP_LIBRARY, "隐藏下拉刷新广告",
                "屏蔽书库下拉二楼推广横幅与误触跳转，保留下拉刷新功能", true));
        rules.add(new Rule(KEY_LIB_ACT_BANNER, GROUP_LIBRARY, "隐藏活动与征文横幅",
                "隐藏萌神大赛、冬季征文、专题与广播推广条", true));
        rules.add(new Rule(KEY_LIB_HOT_TAGS, GROUP_LIBRARY, "隐藏热门标签云",
                "隐藏书库中的标签云与换一批卡片", true));
        rules.add(new Rule(KEY_LIB_TIPS_BUBBLE, GROUP_LIBRARY, "隐藏页内气泡与公告",
                "隐藏书库悬浮提示气泡、对话引导与公告条", true));
        rules.add(new Rule(KEY_LIB_WANT_LOOK, GROUP_LIBRARY, "隐藏书库「为我推荐」浮标",
                "隐藏人气风向标标题栏右侧的为我推荐气泡", true));
        rules.add(new Rule(KEY_LIB_FIRST_REG, GROUP_LIBRARY, "隐藏首登福利挂件",
                "隐藏书库右下角首登/限时活动浮标", true));
        rules.add(new Rule(KEY_LIB_DIANYA, GROUP_LIBRARY, "隐藏顶部「对话」入口",
                "隐藏书库右上角对话小说图标", true));
        rules.add(new Rule(KEY_LIB_QUICK_NAV, GROUP_LIBRARY, "隐藏快捷入口图标栏",
                "隐藏最新/VIP/排行/分类等快捷图标行", false));
        rules.add(new Rule(KEY_LIB_HISTORY, GROUP_LIBRARY, "隐藏顶部「阅读记录」",
                "隐藏搜索框右侧的阅读记录按钮", false));
        rules.add(new Rule(KEY_LIB_SEARCH, GROUP_LIBRARY, "隐藏书库搜索框",
                "隐藏书库顶部搜索栏（开启后将失去首页搜索入口）", false));
        rules.add(new Rule(KEY_LIB_TABS, GROUP_LIBRARY, "隐藏顶部分类栏",
                "隐藏轻小说/漫画/有声/短篇切换栏", false));
        rules.add(new Rule(KEY_LIB_TAB_NOVEL, GROUP_LIBRARY, "隐藏「轻小说」分类标签",
                "单独隐藏书库顶栏中的「轻小说」标签", false));
        rules.add(new Rule(KEY_LIB_TAB_COMIC, GROUP_LIBRARY, "隐藏「漫画」分类标签",
                "单独隐藏书库顶栏中的「漫画」标签", false));
        rules.add(new Rule(KEY_LIB_TAB_AUDIO, GROUP_LIBRARY, "隐藏「有声」分类标签",
                "单独隐藏书库顶栏中的「有声」标签", false));
        rules.add(new Rule(KEY_LIB_TAB_SHORT, GROUP_LIBRARY, "隐藏「短篇」分类标签",
                "单独隐藏书库顶栏中的「短篇」标签", false));
        rules.add(new Rule(KEY_LIB_HIDE_AUDIO_SECTION, GROUP_LIBRARY, "隐藏「有声」推荐区块",
                "整块隐藏书库轻小说页中的有声书推荐区块（含标题与「更多」入口）", false));
        rules.add(new Rule(KEY_LIB_HIDE_COMIC_CARD, GROUP_LIBRARY, "隐藏「漫画」推荐卡片",
                "整块隐藏书库轻小说页中的漫画推荐卡片（含标题与「更多」入口）", false));

        // 5. Novel Detail
        rules.add(new Rule(KEY_DETAIL_FLOAT_MASCOT, GROUP_DETAIL, "隐藏悬浮活动挂件",
                "隐藏右侧悬浮图标（如萌神大赛 8）", true));
        rules.add(new Rule(KEY_DETAIL_TICKET_TIP, GROUP_DETAIL, "隐藏催月票红色气泡",
                "隐藏最新章节旁的「给作者投月票…」提示", true));
        rules.add(new Rule(KEY_DETAIL_REWARD_CARD, GROUP_DETAIL, "隐藏「打赏」大卡片",
                "隐藏详情页中部去打赏彩色卡片", true));
        rules.add(new Rule(KEY_DETAIL_TICKET_CARD, GROUP_DETAIL, "隐藏「月票」大卡片",
                "隐藏去投票卡片，与打赏同开时整行折叠不留白", true));
        rules.add(new Rule(KEY_DETAIL_SUPPORTER_TICKER, GROUP_DETAIL, "隐藏月票支持滚动弹幕",
                "隐藏底部「某用户 1张月票…」滚动列表", true));
        rules.add(new Rule(KEY_DETAIL_ACT_BANNERS, GROUP_DETAIL, "隐藏详情页活动与会员条",
                "隐藏详情页运营横幅、福利进度与会员免费提示", true));
        rules.add(new Rule(KEY_DETAIL_CARD_REWARD, GROUP_DETAIL, "隐藏卡牌奖励与折扣角标",
                "隐藏卡牌奖励浮层及底栏折扣提示气泡", true));
        rules.add(new Rule(KEY_DETAIL_HONOR_MARQUEE, GROUP_DETAIL, "隐藏荣誉徽章滚动条",
                "隐藏书籍数据栏中的荣誉图标跑马灯", true));
        rules.add(new Rule(KEY_DETAIL_TAGS, GROUP_DETAIL, "隐藏书籍标签栏",
                "隐藏古风种草/治愈/仙侠等作品标签", false));

        // 6. Reader & Chapter-End
        rules.add(new Rule(KEY_READER_SHARE_GUIDE, GROUP_READER, "隐藏阅读页操作引导遮罩",
                "隐藏长按分享、菜单与弹幕等全屏新手引导遮罩", true));
        rules.add(new Rule(KEY_READER_FLOAT_OP, GROUP_READER, "隐藏阅读页悬浮运营图标",
                "隐藏阅读界面右上/侧边活动图与悬浮徽章", true));
        rules.add(new Rule(KEY_READER_CARD_REWARD, GROUP_READER, "隐藏阅读页卡牌奖励",
                "隐藏阅读界面卡牌动画入口与领奖遮罩", true));
        rules.add(new Rule(KEY_READER_END_ACT, GROUP_READER, "隐藏章末活动与小剧场",
                "隐藏章末悬浮活动与互动 WebView 区域", true));
        rules.add(new Rule(KEY_READER_END_GOODS, GROUP_READER, "隐藏章末热卖与作者推广",
                "隐藏章末周边商品、广告横幅与作者入口图", true));
        rules.add(new Rule(KEY_READER_END_RECS, GROUP_READER, "隐藏章末猜你喜欢与书单",
                "隐藏章末同类推荐、新书列表与书单卡片", true));
        rules.add(new Rule(KEY_READER_END_SOCIAL, GROUP_READER, "隐藏章末分享与社区动态",
                "隐藏章末分享引导提示与动态流", true));
        rules.add(new Rule(KEY_READER_END_ACTIONS, GROUP_READER, "隐藏章末月票/打赏/评论",
                "隐藏章末互动按钮组（自愿互动项，默认保留）", false));

        // 7. Mine
        rules.add(new Rule(KEY_MINE_AD_BANNER, GROUP_MINE, "隐藏中部活动横幅",
                "隐藏「我的」页面中的轮播广告横幅", true));
        rules.add(new Rule(KEY_MINE_PROMO_ROWS, GROUP_MINE, "隐藏动态推广活动行",
                "隐藏服务端下发的活动行（如无限冒险大陆~）", true));
        rules.add(new Rule(KEY_MINE_LOTTERY, GROUP_MINE, "隐藏「我的抽奖」行",
                "隐藏列表中的我的抽奖入口", true));
        rules.add(new Rule(KEY_MINE_TIPS_ART, GROUP_MINE, "隐藏等级/道具/商城气泡",
                "隐藏「全新等级体系」引导气泡及顶部促销角标", true));
        rules.add(new Rule(KEY_MINE_MEMBER_BANNER, GROUP_MINE, "隐藏会员尊享横幅",
                "隐藏「我的」页面会员开通推广卡片", true));
        rules.add(new Rule(KEY_MINE_AWARD_ROW, GROUP_MINE, "隐藏福利中心入口行",
                "隐藏福利君入口行（默认保留以便查看福利）", false));
        rules.add(new Rule(KEY_MINE_CHANGE_BTN, GROUP_MINE, "隐藏金币商城兑换按钮",
                "隐藏福利栏右侧的兑换入口", false));

        // 8. Search & Community
        rules.add(new Rule(KEY_SEARCH_HOT_KEYS, GROUP_SOCIAL, "隐藏搜索页热搜词",
                "隐藏大家都在搜的关键词标签块", true));
        rules.add(new Rule(KEY_SEARCH_HOT_RANKS, GROUP_SOCIAL, "隐藏搜索页热门榜单",
                "隐藏轻小说/漫画/有声/对话热搜榜", true));
        rules.add(new Rule(KEY_SEARCH_BANNERS_RECS, GROUP_SOCIAL, "隐藏搜索页横幅与猜你喜欢",
                "隐藏搜索页推广横幅、推荐书单与猜你喜欢", true));
        rules.add(new Rule(KEY_FEED_PROMO_CARDS, GROUP_SOCIAL, "隐藏菠萝圈轮播/豪赏/抽奖",
                "隐藏菠萝圈推广轮播、大额打赏条与抽奖卡片", true));
        rules.add(new Rule(KEY_FEED_AUTHOR_REDPACKET, GROUP_SOCIAL, "隐藏菠萝圈作者红包浮标",
                "隐藏菠萝圈右下角红包悬浮入口", true));
        rules.add(new Rule(KEY_FEED_HOT_TOPICS, GROUP_SOCIAL, "隐藏菠萝圈热门话题行",
                "隐藏菠萝圈顶部横向话题入口", false));

        RULES = Collections.unmodifiableList(rules);

        Map<String, Rule> byKey = new HashMap<String, Rule>();
        Map<String, List<Rule>> byGroup = new HashMap<String, List<Rule>>();
        for (Group g : groups) {
            byGroup.put(g.id, new ArrayList<Rule>());
        }
        for (Rule r : rules) {
            byKey.put(r.key, r);
            List<Rule> list = byGroup.get(r.groupId);
            if (list != null) {
                list.add(r);
            }
        }
        RULE_BY_KEY = Collections.unmodifiableMap(byKey);
        Map<String, List<Rule>> frozenByGroup = new HashMap<String, List<Rule>>();
        for (Map.Entry<String, List<Rule>> entry : byGroup.entrySet()) {
            frozenByGroup.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }
        RULES_BY_GROUP = Collections.unmodifiableMap(frozenByGroup);

        Set<String> hostPromo = new HashSet<String>();
        hostPromo.add("com.sf.ui.redpacket.WelfareRedPacketActivity");
        hostPromo.add("com.sf.ui.redpacket.DynamicRedPacketActivity");
        hostPromo.add("com.sf.ui.redpacket.RedPacketRewardActivity");
        hostPromo.add("com.sf.ui.activity.CardShowActivity");
        hostPromo.add("com.dy.sf.ui.activity.CardShowActivity");
        HOST_PROMO_ACTIVITIES = Collections.unmodifiableSet(hostPromo);

        Set<String> sysDialog = new HashSet<String>();
        sysDialog.add("com.sfacg.ui.SysDialogActivity");
        SYS_DIALOG_ACTIVITIES = Collections.unmodifiableSet(sysDialog);

        Set<String> sdkExact = new HashSet<String>();
        sdkExact.add("com.sf.ui.ad.SfHotLauncherActivity");
        SDK_AD_EXACT_ACTIVITIES = Collections.unmodifiableSet(sdkExact);

        Set<String> layouts = new HashSet<String>();
        // Dialog / popup layouts
        layouts.add("fragment_library_image_dialog");
        layouts.add("fragment_library_dialog");
        layouts.add("sf_reg_reward_image_dialog");
        layouts.add("layout_welfare_redbag_dialog");
        layouts.add("layout_member_open_dialog");
        layouts.add("layout_sign_dialog");
        layouts.add("layout_push_notify");
        layouts.add("layout_push_my_notify");
        layouts.add("blb_reader_fragment_menu_click_tips");
        layouts.add("adx_interstitial_ad_dialog_layout");
        layouts.add("zfcj_layout_native_ad_pop");
        layouts.add("activity_vlion_jdinterstitial");
        layouts.add("activity_beizi_interstitial");
        // Page / RecyclerView item layouts
        layouts.add("sf_fragment_shelf");
        layouts.add("sf_fragment_library");
        layouts.add("sf_fragment_recommend_homepage");
        layouts.add("refresh_header_second_floor_view");
        layouts.add("sf_fragment_mine");
        layouts.add("dy_sf_fragment_mine");
        layouts.add("sf_item_recommend_ad");
        layouts.add("sf_item_album_index_ad");
        layouts.add("sf_item_short_novel_index_ad");
        layouts.add("sf_item_chatnovel_index_ad");
        layouts.add("sf_item_recommend_act_saimoe_tournament");
        layouts.add("sf_item_recommend_act_push");
        layouts.add("sf_item_index_act_push");
        layouts.add("sf_item_index_album_act_push");
        layouts.add("sf_item_chatnovel_index_second_push");
        layouts.add("sf_item_short_novel_index_second_push");
        layouts.add("sf_item_recommend_contests_push");
        layouts.add("sf_item_recommend_act_broadcast_push");
        layouts.add("sf_item_recommend_ai_banner");
        layouts.add("sf_item_recommend_hot_tags");
        layouts.add("sf_item_recommend_hot_push");
        layouts.add("sf_item_recommend_albums_push");
        layouts.add("sf_item_recommend_comic");
        layouts.add("sf_activity_main");
        layouts.add("main_page");
        layouts.add("main_page_normal");
        layouts.add("main_page_diy");
        layouts.add("sf_activity_novel_listdetail");
        layouts.add("dy_cn_activity_chat_novel_detail");
        layouts.add("sf_novel_detail_item");
        layouts.add("sf_bookdetail_top_layout");
        layouts.add("sf_noveldetail_base_menu_layout");
        layouts.add("sf_detail_danmaku_item_layout");
        layouts.add("dy_sf_detail_danmaku_item_layout");
        layouts.add("sf_detail_act_pushes_layout");
        layouts.add("sf_detail_info_layout");
        layouts.add("sf_fragment_feed_view_page");
        layouts.add("blb_reader_fragment_reading");
        layouts.add("blb_reader_fragment_layout_page_last");
        layouts.add("blb_reader_fragment_layout_page_last2");
        layouts.add("dy_blb_reader_fragment_layout_page_last");
        layouts.add("sf_comic_reader_layout_page_last");
        layouts.add("sf_activity_search_book_list");
        layouts.add("search_hot_key_header");
        layouts.add("search_hot_word_header");
        layouts.add("item_search_book_list_banner");
        layouts.add("item_search_book_list_recommend");
        layouts.add("item_search_book_list_hot");
        layouts.add("item_search_guess_like_layout");
        layouts.add("sf_feed_hot_topic_item");
        layouts.add("sf_feed_lucky_draw_item");
        layouts.add("sf_feed_h5url_item");
        layouts.add("sf_item_feed_big_reward");
        WATCHED_LAYOUTS = Collections.unmodifiableSet(layouts);
    }

    private PurifySpec() {
    }

    public static List<Group> groups() {
        return GROUPS;
    }

    public static List<Rule> rules() {
        return RULES;
    }

    public static List<Rule> rulesInGroup(String groupId) {
        List<Rule> list = RULES_BY_GROUP.get(groupId);
        return list == null ? Collections.<Rule>emptyList() : list;
    }

    public static Rule rule(String key) {
        return RULE_BY_KEY.get(key);
    }

    public static boolean isWatchedLayout(String entryName) {
        return entryName != null && WATCHED_LAYOUTS.contains(entryName);
    }

    /**
     * Returns the rule key that owns collapsing an entire RecyclerView/page item layout to 0px,
     * or {@code null} if the layout is not a whole-item collapse target.
     */
    public static String collapseRuleForWatchedLayout(String layoutName) {
        if (layoutName == null || layoutName.isEmpty()) {
            return null;
        }
        if ("sf_item_recommend_ad".equals(layoutName)
                || "sf_item_album_index_ad".equals(layoutName)
                || "sf_item_short_novel_index_ad".equals(layoutName)
                || "sf_item_chatnovel_index_ad".equals(layoutName)) {
            return KEY_LIB_CAROUSEL;
        }
        if ("sf_item_recommend_act_saimoe_tournament".equals(layoutName)
                || "sf_item_recommend_act_push".equals(layoutName)
                || "sf_item_index_act_push".equals(layoutName)
                || "sf_item_index_album_act_push".equals(layoutName)
                || "sf_item_chatnovel_index_second_push".equals(layoutName)
                || "sf_item_short_novel_index_second_push".equals(layoutName)
                || "sf_item_recommend_contests_push".equals(layoutName)
                || "sf_item_recommend_act_broadcast_push".equals(layoutName)
                || "sf_item_recommend_ai_banner".equals(layoutName)) {
            return KEY_LIB_ACT_BANNER;
        }
        if ("sf_item_recommend_hot_tags".equals(layoutName)) {
            return KEY_LIB_HOT_TAGS;
        }
        if ("sf_item_recommend_albums_push".equals(layoutName)) {
            return KEY_LIB_HIDE_AUDIO_SECTION;
        }
        if ("sf_item_recommend_comic".equals(layoutName)) {
            return KEY_LIB_HIDE_COMIC_CARD;
        }
        if ("sf_feed_lucky_draw_item".equals(layoutName)
                || "sf_item_feed_big_reward".equals(layoutName)) {
            return KEY_FEED_PROMO_CARDS;
        }
        if ("sf_detail_danmaku_item_layout".equals(layoutName)) {
            return KEY_DETAIL_SUPPORTER_TICKER;
        }
        if ("sf_detail_act_pushes_layout".equals(layoutName)) {
            return KEY_DETAIL_ACT_BANNERS;
        }
        if ("search_hot_key_header".equals(layoutName)) {
            return KEY_SEARCH_HOT_KEYS;
        }
        if ("search_hot_word_header".equals(layoutName)) {
            return KEY_SEARCH_HOT_RANKS;
        }
        if ("item_search_book_list_banner".equals(layoutName)
                || "item_search_book_list_recommend".equals(layoutName)
                || "item_search_book_list_hot".equals(layoutName)
                || "item_search_guess_like_layout".equals(layoutName)) {
            return KEY_SEARCH_BANNERS_RECS;
        }
        return null;
    }

    public static boolean isSdkAdClass(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        if (SDK_AD_EXACT_ACTIVITIES.contains(className)) {
            return true;
        }
        boolean matchesPrefix = false;
        for (int i = 0; i < SDK_AD_PREFIXES.length; i++) {
            if (className.startsWith(SDK_AD_PREFIXES[i])) {
                matchesPrefix = true;
                break;
            }
        }
        if (!matchesPrefix) {
            return false;
        }
        String lower = className.toLowerCase(Locale.ROOT);
        for (int i = 0; i < SDK_SAFE_ALLOW_TOKENS.length; i++) {
            if (lower.contains(SDK_SAFE_ALLOW_TOKENS[i])) {
                return false;
            }
        }
        return true;
    }

    public static ActivityBlockKind classifyActivity(String className) {
        if (className == null || className.isEmpty()) {
            return ActivityBlockKind.NONE;
        }
        if (SYS_DIALOG_ACTIVITIES.contains(className)) {
            return ActivityBlockKind.SYS_DIALOG;
        }
        if (HOST_PROMO_ACTIVITIES.contains(className)) {
            return ActivityBlockKind.HOST_PROMO;
        }
        if (isSdkAdClass(className)) {
            return ActivityBlockKind.SDK_AD;
        }
        return ActivityBlockKind.NONE;
    }

    public static boolean hasHiddenPagerTab(boolean[] hiddenByPos) {
        if (hiddenByPos == null) {
            return false;
        }
        for (int i = 0; i < hiddenByPos.length; i++) {
            if (hiddenByPos[i]) {
                return true;
            }
        }
        return false;
    }

    public static int countVisiblePagerTabs(boolean[] hiddenByPos) {
        if (hiddenByPos == null) {
            return 0;
        }
        int visible = 0;
        for (int i = 0; i < hiddenByPos.length; i++) {
            if (!hiddenByPos[i]) {
                visible++;
            }
        }
        return visible;
    }

    public static int firstVisiblePagerIndex(boolean[] hiddenByPos) {
        if (hiddenByPos == null) {
            return -1;
        }
        for (int i = 0; i < hiddenByPos.length; i++) {
            if (!hiddenByPos[i]) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Returns true when a ViewPager drag delta {@code dx} ({@code ev.getX() - downX}) from
     * {@code currentPos} would scroll into a hidden tab position (or move at all when at most 1
     * visible tab exists).
     */
    public static boolean isHorizontalDragBlocked(boolean[] hiddenByPos, int currentPos, float dx) {
        if (hiddenByPos == null || hiddenByPos.length == 0 || !hasHiddenPagerTab(hiddenByPos)) {
            return false;
        }
        if (countVisiblePagerTabs(hiddenByPos) <= 1) {
            return true;
        }
        if (dx > -0.001f && dx < 0.001f) {
            return false;
        }
        int step = (dx < 0f) ? 1 : -1;
        int neighbor = currentPos + step;
        if (neighbor < 0 || neighbor >= hiddenByPos.length) {
            return currentPos >= 0 && currentPos < hiddenByPos.length && hiddenByPos[currentPos];
        }
        return hiddenByPos[neighbor];
    }

    /**
     * Returns true when a library ViewPager drag {@code dx} ({@code ev.getX() - downX}) can advance
     * directly to an immediate visible sub-tab in that direction without crossing a hidden page.
     */
    public static boolean canVisiblePagerStep(boolean[] hiddenByPos, int pageCount,
                                              int currentPos, float dx) {
        if (pageCount <= 1 || (dx > -0.001f && dx < 0.001f)) {
            return false;
        }
        int step = (dx < 0f) ? 1 : -1;
        int neighbor = currentPos + step;
        if (neighbor < 0 || neighbor >= pageCount) {
            return false;
        }
        return hiddenByPos == null || neighbor >= hiddenByPos.length || !hiddenByPos[neighbor];
    }

    /**
     * Clamps a programmatic {@code setCurrentItem(requestedPos)} target to a visible tab position:
     * keeps {@code currentPos} when already visible and {@code requestedPos} is hidden, otherwise
     * picks the nearest visible neighbor / first visible tab.
     */
    public static int resolveVisiblePagerTarget(boolean[] hiddenByPos, int currentPos, int requestedPos) {
        if (hiddenByPos == null || hiddenByPos.length == 0) {
            return requestedPos;
        }
        if (requestedPos >= 0 && requestedPos < hiddenByPos.length && !hiddenByPos[requestedPos]) {
            return requestedPos;
        }
        if (currentPos >= 0 && currentPos < hiddenByPos.length && !hiddenByPos[currentPos]) {
            return currentPos;
        }
        int clamped = Math.max(0, Math.min(requestedPos, hiddenByPos.length - 1));
        for (int d = 1; d < hiddenByPos.length; d++) {
            int right = clamped + d;
            if (right < hiddenByPos.length && !hiddenByPos[right]) {
                return right;
            }
            int left = clamped - d;
            if (left >= 0 && !hiddenByPos[left]) {
                return left;
            }
        }
        int first = firstVisiblePagerIndex(hiddenByPos);
        return first >= 0 ? first : requestedPos;
    }

    /**
     * Suppresses animated ViewPager scrolling between visible tabs whenever a hidden intermediate
     * page lies in between, preventing mid-scroll flashes of hidden pages.
     */
    public static boolean shouldSuppressSmoothScroll(boolean[] hiddenByPos, int fromPos, int toPos) {
        if (hiddenByPos == null || hiddenByPos.length == 0 || fromPos == toPos) {
            return false;
        }
        int lo = Math.max(0, Math.min(fromPos, toPos));
        int hi = Math.min(hiddenByPos.length - 1, Math.max(fromPos, toPos));
        for (int i = lo + 1; i < hi; i++) {
            if (hiddenByPos[i]) {
                return true;
            }
        }
        return false;
    }
}
