# 模拟器全功能测试 + 性能监测（emulator-1218）

- 日期：2026-12-18（本机时间）
- 被测对象：Release v0.8.3 候选（工作树含未提交改动，`HEAD f030195` + 当前工作区；APK 版本 `0.8.3`）
- 模拟器：`emulator-5554`（`pico_spaceos_emulator_x86_64`，Android 16 / API 36，2064×2208，4 核）
- 本报告**只**覆盖模拟器；真机性能与真机手感结论仍需真机验收，不复用本报告数字。

## 1. 被测包与构建

| 用途 | 构建 | SHA-256 | 说明 |
| --- | --- | --- | --- |
| Release 候选（真机侧安装校验用） | `:app:assembleRelease` | `e0b7a40d51b87ddf505efeaa8588d81addc98792a34478ce2b892bd909d3507f` | `artifacts/release/SpaceTraveler-v0.8.3-arm64-v8a.apk`；已确认真机 `PB3110MGLB140225B` 上同包、`versionName=0.8.3` |
| 功能 / 诊断基线 | `:app:assemblePerf` | `6ef637bfcc8ee259b77e2a8826a6dd0c3e2ac1da56093076e0737c886918f696` | 含 `HandPoseSource` 修复；端口 8766 调试通道开启 |
| 插桩性能包（一次性，未入库） | `.tmp-qa1218/probe`（`instrument.gradle` + `qa_frame_probe.py`） | `28cf95cf54cac6d992ac51f3ada6308fa925ebeb485cf7f68064276cbe08df7e` | 在 `UniverseStage.kt` 临时插入 `QaFrames.add` 帧统计；不改产品源码 |

> 说明：真机安装的 Release 包与上述候选包哈希一致；真机手势权限 `com.picovr.permission.HAND_TRACKING: granted=true`、PID 22471 在跑（由真机侧验证记录确认）。

## 2. 全功能回归（5 批）

| 批次 | 内容 | 结果 |
| --- | --- | --- |
| `clean` | `cases.txt`（A/B/C/D/E/F/G/H/I/J/K/L/M/N/P/R/W 组，46 场景），perf 包未插桩 | 全部命令返回；0 崩溃 / 0 fatal；日志 `clean/log.txt` |
| `profile` | `profile.txt`（T00–T30，31 窗口），插桩包 | 31 窗口全执行；`profile/log.txt` |
| `retest` | `retest.txt`（S00–S14，15 窗口），插桩包 | 15 窗口全执行；`retest/log.txt` |
| `control` | `control.txt`（V00–V13，14 窗口），插桩包 | 14 窗口全执行；`control/log.txt` |
| `unmodified` | `unmodified.txt`（U00–U05，未插桩 perf 包） | 冷启、抓复查、花蜜读回、收起复查、截图 `unmodified/U05.png`（2064×2208，方差 80.98）；`unmodified/log.txt` |

### 2.1 回执审计

- `audit_replay.py`：`docs/testing/emulator-1218/coverage.csv` 共 125 条命令回执为 `RECORDED`；1 条 `REVIEW` 为 `H2 route remove 0`（命令按预期返回 400 参数错误，属预期反例，不是缺陷）。

### 2.2 后置断言（46 项）

- `checks.csv`：**41 PASS / 5 REVIEW / 0 FAIL**（`qa_postconditions.py` 对照 `clean`、`retest`、`unmodified` 日志与响应）。
- 5 条 REVIEW 逐条核查：

| 断言 | 现象 | 核查结论 |
| --- | --- | --- |
| `A2 room status` 期望 `READY` | 脚本在 `room retry` 后立刻读状态，读到 `SCANNING` | **时序，不是缺陷**：手动复测重扫完成约 3–4 s 后回到 `READY`（墙 11） |
| `S06 chart open 0` 期望 `聚焦` | 搜索后 14 s 内读 `chart open 0` 仍在搜索 | **耗时超测试窗口，不是功能失败**：模拟器解析 38,053 个星系群约 18–21 s；延长等待后实读 `已锁定 星系群 PGC 1014` |
| `S02 route remove 1` / `S02 route status` | 当前系没有「火星」，航线立即结束 | **前置状态漂移**：`retest` 接着上一轮跨团后的星系团落点启动（飞行存档恢复生效）；旧脚本假设回到太阳系；非缺陷 |
| `N1 route draft` 期望火星 | 重启后首站变为 `星系群 PGC 5064336` | **真实缺陷 → `docs/bugs/BUG-0412`**：读档补锁走了主动改锁路径，改写航线首站；另暴露锁定变更未即时写盘 |

> 另：界面语言保持 English 属设置持久化符合预期（`C2` 预期），不是 REVIEW 项。

> 说明：上一轮（emulator-1217）开启过 `DEBUG_FORCE_FIRST_LAUNCH`（每次启动清飞行存档）；本轮按正常产品存档路径测试，未开启，因此暴露出 `BUG-0412`，同时 `S02` 依赖“重启回太阳系”的前置不再成立。

