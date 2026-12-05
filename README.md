# BLBHook

菠萝包轻小说（`com.sfacg`）的本机增强模块。当前版本 `0.1.0` 只是 libxposed API 102 骨架：进程注入后打印一条日志，并钩住 `android.app.Application.attach(Context)` 作为注入证明。签到等功能尚未实现。

包名 `io.local.blbhook`。无桌面图标入口，装上之后只在 Xposed 管理器里出现。

## 环境

- JDK 21、Android SDK `platforms/android-36`、`build-tools/36.0.0`
- `libs/libxposed-api-102.jar` 与 `libs/libxposed-interface-102.jar`（compileOnly，不打进 APK）
- 默认工具链路径与 `installerx-guard` 相同，可用环境变量覆盖：`JDK_BIN`、`ANDROID_BUILD_TOOLS`、`ANDROID_JAR`

## 编译

在任意工作目录执行：

```bash
python D:\ChatGPT\codex\2026-09-21\ban\blbhook\build.py
```

产物：`dist/blbhook-v0.1.0.apk`。首次编译会在模块目录生成 `keystore.jks`（alias `blbhook`，store/key 密码 `blbhook`），该文件已 gitignore。

## 安装与启用

手机需已安装菠萝包轻小说，并运行 KernelSU Next + Vector（libxposed API 102）。

```bash
adb install -r dist\blbhook-v0.1.0.apk
adb shell su -c "/data/adb/modules/zygisk_vector/cli modules enable io.local.blbhook"
adb shell su -c "/data/adb/modules/zygisk_vector/cli scope add io.local.blbhook com.sfacg/0"
```

也可以在 Vector 管理器里启用 `BLBHook`，作用域只勾选 `com.sfacg`。改完作用域后强制停止再打开菠萝包。logcat 与 Vector 日志里应出现 tag `BLBHook`。

## 目录

| 路径 | 作用 |
| :--- | :--- |
| `apk-src/AndroidManifest.xml` | 包名、版本，以及 `xposedmodule` / `xposeddescription` / `xposedminversion` / `xposedscope` |
| `apk-src/xposed/META-INF/xposed/` | API 102 的 `module.prop`、`scope.list`、`java_init.list` |
| `apk-src/java/io/local/blbhook/HookEntry.java` | `XposedModule` 入口 |
| `apk-src/java/io/local/blbhook/Prefs.java` | 宿主 `blbhook_prefs` 的懒加载存根 |
| `libs/` | libxposed API 102 编译期 jar |
| `build.py` | javac + aapt2 + d8 + zipalign + apksigner |
