# 代码审查：导航 / 表现 / 交互的缺陷与设计冲突（2026-11-13）

审查对象：主工程 `app/` 的**运行时行为**，重点三块 —— 行星系巡航与导航、
舷窗外天体的分带与相位表现、HUD 与手柄输入的交互。

审查依据：`.cursor/rules/`（`bug-knowledge-base`、`modular-decoupling`、`coding-standards`、
`research-before-decide`）+ `docs/knowledge-base/`（KB C30 / C50）。

审查方式：**逐条读代码到行**。本文每一条都标了文件与行号，并在「核对」列写明是
「已对代码核对」还是「待核对」。**未做**真机验证，**未做**性能测量，
所以本文不含任何性能结论，也没有任何 `真机已验证` 的档位。

---

## 0. 结论

| 级别 | 条数 | 含义 |
| --- | --- | --- |
| **P0：玩家能直接看到错画面 / 操作无效** | 6 | 倒车不动、切页掉速、黑方块、硬切、昼夜相位错、撞色 |
| **P1：边界与生命周期问题** | 3 | 扳机双用、线程池泄漏、超调后无法重锁 |
| **待核对** | 6 | 上一轮审计提出、本轮**未逐行复核**，不许当结论用 |

一句话：**主路径（对准 → 升档 → 到点 → 降落）是通的，但「倒车」这条玩家最常用的
近距离微调手段实际不生效**；表现层有三处「本该平滑/本该正确」的地方没做或算错了量纲。

---

## 1. P0：会直接看到错画面或操作无效

### 1.1 超巡倒车时船位不动 —— 速度显示为负，画面完全静止

- **位置**：
  - [`navigation/SystemCruiseState.kt:50`](../../app/src/main/java/com/spacetraveler/navigation/SystemCruiseState.kt)
    `advance()` 首行 `if (!(distanceAu > 0.0) || !distanceAu.isFinite()) return this`
  - [`navigation/SystemCruiseState.kt:110`](../../app/src/main/java/com/spacetraveler/navigation/SystemCruiseState.kt)
    `gravityWellCappedStepAu()` 首行 `if (!(requestedAu > 0.0) || !requestedAu.isFinite()) return 0.0`
  - 调用链：[`tablet/PortholeEditorHost.kt:6252-6266`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)
- **核对**：已对代码核对。
- **根因**：两处早退把「负位移」当成「非法输入」直接丢掉。
  而负速度是**设计允许且玩家可达**的：
  [`flight/ThrottleTier.kt:305`](../../app/src/main/java/com/spacetraveler/flight/ThrottleTier.kt)
  `hasReverseSpeed(tier) = !tier.isJump`（超巡与亚光速都有倒车），
  [`…:455-470`](../../app/src/main/java/com/spacetraveler/flight/ThrottleTier.kt)
  `reverseSpeedKmPerSecond` 返回**负值**，超巡倒车最深可到 −200.1c
  （`SUPERCRUISE_MAX_KM_PER_SECOND = LIGHT_SPEED × 200.1`）。
- **传播路径**：`forwardKmPerSecond`（负）→ `distanceAuOf(...)` 得负 AU →
  `gravityWellCappedStepAu` 在第 110 行返回 `0.0` → `advance(heading, 0.0)` 在第 50 行返回自身
  → `cruise` 不变 → 天体一颗都不动。
- **影响**：玩家退到行星表面附近后想「往后拉一点」，HUD 速度显示为负、姿态在变，
  但窗外完全静止 —— 读起来像"卡住了"。这是近距离操作的主要手段，命中率高。
- **修复方向**：把早退判据从 `> 0.0` 改成「非零且有限」，即
  `if (!(distanceAu != 0.0) || !distanceAu.isFinite())`；
  `gravityWellCappedStepAu` 对负值应返回负值（引力井限速只限制**幅度**，方向由符号保留）。
  同时补一条纯函数回归锁：负 `requestedAu` 必须原样传出符号。
- **验证状态**：`未验证`（本轮只做静态核对，未在模拟器复现）。

### 1.2 切页后推力杆被复位到 0.5，目标速度突变

