# BUG-0406：release 包启动即闪退，`launcher` 线程 `libxul.so` SIGSEGV

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-17 |
| 最后更新 | 2026-12-17 |
| 状态 | 已修复 · 真机已验证（临时 release 包） |
| 复现次数 | 1（2026-12-17 真机安装 v0.8.1 release 实测） |
| 影响模块 | `browser`（GeckoView 接入 / release 构建配置） |
| 回归锁 | 无 JVM 锁；判据 = release APK 真机冷启 15 s 存活、`logcat -b crash` 无 `SIGSEGV`，且 mapping 中 `org.mozilla.gecko.**` 类名保持原名 |
| 相关文档 | `app/proguard-rules.pro`；Igalia/wolvic PR #1998；mozilla/geckoview#254 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「启动失败直接闪退，分析原因」

| 关键词 | 说明 |
| --- | --- |
| `启动失败直接闪退`、`闪退回桌面` | 用户可见现象 |
| `Fatal signal 11 (SIGSEGV)`、`fault addr 0x0`、`launcher`、`libxul.so` | 崩溃日志特征 |
| `BrowserEngineHost.prewarm`、`GeckoRuntime.create` | Java 侧触发路径 |
| `isMinifyEnabled`、R8、`org.mozilla.gecko.**` | 根因域 |

**可观察的行为**：

- 真机安装 `artifacts/release/SpaceTraveler-v0.8.1-arm64-v8a.apk` 后点启动，约 400 ms 内进程消失回到桌面。
- `logcat -b crash` 报 `SIGSEGV / SEGV_MAPERR fault addr 0x0`，线程名 `launcher`，栈顶为 `libxul.so` → `libnss3.so` → `libmozglue.so`。

**不成立的行为**：

- 不是 0.8.1 新代码回归：v0.8.0 release APK 同样崩、栈与线程一致。
- 不是真机 SDK/运行时问题：同版本代码的 debug APK 在同一台机器上正常启动并稳定运行。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro `PB3110MGLB140225B`（Android 16 / API 35 / arm64-v8a） |
| 前置 | 安装开启 R8 的 release APK（`isMinifyEnabled = true`） |
| 步骤 | 1. 安装 release APK；2. 启动 `com.spacetraveler`；3. 观察约 400 ms 后闪退 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：release 的 R8 裁剪把 GeckoView 内部被 JNI / 反射调用的 `org.mozilla.gecko.**` 类与成员重命名或删除，原生 `libxul.so` 在 `launcher` 线程初始化时访问失败并空指针崩溃。

- 根因 A（`app/build.gradle.kts:167-175` + `app/proguard-rules.pro`）：
  - `release` 开启 `isMinifyEnabled = true`，`debug` / `perf` 不混淆。
  - `geckoview-omni` 自带的 consumer `proguard.txt` 只保留 `org.mozilla.geckoview.** { *; }`，以及带 `@WrapForJNI` / `@JNITarget` 注解的成员；`org.mozilla.gecko.**` 内部类仍进入 R8。
  - 实测 `mapping.txt`：454 个 `org.mozilla.gecko` 类被改名（如 `GeckoThread$InitInfo -> org.mozilla.gecko.c0`），`usage.txt` 中 `GeckoAppShell` 字段、`GeckoProcessManager.crashChild`、`XPCOMEventTarget.<clinit>` 等被删。
  - 启动时 `UniverseStage` → `BrowserEngineHost.prewarm(context)` → `GeckoRuntime.create(...)` 拉起原生 Gecko 线程，原生代码经 JNI/反射找不到预期成员，导致 `libxul.so` 空指针。
- 上游同类形态：Igalia/wolvic PR #1998（Gecko 140 上同一崩溃栈，修法为保留 `org.mozilla.gecko.**`）；mozilla/geckoview#254。

**为什么以前没发现**：此前只在模拟器/真机跑 debug 或 `perf`（均不混淆）；release 包刚能稳定出包不久，真机冷启首次实测即暴露。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `-keep class org.mozilla.gecko.** { *; }` | `app/proguard-rules.pro` |

**不变式**：

> release 构建的 `mapping.txt` 中 `org.mozilla.gecko.**` 类与成员保持原名不被裁剪，release APK 冷启后不出现 `launcher` 线程 `libxul.so` SIGSEGV。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 构建 | `.\gradlew.bat :app:assembleRelease` BUILD SUCCESSFUL；mapping 中 `GeckoThread$InitInfo`、`GeckoProcessManager$ChildConnection` 保持原名 | 构建产物已验证 |
| 临时 release 真机冷启 | 签名安装 `artifacts/release/SpaceTraveler-v0.8.1-r8fix-tmp-arm64-v8a.apk`，启动 25 s 后 `pidof` 存活（PID 25589）、`topResumedActivity=LaunchActivity`、`logcat -b crash` 为空、业务日志正常输出（HUD / EYE-RAY / PORTHOLE-SPACE） | `真机已验证` |

**未验证的部分**：

- 未重测 release 包内多媒体浏览器全流程（网页 / 视频），仅验证启动不再崩。
- debug APK 上此前已确认正常，本轮未重复安装 debug。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:assembleRelease
```

人工 / 日志判据：

- 查看 `app/build/outputs/mapping/release/mapping.txt`，`org.mozilla.gecko.GeckoThread` / `GeckoProcessManager` / `XPCOMEventTarget` 类名与方法名未被改成短名。
- 真机冷启 release APK，15 s 后 `adb shell pidof com.spacetraveler` 非空，`adb logcat -b crash -d` 无 `SIGSEGV` / `launcher` / `libxul.so`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. GeckoView AAR 的 consumer ProGuard 规则只覆盖 `org.mozilla.geckoview.**` 与带注解成员，**不足以**覆盖原生 JNI/反射入口；开启 R8 必须额外保留 `org.mozilla.gecko.**`。
2. debug APK 不混淆，无法代表 release 行为；发版前必须至少做一次 release 真机冷启。
3. 用 `mapping.txt` / `usage.txt` 直接核对被改名的 Gecko 内部类和被删成员，比猜代码更可靠。

**如果只能留一句**：用 GeckoView 且开 R8 时，必须加 `-keep class org.mozilla.gecko.** { *; }`，并以 release 包真机冷启验收。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-17 | 真机 `PB3110MGLB140225B` | 安装 v0.8.1 release 包启动 | —（首次） | — |

## 9. 未决 / 边界

- 修复只作用于 release 变体；`perf` 与 debug 不混淆，无需额外规则。
- 未打包进正式发布 artifact；本次产出为临时验证包 `artifacts/release/SpaceTraveler-v0.8.1-r8fix-tmp-arm64-v8a.apk`。
