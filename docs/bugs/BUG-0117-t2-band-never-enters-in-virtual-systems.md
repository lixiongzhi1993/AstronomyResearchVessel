# BUG-0117：生成的行星系里 T2 曲壳带**永不进入**（行星按 `label` 认领，虚拟系里 `label` ≠ `planet.name`）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（自查，为量 BUG-0116 而做贴地摆位时发现） |
| 影响模块 | `tablet`（`PortholeEditorHost.advanceSurfaceShellBand`）、`universe`（`SkyBody`） |
| 回归锁 | `SkyBodyIdentityTest`（`SkyBody.matchesBodyName` 的口径） |
| 相关文档 | [BUG-0116](BUG-0116-terrain-field-replacement-quadruples-t2-raster-cost.md) · `docs/design/landing-and-terrain.md` §5 · `SystemBodyTargets.systemBodyTargetsOf`（同口径的既有实现） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 贴脸看不到地表 / 行星不再变大 | 玩家可见形态 |
| 窗外只有星空 / 没有天体 | 大角径时更明显 |
| `曲壳带窗面` 一行都不打 | 日志判据（最可靠） |
| `ST/cruiseSurfaceBand` 0–1 ms | 进了带才会有几十 ms，所以这是"没进" |
| `SURFACE-BAND: 进入曲壳带` 从不出现 | 同上 |
| `离面 5 m` 但仍 `面=星空` | `porthole side` 读数 |
| `bodyId` / `matchesBodyName` / `planetNameOf` | 代码侧关键词 |

**不成立的行为**：不是贴图没建好（那时 `hasTexture=false`，四边形隐藏，`SURFACE-VIEW` 照样会打）；
也不是 T2 的判据阈值太高 —— 半角 72.5°、89.9° 都远超 27.7° 的门槛。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，2026-11-16 18:11）；JVM 不能复现（要平台场景） |
| 前置 | 处于**生成器产出的行星系**（`system.virtual == true`，例：`debug-planet-ahead-4-0`） |
| 步骤 | 1. 进宇宙场景；2. `planet 60`（或 `planet 89.9`）摆到行星近旁；3. 看 logcat |
| 触发概率 | 必现（虚拟系里 100%；真实太阳系 `virtual=false` 时不触发） |

## 3. 根因

T2 的入带判据要先把"窗外那颗光点"配对到行星表里的某颗行星：

```kotlin
val planetIndex = system.planets.indexOfFirst { it.name == body.label }
```

`SkyBody.label` 是**显示名**，由 `VirtualDesignation.planetNameOf(...)` 生成：
虚拟系里它是 `(虚拟)未知超级地球-IV-J000000+000000-SGBCN-c`；
而 `Planet.name` 是 `"$systemId $letter"`（例 `debug-planet-ahead-4-0 c`）。**两者永不相等。**

配对失败后代码落到"中心天体"分支，用 `system.centerRadiusSolar × SUN_RADIUS_IN_AU` 配
"船 → 主星"的距离算出一个假几何 —— 角径小到永远过不了 27.7° 的门槛，
于是曲壳带一直不进入，窗外退到球面代理。

生产者其实已经写好了身份键 `SkyBody.bodyId`（= `planet.name`，与 `WarpTarget.id` 同规则），
`systemBodyTargetsOf` 就是按它认领的；只有 T2 这一处漏了。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SkyBody.matchesBodyName(name)`：**有 `bodyId` 就只认它**，`bodyId == null` 的老快照才退回比 `label` | `universe/SkyBody.kt` |
| 2 | 行星 / 卫星两处认领改用 `matchesBodyName` | `tablet/PortholeEditorHost.kt` `surfaceBandGeometryOf` |
| 3 | 兜底分支加守卫：`if (!body.kind.isSystemCenter) return null` —— 认领失败的天体**不许**按中心天体算假几何 | 同上 |

**不变式**：`body.bodyId != null` 时，`matchesBodyName` 的结果与 `label` 无关；
认领失败的非系中心天体一律返回 `null`（退回球面代理），绝不返回假几何。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `SkyBodyIdentityTest` 3 例；全量 2,152 例 0 失败 | JVM 已验证 |
| 模拟器（修复前） | `planet 60` / `planet 89.9` 摆到虚拟系行星旁：`SURFACE-VIEW` **一行都不打**，`ST/cruiseSurfaceBand` 0–1 ms，`porthole side` = `面=星空` | 模拟器已验证（缺陷存在） |
| 模拟器（修复后） | 同一串指令：`SURFACE-VIEW: 曲壳带窗面 128x62 覆盖=100.0% 纹素地距=0.1m 窗跨=12.2m`；`ST/t2Raster` 70–83 ms/片 | 模拟器已验证（已修好） |
| 真机 | 未做 | 未验证 |

## 6. 复测清单

1. JVM：`.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.SkyBodyIdentityTest"`。
2. 模拟器：进场景 → `planet 60` → 判据 `adb logcat | rg "SURFACE-BAND: 进入曲壳带"` **有**一行，
   且 `SURFACE-VIEW: 曲壳带窗面` 持续出现。
3. 回归：真实太阳系（`virtual=false`）也要能进带（`arrival` 后贴地）——同一处在修复前后都成立，
   用来确认新口径没把"按 `label` 兜底"那条路堵死。

## 7. 踩坑教训

- **一个实体在系统里有两个名字**（显示名 / 身份名）时，任何"按名字配对"的地方都必须问一句
  "哪个是身份键"。`SystemBodyTargets` 已经改用 `bodyId`，但同一次重构没覆盖 T2 判据，
  于是"改了一半"：锁定目标正常、曲壳带全废。
- 这类缺陷**不会**让任何单测变红（两处都各自自洽），也不会崩，只是画面里少了一整层。
  唯一能抓到它的是"日志里该有的那一行没有"。
- **如果只能留一句**：`bodyId` 存在就只认 `bodyId`；认领失败要显式返回 `null`，不要掉进任何兜底。

## 8. 复现历史

| 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- |
| 2026-11-16 | 模拟器 | 虚拟系 + 贴地摆位 | —（首次记录） | — |