- **位置**：[`tablet/flight/AxisSlider.kt:107-113`](../../app/src/main/java/com/spacetraveler/tablet/flight/AxisSlider.kt)
- **核对**：已对代码核对。
- **根因**：

  ```kotlin
  DisposableEffect(Unit) {
      onValueChange(restPosition)
      onDispose { ... }
  }
  ```

  `DisposableEffect(Unit)` 的键是 `Unit`，**每次进入页面重新组合都会重新执行 `onValueChange(restPosition)`**。
  推力杆 `restPosition` 是「静止位置」，即行程零点（0.5 一带）。
  于是「离开 `FlightAppScreen` 再回来」= 把杆强行拉回零点 = 目标速度瞬间减半或归零。
- **影响**：去别的页签看一眼导航 / 目标列表再回来，飞船速度莫名其妙掉了。
  玩家会以为是"自动驾驶"或"阻力"，实际是 UI 副作用写回了控制量。
- **修复方向**：首次上报与「离开时保持」是两件不同的事，不能共用一个 `Unit` 键。
  把「首帧上报」改成只在**首次**组合时执行（用 `rememberSaveable` 标记或把宿主的上报点移到
  数据层初始化），`onDispose` 的分支保留。真正该恢复的是**上次的杆位**，不是 `restPosition`。
- **验证状态**：`未验证`（需在模拟器点一次切页观察速度读数）。

### 1.3 进入 T2 前贴图还没上传，先显示一块黑方块

- **位置**：[`universe/PortholeSpace.kt:2526`](../../app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt)
- **核对**：已对代码核对。
- **根因**：

  ```kotlin
  val entry = ensureSurfaceWindowEntry(rig, mesh, viewport) ?: return@forEach
  setEntityVisible(entry.entity, true)          // ← 无条件先显示
  if (!refresh && entry.slot.hasTexture) return@forEach   // ← 之后才判有没有贴图
  ```

  `setEntityVisible(..., true)` 排在 `hasTexture` 判据**之前**。首次进带时
  `TextureResource.create` 是后台路径（`ST-T2-Upload`，实测 800–919 ms），
  这段时间四边形已经可见但没有贴图 → 黑方块。
  另外 `hideSurfaceView` 不会清掉上一颗天体的贴图，所以第二次进带会先看到**上一颗行星**的地表。
- **影响**：每次进入 T2 都有一瞬黑块；连续去两颗行星时中间会闪一次别处的表面。
  这是"画面错"，不是性能问题。
- **修复方向**：把 `setEntityVisible(true)` 移到「贴图就绪」之后（与 `uploadAsync` 的成功回调或
  `pumpPendingUpload` 同处），或在就绪前先隐藏。同时 `hideSurfaceView` 里把贴图槽标脏，
  避免复用上一颗天体的贴图。
- **验证状态**：`未验证`（可用模拟器截图在进带瞬间连拍取证）。

### 1.4 T1↔T2 是硬切，且接管阈值会随走动漂移

- **位置**：
  - [`surface/SurfaceBand.kt:79`](../../app/src/main/java/com/spacetraveler/surface/SurfaceBand.kt)
    `const val CROSS_FADE_SECONDS = 0.4`
  - [`universe/PortholeSpace.kt:2789-2794`](../../app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt)
    `surfaceShellHandoverDeg()`
  - 使用处：[`tablet/PortholeEditorHost.kt:6728`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)
- **核对**：已对代码核对。
- **根因（两条，各自独立成立）**：
  1. **交叉淡入根本没实现**。`CROSS_FADE_SECONDS` 的 KDoc 写着「ADR-0003 §2.3 要求角尺寸不变地换模型」，
     但全工程**只有这一处定义 + 一处在注释里引用**（`surface/GazeConeLod.kt:49`），
     没有任何代码读它。所以 T1 球面代理换 T2 窗面贴图时是**同一帧硬切**，
     两套画法的颜色 / 光照不同，人眼会看到"跳一下"。
  2. **接管阈值每帧重算，且依赖眼到窗面的距离**：
     `maxFaithfulHalfAngleDeg(minEyeClearanceM = windowPlaneDistanceM() + MIN_EYE_CLEARANCE_M, …)`。
     玩家在房间里往前走 0.5 m，`windowPlaneDistanceM()` 变小 → 阈值跟着变。
     而消抖只有 `BAND_HYSTERESIS_DEG = 2.0`，走动产生的阈值漂移与消抖带宽同量级，
     于是站在临界角上**来回走两步就会硬切来硬切去**。
