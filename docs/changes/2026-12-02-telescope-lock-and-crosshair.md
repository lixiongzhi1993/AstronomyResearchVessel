# 修改报告：望远镜十字准星锁定（S6）与调试后门补全

- 日期：2026-12-02
- 触发：自主开发（施工图 §5.8 / §7 S6 的判据未落地）
- 影响面：需求（锁定入口与准星锥口径）· 设计（结构检索从两级改单级）· 代码（`telescope/`、`flight/`、`warp/`、`debug/command/`、`tablet/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 功能补齐 | 望远镜只能看，不能锁（S6 未实现） | 准星锁定：本系星体优先 → 上层结构兜底 → `addWarpTargets` → `lockTarget` | 施工图 §5.8、§7 S6 |
| 2 | 设计定稿 | 准星锥未定 | 准星锥 = `F/2`，夹在 **0.02°**（下限）与 **8°**（`WarpTargeting` 瞄准锥）之间 | 本文 §2.2 |
| 3 | 设计修正 | 直接复用 `WarpTargeting.acquire`（**带 60° 兜底**） | 新增 `acquireWithin`（**单级锥，不兜底**），望远镜只走它 | 实测：3° 档锁到 **59.05°** 外的目标 |
| 4 | 交互补齐 | 无锁定入口 | 产品路径：眼位进目镜 0.35 m 内**扣一次扳机** = 锁定准星下目标（并消费该次点击，不再同时点 HUD） | 原则 3；扳机已在 `hudControllerRay` |
| 5 | 调试通道 | 只能 `grab`（抓得住），验不到"屏幕跟手" | 新增 `telescope move` / `telescope reset` / `telescope lock` / `telescope aim body <下标>` | 模拟器无握持事件（KB C37） |
| 6 | 可读性 | 望远镜指令不在 `help` 正文 | `help` 补 9 行望远镜指令（含 `move` / `reset` / `lock` / `aim body`） | 现场"没反应"分不清解析还是执行 |

## 2. 每条变更的展开

### 2.1 准星锁定：锁到的必须是同一个 `WarpTarget.id`

- **原来的设计**：施工图 §5.8 写清了链路（`θ` → 角距最小 → `WarpAim` → `addWarpTargets` → `lockTarget` → 星图高亮同一个 id），但代码里一行都没有；`TelescopeAssemblyRig` 只把画面算出来。
- **新的设计**：新增纯函数 `telescope/TelescopeLock.kt`。
  - 入参：`axis`（**天球坐标**方向，= 逻辑视向 θ 经 `skyRotation⁻¹` 之后的那个方向，与 `SkyBody.direction` 同一套）、`fieldDegrees`、`bodies`、`systemBodies`、`TelescopeStructuralFinder`。
  - ① 窗外本系星体：只按 `SkyBody.bodyId` 与 `systemBodies` 的 `id` 配对（**不按索引对齐**，卫星错一格就会"指着月亮锁到木星"），锥内取角距最小。
  - ② 上层结构：交给注入的 `TelescopeStructuralFinder`，由组合根接到 `FlightSession.acquireStructuralTarget`（目标表唯一由驾驶会话持有，望远镜只读）。
  - 返回 `TelescopeLockResult(target, angularDistanceDegrees, viaSystemBody)`，`target` 直接喂 `lockTarget`。
- **为什么先星体**：望远镜架在舷窗边，玩家看的是"这颗天体"；先结构会出现"准星对着土星、锁到了 30 光年外的恒星系"。
- **影响**：`TelescopeAssemblyRig.skyAxisDirection()`（新增，把 θ 算回天球方向）、`FlightSession.acquireStructuralTarget()`（新增，只读转发）、`DebugCommand.TelescopeLockCrosshair`。
- **没覆盖的**：锁定后 HUD / 星图上的**视觉高亮**没有新增代码 —— 星图读的就是 `FlightSession` 的锁定目标，同一个 id 自然高亮；"看起来一样"的那条判据靠 id 相等，不靠画面比对。

### 2.2 准星锥：`F/2` 夹 [0.02°, 8°]

- **原来**：没有口径。
- **新的设计**：`crosshairConeDegrees(F) = clamp(F/2, 0.02°, 8°)`。
  - 上限 8°：复用 `WarpTargeting.ACQUIRE_CONE_HALF_ANGLE_DEGREES`。30° 档若取 `F/2 = 15°`，会锁到远离准星的像面边缘天体。
  - 下限 0.02°（≈1.2′）：0.01° 档下 `F/2 = 0.005°`，比真机抖动还小，几乎永远锁不上；0.02° 是"一件真实仪器的手抖"量级。
  - 非有限 / 非正 `F` 按 0 处理后再夹下限，不产生 `NaN` 锥。
- **为什么不是"整个视场都能锁"**：准星是像面中心一个十字，它覆盖的天区随 `F` 变细 —— 这正是望远镜能精瞄的原因（施工图 §5.8 末段）。

### 2.3 结构检索改单级：不许出现"59° 外的目标"

- **原来的设计**：`FlightSession` 的自动捕获用 `WarpTargeting.acquire`，它是**两级**：8° 瞄准锥 → **60° 兜底锥**。兜底是给"手推杆瞄不准"的玩家兜住的。
- **实测缺陷**：望远镜直接把 3° 档的准星锥传给 `acquire`，结果拿到 **59.05°** 外的天鹅座 X-1（`telescope lock` 回执原文：`角距 59.05°`）。60° 兜底在望远镜上没有任何合理性 —— 玩家没有在瞄，就不该锁。
- **新的设计**：`WarpTargeting.acquireWithin(heading, location, maxAngleDegrees)` 只跑瞄准锥那一级（同一套层级优先级，`nearestFirst = false`）。望远镜只走它，锥内没有就是没有。
- **影响**：`FlightSession.acquireStructuralTarget` 的转发目标改为 `acquireWithin`；`acquire` 本身不动（平板的手动锁定仍需要兜底）。
- **没覆盖的**：层级优先级仍是 `WarpTargeting.priorityOf` 的既有规则，望远镜没有自己的特例。
- **缺陷记录**：这条是自查发现的真实缺陷（3° 档锁到 59.05° 外），已按缺陷知识库纪律建档 —— 见 [BUG-0243](../bugs/BUG-0243-telescope-lock-ignores-crosshair-cone.md)（含不变式与复测清单）。

### 2.4 产品入口：目镜前扣扳机

- **新的设计**：`advanceTelescopeView` 开头统一算一次"是否在目镜前"（眼位到眼杯顶 ≤ 0.35 m）；在目镜前且 `consumeTriggerClick()` 为真，就锁定并打一行日志。
- **为什么放在最前并消费点击**：目镜贴着眼前、HUD 在侧后，物理上不可能同时选中；不消费会出现"锁了一次又顺手点了 HUD"。
- **没覆盖的**：手柄握持键以外没有第二种锁定输入（虚拟操纵杆 / 语音留接口不实现，原则 3）。

### 2.5 调试后门补全

| 指令 | 为什么必须有 |
| --- | --- |
| `telescope move <x> <y> <z>` | 只有 `grab` 时握屏只能验"抓得住"；`move` 才验"屏幕跟手"，且走 `TelescopeScreenGrab.solve` 的真实反解 |
| `telescope reset` | 反复验同一段行程要把起点摆回去（产品路径松手不回位） |
| `telescope aim body <下标>` | 用 `arrivedBodies[i].direction` 经 `skyRotation` 换算，验"准星真的压在那颗天体上" |
| `telescope lock` | 模拟器拿不到扳机（KB C37），锁定链路只能靠指令 |

### 2.6 像面载体的现状：合成求值为产品默认，真捕获留作真机版

- **施工图原口径**（§7 S4，"P0 通过后的改法"）：像面贴图**优先**来自 `SceneCaptureComponent`（真捕获），`TelescopeSkySampler` 只作退路。
- **现在的实现**：只落了 `TelescopeSkySampler` → `TelescopeImageRig`（一块按帧重建的网格），没有 `TelescopeCaptureRig`。
- **为什么可以这样落**（不是"省工作量"）：
  1. 采样器**不是伪造观感**：它读的是舷窗用的同一份星表与天体表、同一个 `skyRotation`，按 `tan θ / tan(F/2)` 投影、按 `M = 30/F` 放大角径、按艾里半径做衍射。算的是"这个锥里真的有什么"（原则 1 的判据落在纯函数上），而不是贴一张假星图盖住缺失。
  2. 这与 [`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) 的两版划分同型：**模拟器版** = CPU 算好的顶点 / 贴图；**真机 GPU 版** = 真捕获。两版共用 `TelescopeImageRig` 的同一份材质接口，切换只在组合根一行。
  3. P0 的实测结论是"捕获**可用**"，不是"捕获**必需**"：捕获刷新被默认 `0.33 s` 钉住（约 3 Hz），在 3000× 档下会看出跳帧；采样器每帧都能重算（实测重建 1.4–11.5 ms）。
