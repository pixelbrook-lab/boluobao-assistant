# BLBHook

BLBHook 是菠萝包轻小说（`com.sfacg`）的本机 libxposed 增强模块。当前版本 `0.3.0`，已适配并验证宿主 `5.2.96`。

## 功能

- 打开主界面后自动查询签到状态，并在需要时完成每日签到。
- 显示今日签到状态和连续签到天数，也可手动刷新或立即签到。
- 可选领取已经达到条件的连续签到奖励；默认关闭。
- 每日 00:00–00:59（UTC+8）维护窗口内不提交签到。
- 每个自然日最多自动尝试一次，手动操作不受此限制；重复操作有并发保护。

包名为 `io.local.blbhook`。模块没有桌面入口，安装后在 Xposed 管理器中管理。

## 使用

1. 安装并启用模块，将作用域设为仅 `com.sfacg`，然后强制停止并重新打开菠萝包。
2. 保持菠萝包处于已登录状态。首次启用会显示入口提示。
3. 长按主界面底栏「我的」打开 BLBHook 设置面板。
4. 「自动签到」默认开启；「自动领取连续签到奖励」默认关闭。

登录失效时模块会提示先在官方 App 中登录，当天不再自动重试。遇到风险控制时也不会反复提交。

## 工作原理

模块通过宿主进程的 ClassLoader 反射访问 OkHttp 4。它被动捕获宿主刚刚为 `api.sfacg.com` 构建的请求及宿主实际使用的 OkHttpClient；需要查询或签到时，复用该请求中的 `Accept-Charset`、`Authorization`、`Accept`、`User-Agent` 和新鲜 `SFSecurity` 请求头，再通过同一个 client 发起自己的请求。Cookie 仍由宿主共享 CookieJar 在正常网络管线中添加。

模块不自行生成设备身份，不替换宿主账号，不注入第三方 OkHttp 依赖，也不修改宿主设置。

## 隐私

账号凭证、Cookie、签名和设备身份只在本机宿主进程内使用，不会上传到第三方服务。日志不会记录 Cookie、SFSecurity、Authorization、deviceToken 或账号 ID 的值。调试开关仅增加本模块请求的脱敏日志，正式版本默认关闭。

## 编译

环境要求：

- JDK 21；Android SDK `platforms/android-36`、`build-tools/36.0.0`
- `libs/libxposed-api-102.jar` 与 `libs/libxposed-interface-102.jar` 仅用于编译，不打包进 APK
- 可用 `JDK_BIN`、`ANDROID_BUILD_TOOLS`、`ANDROID_JAR` 环境变量覆盖默认工具链路径

在任意工作目录执行：

```bash
python D:\ChatGPT\codex\2026-09-21\ban\blbhook\build.py
```

产物：`dist/blbhook-v0.3.0.apk`。首次编译会生成已 gitignore 的 `keystore.jks`（alias `blbhook`，store/key 密码 `blbhook`）。

## 安装与启用

手机需已安装菠萝包轻小说，并运行 KernelSU Next + Vector（libxposed API 102）。

```bash
adb install -r dist\blbhook-v0.3.0.apk
adb shell su -c "/data/adb/modules/zygisk_vector/cli modules enable io.local.blbhook"
adb shell su -c "/data/adb/modules/zygisk_vector/cli scope add io.local.blbhook com.sfacg/0"
```

也可在 Vector 管理器中启用 `BLBHook`，只勾选 `com.sfacg`。改完后强制停止并重新打开宿主；注入日志的 tag 为 `BLBHook`。

## 目录

| 路径 | 作用 |
| :--- | :--- |
| `apk-src/AndroidManifest.xml` | 包名、版本和 Xposed 元数据 |
| `apk-src/xposed/META-INF/xposed/` | API 102 的模块、作用域与入口描述 |
| `apk-src/java/io/local/blbhook/HookEntry.java` | 模块入口与生命周期钩子 |
| `apk-src/java/io/local/blbhook/HostHooks.java` | 宿主签名请求和 API client 捕获 |
| `apk-src/java/io/local/blbhook/SigninService.java` | 自动签到、状态持久化及 UI 桥接 |
| `apk-src/java/io/local/blbhook/sfacg/` | 签到引擎、JSON、传输与备用客户端 |
| `apk-src/java/io/local/blbhook/ui/` | 宿主主题、长按入口和设置面板 |
| `engine-test/` | 纯 Java 引擎测试 |
| `build.py` | javac + aapt2 + d8 + zipalign + apksigner |