- **影响**：降落过程最后几度里画面反复跳变；配上 §1.3 的黑方块，观感是"窗面在闪"。
- **修复方向**：
  - 交叉淡入要么实现（按 `CROSS_FADE_SECONDS` 做双份绘制 + alpha），要么把常量删掉、
    在 ADR-0003 里明确"不做淡入"，不留一个没人用的"承诺"。
  - 接管阈值改成**进带时锁定一次**（或按窗口姿态而非眼位算），让它在一次降落过程中稳定；
    走动只应影响"眼到窗的舒适度"，不该影响"该用哪种画法"。
- **验证状态**：`未验证`。

### 1.5 昼夜相位被 AU 距离缩放 —— 远日行星永远"全亮"，近日行星压成一片黑

- **位置**：
  - [`navigation/SystemSkyFromCruise.kt:106`](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)
    与 [`…:129`](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)：
    `val toStarLocal = Vec3(-local.x, -local.y, -local.z)`（**未归一化**，长度 = 轨道半径 AU）
  - [`…:117`](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)、
    [`…:141`](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)：
    把它当 `sunDirectionStage` 传下去
  - [`…:215-216`](../../app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt)
    `localToStage` 是纯线性基变换，**没有 normalize**
  - [`universe/BodyImpostorMesh.kt:91-92`](../../app/src/main/java/com/spacetraveler/universe/BodyImpostorMesh.kt)、
    [`…:217-219`](../../app/src/main/java/com/spacetraveler/universe/BodyImpostorMesh.kt)：
    直接拿它算三个点积
  - [`universe/PlanetPhase.kt:70-72`](../../app/src/main/java/com/spacetraveler/universe/PlanetPhase.kt)：
    `lit = u·T·L + v·B·L − w·V·L`，然后 `lit.coerceIn(0f, 1f)`
  - 契约文件：[`universe/SkyBody.kt:35`](../../app/src/main/java/com/spacetraveler/universe/SkyBody.kt)
    明确写 `sunDirectionStage` 是**天球单位方向**
- **核对**：已对代码核对（含 `localToStage` 无归一化、`brightnessAt` 的 clamp）。
- **根因**：`sunDirectionStage` 的模长等于「行星到恒星的距离（AU）」，不是 1。
  三个点积全部被这个模长缩放，`lit` 也随之缩放后被 `coerceIn(0,1)`：
  - 木星 5.2 AU、海王星 30 AU：`lit` 在受光面任意点都远超 1 → 整个圆面**全亮**，晨昏线消失（没有昼夜）。
  - 水星 0.39 AU、金星 0.72 AU：`lit` 被压到 1 以下 → 绝大部分圆面落到夜面环境光，看起来**一片黑**。
  - 只有恰好 1 AU 附近（地球）是对的。
- **影响**：所有行星的昼夜表现都是错的，且错得方向不一致（远的太亮、近的太黑）。
  这是"天体看起来不像天体"的主因之一。
- **修复方向**：`toStarLocal` 在传入前归一化（`Vec3(-local.x, -local.y, -local.z).normalized()`），
  或让 `localToStage` 对方向量统一归一化。补一条纯函数锁：
  「任意轨道半径的行星，受光面中心亮度必须是 1，夜面必须是 `NIGHT_AMBIENT`」。
- **验证状态**：`未验证`（可用 `docs/review` 之外的离线渲染子工程复算，不必上模拟器）。

### 1.6 行星球面代理的太阳方向是写死的 (0,0,1)，且缓存键漏了这一项

- **位置**：[`universe/PortholeSpace.kt:2249`](../../app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt)
  与 [`…:2241`](../../app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt)
- **核对**：已对代码核对。
- **根因**：

  ```kotlin
  val cacheKey = "${source.label}#$subdivision"      // 不含太阳方向
  val meshCache = planetProxyMeshes[cacheKey] ?: run {
      val sunDirectionBody = DoubleVec3(0.0, 0.0, 1.0)   // 写死
  ```

  两层问题：方向恒定，等于"窗帘永远从同一个方向照进来"；缓存键里也没有它，
  所以即使将来把方向算对，换行星 / 换站位也不会重建网格。
