# 代码审查：2026-11-04 这一轮的实现缺陷与设计缺陷

审查对象：2026-11-04 两个会话新增 / 改动的部分 ——
`navsphere/`（导航球 + 锚点模型）、`window/render`（背面玻璃分侧）、
`hud/`（四面板 / 中央球 / 指向光标 / 传送门动画）、
`navigation/StarDustField.kt` + `universe/PortholeSpace.kt`（星尘 3D 体）、
以及 `docs/` 里对应的设计与需求文档。

审查依据：`.cursor/rules/`（`bug-knowledge-base`、`modular-decoupling`、`coding-standards`、
`research-before-decide`、`maintain-index`）+ `docs/knowledge-base\`（KB C20 / C34）。

审查方式：静态阅读 + 把每条结论落到"哪一行代码 / 哪个量纲"。
**未做**真机验证与性能测量，本文不含任何性能结论；标 `模拟器已验证` 的只沿用第一版实测记录。

---

## 0. 结论

| 级别 | 条数 | 说明 |
| --- | --- | --- |
| **A：会看到错画面 / 错状态** | 4 | 星尘朝向不跟姿态、`hud hide` 吞掉锚点模型、动画反向跳变、删窗后陈旧引用 |
| **B：边界 / 命名与数值口径** | 7 | 首帧标定、容差命名语义、虚线占空比、角宽不变式的适用条件、0.2° 死带、拖到 180° 的旋转病态、抖动作用系 |
| **C：文档与代码不一致** | 5 类 | 背面玻璃"两块面"已作废却写遍全套文档、星尘调参表整篇过期、KDoc 引用已删除的符号 |

一句话：**功能主路径是通的，四个 A 级缺陷都在"不常走的分支"上**
（原地转向、拍无 HUD 截图、动画中途反向、删一扇窗），
所以它们能通过上一轮的验收 —— 上一轮的验收手段（截图 + 日志读数）恰好都照不到这些分支。

> **同日晚间已修**：A1–A4（= §1.1–§1.4）与 B3（= §2.3）已修完并加了回归锁，
> 逐条对照见 [§7 修复回填](#7-修复回填2026-11-04同日执行)。其余 B 级项未改代码。

---

## 1. A 级：会看到错画面 / 错状态

### 1.1 星尘实体只在"场心移动"时重摆朝向 → 原地转向后星尘停在旧朝向

- **位置**：[`universe/PortholeSpace.kt:2711`](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) `applyDustField`
  与 [`…:2726`](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) `placeStarDust`
- **调用方**：[`tablet/PortholeEditorHost.kt:4772`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)
  每帧都传进来当前的 `state.attitude`（这没问题）。
- **问题**：

  ```kotlin
  fun applyDustField(frame: Quat, centerStageM: Vec3) {
      val centerChanged = dustCenterM != centerStageM
      dustFrame = frame
      dustCenterM = centerStageM
      skyRigs.forEach { rig ->
          // 朝向每帧都重写没有意义（它是常量），只有场心移动时才需要改位置
          if (centerChanged) placeStarDust(rig)
      }
  }
  ```

  注释把"朝向是常量"当成了前提，但这一轮刚把星尘的参考系从**窗面常量 `P`**
  改成了**船体姿态 `A`** —— `A` 是会变的。于是：

  | 操作 | 场心变吗 | 朝向写进 ECS 吗 | 结果 |
  | --- | --- | --- | --- |
  | 平移（有速度） | 变 | 写 | 正确 |
  | **原地转向（`turn` / 抓锚点转 / 姿态变化但位置不动）** | **不变** | **不写** | **尘埃仍按旧姿态排列** |

  表现：转 90° 后拖尾的流动方向与新船头不再共线 —— 星尘像"一坨钉在世界里的雾"，
  玩家看到的是"星空转了、尘埃没转"。这正是这一轮要修掉的那类"参考系错误"。
- **为什么没被验收抓到**：验收读数是 `STAR-DUST 方向:` 的两个向量（船头 = `A·(−Z)`、
  拖尾 = `A·(−v̂)`），**两个都由 `A` 推出**，所以 `船头·拖尾` 在模型层永远 = −1.00，
  与 ECS 里那个实体到底转没转无关（见 §4.1）。这是"读数与被测量对象同源"的典型假阳性。
- **建议修复**：不要按 `centerChanged` 门控。两种都行：
  1. 同时比较 frame（`dustFrame != frame`）→ 任一变化就 `placeStarDust`；
  2. 干脆每帧都写（两扇窗 × 一次 `setQuaternion` + `setPosition`，代价可忽略），
     并在注释里写清"朝向不是常量"。
- **回归锁**：纯函数无法表达（要 ECS）。判据改成**读回实体变换**：
  `nav anchor rot 90` 后打印 `reticle`/`dust` 实体的 `rotation`，
  必须与 `attitude` 一致；或给 `PortholeSpace` 加一个 `dustRotationReadout()` 调试读数。
  **只读模型层的两个向量不算证据。**

### 1.2 `hud hide` 会连锚点模型一起隐藏（与本行注释、设计文档都冲突）

- **位置**：[`navsphere/adapter/NavSphereRig.kt:104`](../../app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereRig.kt)

  ```kotlin
  anchorGate.apply(anchor, state.linesVisible && state.anchorVisible)
  ```

  而 `linesVisible` 来自 [`tablet/PortholeEditorHost.kt:3199`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)：
  `linesVisible = !hudPanelHidden`，`hudPanelHidden` 就是 `hud hide`。
- **冲突三方**：
  1. 同一段代码的注释：「标定物是房间里的实体，不受它影响」；
  2. [`design/nav-sphere.md`](../design/nav-sphere.md) §10 的降级表：「`hud hide` → 球面线条一起隐藏；
     **标定物不隐藏**（它是房间里的实体）」；
  3. `hud hide` 的用途是"拍一张干净的场景图"—— 把飞船模型一起拍掉，正好拍不成。
- **建议修复**：`anchorGate.apply(anchor, state.anchorVisible)`（与 `linesVisible` 解耦）。
- **回归锁**：`NavSphereRenderState` 已经是纯数据，可以在 JVM 里断言
  "`linesVisible=false, anchorVisible=true` ⇒ anchor 的可见性为 true"，
  前提是把这条门控抽成纯函数（现在它埋在 SDK 调用里）。

### 1.3 传送门动画中途反向 → 面板位置跳变

- **位置**：[`hud/HudDeckPortal.kt:77-92`](../../app/src/main/java/com/spacetraveler/hud/HudDeckPortal.kt)（`expand` / `collapse`）
  与 [`…:121-131`](../../app/src/main/java/com/spacetraveler/hud/HudDeckPortal.kt)（`revealFraction`）
- **问题**：`revealFraction` 是"阶段起点 + 当前时刻"的**绝对**函数，而 `expand()` / `collapse()`
  只重置 `phaseStartSeconds`，不保存"反向那一刻已经露出多少"：

  | 场景 | 反向瞬间的露出 | 下一帧的露出 | 观感 |
  | --- | --- | --- | --- |
  | `COLLAPSING`（露 0.6）→ `expand()` | 0.6 | **0**（前 0.07 s 强制 0） | 面板瞬间缩回竖线，再从零滑出 |
  | `EXPANDING`（露 0.6）→ `collapse()` | 0.6 | **1**（`1 − smoothStep(0)`） | 面板瞬间撑满，再滑进去 |

  触发条件很现实：自动收起要 3 s 无注视才开始，玩家在这 0.36 s 里看回来、
  或 `hud open` / `hud close` 连着发，就会看到这一跳。
- **建议修复**：`collapse()` 时记下 `startReveal = revealFraction(now)`，
  之后 `1 − (1 − startReveal)·smoothStep(t/collapseSeconds)`；`expand()` 对称处理，
  并把"竖线先亮"这段从"从 0 开始"改成"保持 startReveal 不动"。
- **回归锁**：`HudDeckPortal` 只有时间戳入参，**可以直接 JVM 单测**：
  `advance` 到中途 → 反向 → 断言 `revealFraction` 连续（相邻两帧差 < 0.05）。

### 1.4 删掉一扇舷窗后，`PortholeSpace` 与 `NavSpherePortalLayer` 仍握着死引用

- **触发**：编辑器里删掉一扇窗（`PortholeScene.pruneVisuals` → `removeUniverseWorld`，
  见 [`window/render/PortholeScene.kt:262-274`](../../app/src/main/java/com/spacetraveler/window/render/PortholeScene.kt)），
  或换墙重建窗。
- **没有被通知的三处**：
  1. [`universe/PortholeSpace.kt`](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt) 的
     `skyRigs` / `universeWorlds` / `dustEntities` **没有"移除一个世界"的入口**，只有整场
     `clear()`；删窗后这三张表继续持有已 `removeEntity` 的 rig / 实体。
     后果：`applyDustField` / `updateStarDust` / `applySkyOrientation` / `maintainSkyLayers`
     每帧仍在给死实体写变换（`runCatching` 吞掉异常，日志上很可能一片安静），
     星尘网格 `replaceWithMeshModel` 也照旧算进去了。
  2. [`navsphere/adapter/NavSpherePortalLayer.kt:192`](../../app/src/main/java/com/spacetraveler/navsphere/adapter/NavSpherePortalLayer.kt)
     有 `fun detach(world: Entity)`，**全项目没有调用点**（`mirrors` 只增不减）。
     后果：`worldCount()`（`nav status` 与建层日志都读它）多报；
     `render()` 每帧遍历死世界；`debugReadout()` 取 `firstOrNull()`，
     删掉的是第一扇窗时读数会指向一个已消失的世界。
  3. 上面两处都没有"世界没了"的事件 —— `UniverseWorldDecorator` 只有 `decorate`，没有 `undecorate`。
- **为什么属于设计缺陷而不只是小 bug**：这是 `modular-decoupling` 里"扩展点要显式"的反例 ——
  注册路径存在、注销路径缺失，于是所有订阅方都只能等整场销毁。
- **建议修复**（符合规则的最小改法）：
  - 给 `UniverseWorldDecorator` 加 `fun undecorate(world: Entity) {}`（默认空实现，不破坏既有实现）；
  - `PortholeScene.removeUniverseWorld` 在 `removeEntity` 之前调 `decorator.undecorate(world)`；
  - `PortholeSpace` 增加 `removeUniverseWorld(world)`：从 `skyRigs` / `universeWorlds` / `dustEntities` 移除；
  - `NavSpherePortalLayer.undecorate` = 现有的 `detach`。
- **回归锁**：`nav status` 的"窗外侧=N 扇窗"在删窗后必须减 1（人眼/日志判据，可在模拟器跑）。

---

## 2. B 级：边界条件与"命名 / 数值口径"

### 2.1 首帧自标定：第一次判侧时眼位若在窗后，房间侧会永久反相

- [`window/render/PortholeScene.kt:184`](../../app/src/main/java/com/spacetraveler/window/render/PortholeScene.kt)：
  `roomSideSigns.getOrPut(id) { roomSideSignOf(signedM) }` —— 只标定一次，之后不再校正。
- 论证成立的前提是注释里那句"舷窗只能从房间里贴到墙上"。但窗的**首次判侧**发生在
  "注册表同步 → 视口就绪 → 第一次 `advanceFlight`"，这时玩家可能正俯身把窗贴到地板上
  （眼位在窗面下方，即背面）。一旦标反，整套分侧逻辑反着走，且不会自愈。
- **建议**：标定再加一道"量级"闸门 —— `|signedM| ≥ 0.05 m` 才接受标定（贴在平面上时符号无意义）；
  或者提供 `porthole side recalibrate` 调试指令，让真机验收时能纠回来。

### 2.2 命中容差：常量语义被写成"容差"，实际是"从中心量的最大夹角"

| 项 | 目标角半径 | 常量 | 常量实际语义 | 超出边缘多少 | 命中区 / 可见面积 |
| --- | --- | --- | --- | --- | --- |
| 收起图标 | 1.5°（直径 3.0°） | `ICON_GAZE_TOLERANCE_DEGREES = 3.0f`（[`hud/HudPanelSpec.kt:187`](../../app/src/main/java/com/spacetraveler/hud/HudPanelSpec.kt)） | 从中心量的最大夹角 | +1.5° | ×4 |
| 中央球 | 1.1°（直径 2.2°） | `HUB_HIT_TOLERANCE_DEGREES = 3.2f`（[`hud/HudDeckSpec.kt:138`](../../app/src/main/java/com/spacetraveler/hud/HudDeckSpec.kt)） | 从中心量的最大夹角 | +2.1° | ×8.5 |

- **数值本身自洽、也有理由**（注释写明头动注视落点误差 1–2°，无法用 3.65 cm 的球精确求交），
  所以这在实现上不算错；两点都**有意放大**。
- 真正的问题是**命名与文档口径**：字段叫 `…TOLERANCE`（容差，暗示"超出边缘的余量"），
  注释写"3° 图标 + 1.5° 容差"，而常量值 3.0 是**最大夹角不是余量** ——
  按注释字面把 3.0 当余量去改，会把命中区翻倍成 4.5°。这类"同名不同义"正是
  `coding-standards` 要拦的。
- 建议：改名成 `…MAX_ANGLE_DEGREES`（或加 `_HALF_` 前缀说明是半角），
  注释统一成"从中心量起"，并写明"命中区 = 可见面积的 N 倍，这是有意为之"。
- 是否要收窄**不是**实现细节：模拟器里落点误差确实 1–2°，放宽有理由；
  但"指针没指着球却抓到了"是另一方向的体验问题。按 `research-before-decide`，
  本文只标出来，不替代拍板。

### 2.3 导航球上的逃逸圈虚线只画了应有长度的一半

- [`navsphere/NavSphereGeometry.kt:97`](../../app/src/main/java/com/spacetraveler/navsphere/NavSphereGeometry.kt)：
  `for (k in 0 until EscapeConeGuide.DASH_SEGMENTS - 1)`。
- `DASH_SEGMENTS = 2` / `GAP_SEGMENTS = 2`（[`surface/EscapeConeGuide.kt:29`](../../app/src/main/java/com/spacetraveler/surface/EscapeConeGuide.kt)），
  所以每个周期（4 段）只产出 **1** 条细带 → 实:空 = 1:3；而天球上那条用的是
  "`i % 4 < 2` 出点"，即 2:2。两者在同一屏幕里同时可见（房间侧导航球 + 窗内天球），
  节奏不一样。
- 注释给的防护理由不成立：`k + 1 ≤ DASH_SEGMENTS < period`，永远不会跨出周期表尾，
  这个 `- 1` 纯粹是把一段吃掉。
- `ringRibbonCount()`（[:107](../../app/src/main/java/com/spacetraveler/navsphere/NavSphereGeometry.kt)）
  用同一个 `- 1` 算期望值，所以"数量等于期望"的断言**永远为真**，锁不住这个错。
- 修复是一行：`0 until DASH_SEGMENTS` + `ringRibbonCount` 同步改成 `* DASH_SEGMENTS`。

### 2.4 "角宽不变式"只对"眼睛在球心"成立；半径下限还会让球面穿过头部

- [`navsphere/NavSphereSpec.kt:129`](../../app/src/main/java/com/spacetraveler/navsphere/NavSphereSpec.kt)
  的推导明确取 `d = 1`（单位球=眼睛在球心），而实机的眼睛离球心
  `|anchor − eye| = √(0.8² + 0.28²) ≈ 0.85 m`（默认摆位，见 `defaultNavAnchorPosition`）。
- 于是同一条 0.15° 的线：

  | 半径 R | 近侧景物距眼 | 实际张角 | 远侧景物距眼 | 实际张角 |
  | --- | --- | --- | --- | --- |
  | 5.0 m（默认） | 4.15 m | 0.181° | 5.85 m | 0.128° |
  | 1.0 m | 0.15 m | **≈ 5°** | 1.85 m | 0.081° |
  | **0.85 m** | **≈ 0** | **发散** | 1.70 m | 0.075° |

- 半径范围是 **0.5–6.0 m**，所以玩家可以把球拖到"球面穿过自己脑袋"的档位；
  0.5 m 时整颗球在眼前 0.15–1.35 m 处，所有线条都比标称粗 2–5 倍、准星中空从 1.2° 变成几度。
- 这不一定是 bug（可能是有意的"小型全息球"），但**文档把"角宽不变式"写成了无条件成立**，
  而它只在"眼睛与球心重合"时成立。建议在 `nav-sphere.md` §3 与词汇表 §4 补一句适用条件，
  并把"半径下限"的取舍写清（要么把下限提到 1.0 m 以上，要么承认这是观察外部的小球）。

### 2.5 收起态存在 0.2° 的死带（影响很小，但属于实现瑕疵）

- [`tablet/PortholeEditorHost.kt:3793`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 先判图标（3.0°），
  失败后再 `hudDeckPick`（球 3.2°）但只接受 `Panel` 结果
  （[`hud/HudDeckInput.kt:99`](../../app/src/main/java/com/spacetraveler/hud/HudDeckInput.kt)）：
  夹角落在 `3.0° < θ ≤ 3.2°` 时，图标不中、球中但被丢弃 → 返回 `null`，停留不计时、光标不吸附。
- 这圈在图标画出的边缘之外 0.1°，玩家几乎点不到，所以只记为瑕疵。修法：
  收起态不该复用"展开态的球判定"，或把图标容差调到 ≥ 球容差。

### 2.6 抓握拖动在"射线扫过 180°"附近姿态会突然翻

- [`navsphere/NavAnchorPose.kt`](../../app/src/main/java/com/spacetraveler/navsphere/NavAnchorPose.kt) 的
  `draggedPose` 用 `aligning(grabbedDirection, unitDirection)` 求最小旋转。
- 最小旋转只约束"机头指向"，**绕机头轴的滚转是任意的**；当 `unitDirection ≈ −grabbedDirection`
  （手扫到相反方向）时，旋转轴退化，解不唯一 → 姿态可能在一帧内大幅自转。
- 影响：真机上"把手甩到背后"这种动作会看到模型抽一下。属于低频边界，建议要么加限幅，
  要么在数学注释里写明"接近反向时滚转不可控，属已知边界"。

### 2.7 换挡抖动的作用系与文档直觉不一致（数值影响极小）

- 代码/文档写的是 `R = cabinFrame · A⁻¹ · S`，`S` 右乘在 `A⁻¹` 后面 ⇒ `S` 作用在**天球系**；
  而"船体结构在震"的直觉是**船体系**（`cabinFrame · A⁻¹ · S · A` 或等价写法）。
- 抖动幅度只有几度，两种写法的观感差 ≤ 0.1°，所以不列为缺陷；
  但注释说"抖动表达船体在震"，实现却是"在天空里晃"，值得在文档里写清作用系，免得下次有人照着改。

---

## 3. 文档与代码不一致（本次审查已修正的部分）

| # | 文档 | 原文 | 代码实际 | 已改成 |
| --- | --- | --- | --- | --- |
| 1 | [`design/cockpit-systems.md`](../design/cockpit-systems.md) §2.7 | 按侧切换**两块面**：隐藏窗面 + 独立玻璃片、懒建、外移 1 mm、opacity 0.10 | **单面换呈现**：`PortalComponent.enable=false` + 同一块窗面材质换成玻璃（opacity 0.12），不隐藏、不建第二块 | 按代码重写 §2.7 全表；加"单面换材质"行 |
| 2 | [`glossary.md`](../glossary.md) §6 背面玻璃 | 「透明玻璃片（懒建）」 | 同上 | 改成"同一块窗面换材质"，并把"背面玻璃片"登记为旧称 |
| 3 | [`bugs/BUG-0024`](../bugs/BUG-0024-porthole-backside-black.md) §4 | 修复指向 `applyFaceVisibility` / `createBackGlass`（**这两个函数不存在**）；不变式写"恰好有一块面可见" | 函数是 `applyFacePresentation` / `setPortalEnabled`；窗面**始终可见** | 重写修复表与不变式；日志判据改成 `视线侧=背面（窗面=透明玻璃）` |
| 4 | [`changes/2026-11-04-porthole-backside-glass.md`](../changes/2026-11-04-porthole-backside-glass.md) | 全篇只有第一版（两块面），并把 `背面玻璃已建立（2 三角形）` 当已验收证据 | 同日二次修正已换成单面；该日志**现在不会再出现** | 加 §2.5「同日第二次修正」，原 §2.1/§2.2 标注作废；验证表如实写"第二次修正后未重跑" |
| 5 | [`design/star-dust-tuning.md`](../design/star-dust-tuning.md) | `PARTICLE_COUNT=160`、`3.2×1.6` 半尺寸、`NEAR/FAR_DEPTH 0.8/3.8`、停留时间按 3.0 m 算 | `1400`、`5.0×3.2×5.0`、按眼睛距离 fade、停留时间按 10 m 算 | 整篇重写（含"改体积必须同比改粒子数"这条纪律） |

顺带修掉的代码注释（只改注释，无行为变化）：

- `PortholeScene` / `DebugCommand` / `PortholeVisual` 里"懒建玻璃 + 窗面让位"的旧描述；
- `StarDustField` 类头引用了**已删除**的 `shipFrame`（改成 `FlightState.attitude`）；
- `navigation-hud.md` 的 `光点` → `指向光标`、`干扰圈` → `逃逸圈`、`§5.6 传送门` → `传送门动画`；
- `flight-controls.md` 的 `P` → `cabinFrame`（保留一行"旧记作 `P`"）、`R = A⁻¹ · S` → `R = cabinFrame · A⁻¹ · S`；
- `nav-sphere.md` 标题「导航球面与飞船标定物」→「导航球与锚点模型」、锚点模型长度 21 cm → **19 cm**（代码 −0.105…+0.086）。

---

## 4. 验证口径问题（比代码缺陷更值得先改）

### 4.1 `船头·拖尾 = −1.00` 是恒等式，不是证据

- 两个向量都由 `A` 推出（[`tablet/PortholeEditorHost.kt:4780-4785`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)），
  所以只要模型层代码没错，这个点积**在任何姿态下恒为 −1**，包括"渲染层根本没转"的情况。
- 上一轮把它写成「转向 90° 前后仍为 −1.00 ⇒ 渲染层跟着转了」，
  这是把"同源的两个量互相印证"当成了跨层验证 —— §1.1 的缺陷正好藏在这里。
- 已在 `flight-controls.md` §8、`requirements/index.md`、`star-dust-tuning.md` §5
  把这条读数标注为"只证明模型符号约定"，并写明真正的判据要读回实体变换。

### 4.2 "模拟器已验证"的覆盖面被高估

- 背面玻璃的**执行层**验证（`porthole force back`）是在**第一版**（两块面）上做的，
  同日二次修正后没有重跑；现在的实现只验证了判定层（`PortholeFaceSideTest`，纯函数）。
- `docs/requirements/index.md` 与 BUG-0024 已按这个口径改写；
  **建议**下一步跑一次 `porthole force back` + `porthole side`，把两行新日志补进 BUG-0024 §5。

### 4.3 索引已校验

本轮不改函数 / 类集合（只改注释与文档），`python tools/index/build_index.py --check` 退出码 0；
`files.md` / `modules.md` 里过期的"背面玻璃片（懒建）"描述已按现行实现改写。

---

## 5. 建议的处理顺序（**已按此顺序执行**，回填见 §7）

| 顺序 | 项 | 理由 |
| --- | --- | --- |
| 1 | §1.2 `hud hide` 吞锚点模型 | 一行，且会让"截图取证"这个最常用的手段失真 |
| 2 | §1.1 星尘朝向 | 一行门控 + 一条调试读数；不修则"原地转向"这条主交互是错的 |
| 3 | §1.4 删窗清理 | 改接口（`undecorate` 默认实现），符合解耦规则；不修会随窗数增长累积 |
| 4 | §1.3 动画反向 | 纯函数，可 JVM 锁；不修则自动收起会被看到跳变 |
| 5 | §2.3 虚线占空比 | 一行 + 修一个"永远为真"的断言 |
| 6 | §2.2 容差 / §2.4 半径下限 | **需要拍板**，不是实现问题 |

每条修复都应在 `docs/bugs/` 建档（现象 / 根因 / 不变式 / 复测清单），
并在本文件的对应小节回填"已修 / 复测结论"。

---

## 6. 本次没做的（明确边界）

- **没有跑构建与单测**：本轮只改文档与注释，未触发源码语义变化；
  但 §1.1–§1.4 的任何修复都必须重跑 `.\gradlew.bat :app:testDebugUnitTest`。
- **没有真机验证**：§2.4 的"球面穿过头部"、§2.6 的"扫过 180° 抽一下"都只能真机看，
  本文的结论停在**几何推导**这一档。
- **没有审查** 11-04 之前的模块（`room/`、`warp/`、`surface/`、`astronomy/`）；
  它们的既有问题在 `code-review-2026-10-31.md` 与 `code-review-2026-11-02-official-runtime.md` 里。

---

## 7. 修复回填（2026-11-04，同日执行）

§1.1–§1.4 与 §2.3 已按 §5 的顺序修完；B 级其余四条（§2.1 / §2.2 / §2.4 / §2.5 / §2.6 / §2.7）
留待拍板或后续会话，**未改代码**。

| 项 | 缺陷记录 | 关键改动 | 回归锁 | 验证档位 |
| --- | --- | --- | --- | --- |
| §1.1 星尘朝向 | [BUG-0026](../bugs/BUG-0026-star-dust-orientation-frozen-on-turn.md) | `PortholeSpace.applyDustField` 删掉"场心未变就跳过"的早退，每帧写姿态 | 无 JVM 锁（需 ECS 变换） | `未验证`（等模拟器人眼） |
| §1.2 `hud hide` 吞锚点 | [BUG-0025](../bugs/BUG-0025-nav-anchor-hidden-by-hud-hide.md) | 门控抽成纯函数 `navSphereLayerVisibility`；房间侧 / 窗外侧同时改 | `NavSphereLayerVisibilityTest`（4 例） | `未验证`（逻辑层，等真机） |
| §1.3 动画反向跳变 | [BUG-0028](../bugs/BUG-0028-hud-portal-reverse-jump.md) | `HudDeckPortal` 记 `startReveal` / `startLineBrightness`，反向从当前值继续 | `HudDeckPortalTest`（13 例，含 3 例新增） | `未验证`（数学层，等真机） |
| §1.4 删窗陈旧引用 | [BUG-0027](../bugs/BUG-0027-porthole-world-deletion-leak.md) | `RealPortholeUniverse.removeWorld` + `PortholeSpace.removeUniverseWorld` + `UniverseWorldDecorator.undecorate` + `navPortalDecorator` 两向装饰器 | 无 JVM 锁（需 ECS 生命周期） | `未验证`（等模拟器） |
| §2.3 虚线占空比 | [BUG-0029](../bugs/BUG-0029-escape-ring-dash-half.md) | 循环上界 `0 until DASH_SEGMENTS`；`ringRibbonCount` 同步 | `NavSphereGeometryTest.逃逸圈每个虚实周期画满开段数` | `未验证`（几何层，等模拟器人眼） |

**构建与单测**：`.\gradlew.bat :app:testDebugUnitTest` 全绿 —— **124 套件 / 1226 例 / 0 失败**。
**未完成的验证**：五条都需要一次模拟器（或真机）人眼 / 日志复测，判据写在各记录 §6，
结论未回填前一律按 `未验证` 记。

**顺带修正的口径**（响应负责人 2026-11-04 追补）：

| 位置 | 原写法 | 现写法 |
| --- | --- | --- |
| [`glossary.md`](../glossary.md) §1 / §3 / §15 / §16.2 | "是房间外那艘飞船在本舱里的唯一代表" / "前者是飞船本体代表" | **位姿刚性绑定飞船本体**；并新增一行"锚点模型 ↔ 飞船本体"专条：它**不是**本体，只是位姿的替身 |
| [`design/nav-sphere.md`](../design/nav-sphere.md) §2 / §6 | "它的位置和姿态就是飞船的位置和姿态" | 位姿刚性绑定；补"别把模型读成飞船本体"的告示（位置重标定不写回 `FlightSession`） |
| `navsphere/NavSphereRenderState.kt` / `adapter/NavSphereRig.kt` 注释 | "（飞船本体）" | "位姿刚性绑定飞船本体，但它不是本体本身" |
| [`requirements/notes-2026-11-04.md`](../requirements/notes-2026-11-04.md) §第二轮 | 原话引文未加注 | 引文保留（历史原文），下方加"口径更正"引用块 |
