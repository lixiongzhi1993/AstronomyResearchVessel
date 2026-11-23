# BUG-0181：眼睛正前方悬空一块绿色矩形（GPU 行星表面探针被留在产品包里）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 2（2026-11-17 首次漏开并复位；2026-11-23 玩家侧再次看到） |
| 影响模块 | `debug`（`DebugSwitches` / `PlanetSurfaceGpuProbe`）、消费方 `content/UniverseStage`（挂载点） |
| 回归锁 | `DebugScenePlacementSwitchesTest.`GPU 行星表面探针不得进产品包`` |
| 相关文档 | [BUG-0154](BUG-0154-low-altitude-window-shows-sky-only.md)（探针是它的取证工具）、[BUG-0158](BUG-0158-surface-gpu-debug-modes-silent.md)、`docs/design/t3-terrain-implementation-plan.md` §（向后兼容） |

## 1. 现象

> **来源**：负责人 2026-11-23 18:05 的两张截图，画面里红圈标出一块**悬空的绿色矩形**，
> 矩形是一块深绿"地表"、正中一团青蓝色的"海"，与房间和星空都无关 —— 问"这是不是测试脚手架的残余"。

| 关键词 | 说明 |
| --- | --- |
| 悬空的绿色矩形 / 绿色格子 / 深绿一块板 | 玩家侧原话（用户截图） |
| 中间一团蓝 / 青蓝色的圆 | 探针 `near` 预置里那片海 |
| `SURFACE-GPU: 探针在=true 预置=near debug=0.0` | 调试指令 `surface gpu` 的回执，直接点名"探针在" |
| `DEBUG_PLANET_SURFACE_PROBE` | 实际开着的那一个编译期开关 |
| 眼睛正前方 1 m / 0.12 × 0.09 m | 它的几何位置与尺寸（`QUAD_DISTANCE_M = 1.0f`、`near` 预置） |

**可观察的行为**：

- 无论朝哪看、走哪一步，那块矩形**始终贴在眼睛正前方 1 m**（跟着头转），并且**只有右半部分**落在视野里。
- 它是一块**平的四边形**，没有立体感；图案是"天空 + 地平线 + 深绿地形 + 中心一小块海"。

**不成立的行为**：

- 不是房间扫描 / 舷窗 / Portal 的问题：把 `surface gpu off` 发进运行时，同一机位那块矩形立刻消失（见 §5）。
- 不是天体 / 星空层画错了：它**不跟着星空转**，也不出现在任何一扇窗里，是挂在玩家眼睛上的。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`DEBUG_PLANET_SURFACE_PROBE = true` 编译的包），真机同样会出现 |
| 前置 | 用 `DEBUG_PLANET_SURFACE_PROBE = true` 编译并安装，进入 Stage |
| 步骤 | 1. 装包 2. 进入宇宙场景 3. 观察眼睛正前方 |
| 触发概率 | 必现（只要那个开关是 `true`） |

## 3. 根因

**一句话**：`DebugSwitches.DEBUG_PLANET_SURFACE_PROBE` 被留成了 `true`，
`UniverseStage` 于是把 `PlanetSurfaceGpuProbe` 挂到了玩家眼睛正前方。

- 根因路径（`content/UniverseStage.kt`）：

```kotlin
if (DEBUG_PLANET_SURFACE_PROBE) {
    PlanetSurfaceGpuProbe.attach(content, demTextureProvider, albedoTextureProvider)
}
```

- `PlanetSurfaceGpuProbe.attach` 取头姿，把四边形放在 `eyeStage + forward * QUAD_DISTANCE_M`
  （`QUAD_DISTANCE_M = 1.0f`，米），并正对眼睛；默认预置 `near` 是 **0.12 × 0.09 m**、
  跑 `planetSurfaceLite.glsl` 画"200 km 高度、96 m 足迹"的一片地表 —— 深绿陆地 + 中间海盆。
- 这块四边形**不是产品内容**，是"看 GPU 表面这条路径出图对不对"的取证工具：
  开关的类注释里 2026-11-17 就写过一次"验收做完后它一直开着 …… 不要让它进交接时的默认状态"。