- **影响**：走到行星背面时球面代理的明暗不跟着变，读不出"绕到暗面了"。
  与 §1.5 叠加后，窗外天体的光照整体不可信。
- **修复方向**：方向由「该行星相对主星的方位 + 船位」算出后传入；缓存键加上方向量化值
  （例如每 15° 一档），避免每帧重建又能随方位更新。
- **验证状态**：`未验证`。

---

## 2. P1：边界与生命周期

### 2.1 收起态下扳机「无条件」展开 HUD，与其它扳机消费者冲突

- **位置**：[`tablet/PortholeEditorHost.kt:4641-4651`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)
- **核对**：已对代码核对（含分派结构：`advanceHudPointer` 4487 → 收起态走
  `advanceCollapsedHudPointer` 4622，展开态走 4521 的消费，两者**不会**在同一帧重复消费）。
- **事实**：收起态里先有"视线停留（dwell）"展开，再有一条
  `if (hudControllerRay.consumeTriggerClick())` —— 后者**不看 `hit`**，
  日志文案自己写着「手柄点击（收起态任意位置）」，即**故意的**。
- **问题**：扳机是全局稀缺输入。任何"按扳机"的其他用途（对准平板按钮、抓握之外的确认动作）
  都会**同时**把 HUD 弹出来。收起态下玩家朝空处按一下扳机，HUD 就展开，且无法关闭这一行为。
- **影响**：交互噪音；配合轨迹球抓取时容易误触（抓球走的是握持键，但放手走的是扳机，
  见 [`…:4519-4522`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)）。
- **修复方向**：要么要求 `hit != null`（指向 HUD 区域才展开），要么换成握持键 / 专门的确认键；
  若坚持"任意位置可展开"，就要在输入层把扳机**声明为独占**，禁止其它消费者再用它。
- **验证状态**：`未验证`。
- **结案（2026-11-13）**：负责人拍板取「要求 `hit != null`」。已改为指着图标 / 面板原位才展开，
  并没指着时不认领这次点击；同时给待消费点击加 0.25 s 有效期（否则旧点击会在之后指到 HUD 时"复活"）。
  报告：[`docs/changes/2026-11-13-hud-trigger-claim.md`](../changes/2026-11-13-hud-trigger-claim.md)。
  JVM 已验证（编译 + 全量单测）；模拟器 `U` 键端到端与真机扳机载荷 `未验证`。

### 2.2 `dispose()` 关掉线程池后立刻又建了一个，每次拆窗泄漏一个池

- **位置**：[`tablet/PortholeEditorHost.kt:2687-2688`](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)
- **核对**：已对代码核对。
- **根因**：

  ```kotlin
  hudTextureExecutor.shutdownNow()
  hudTextureExecutor = newHudTextureExecutor()   // ← dispose 里又新建
  ```

  注释写的是"后台线程先停：它可能正握着一张待绑定的贴图"。停是对的，
  **停完不该再建**。这个新池没有任何人会在之后再关它（本对象已经销毁）。
- **影响**：每拆一次舷窗宿主就多一个常驻线程池。反复进出 / 重建场景时会累积。
  属于"看日志看不出来、跑久了才显形"的一类。
- **修复方向**：`dispose()` 里只 `shutdownNow()`，不重新赋值；把「重新可用」的语义
  交给新建实例自己初始化（字段初始值已经是 `newHudTextureExecutor()`，够了）。
- **验证状态**：`未验证`（可用线程数在反复开关场景后对比取证）。

### 2.3 越过目标后无法重新锁定 —— 设计与实现对不上

- **位置**：
  - [`flight/ThrottleTier.kt:110`](../../app/src/main/java/com/spacetraveler/flight/ThrottleTier.kt)
    KDoc 引用 `FlightSession.beginRelockManeuver` —— 该函数**在代码里不存在**
    （全工程仅此一处提到，且是注释）
  - [`warp/WarpTransit.kt:252`](../../app/src/main/java/com/spacetraveler/warp/WarpTransit.kt)
    `fun relaunchTo(newTarget: WarpTarget): Boolean` —— 实现完整，
    但**只有** [`WarpTransitTest.kt:313/327`](../../app/src/test/java/com/spacetraveler/warp/WarpTransitTest.kt)
    调用，运行时**零调用方**