### 2.3 发现缺陷

- 新增 [`docs/bugs/BUG-0412`](../../bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md)：**重启后航线首站被旧锁定目标顶掉**（未修复，待决定是否纳入 v0.8.3）。
- 已知问题（非本轮新增）：`BUG-0410`（空间授权弹窗期间失焦超时）在本轮冷启时仍可遇到——模拟器首次安装因 `SPATIAL_DATA` 权限弹窗停在授权页，`adb shell pm grant com.spacetraveler com.picovr.permission.SPATIAL_DATA` 后正常进舱；这与 1217 报告记载的首次授权路径一致。

## 3. 性能监测

### 3.1 采集与口径

- 60 个性能窗口（`profile` 31 + `retest` 15 + `control` 14），插桩采集帧间隔与帧体耗时，`stats/frames.csv`、`stats/stats.csv`（`frames.zip` 含两份 CSV）。
- 采集到 28,748 条帧记录；`qa_frame_stats.py` 按窗口配对/去边界后统计 **28,368 个有效帧间隔、1053.9 s**。
- 口径与 1217 一致；模拟器帧率**不代表真机帧率**（`research-before-decide` / 共享知识库档位要求）。

### 3.2 总量与跨轮对比

| 指标 | emulator-1217 基线（`0fa4baf`，修复前） | emulator-1218（当前候选） |
| --- | --- | --- |
| 有效帧数 / 时长 | 13,039 | **28,368 / 1053.9 s** |
| 平均 FPS | 11.97 | **26.92** |
| 间隔 > 20 ms 占比 | 97.08% | **61.05%**（17,319） |
| 间隔 > 50 ms | — | 2,682 |
| 间隔 > 100 ms | — | 775 |
| 最大单帧间隔 | 5,150.0 ms | **2,816.7 ms**（S00 冷启窗口） |

> 1217 基线在 1217 报告语境下为“修前基线（带 2 次 ANR，不可发布）”；本轮在同一模拟器上已无 ANR，且帧率大体翻倍。是否达发布门槛以真机与负责人验收口径为准。
> 上表 1217 数据取自 `docs/testing/emulator-1217/stats.csv`（首行合计），本轮取自 `docs/testing/emulator-1218/stats/stats.csv`。

### 3.3 关键窗口（平均 FPS / 1% Low / P95 / P99 / 最大间隔 ms）

| 窗口 | 场景 | 本轮 | 1217 对照（avg / 1%Low / P95 / max） |
| --- | --- | --- | --- |
| T01 | 初始地球轨道 | 35.96 / 8.73 / 50.0 / 100.0 / 133.3 | 10.46 / 1.29 / 183.3 / 1550.0 |
| T04 | 平板常驻 | 45.31 / 10.59 / 33.3 / 83.3 / 116.7 | — |
| T06 | 星图常驻 | 37.90 / 8.18 / 50.0 / 100.0 / 150.0 | 17.41 / 5.45 / 100.0 / 216.7 |
| T07 | 星图缩放与检索 | 49.44 / 11.43 / 33.3 / 100.0 / 100.0 | — |
| T09 | 退出星图后基线 | 47.29 / 9.00 / 33.3 / 83.3 / 150.0 | 17.44 / 5.29 / 116.7 / 216.7 |
| T13 | HUD 开 | 32.61 / 7.27 / 50.0 / 116.7 / 166.7 | 16.62 / 5.00 / 116.7 / 216.7 |
| T19 | 天体关 | 28.63 / 6.15 / 50.0 / 150.0 / 166.7 | 13.66 / 4.80 / 116.7 / 216.7 |
| T23 | 进近降落 | 23.25 / 6.00 / 66.7 / 133.3 / 183.3 | 10.82 / 1.86 / 166.7 / 550.0 |
| T24 | 停靠 | 24.51 / 4.21 / 66.7 / 150.0 / 416.7 | 16.60 / 3.91 / 100.0 / 450.0 |
| T27 | 自动导航离场 | 19.87 / 6.67 / 100.0 / 133.3 / 166.7 | 3.54 / — / 600.0 / 2433.3 |
| T29 | 到站后 | 15.27 / 3.83 / 150.0 / 233.3 / 283.3 | 14.81 / 5.81 / 116.7 / 183.3 |
| S05 | 星图已放出稳态 | 23.48 / 5.58 / 83.3 / 150.0 / 216.7 | 13.46 / 4.74 / 133.3 / 233.3 |
| S12 | 真实跨团航线 | 29.37 / 4.99 / 66.7 / 133.3 / 533.3 | 11.43 / — / — / — |
| S13 | 到达后稳态 | 28.33 / 7.50 / 83.3 / 116.7 / 150.0 | 9.71 / 2.55 / 250.0 / 400.0 |
| V01 | 调试切片关对照 | 36.48 / 8.00 / 50.0 / 116.7 / 150.0 | 17.85 / 4.74 / 100.0 / 233.3 |
| V03 | 调试切片开 | 31.59 / 7.14 / 66.7 / 116.7 / 183.3 | 18.56 / 5.45 / 100.0 / 250.0 |

