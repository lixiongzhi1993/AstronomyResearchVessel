# BUG-0005：运行约 5 秒被系统以 LowMemory 杀死（改回参数后仍闪退）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-14 |
| 状态 | **观察中**（第 5 次：模拟器内 RAM/swap 耗尽，桌面进程被 LMK 反复杀，点图标的空间启动链断在容器创建；`am start` 可绕过但仍在 30 s 内被池清掉） |
| 复现次数 | **5**（大半径；回退未冷启；2026-11-05 待机后系统低压 + 池余量不足；2026-11-09 宿主物理可用 0 MB + 池耗尽；2026-11-14 模拟器内 swap 剩 2 MB + 点图标启动链失败） |
| 影响模块 | `universe/PortholeSpec` · `universe/SkyBackdropCover` · 平台资源池 |
| 回归锁 | **无 JVM 锁**（平台内存行为）；用冒烟复测清单 |
| 相关文档 | [`changes/2026-11-03-sky-radius-oom-rollback.md`](../changes/2026-11-03-sky-radius-oom-rollback.md) · KB `05-observed-limits` C30 |

## 1. 现象（关键词优先，写用户原话）

> **用户反馈**：「app 运行一会儿闪退。」「待机时间稍长会闪退。」

| 关键词 | 说明 |
| --- | --- |
| `闪退` `运行一会儿退出` `待机闪退` `点图标打不开` `点了没反应` `进程起来又没了` | 现象 |
| `Kill self because of LowMemory` `NO_MEMORY` `Required 128MB` | 日志指纹 |
| `天球半径 2000` `1840` `SPR 池` `restart-clean` | 检索词 |

**可观察的行为**：进 Stage 后约 5 s 进程被杀；日志 `Kill self because of LowMemory`，
或 `NO_MEMORY, Required 128MB, 15.07MB remaining`。

**不成立的行为**：不是 Kotlin 异常（无 `FATAL EXCEPTION`）；不是应用主动退出。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（真机未测） |
| 前置 | `PORTHOLE_SKY_RADIUS_M` 被改成 2000（闪光壳 1840） |
| 步骤 | 装包 → 进 Stage → 等 5 s |
| 触发概率 | 必现；回退参数后**如果没冷启清池**，仍会复现 |

## 3. 根因

**一句话**：天球半径 2 km + 闪光壳 1.84 km 超出模拟器渲染资源池（SPR）容量；
而池子是**跨进程/快照残留**的，参数回退不会自动释放。

- **根因 A（尺寸超池）**：大半径球壳一次占用的纹理/网格池额度超过设备可用量，
  平台主动 `Kill self`（不是 OOM Killer）。
- **根因 B（池未回收）**：做大半径实验后直接装回 10 m 版本，进程仍从快照恢复旧池占用
  ⇒ `NO_MEMORY, 15.07MB remaining`。**回退参数 ≠ 恢复环境。**

**为什么以前没发现**：模拟器在启动阶段不报错，只在装层后几秒自杀；日志被判成"崩溃"，
第一反应是改代码而不是看 `NO_MEMORY` 的剩余量。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 产品默认 `PORTHOLE_SKY_RADIUS_M = 10f`；2 km / 60 km 只作 `DEBUG_SKY_RADIUS_M` | `universe/PortholeSpec.kt` |
| 2 | 大半径实验后**必须**无快照冷启再装包（`restart-clean.ps1`） | 开发流程 |
| 3 | 记录"冷启后 90 s 存活"作为冒烟判据 | 本记录 · 交接文档 |
| 4 | **环境（2026-11-14）：AVD `hw.ramSize` 4096 → 16384**；`restart-clean.ps1` 不变 | `docs/emulator/avd/Pico.avd/config.ini`（原值备份 `config.ini.bak-ram4096`） |

**不变式**：

> 产品构建的天球半径是 10 m；任何"大半径实验"结束后，必须冷启清池再装产品包，
> 否则无法区分"参数问题"与"池残留"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | 2 km：`Kill self`；回退后未冷启：`NO_MEMORY` | `模拟器已验证` |
| 冷启 + 装包 | `天球半径=10.00m` / `闪光壳…9.20m`，进程存活 >90 s，无 `Kill self` | `模拟器已验证` |
| 真机可承受半径 | 未测（无设备） | `未验证` |
| **AVD 内存 4096 → 16384 + 无快照冷启**（2026-11-14） | `MemTotal 16,376,352 kB` / `MemAvailable 13.4 GB`；**点图标后 40 s 进程仍在、`mCurrentFocus` 是本应用**，logcat 无 `NO_MEMORY` / `onLowMemory` / `starting-proc-removed`（改前同操作 1.7 s 即被移除） | `模拟器已验证`（宿主 39.4 GB、可用 19.4 GB） |
| **换 6.2.1 模拟器后复测同一冒烟**（2026-11-14） | 整树升到 6.2.1（Android 16 / PICO 6.2.0）后 userdata 被重置，重装 `versionName=6.1.9` 的 APK：**点图标后 40 s 进程仍在**、前台 `LaunchActivity`、`logcat` 无 `FATAL` / `NO_MEMORY` / `starting-proc-removed`，截图有画面（均值 104.3 / 方差 4280）。**结论：本缺陷的修法在 6.2.1 上继续成立**（KB C53） | `模拟器已验证` |

## 6. 复测清单（每次改动天球半径 / 闪光壳 / 大量贴图后）

- 冒烟：冷启 → 装包 → 进 Stage → 观察 ≥ 90 s，`adb logcat` 中不得出现
  `Kill self because of LowMemory` / `NO_MEMORY`。