**为什么是第 2 次**：2026-11-17 已经复位过一次；2026-11-23 的 DEM 标定（ADR-0024 / BUG-0154）
又把它临时置 `true`，标定结束后只把 `DEBUG_DEM_RAMP` 复位，**漏了这一条**。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `DEBUG_PLANET_SURFACE_PROBE` 改回 `false`，并在注释里记下这次的现象与 BUG 编号 | `debug/DebugSwitches.kt` |
| 2 | 上锁：新增 JVM 测试，开关被置 `true` 时必红 | `app/src/test/java/com/spacetraveler/debug/DebugScenePlacementSwitchesTest.kt` |

**不变式**：

> 产品构建里 `DEBUG_PLANET_SURFACE_PROBE` 必须为 `false`；任何一次"改回 true 去取证"
> 都会让 `DebugScenePlacementSwitchesTest` 变红，从而不能悄悄进包。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `DebugScenePlacementSwitchesTest` | 新增一例，`BUILD SUCCESSFUL`、0 失败 | JVM 已验证 |
| 模拟器 A/B（同机位） | 开 `surface gpu on` vs `off` 逐像素差 **0.71%**，差异严格落在中右一块矩形（8×8 分块平均差 23.9 / 13.4）⇒ 确认这块矩形就是探针 | 模拟器已验证 |
| 重新编译安装（开关已为 `false`） | 冷启动 → 进宇宙场景截图：按探针配色取样的全帧统计 **深绿块 1537 → 0 像素**、**青色海 285 → 0 像素**（同样两段代码量 `probe-on.png` 与 `probe-off-1.png`） | 模拟器已验证 |
| 关掉后是否误伤画面 | 星屏 / 房间 / HUD 与探针开启时**除探针那一块外**无差异（同上 A/B 的 8×8 分块表：其余 62 块全 0.0） | 模拟器已验证 |

**未验证的部分**：真机上同一开关的行为（与模拟器走同一条 Kotlin 路径，不含平台分支，
风险低；真机本轮未装包）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.debug.DebugScenePlacementSwitchesTest"
```

人眼 / 截图判据（无法 JVM 化时）：

1. 装包冷启动，进入宇宙场景。
2. 截图后数探针配色：深绿（`g-r ≥ 20`、`g-b ≥ 15`、`r ≤ 40`）+ 青色海（`b-r ≥ 25`）应为 **0 像素**。
3. 转头 90°：不该有任何"始终贴在眼前、跟着头转"的平面。

## 7. 踩坑教训

1. **取证开关的"复位"要按清单做，不能凭记忆**。同一轮里临时开过的不止一个
   （`DEBUG_PLANET_SURFACE_PROBE` / `DEBUG_DEM_RAMP`），只复位了被写在标定步骤里的那一个。
   做法：改 `true` 的**同一步**就在任务表里记一条"复位 X"。
2. **它的现象很像"产品内容画错了"**（绿色地形 + 海），其实连产品层都不是 ——
   排查顺序应该是"先看眼睛上挂了什么"，再看窗外挂了什么。`surface gpu` 回执能一句话定性。
3. 这类开关"打开与忘记打开"在 diff 上一个样，所以必须有 **JVM 锁**，不能只靠注释提醒。

**如果只能留一句**：**改 `DEBUG_*` 为 `true` 的同时就记一条"复位它"，不要留到收尾靠回忆。**

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-17 | 模拟器 | T2 着色器验收后未复位 | —（首次，当时只有注释提醒） | 现象同：眼前一块"天空 + 地平线 + 地形"的板 |
| 2 | 2026-11-23 | 模拟器（负责人截图） | P2 DEM 标定临时置 `true` 后未复位 | 只有注释、没有测试；复位清单靠回忆 | 本次现象被玩家看到，且这次补了 JVM 锁 |

## 9. 未决 / 边界

- 探针本身**保留**，不改其代码：它是 BUG-0154 / ADR-0024 标定的唯一取证工具，
  仍可用 `surface gpu on|off|preset|debug` 在**重编译为 `true` 的包**里使用。
- 类似的"只影响画面、忘复位就露给玩家"的开关还有 `DEBUG_GALAXY_MODEL_PROBE`
  （眼前 5 m 摆一块星系模型）、`DEBUG_TERRAIN_BUDGET_PROBE` 等；本轮**只锁了被玩家看到的这一个**，
  其余是否也上锁留给下一轮判定（不在本次改动范围）。