- **核对**：已对代码核对（符号搜索：`beginRelockManeuver` 1 处、`relaunchTo` 1 处定义 + 2 处测试）。
- **影响**：设计文档 [`design/throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md)
  §4.5.2 写的"超调后可以重新锁定并再跃迁"在运行时**没有入口**。
  玩家冲过头之后，唯一能做的就是把杆拉到越界档 —— 而这在纯观光、无失败状态的设定下
  等于"这次白跑"。
- **修复方向**：这是**设计待确认**，不是纯 bug：要么实现 `beginRelockManeuver`（把
  `relaunchTo` 接进 `FlightSession`），要么承认"超调 = 重来一次"并改文档。
  两者都必须定，现在代码与文档各说一套。
- **验证状态**：`未验证`（无需模拟器，属代码—文档一致性）。
- **结案（2026-11-13）：挂起，本轮不改代码。** 负责人选择"先记为未决问题，等整体定交互再一起做"。
  未决口径已写进 [`docs/handover/handoff-2026-11-13.md`](../handover/handoff-2026-11-13.md)；
  当前代码仍与 `design/throttle-tiers-and-warp.md` §4.5.2 不一致，读到那一节时**不要以为已经实现**。

---

## 3. 待核对（上一轮审计提出，本轮未逐行复核）

**以下 6 条不许当结论用**，接续会话要动它们之前必须先落到行：

| # | 说法 | 待确认什么 |
| --- | --- | --- |
| 1 | `HudDeckInput` 用**目标位姿**而不是阻尼后的可视位姿做拾取，与"看到的在哪"不一致 | 读 `followHudPanelPose()` 与拾取调用的时序，确认用的是哪一份 |
| 2 | 亚光速降档档位在 `flight-controls.md` 写"后退"，代码里 `holdsForwardSpeed = true` 冻结速度 | 读 `FlightSession` 降档分支与文档 §5.2 |
| 3 | 锁定权威分散：`FlightSession` 注释称只有平板可锁，HUD 射线与 dwell 仍调 `lockTarget()` | 搜全部 `lockTarget()` 调用方，列出输入源 |
| 4 | 小行星带"远看淡环带 + 近处雾滤镜 + 陨石模型"未实现 | 搜 `belt` / `asteroid` 相关渲染层 |
| 5 | 中央球 / 导航球在两套坐标系下半径不一致 | 读 `navsphere/` 与 HUD 中央球绘制 |
| 6 | 帧率低时轨道线重建判据退化（已有 BUG-0065，需确认是否仍有未覆盖分支） | 对照 [BUG-0065](../bugs/README.md) 的复测清单跑一遍 |

---

## 4. 建议的修复顺序

按"玩家感知强度 / 改动成本"排，**不建议**同时开工：

1. **§1.5 + §1.6（昼夜相位）** —— 改动小（两处归一化 + 缓存键），
   收益是全部天体的光照立刻可信，且能离线复算、不依赖模拟器。
2. **§1.1（倒车）** —— 两行判据，但需要一条纯函数锁。影响玩家最高频的微调手段。
3. **§1.2（切页掉速）** —— 一处 `DisposableEffect` 键，风险低。
4. **§1.3 + §1.4（T2 黑块 / 硬切 / 阈值漂移）** —— 一起做，都是 T1↔T2 接管这一段；
   分开做会互相覆盖。
5. **§2.2（线程池泄漏）** —— 三行，顺手。
6. **§2.1（扳机）** 与 **§2.3（超调重锁）** 需要先定交互 / 设计口径，**不要先写代码**。

---

## 5. 本文的边界

- **没做**真机验证、性能测量、内存测量。凡涉及"多少 ms""掉多少帧"的结论一律不写。
- **没做**回归测试执行；本文不声称任何现有测试通过或失败。
- §3 的 6 条是**线索**，不是结论。
- 修复后应按 `bug-knowledge-base.mdc` 建档：同一现象第 3 次起强制补 BDD/TDD。
  本文只负责"说清在哪一行、错在哪个量纲"，不代替缺陷记录。