- **启动期冒烟（2026-11-14 补）**：冷启后**从桌面 / Launchpad 点图标**（不是 `am start`）打开一次，
  要求 `pidof com.spacetraveler` 在 30 s 后仍在、且 `dumpsys window` 的 `mCurrentFocus` 是本应用。
  只测 `am start` 会漏掉"启动链被平台断掉"这一形态。
- 大半径实验后：先 `restart-clean.ps1`，再装产品包；否则结论无效。

## 7. 踩坑教训

1. **"改回旧参数"不等于恢复**：渲染资源池跨进程残留，必须冷启；否则会把"池没清"
   误诊成"参数还是太大"。
2. **崩掉的判据是日志里的剩余量，不是"崩没崩"**：`Required 128MB / 15MB remaining`
   直接指出池子耗尽，比任何猜测都快。
3. 平台会把内存问题做成"主动自杀"，没有 Java 堆栈；看到"没有异常就退出"要先查
   `lowmemory` 关键字。
4. 性能/内存改动必须给数字（本项目 README 工作习惯第 8 条），这里就是反例：
   2 km 半径是"看起来更真实"的参数，没有预算依据。
5. **"起不来"和"跑着跑着没了"是同一类内存故障的两个形态**：点图标走的是
   Launchpad → 容器 → fork 应用这条链，链上任何一环被 LMK 杀掉，表现都是
   "点了没反应"，而应用自己的日志一行都不会有。先查 `lowmemorykiller` 与
   `am_proc_died`，再去怀疑业务代码。

**如果只能留一句**：内存类闪退先冷启，再看日志剩余量；改回参数不回收池子。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器 | 天球半径 2000 m | —（首次） | 大半径球壳超池 |
| 2 | 2026-11-03 | 模拟器 | 回退到 10 m 但未冷启 | 不知道池跨进程残留，只改了常量 | 冷启后同一构建正常 |
| 3 | 2026-11-05 | 模拟器 | 用户：「待机时间稍长会闪退」；日志在再次进 Stage 时杀进程 | 冒烟只锁「冷启后 90 s」，未锁「长时间 Stage 挂着 + 系统 swap 低压」；无池余量读数 | 指纹仍是 `NO_MEMORY` / `Kill self`；杀前系统 LMK 已在清其它进程（swap 破水位）；`createSkyTexture` 注册中超时；SPR `Kill client … to free 162MB`。**未见 Java 堆栈**。未证实本应用待机泄漏，优先判为「池余量 + 系统低压」 |
| 4 | 2026-11-09 | 模拟器 | 用户：「app 似乎会闪退，模拟器运行 app 一段时间后就自动退出到桌面」；同一宿主上模拟器已连跑数天 | 第 3 次之后仍无「宿主侧物理可用内存」的冒烟门槛，只有模拟器内 `NO_MEMORY`；连续装包/冷启会让池与 swap 同时饱和，而判据里没有这两项 | 指纹同样是 `com.pico.spatial.runtime` 自己 `Kill self because of LowMemory.`，**无 Java 崩溃栈**、退出记录为前台进程 `SIGKILL`。这次同时读到宿主提交内存顶格（物理可用 0 MB）⇒ 判为同一成因的宿主侧变体。处置：`tools/emulator/restart-clean.ps1` **无快照冷启**后重装，连续存活 >10 min（`res` 读数：PSS 277 MB / RSS 618 MB / 37–59 fps）。**未做**：申请把页面文件抬到 40 GB（需管理员，脚本在 `%TEMP%\st-set-pagefile.cmd`） |
| 5 | 2026-11-14 | 模拟器（同一实例已连跑数天，367 进程） | 用户：「从模拟器直接点击 app 图标，无法打开当前项目」。monkey 注入 `MAIN`/`LAUNCHER`（= 点图标）必现「进程起来约 1.7 s 后消失」，前台仍是 Launchpad / 桌面 | 第 3、4 次只盯「运行中闪退」，没有覆盖**启动阶段**：进程还没进前台就被平台移除，记录里写在「运行约 5 s 被杀」，判据（进 Stage 后观察 90 s）也测不到这种"根本没起来"的形态 | **本次差异（关键）**：① 应用侧无 `FATAL EXCEPTION`、无 tombstone、无 `am_kill`、无 `Kill self`；AMS 记的是 `ProcessRecord … is removed with pending start` / `finishIfPossible reason=starting-proc-removed` / 容器 `onTaskRemoved` 销毁。② 平台侧同时有 `lowmemorykiller: Kill 'com.picoxr.launcher' … swap 2076kB < 300636kB, thrashing 31%`（桌面连续起落 6 次）、`SPC-syst25-Resource: NO_MEMORY, Required 128.00MB, 88.13MB remaining`、`SpatialRuntimeApplication: onLowMemory`。③ 读数：`MemTotal 4 GB / MemAvailable 217 MB`，`dumpsys meminfo` 的 `Used RAM 5.87 GB`（远超物理）、`ZRAM 957 MB 换出`；大户是 `openxr_runtime` 723 MB、`spatial.runtime` 683 MB、`systemui:decor` 293 MB。④ 对照实验：`am start -n …LaunchActivity`（不经 Launchpad / 容器复用）能进前台并渲染（有焦点、`setEntityVisibility isVisible:1`），但 30 s 内同样撞 `NO_MEMORY` 与 `onLowMemory` ⇒ 判定为同一成因的**启动期变体**，不是本项目代码故障 |

## 9. 未决 / 边界

- 真机远平面与可承受天球半径的交叉点未测。
- SDK 没有"读池余量"的 API，只能靠 `NO_MEMORY` 日志事后判断；启动时打余量警告不可行。
