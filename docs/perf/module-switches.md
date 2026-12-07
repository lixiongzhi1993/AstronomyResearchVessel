# 逐模块性能开关（宏）与耦合捆绑表

> 需求原话（2026-12-07）：「各组件增加开启/关闭的宏，便于控制变量做逐模块性能分析，
> 注意有时序或数据流强依赖的多模块需要捆绑在一起算同一个模块组合」。
> 实现：`debug/perf/PerfModule.kt`（表 + 唯一写者 `PerfModuleSwitches`），
> 指令：`perf module <key> <on|off>` / `perf modules` / `perf module all on`。
> 实测数据见 [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md)。

## 1. 为什么是"模块组合"而不是"一个类一个开关"

| 判据 | 例子 |
| --- | --- |
| **同一次绘制**只能一起关 | `terrain`：地形与水体是同一张网格 + 同一支片元着色器（海平面以下是水的分支），拆开既做不到、量出来也是假的 |
| **一条更新链**关一半会读到半更新状态 | `flight` 里的 `advanceSession → systemCruise → cruiseProximity`：关中间一段，后面的读数就没意义 |
| **成本根本不在本进程**，开关只能是"归集行" | `browser`（Gecko 子进程）、`player`（`:media`）、`avatar`（平台身体追踪） |

## 2. 开关表

`perf module <key> off` 的效果分两种，**必须分开理解**（表里的「画面」列）：

| key | 中文名 | 关掉后**主线程**不再推进的切片 | 关掉后**画面**是否撤掉 | 备注 |
| --- | --- | --- | --- | --- |
| `sky` | 背景天空球（天图 / 星点 / 星云 / 深空） | `skyLayers` `skyFollow` `skyOrientation` `skyBackdrop` `proceduralSky` `skyProxy` `cruiseSkyUpdate` 等 | ❌ 不撤（只停更新） | 要撤画面用 `sky cloud off` 等既有指令 |
| `bodies` | 天体模型（恒星 / 行星 / 致密天体 / 停靠结构） | `renderTiers` `cruiseSkyBodies` `starAnimation` `preloadBodies` `structureDock` 等 | ❌ | |
| `starmap` | 沉浸式星图（全息沙盘） | `starMap` | ❌ | 抵达帧必须更新，降频要排除那一帧 |
| `nav` | 导航系统（导航球 + 轨道环 + 标定物） | `updateNavSphere` `cruiseOrbit*` `approachOrbitRings` | ✅ `nav anchor hide` | 与 `hud` 共享握持键，顺序不可反 |
| `telescope` | 望远镜（装配 + 像面） | `telescope` `telescopeView` `teleSample` `teleImage` `telePointing` `teleGrip` `teleCrosshair` | ❌ | 像面每帧重渲，是第二大单项 |
| `hud` | HUD（四面板 + 光标） | `updateHud` | ✅ `hud hide` | 排在 `updateNavSphere` 之后 |
| `cockpit` | 驾驶台（轮盘 / 推力杆 / 托盘） | `cockpit` | ❌ | 早于 `flight ?: return` |
| `dust` | 星尘拖尾 | `starDustBake` `starDustField` `starDustSwap` `starDustUpload` 等 | ❌ | 静止时≈0；高速 / 靠近行星时上到 0.6 ms |
| `porthole` | 舷窗（分帧建窗 / 判档 / 天球跟眼） | `portholeBuild` `windowCull` `worldContentTier` `portholeFaceSide` `portholeSave` `followEye` | ❌ | 关掉会让窗外几何出错，只用于测量 |
| `egress` | 出舱门 / 圆形出舱盖 | `cabinEgress` | ❌ | |
| `light` | 系统光照（恒星主光） | `cruiseLight` | ❌ | 关掉后场景仍用上一帧的光 |
| `terrain` | 天体世界地形（**含水体**，同一次绘制） | `bandGeom` `bandQuad` `bandContact` `cruiseSurfaceBand` `t2Bind` `t2Raster` `t2Upload` | ❌ | **捆绑**：地形与水体不可拆 |
| `airsky` | 天体世界天空（空气透视 / 散射穹顶） | 无（成本在片元） | ✅ `sky air off` | 只能靠帧间隔差分辨 |
| `cloud` | 天体世界云层（云穹顶 + 云团） | 无（成本在片元） | ✅ `sky cloud off` | 同上 |

### 不可关的归集行（`perf module <key> off` 会被拒绝并说明原因）

| key | 为什么不可关 |
| --- | --- |
| `flight` | **模拟基线**：关掉之后飞船不动、高度不变，其它组件读数全部失真（会出现在报告里，只为把 `systemCruise` 等切片归到"基线"） |
| `browser` | 网页排版 / 合成在 Gecko 子进程，本侧没有每帧代码可关 → 用 `perf children` + 帧间隔 |
| `player` | 解码在平台播放器进程；本侧只在建球时花一次时间 → 同上 |
| `avatar` | 化身由平台身体追踪驱动，收不到开关 → 用 `avatar body off` / `avatar lamp off` 单独取证 |

## 3. 指令

```text
perf modules                    列出全部模块与开/关状态（`PERF-MOD:` 前缀，脚本可抓）
perf module <key> off           只停主线程更新（+ 若有 visualOffCommand 则一并撤画面）
perf module <key> on            恢复
perf module all on              全部打开（`perf reset` 后重新量）
perf                            逐模块汇总（等价 `perf report`）
perf report [raw [条数]]         模块汇总 / 逐切片明细（1..200 条，默认 30）
perf order                      35 段执行顺序 + 每段"为什么必须排这里" + 实测耗时
perf children                   本进程 vs 兄弟进程（Gecko / `:media` / `:gpu`）各占多少核
```

## 4. 做消融时的两条纪律

1. **先钉死场景**：`tier sublight` + `lever 0.5`（速度 0）。否则飞船在逼近，`systemCruise`
   会从 5 ms 涨到 9 ms，所有差值都被趋势污染（2026-12-07 实测踩过）。
2. **噪声先量**：同一机位连测两次基线。本轮噪声 ±1.9 ms，小于它的差值不算结论；
   模块单价以 `perf report raw` 的「均摊/帧」为准（同一帧内实测，不受窗口漂移影响）。

## 5. 开关不撤画面 → GPU 侧要配既有显隐指令

`perf module` 只保证"主线程那一段不再跑"。要看**片元**的代价，必须同时撤画面：

| 想量 | 配这条 |
| --- | --- |
| 天空球层 | `sky cloud off` / 场景已有 A/B 指令 |
| 天体世界云 | `sky cloud off` |
| 大气穹顶 | `sky air off` |
| HUD | `hud hide` |
| 导航标定物 | `nav anchor hide` |
| 地表图层 | `surface world <terrain\|dome\|cloud\|ship\|indicator\|sun> off` |

## 6. 已知缺口

- `perf module` 的开关状态**不落盘**，重启应用回到全开（有意：性能开关不属于产品状态）。
- 地表 Stage（T3）与沉浸播放 Stage 还没有帧统计，`perf` 在那两个 Stage 里没有切片可读，
  只有进程 CPU（`res` 在 T3 里也被调试通道拒绝，见 `debug-isolation` 技能 §4.4）。