- **没覆盖的**：`TelescopeCaptureRig` 一行未写；真捕获那条路的像素预算、3 Hz 观感、以及"捕获不拍透传房间"（P0 ⑤）带来的边界，都还没在真机上量。
- **什么时候必须切过去**：当目镜里需要呈现采样器表达不了的东西（例如舷窗外的云层、行星表面细节、真实遮挡）时。切换点在组合根，不在渲染循环里散落 `if`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/index/files.md` | 补 16 个新文件行（望远镜纯函数 / 装配 / 球冠 / 探针 / 单测），探针按"词"写 |
| `docs/index/modules.md` | `telescope` 模块行从"S1 纯函数"改成 S1–S6 已落地（含 `adapter/`）；第 2 节补「舱内天文望远镜」整条链路 |
| `docs/plans/2026-11-30-telescope-development-plan.md` | §7 S6 加"已落地"标注与判据 |
| `docs/index/symbols.*` | 由 `build_index.py` 重生成 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `TelescopeLockTest`（7 例） | 准星锥上下限 / 锥内取最近 / 锥外不越级 / 无 `bodyId` 不配对 / 方向退化不查表 / 回执带 id，全过 | 已通过 |
| JVM `DebugCommandParserTest`（+3 例） | `move` / `reset` / `lock` / `aim body` 的接受与拒绝分支 | 已通过 |
| JVM 全量 `:app:testDebugUnitTest` | 0 失败 | 已通过 |
| 模拟器 `telescope aim body 0` + `telescope lock` | `已锁定 太阳（STAR）角距 0.02° · 窗外星体 · id=太阳` | 模拟器已验证 |
| 模拟器扫描 7 条方位 | 星体（太阳 1.43° / 天王星 1.87°）与结构（星系群 3.99° / 1.95° / 3.97° / 5.62° / 5.44°）都在 8° 锥内命中 | 模拟器已验证 |
| 模拟器 `telescope field 2` 后锁定 | 锥收窄到 1.5°，不再锁到 59° 外的目标 | 模拟器已验证 |
| 模拟器 `telescope grab` + `move` | 屏心随手动（`(0.29,1.10,0.22)` → `(0.32,1.09,0.18)`），连杆 / 腕角按位移比例变化（5 cm ≈ 9.7°） | 模拟器已验证 |
| 人眼观感（目镜里像面朝向 / 锁定高亮） | 模拟器截图无法目视判读，读数能对上；画面观感 | 未验证 |
| 真机（握持键 / 扳机 / 手部追踪） | 本轮未上真机 | 未验证 |

## 5. 未决问题

1. **锁定后的玩家可见反馈**：目前只有日志与星图高亮（同一个 id）。目镜边缘要不要画一圈"已锁定"标记，取决于后面的 HUD 口径。
2. **准星锥与视场的绑定**是否要跟"当前是否在空放大档"联动（0.1° / 0.01° 档下图像本身已经糊，锥却仍按 `F/2` 收窄）。当前按 `F/2` 处理，认为精瞄能力本来就该随倍率变细。
3. **真机上的扳机归属**：目镜前扣扳机会消费点击；如果玩家把 HUD 的"锁定按钮"做到目镜视野内，两者会冲突 —— 那时要改成"目镜优先，HUD 按钮只在目镜外可点"。
