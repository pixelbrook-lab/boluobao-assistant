# 菠萝包助手

菠萝包助手（包名 `io.local.blbhook`）是菠萝包轻小说（`com.sfacg`）的本机 libxposed 增强模块。当前版本 `0.5.0`，面向中国版宿主 `5.2.96 (5296)`。

## 功能

### 自动签到与静默后台定时签到
- **静默后台定时签到**：不启动界面即可在每日自定义时间（默认 `08:00`）由宿主进程通过 `JobScheduler` + `AlarmManager` 双保险自动唤醒并直接复用已捕获的宿主签名 `OkHttpClient` 完成每日签到，支持自定义提醒时间、签到结果通知与「立即测试后台签到」。
- **前台自动签到与状态管理**：打开主界面后自动查询签到状态并在需要时完成每日签到（`PUT /user/newSignInfo`），显示今日状态、连续签到天数与下次后台计划时间，支持点击状态卡刷新或「立即签到」。
- 可选领取已达标的连续签到奖励（默认关闭）。
- 每日 00:00–00:59（UTC+8）维护窗口内自动跳过提交；网络异常自动重试，风控/登录失效不重复打扰。

### 全页面界面净化与弹窗拦截（8 大分组 · 67 项独立开关）
- **弹窗与开屏**：拦截启动/书库居中活动海报弹窗（`fragment_library_image_dialog` / `ivImageContent`+`imgClose`）、拦截国服第三方广告 SDK 插屏与 `SfHotLauncherActivity`（保留手动激励视频与合规页面）、拦截红包/卡牌/首充/会员/推送弹窗；全链路零闪烁自动跳过开屏广告（同时覆盖 `LauncherActivity` 与 `SplashSecondActivity`）；默认剥离每日签到弹窗（`layout_sign_dialog`）内的「看小视频再领代券」「编辑推荐」「开启连签21天挑战」推广块并保留清爽 7 日签到网格，另提供可选开关直接拦截每日签到弹窗；隐藏底部浮动推广条，可选拦截系统公告与主界面通用浮层。
- **底部导航栏**：默认隐藏中间活动入口（「萌神大赛」），并支持单独隐藏任意标签或整条底栏（自动消除底部留白，且保留长按书架标题栏备用入口）。
- **书架**：支持独立隐藏「编辑推荐」卡片、「为我推荐」、「签到」按钮（三项同隐时彻底折叠顶部容器与 DataBinding 子视图，防刷新回弹）、公告提示条、顶部装饰图、分类标签与筛选按钮。
- **书库**：统一在 `sf_fragment_library` 共享顶栏层（`rlt_space_layout`）应用固定品牌配色头部占位并隐藏白底滚动遮罩，全面折叠轻小说 / 漫画 / 有声 / 短篇（及对话/同人）全部子标签轮播图，四页均无顶部内容重叠与白字叠底；支持隐藏活动与征文横幅、热门标签云、页内气泡与「为我推荐」浮标、首登挂件、「对话」入口；支持独立开关「轻小说」「漫画」「有声」「短篇」四个分类标签（隐藏当前选中标签时自动平滑切换至可见标签），以及可选隐藏快捷入口、阅读记录、搜索框、整条分类栏。
- **书籍详情页**：支持隐藏右侧悬浮活动挂件（如萌神大赛）、催月票红色气泡、「打赏」「月票」大卡片（同隐时整行折叠不留白）、月票支持滚动弹幕、活动/福利/会员条、卡牌奖励、荣誉跑马灯与作品标签。
- **阅读与章末页**：默认拦截阅读页全屏操作引导遮罩（如「选中喜欢的文字 长按即可分享 / 朕知道了」及菜单/吐槽/弹幕引导，覆盖 Activity 遮罩、Dialog 与 PopupWindow）；支持隐藏悬浮运营图、卡牌奖励、章末活动/小剧场、热卖周边/作者推广、猜你喜欢/书单、分享与动态流，以及可选隐藏章末互动按钮。
- **「我的」页面**：支持隐藏中部活动横幅、动态推广行（如「无限冒险大陆~」）、我的抽奖、「全新等级体系」及道具/商城角标气泡、会员尊享横幅，以及可选隐藏福利栏/金币兑换。
- **搜索与菠萝圈**：支持隐藏热搜词、热门榜单、搜索页横幅与猜你喜欢、菠萝圈轮播/豪赏/抽奖/作者红包与热门话题。

所有控件与资源规则均通过宿主 `Resources.getIdentifier` 按资源名动态解析（不硬编码数值 ID），隐藏前保存原始可见性、透明度、背景与布局参数，在面板内关闭任意开关即可实时恢复原界面。

## 使用

1. 安装并启用模块，将作用域设为仅 `com.sfacg`，强制停止并重新打开菠萝包。
2. 长按主界面底栏「我的」打开菠萝包助手设置面板（如隐藏了底栏或「我的」标签，可长按书架顶部「书架」标题栏或「我的 → 设置」行打开）。
3. 在顶部自动签到卡片可开关后台定时签到、调整每日签到时间、开启结果通知或点击「立即测试后台签到」；点击下方 8 个页面分组卡片即可展开微调单项开关，或使用「本页全开 / 本页全关 / 恢复默认」。

## 隐私

账号凭证、Cookie、签名和设备身份只在本机宿主进程内使用，不会上传到第三方服务。日志不会记录 Cookie、SFSecurity、Authorization、deviceToken 或账号 ID。正式构建 `DEBUG_DEFAULT = false`。

## 编译

```bash
python D:\ChatGPT\codex\2026-09-21\ban\blbhook\build.py
```

产物：`dist/blbhook-v0.5.0.apk`。

## 安装与启用

```bash
adb install -r dist\blbhook-v0.5.0.apk
adb shell su -c "/data/adb/modules/zygisk_vector/cli modules enable io.local.blbhook"
adb shell su -c "/data/adb/modules/zygisk_vector/cli scope add io.local.blbhook com.sfacg/0"
```

## 目录

| 路径 | 作用 |
| :--- | :--- |
| `apk-src/java/io/local/blbhook/HookEntry.java` | 模块入口、主进程隔离、生命周期钩子与净化调度 |
| `apk-src/java/io/local/blbhook/HostHooks.java` | 宿主签名请求和已验证 API client 捕获 |
| `apk-src/java/io/local/blbhook/BgSigninWorker.java` | 宿主内静默后台定时签到调度（JobScheduler + AlarmManager） |
| `apk-src/java/io/local/blbhook/SigninService.java` | 自动签到、状态持久化、通知及 UI 桥接 |
| `apk-src/java/io/local/blbhook/purify/` | 净化规则目录、配置、布局追踪、弹窗/开屏/引导拦截与可逆视图清理器 |
| `apk-src/java/io/local/blbhook/sfacg/` | 签到引擎、定时调度算法、JSON、传输与备用客户端 |
| `apk-src/java/io/local/blbhook/ui/` | 宿主主题、长按入口（含备用入口）和分组折叠设置面板 |
| `engine-test/` | 纯 Java 引擎、后台调度算法与净化规则单元测试 |
| `build.py` | javac + aapt2 + d8 + zipalign + apksigner |