### 3.4 长帧与热点

- 最大 10 个单帧间隔：

| 窗口 | 最大间隔 ms | 窗口 avg FPS | 帧体热点（`dominantSlices`） |
| --- | --- | --- | --- |
| S00 | 2816.7 | 26.59 | `mixed=54 updateHud=7 starAnimation=7 warpShear=3` |
| T26 | 2600.0 | 23.32 | `mixed=34 updateHud=6 skyLayers=3 skyProxy=2` |
| T00 | 2350.0 | 30.59 | `mixed=15 updateHud=9 portholeBuild=1 starAnimation=1` |
| S11 | 2266.7 | 25.24 | `mixed=73 skyProxy=20 updateHud=8 starDustUpload=7` |
| S08 | 1916.7 | 5.77 | `mixed=27 advanceSession=10 starAnimation=8` |
| V12 | 1816.7 | 12.88 | `mixed=38 starAnimation=11 sound=1 warpShear=1` |
| S09 | 1416.7 | 18.84 | `mixed=60 advanceSession=23 starAnimation=4 updateHud=1` |
| S10 | 1383.3 | 24.28 | `skyProxy=293 mixed=177 advanceSession=41 updateHud=6` |
| V10 | 1300.0 | 8.08 | `mixed=24 starAnimation=14 sound=5 companion=4` |
| T22 | 1133.3 | 15.00 | `mixed=5 cruiseOrbitRings=3 skyProxy=2 updateHud=1` |

- 单窗口最低平均 FPS：`S08` 5.77（52 帧，收藏/蜂鸟相关操作期间）、`S10` 24.28（长窗口，`skyProxy` 293 + `mixed` 177 热点）、`V10` 8.08（显示平板取用花蜜，89 帧）、`V12` 12.88（地球唱片上轨播放）。
- `S12`（真实跨团航线，6382 帧、217 s）热点为 `starDustUpload=962 warpShear=693`，平均 29.37 FPS；`S10` 里 `skyProxy` 是最大热点，但 `S10` 为 1202 帧长窗口。
- 长帧集中在冷启 / 换场景 / 星表就绪 / 收藏与花蜜交互；最大单帧 2.82 s，未达到触发 ANR 的形态，但属于需要关注的秒级卡顿（候选 `BUG-0399` 记录“仍有秒级长帧”）。

### 3.5 ANR 与崩溃

- `dumpsys activity lastanr`：`<no ANR has occurred since boot>`（`lastanr.txt`）。
- `logcat` 事件扫描：`am_anr` = 0（`anr-events.txt` 空）；`AndroidRuntime:E` / `FATAL EXCEPTION` = 0（`fatal-events.txt` 空）。
- 全集 5 批回归均无崩溃、无闪退。

## 4. 结论与发布就绪判断

- **真机状态**：Release `v0.8.3`（SHA-256 `e0b7a40d…`）已安装在真机 `PB3110MGLB140225B`，PID 22471 运行中，`HAND_TRACKING: granted=true`；本轮模拟器回归基于同一候选源码的工作树构建。
- **功能**：46 项后置断言 41 PASS；其余 5 条 REVIEW 中 4 条为时序 / 状态漂移 / 搜索窗口的解释项（`A2`、`S06`、`S02`×2），**1 条为真实缺陷 `BUG-0412`（重启补锁改写航线首站）**；`H2` 400 为预期反例。
- **性能/ANR**：模拟器上 0 ANR、0 fatal；总平均 26.92 FPS（1217 基线 11.97），但冷启/切换/交互仍有 1.1–2.8 s 长帧，且部分窗口（S08/V10/V12）低于 15 FPS。模拟器数字不代表真机性能。
- **发布建议**：若 `BUG-0412` 判定为 v0.8.3 阻塞项，需修复后重新打 Release 并向真机重装；若作为已知问题延后，至少应在发布说明/交接中登记。建议与负责人确认后决定是否继续送审 Vibe Lab。

## 5. 产物清单

- `report.md`（本文件）
- `stats/stats.csv`、`stats/frames.csv`、`frames.zip`
- `checks.csv`、`checks-clean.csv`、`coverage.csv`、`coverage-clean.csv`
- `clean/log.txt`、`profile/log.txt`、`retest/log.txt`、`control/log.txt`、`unmodified/log.txt`
- `lastanr.txt`、`anr-events.txt`、`fatal-events.txt`
- `perf-activities.txt`、`perf-package.txt`、`perf-apk-sha.txt`、`clean-run.log` 等运行摘要
- `unmodified/U05.png`（截图）
- 关联缺陷记录：[`../../bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md`](../../bugs/BUG-0412-route-draft-overwritten-by-restored-lock.md)
