# BUG-0314：沉浸星图的 HUD 面板在真机上完全无法交互

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-17 |
| 状态 | 已接通每帧指向、平台点击和持续捏合。模拟器注入通过，真机眼动与手部追踪待验。 |
| 复现次数 | 1（2026-12-08 真机，用户报告） |
| 影响模块 | `starmap/immersive`（`ImmersiveStarMapHost.localRayOf` / `clickHud`）· `tablet`（`PortholeEditorHost.advanceStarMap` 的节拍门控） |
| 回归锁 | `ImmersiveSceneCacheTest`、`ImmersiveHudDragTest`、`CabinFistKeysTest` 与交互面登记检查 |
| 相关文档 | [`design/immersive-star-map.md`](../design/immersive-star-map.md) §10 / §10.1、[`design/interaction-standard.md`](../design/interaction-standard.md) §2.4、[BUG-0307](BUG-0307-hud4-tap-lands-one-row-low.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「问题2.星图的 hud 屏幕无法交互，需要检查并修复，星图 HUD 上的星图平移小面板
> 改为轮盘，不再受限于"上下左右"4 个独立按钮导致的只能同时单方向移动问题」

| 关键词 | 说明 |
| --- | --- |
| `星图的 hud 屏幕无法交互` / 点了没反应 | 立方体外的三页 HUD（星图设置 / 航线编辑 / 搜索）按钮按不动 |
| `chart click` | 调试通道的点击入口（**能用**，所以不是领域层写路径的问题） |
| `chart ray <方位> <仰角>` | 调试注入的指向射线（**能用**，掩盖了真实链路缺数据的事实） |
| `指向=` / `光标` | `chart status` 里的指向读数 |

**可观察的行为**：

- 真机上把立方体星图放出来，凑到某个竖直面外 ≤ 1.0 m，面板出现（位姿正确、字体清楚）；
- 用眼睛看 / 用手指点 / 捏合，**面板没有任何反应**（不悬停、不点击）；
- 同样的操作在模拟器里用 `chart ray` + `chart click` 一切正常。

**不成立的行为**（用来排除误解）：

- 不是面板没画出来（`chart status` 有 `面板实体=1`，画面可见）；
- 不是领域层写路径坏了（`chart click` 走 `performHudAction` 有效）；
- 不是 `interactionEnabled` 被导航状态关掉（`相位=SHELL`、未导航）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Space Pro 真机（手部追踪模式，无手柄）；2026-12-08 05:08 调试包 |
| 前置 | 沉浸星图已放出（hud-4 布置 / `chart` 模式），玩家站在立方体外某个竖直面前 ≤ 1.0 m |
| 步骤 | 1. 看着 HUD 上的按钮（或伸手去点）<br>2. 捏合 / 握拳<br>3. 观察面板：无悬停高光、无点击回执 |
| 触发概率 | 必现（用户口径"无法交互"） |

## 3. 根因（两处，叠加）

**一句话**：星图 HUD 只有**一条**指向源（手柄射线），而真机上那条源**不存在**；
即使有，指向与命中也被"重投影节拍"门控，不是每帧。

### 3.1 指向源只有手柄（结构性）

```kotlin
// ImmersiveStarMapHost.localRayOf（立方体本地坐标）
private fun localRayOf(eyeStageM: Vector3): ImmersivePickRay? {
    val azimuth = debugRayAzimuthDegrees
    if (azimuth != null) return ImmersivePickRay.fromAzimuthElevation(...)  // 调试注入
    val real = lastRealPointerRay ?: return null                            // 只有手柄
    ...
}
```

- `lastRealPointerRay` 由 `PortholeEditorHost` 每帧传进来，值 = `controllerRayOf()`
  （`hud/adapter/ControllerRaySource` 的右手柄射线）。
- 真机手部追踪模式下平台不给手柄位姿 ⇒ `null` ⇒ **没有指向、没有悬停、没有命中**。
- 同样的三级顺序（手柄 → 眼球 → 头显）在四屏 HUD 上早就有了（`hudPointerCandidate`），
  星图 HUD 从来没接 —— 这是"哪个面先做、哪个面后做"留下的分叉，不是新缺陷。

### 3.2 指向被重投影节拍门控（实现与注释矛盾）

```kotlin
// PortholeEditorHost.advanceStarMap
if (reprojectDue) {
    immersiveChartHost.frame(currentEyePositionM().toVector3(), pointer)  // ← 也负责指向/悬停/命中
}
```

同文件上一行注释写的是「指向点必须每帧跟手」，代码却把 `frame()` 包在 `reprojectDue` 里：

| 状态 | 实际刷新率 |
| --- | --- |
| 稳态 | `AdaptiveFrameHost` 的星图节拍（约 4 Hz） |
| 跃迁途中 | 硬下限 **1 Hz** |
| 抵达帧 | 强制刷一次 |

⇒ 即使把眼球 / 手部源接上，手指移过去后的**前 0–250 ms 里命中判的还是旧位置**，
体感仍然是"点不中"。这属于"实现与它自己的承诺不一致"，不需要任何新设计就能修。

## 4. 修复

**第 1 条（指向 / 重投影节拍拆分）已于 2026-12-08 模拟器开发班次落地**：新增纯缓存类
`starmap/immersive/ImmersiveSceneCache.kt`，`ImmersiveStarMapHost.frame(rebuild = reprojectDue)`
只在节拍到点时重建基场景，**指向层每帧叠加**、不再被 `if (reprojectDue)` 门控；
节拍外复用上一份场景，首帧节拍外不写、`clear()` 后不复用。JVM 锁 `ImmersiveSceneCacheTest`（5 例）。

**第 2 / 3 / 4 条未修**，顺序不变：

| # | 动作 | 关键路径 |
| --- | --- | --- |
| 1 | 把 `frame(...)` 拆成两个入口：`advancePointer(eye, ray)` **每帧**、`refreshReprojection()` 按节拍 | `ImmersiveStarMapHost` + `PortholeEditorHost.advanceStarMap` |
| 2 | HUD 点击改为**平台眼手协同派发**（`detectSpatialTapGesture`，`kind ∈ {GazePinch, DirectPinch, Poke}`）→ `SpatialTapValue.targetEntity` 命中 HUD 实体 → `position` 换算成米后求 `u,v` → `performHudAction`；自算射线只做悬停 / 光标（`interaction-standard.md` §2.4.3） | `ImmersiveStarMapHost` 的点击入口；`localRayOf` 降级为**只喂悬停** |
| 3 | 手势输入源：抓握 / 平移 / 拉伸用**手部关节**（自建，见 `grab-interaction.md` §2.1）或官方 `detectSpatialDrag/Scale/TransformGesture`（像素增量需换算成米）；**同一时刻只准一条**，不许平台与自建同时写 `panM` / `scaleFactor` | `advanceImmersiveChartInput` |
| 4 | 平移面板改轮盘（§10.1.3），写路径仍是 `dragChartBy()` | `ImmersiveHudPanel` 光栅化 + `ImmersiveHudPointer` |

> **2026-12-08 口径修正**：第 2 条上一稿写成"接入 `HAND`，捏合上升沿 = 点击"。
> 按官方资料，**眼手协同就是"注视 + 捏合"**，点击事件应由平台的 `detectSpatialTapGesture`
> 派发（它自带眼追射线与 `targetEntity`），我们不该自己拿 `EyeRaySource` 去判"点了哪个"。
> 依据：[KB 06 §1 / §3 / §4.4](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md)、
> 官方 `spatial-design_input-and-interaction_motion-based-interaction.md`。

**不变式**：

> 星图 HUD 的**指向 / 悬停 / 光标**必须在**每一帧**用本帧的源重算；只有**重投影（点云 / 雾 /
> 贴片）**允许按节拍刷新。任何把"指向"放进节拍门控的写法都是缺陷。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 | 面板出现、按不动（无悬停、无点击回执） | 真机已验证（失败） |
| 模拟器 | `chart ray` + `chart click` 全通（但走的是调试注入，**不能**证明真实链路可用） | 模拟器已验证（仅调试通道） |
| `ImmersiveSceneCacheTest`（5 例） | 重投影按节拍 / 指向每帧 / 节拍外复用 / 首帧不写 / 清空不复用 | 模拟器已验证（JVM） |

**注意**：模拟器上"能用"是**假绿灯** —— 调试注入绕过了"哪条源在生效"这个真机上唯一会失败的地方。
以后这类"只在真实输入链路上失败"的功能，验收必须明确写出"是否使用了调试注入"。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*ImmersiveHud*" --tests "*ImmersiveChart*"
```

人工 / 日志判据：

- 真机：站在面板外 0.6 m，手指从面板左侧移到右侧，`chart status` 的指向读数**逐帧**变化
  （两次读数间隔 = 1 帧，不是 250 ms）；
- 真机：捏合一次 ⇒ 出现与 `chart click` 同一条动作回执；
- 模拟器：`chart ray` 仍可用（调试通道不许因为接源开关而断掉）。

## 7. 踩坑教训

1. **"模拟器能点"不等于"真机能点"**：调试注入把"源是否存在"这一段整个绕掉了。
   新增 HUD 时必须同时列出"真实源"与"调试注入"两条，验收只认前者。
2. **注释承诺的刷新率要能被代码证明**：本例注释写"每帧"，代码写"按节拍"，
   两者不一致时**以代码为准**，而不同步的注释会让下一个人以为已经修好。
3. 同一种能力在多个面上实现时（四屏 HUD / 星图 HUD / 沉浸播放条），
   后做的那个最容易漏掉"源"这一段；`interaction-standard.md` 的准入闸就是为了拦这个。

**如果只能留一句**：星图 HUD 不是"面板坏了"，是**它从来没有过一条真机上存在的指向源**。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 05:5x | 真机 | 看着 / 点着星图 HUD 面板按钮 | 模拟器验收全程用 `chart ray` 注入，把"真实源缺失"整段绕过；准入闸里星图 HUD 未登记 `InteractiveSurfaceCatalog` 条目 | 首次在真机上验星图 HUD 交互 |

## 9. 未决 / 边界

- 轮盘和缩放条在按下时锁定控件与手，越界不换控件。
- 星图 HUD 的三页里，`航线编辑` 的「删除航点」有可用性判定（`canDeleteSelectedStop`）；
  接上手势源后，应在不可用时给出**视觉上的禁用态**，而不是点了没反应（与本 bug 同一种体感）。

## 10. 2026-12-17 修复与复验

外侧三页面板以 `chart.hud` 注册到 `SpatialInputHub`，可见时安装碰撞体。注视用于指向，
平台点击的空间落点决定按钮、键盘和行。平移与缩放取持续捏合位移或按住扳机的射线。
拖动时不再触发图内选取或隔空抓窗。详见[设计 §10.1](../design/immersive-star-map.md)。

模拟器用 `spatial tap` 切换设置、搜索、航线页并命中键盘，隐藏面板后同一落点未命中。
用头向和 `cabin hand` 向右上拖动，释放后轮盘回到 (0, 0)，两次读取星图偏移均为
(0.23, 0.12, −0.07) m。以上验证覆盖落点路由、手势判定与状态写入，真实眼动精度与平台事件仍待真机复验。
