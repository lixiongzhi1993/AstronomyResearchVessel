# 词汇表：项目名词的唯一口径

- 日期：2026-11-04
- 状态：**现行**（第一版；后续新增名词必须回填本文）
- 修订：2026-11-04 第一次审查 —— 修正「重标定」写回范围、锚点模型实际长度、
  准星中空是**半径**、背面玻璃的现行实现；补 §15 三组易混名词与 §16.2 的旧符号 `P`
- 修订：2026-11-05 设计审查结案 —— 舱室朝向基准改为锚点模型（删操作台朝向）、取消观察屏、
  天球半径定档 10 m、拖尾改 5 档离散、星尘体 640 颗、`L` 编号五种含义统一改名（§16.3）
- 修订：2026-12-06 —— 新增 §6.4「舱内多媒体与系统显示屏」（多媒体 App / 系统显示屏 / 播放器控制条 /
  平面播放 / 沉浸播放 / 隐藏 / 关闭；**屏下抓手点同日提出即停用**——系统 chrome 已提供拖动/缩放且无位姿 API）；
  §6 的「成对矩形传送门」改为**已停用**（退回地面圆形盖）
- 修订：2026-12-07 —— §6.4 入口改名为**「多媒体浏览器」**，并新增「流媒体播放（标签）」「网页视频接管」
  「浮层按钮」三条；播放器变成浏览器的一个形态
- 用途：需求、设计、代码、日志、验收口径**共用一套名字**，避免"同一件事三种叫法"或"同一个词指两件事"。
- 规矩来源：[`glossary.mdc`](../.cursor/rules/glossary.mdc)（强制先查本表）、
  [`design-change-report.mdc`](../.cursor/rules/design-change-report.mdc)、
  [`coding-standards.mdc`](../.cursor/rules/coding-standards.mdc)（命名要有意义）、
  [`modular-decoupling.mdc`](../.cursor/rules/modular-decoupling.mdc)（模块按能力命名）。

---

## 0. 怎么用这份表

1. **写需求 / 设计 / 代码 / 日志前先查这里**。表里有的，用表里的名字；表里没有的，先加一行再加正文。
2. **一个概念只有一个中文名**。表里的「旧称 / 别称」只用于读旧文档与旧截图，**新内容不得再用**。
3. 一个概念允许有三个层面的名字，必须能一一对应：

| 层面 | 例子 | 谁用 |
| --- | --- | --- |
| 玩家可见名（UI 文案） | 恒星系 | 平板、HUD、提示语 |
| 设计与需求名 | 行星系 | `docs/`、需求记录、验收 |
| 代码名 | `planetarySystem` | Kotlin 类型 / 字段 / 日志键 |

4. **代码名不要求逐字翻译中文名**，但必须能在一个方向上看懂（看代码知道对应哪个设计名词）。
5. 本文与设计正文冲突时，**以本文的名词为准**，同时把设计正文那一处改掉（不是反过来）。

> 这份表不是设计文档：它只回答"叫什么叫什么"，不回答"为什么这么设计"。
> 每条都指向权威文档，细节去那里看。

---

### 项目正式名称

2026-12-18 起，项目正式名称统一为 **AstronomyResearchVessel**（不再使用中文名、空格或连字符变体）。

| 使用场景 | 统一写法 |
| --- | --- |
| 项目名称、文档标题中的项目名、界面应用名、GitHub 仓库名、Vibe Lab 作品名 | AstronomyResearchVessel |
| 历史旧称（仅用于读旧文档与旧截图） | SpaceTraveler、天文科考船、Astronomy Research Vessel |

旧称 `SpaceTraveler`、`天文科考船` 和 `Astronomy Research Vessel` 均指本项目。仓库本地工作目录仍为 `SpaceTraveler`，Android 包名沿用 `com.spacetraveler`，日志标签沿用 `SpaceTraveler`。路径、命令和历史记录按实际值引用。

## 1. 八个必读核心概念

这八个词是后面所有条目的地基，含义被改动会连带改一大片。

| 统一名 | 英文 / 代码 | 一句话定义 | 容易误解成 |
| --- | --- | --- | --- |
| **锚点模型** | anchor model · `ShipAnchorPose` | 摆在舱内的一件程序化低模战斗机，**位姿刚性绑定飞船本体**（位置 = 飞船几何中心、姿态 = 飞船姿态，两者同源、单向）：飞船动它就动，抓它重标定就是改飞船位姿。⚠️ 它是**标定用的替身模型**，不是飞船本体本身。 | ❌「空间锚点」（`sense` 的 anchor）❌「导航球的把手」❌「等价于 / 就是飞船本体」 |
| **船体姿态** | ship attitude · `shipAttitude`，本文记作 `A` | 船体坐标 → 天球坐标的旋转，**只读导出**：`A = (R⁻¹ · Δ).normalized()`。**船头 = `A · (−Z)`**。谁都不许单独给它赋值。 | ❌ 相机姿态 ❌ 某扇窗的朝向 ❌ 可写字段 |
| **舱室标定** | model attitude · `modelAttitude`，记作 `Δ` | 船体坐标 → 舱室（Stage）坐标的旋转。锚点模型就摆在这个姿态上。**只有**抓握标定 / `nav anchor rot` / `setModelAttitude` 能写它。 | ❌「船在天球里的姿态」（那是 `A`）❌「房间朝向」 |
| **天球** | sky sphere · `porthole/PortholeSpace.kt` 的天空层 | 以眼睛为中心、半径可调的内翻球，承载银河带 / 星点 / 深空天体 / 系内天体。转向靠转整片天球，玩家不移动。 | ❌「天空盒」（skybox，本平台没有、也不用） |
| **异空间舱室** | other-space cabin | 玩家的真实房间被设定为飞船内部的舱室，且与飞船外部**不要求空间连续**。房间尺寸不约束飞船尺寸，导航球半径可以大于房间。 | ❌「房间就是飞船外形」 |
| **三层虚拟数据** | three virtual layers | ① 眼参考（HUD 面板组）② 中央天体参考（轨道线 / 天体标记）③ 船体参考（导航球）。三层互不嵌套，共同父级只有 Stage 坐标。 | ❌ 三层是三个子场景 |
| **导航球** | nav sphere · `NavSphereRig` / `NavSpherePortalLayer` | 以锚点模型为球心、刚性绑定其姿态的**读数层**。球体本身不画，只画准星与逃逸圈；半径 0.5–6 m（默认 5 m）。 | ❌「HUD 中央那颗球」（那是中央球） |
| **HUD 面板组** | HUD deck · `hud` 包 | 跟头的一组虚拟信息面板：四块面板 + 中央球 + 门框竖线。 | ❌「导航球」❌「平板」 |
| **舱室标定基准** | ~~cabin frame · `cabinFrame`~~ | **已删除**（2026-11-04，ADR-0015）。它恒为单位阵，留着只会让人再从"墙"推朝向；Stage 坐标就是舱室坐标。将来房间整体倾斜时，在组合根对 `R`、`Δ` 同时左乘一个 `roomMount`。 | ❌ 用它的旧文档一律按"单位阵"读 |

---

## 2. 空间、坐标与平台承载

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **Stage** | Stage · `openStage()` | PICO Spatial 的场景承载容器。一次只能开一个。舱内用 `StageStyle.Mixed`。 | 空间容器 | [ADR-0004](architecture/ADR-0004-stage-immersion-and-singleton.md) |
| **Stage 坐标** | Stage coordinates | 原点在玩家脚下、+Y 向上、−Z 正前方，单位米。**所有固定装置的公共父级**。 | 世界坐标 | [ADR-0003](architecture/ADR-0003-space-scale-and-coordinates.md) |
| **语义层** | semantic layer | 坐标即"地址 + Double 精度"的真相层（天体编号、AU、ly）。 | —— | ADR-0003 §2.1 |
| **场景层** | scene layer | 单精度渲染层，靠浮点原点重定把近处物体摆在原点附近。 | 渲染层 | ADR-0003 §2.2 |
| **浮点原点重定** | floating origin | 渲染时把锚点附近平移到原点，避免远处浮点抖动。 | 原点重定 | ADR-0003 §2.2 |
| **近真远假** | near-true far-fake | 近处用真实几何与真实尺寸，远处用代理 / 贴片 / 压缩距离。 | 两级混合渲染 | ADR-0003 §2.3 |
| **空间锚点** | spatial anchor · `sense` anchor | 平台提供的、跨会话稳定的空间定位点。**装置必须挂它，不能用裸坐标。** | 锚点（裸用时一律指这个） | [cockpit-systems.md](design/cockpit-systems.md) §1.1 |
| **舱室** | cabin | 玩家所在的那个真实房间（设定上是飞船内部）。 | 房间 | [nav-sphere.md](design/nav-sphere.md) §2 |
| **船体坐标** | body frame | 以锚点模型为原点：+X 右、+Y 上、−Z 前。星尘、船头、推力方向都在这里定义。 | 飞船坐标系 | [flight-controls.md](design/flight-controls.md) §6 |
| **天球坐标** | sky frame | 固定不动的宇宙方向坐标系。天体方向、`WarpTarget.direction` 用它。 | 宇宙坐标 | [universe-visuals.md](design/universe-visuals.md) §6.18 |
| **天球旋转** | sky rotation · `skyRotation`（字段） | 天球坐标 → Stage 坐标的旋转 `R`，**直接存在 `FlightState` 里**（不是每次算出来的）。抖动只叠在它上面：`R_shake = R · S`。 | `R` | [flight-controls.md](design/flight-controls.md) §3 |
| **天球安装基准** | ~~sky mount · `skyMount`~~ | **已删除**（2026-11-04，ADR-0015）。"开局窗外看哪个天区"现在由**开局 `A₀`** 表达（`Δ₀ = I` ⇒ `R₀ = A₀⁻¹`）；船头与窗外正前方从此是同一件事。 | ❌ 用它的旧文档按"`R₀ = A₀⁻¹`"读 |
| **方位** | azimuth | 绕竖直轴的水平角，0° = 正前方，范围 ±180°。 | 朝向（口语） | [navigation-hud.md](design/navigation-hud.md) §5 |
| **仰角** | elevation | 相对水平面的上下角，抬头为正。 | 俯仰（仅指姿态时） | 同上 |

---

## 3. 飞船本体、姿态与标定

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **锚点模型** | anchor model · `ShipAnchorPose` | 见 §1。**位姿刚性绑定飞船本体**：几何中心 = 飞船几何中心、姿态 = 飞船姿态，长 ≈ 19 cm（翼展 ≈ 17 cm）。 | 飞船标定物 | [nav-sphere.md](design/nav-sphere.md) §6 |
| **飞船标定物** | ship calibrator | **只指"用于重新标定的那件模型"这个角色**，不是另一个物体。 | 锚点模型 | 同上 |
| **飞船姿态** | ship attitude · `shipAttitude` | 与「船体姿态」同义（`A = R⁻¹Δ`，只读导出）。**没有第二个真值。** | 飞船朝向 | [navigation.md](design/navigation.md) §1 |
| **船头** | heading · `headingDirection()` | `A · (−Z)`：船体前轴在 Stage 里的单位方向。 | 正前方 | [flight-controls.md](design/flight-controls.md) §3 |
| **飞船几何中心** | ship geometric center | 飞船本体的几何中心；锚点模型的**位置**与它刚性绑定（同一点，不是"换算得出"）。 | 船心 | [nav-sphere.md](design/nav-sphere.md) §2 |
| **重标定** | recalibration | 玩家抓住锚点模型移动 / 旋转。**旋转**当场写回飞行会话（`resetAttitude`，船头随之改变）；**位置**只存在锚点状态里（`navAnchorPositionM`），不写回 `FlightSession` —— 飞行位移仍只由速度推进。 | 抓握拖动 | [nav-sphere.md](design/nav-sphere.md) §7 |
| **飞船外壳模型** | ship exterior | 尚未接入的正式飞船外形；接入时只允许挂在 `ShipAnchorPose` 上。**外形与房间尺寸互不约束**（异空间舱室，2026-11-05 定）：不要求"盖住房间投影"。 | 飞碟外形、飞碟底部（旧称） | [core-experience.md](design/core-experience.md) R5 |

> ⚠️ **红线**：任何一处若从"墙面 / 窗面 / 房间"反推船头或姿态，就是把"主窗"以别的名字塞回来。

---

## 4. 导航球（第三层虚拟数据）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **导航球** | nav sphere · `NavSphereRig` | 见 §1。球心 = 锚点模型位置；**准星按 `Δ` 摆，逃逸圈按 `R` 摆**（两类信息用两个旋转）。 | 导航球面、球面导航层 | [nav-sphere.md](design/nav-sphere.md) |
| **导航球半径** | nav sphere radius | 0.5–6.0 m，默认 5.0 m；平板设置可调并持久化。 | 球半径 | 同上 §8 |
| **准星** | reticle · `NAV_RETICLE_COLOR` | **3/4 圆弧 + 4 条内指刻度**（2026-11-19 起，取代旧十字准星）：圆弧半径 1.6°（直径 3.2°）、跨度 270°，缺口 90° 的中心在**右上角**（方位 45°）；四条刻度落在上 / 右 / 下 / 左，从 1.50° 指到 1.10°，与圆弧**同色同宽**（0.15°）。**永远指向船头、始终显示**（与是否锁定无关）。 | 十字准心、船头指示、瞄准准星 | 同上 §4 |
| **锁定读数** | target readout · `NavTargetReadoutQuad` | 准星**右侧**的两行字：第 1 行目标简名、第 2 行剩余距离。左边缘离准星圆心 2.0°、张角 6.4° × 2.0°，与准星同一个父根（球心 / `Δ` / 球半径）。**只在锁定目标后显示**。 | 读数、右侧读数、目标名称与距离 | 同上 §13 |
| **目标简名** | short display name · `VirtualDesignation.shortDisplayNameOf` | 锁定读数第一行用的名字：真实星表 / 已知天体原样（`地球`、`LHS 283`），程序化虚拟长名压成 `坐标段 + 序号链`（`(虚拟)未知行星-IV-J183742+422911-A9F2K-b` → `J183742+422911-b`）。**只显示叶子对象**，不带任何父级结构路径。 | 简略名称、短名 | 同上 §13.2 |
| **逃逸圈** | escape ring | 世界固定的虚线圆：轴 = 背离最近干涉天体的方向，全角 60°（半角 30°）。**锥内允许升档**。 | 干扰圈、`EscapeConeGuide` | 同上 §5 |
| **房间侧 / 窗外侧** | room side / portal side | 同一份球面线条在两个世界里各画一份：房间侧直接看，窗外侧只能透过舷窗看（因为窗面是 Portal）。 | 两侧镜像 | 同上 §4 |
| **角宽不变式** | constant angular width | 球半径变化时，线宽与文本的**张角保持不变**，所以看起来不会变粗变细。⚠️ 只在**眼睛与球心重合**（把球当单位球算，`d = 1`）时成立；实际眼离球心约 0.85 m，半径 1 m 以下线条会比标称粗数倍，0.85 m 时球面穿过头部。 | —— | 同上 §3 |
| **指向环** | target arrow band | 准星外的那圈**环带**：半径 **3.2°–5.2°**（带厚 2.0° = 需求里的 `C`）。目标指向箭头只画在这条带里，所以多目标时它们永远围绕准星、不会被转到背后去。 | 目标指向环、环形箭头区 | [nav-sphere.md](design/nav-sphere.md) §12 |
| **目标指向箭头** | target arrow | 指向环上一支**细三角箭头**，方位 = 目标相对**船头**的方位（船体坐标），尖端朝外圈；亮度 6 档（前 5 档同尺寸、只有亮度不同，第 6 档尺寸 ×0.6）。目标进入**目标可见范围**时不画。用 `Δ` 摆位。颜色按角色分：常驻锁定 = 绿，临时目标 = 黄且**恒为最小尺寸**。 | 环带箭头、球面箭头 | 同上 §12 |
| **目标光点** | target dot | 球面上目标**真实方位**的标记（用 `R` 摆，随天球一起转）：外圈细线光圈 0.06°，内盘按距离 6 档亮度，最远一档（星系团级）内盘全暗只剩光圈。外半径 **0.3°**（2026-11-19 缩到原来的 1/4），落在准星圆心的洞里。**颜色按角色分**：常驻锁定目标 = 绿圈 + 绿填充；临时目标 = 黄圈 + 橙红填充（2026-12-04）。 | 橘红光点、锁定光点、绿色目标点 | 同上 §12 |
| **临时目标** | temporary target · `NavTargetRole.TEMPORARY` | 驾驶台中间屏「定位」页点选的一颗本系星体：导航球上以**黄圈 + 橙红填充 + 黄色小箭头**标出（箭头恒为最小档 ×0.6），帮助玩家手动飞向它。**只画、不写 `FlightSession`**，所以锁定读数与 HUD-3 的"距目标"仍指向常驻目标；飞离该行星系即取消。 | 辅助目标、临时锁定 | [cockpit-console-screen.md](design/cockpit-console-screen.md) §3 |
| **目标可见范围** | target visible range | **半角**，默认 **15°（全角 30°）**，可调 5.2°–60°，步长 0.5°。目标离船头小于它 ⇒ **不画指向箭头**（光点就在准星附近，一眼可见）。平板设置里拖滑块时可看到绕准星的同心预览圆。 | 观察圈、可见区、需求里的 `B` | 同上 §12 |

---

## 5. HUD 面板系统（第一层虚拟数据）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **HUD 面板组** | HUD deck · `hud` 包 | 跟头的一组虚拟信息面板：四块面板 + 中央球 + 门框竖线。 | 虚拟面板系统、虚拟信息面板 | [navigation-hud.md](design/navigation-hud.md) §5 |
| **四面板 / hud-1..hud-4** | quad deck · `HudPanelSlot` | 四块按**位置**编号：左上 `hud-1`、左下 `hud-2`、右上 `hud-3`、右下 `hud-4`；每块 640×512、±36°、±15°、1.15 m。编号是唯一口径，内容按编号分（位置 / 天文结构 / 载具 / 物品）。 | 四槽位、NAV/FLY/SKY/AUX（旧内容命名，2026-12-03 作废） | 同上 §5.1 |
| **中央球** | hub | 面板系统中间偏下的那颗球，**手动模式**下是抓握把手 / 定位核心，抓它绕头转整组；**自动模式隐藏且不可抓**。只保留球体，**不再有菜单图标样式**。**不是导航球。** | 方位滑块（已废弃）、把手、收起图标（已删除） | 同上 §5.2 / §5.2a |
| **整组自动朝向** | auto orient · `HudAutoOrient` | 视线在整组左右边界（±44°）内方位不变；偏出边界满 1.0 s 后整组以 90°/s 追随视线，追平（≤0.75°）即停，再偏出才重触发。平板设置切换手动 / 自动。 | 自动跟随、HUD 追随 | 同上 §5.2a |
| **单屏展开** | per-slot unfold · `HudDeckRuntime` | 视线落在哪一槽位就只展开那一块；该槽位视线离开满 **5.0 s** 才收起。取代整组同时开合与整组回滞。 | 自动收起（整组，已作废） | [changes/2026-12-03-hud-four-screens-pages-and-auto-orient.md](changes/2026-12-03-hud-four-screens-pages-and-auto-orient.md) |
| **类型化页面** | HUD page · `HudPage` | hud-1 `HudLocationPage` / hud-2 `HudCelestialPage` / hud-3 `HudFlightPage` / hud-4 `HudInventoryPage`；不可变、`equals` 即"要不要重传贴图"。 | 面板内容、行列表（旧模型） | [navigation-hud.md](design/navigation-hud.md) §5.3 |
| **航线链** | route chain · `HudRouteChain` | hud-1 第 5–7 行的公交车式站点链：飞船标志 → 空心圆环（当前锁定航点）→ 实心绿点（后续）→ 暗灰（已过）；每行 5 格、蛇形换行，走完清空。 | 航线点阵、航点链 | 同上 §5.3 |
| **门框竖线** | accent line | 每块面板外缘的黄色竖线；左两块在左外缘、右两块在右外缘，左右对称。线宽 0.25°。 | 黄色竖条、粗黄竖线 | [changes/2026-11-04-hud-portal-fold…](changes/2026-11-04-hud-portal-fold-animation-and-symmetric-accent-lines.md) |
| **传送门动画** | portal fold | 面板沿竖线滑入 / 滑出：收起 = 向竖线平移没入、竖线变灰；展开 = 竖线先亮 0.07 s，再滑出并伴方形光效。 | 开合动画 | [navigation-hud.md](design/navigation-hud.md) §5.6 |
| **方形光效** | glow squares | 展开时跟随面板伸出的半透明方块，寿命只占露出进程 0.55，平方衰减；**收起时没有**。 | 方块光效 | 同上 |
| **指向光标** | pointer cursor | 手柄落点的 0.7° 光点：琥珀「外环 + 心点」，随眼距换算物理尺寸；命中贴命中点，落空停 1.15 m。**全项目一套样式**，唯一权威在 `pointer/PointerCursorStyle.kt`。 | 光点 | [design/pointer-cursor.md](design/pointer-cursor.md) · [changes/2026-12-04-unified-pointer-cursor.md](changes/2026-12-04-unified-pointer-cursor.md) |
| **平台指针** | platform pointer | 平台在**它自己托管的 2D 面板**（平板 `AttachmentPanel`、中央仪表台中间屏 `AttachmentPanel`、默认窗口容器）上画的指向点；样式不可配、点击由平台按自己的 3D 命中派发。**这两块屏上只有它一枚**——我方 3D 指向光标必须让位（`tablet/TabletPanelSurface.kt` 读数 `平板覆盖=`、`cockpit/adapter/CockpitConsoleScreenRig.kt` 读数 `屏幕覆盖=`）。 | 系统指针、黑点 | [bugs/BUG-0272](bugs/BUG-0272-tablet-platform-pointer-double-cursor.md) · [design/pointer-cursor.md](design/pointer-cursor.md) §4 · [design/cockpit-console-screen.md](design/cockpit-console-screen.md) |
| **平板** | tablet | Stage 里那块可握持的模拟平板（首页 / 驾驶 / 舷窗 / 导航 / 设置）。 | 模拟平板 | [cockpit-systems.md](design/cockpit-systems.md) |

---

## 6. 舷窗与舱内装置

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **舷窗** | porthole · `window/` 包 | **装在墙上的虚拟装置**（不是墙上开的洞）：窗框是实体，窗面是 Portal。**纯观察口，不定义船头、不参与姿态。** | 窗口、窗户 | [cockpit-systems.md](design/cockpit-systems.md) §2 |
| **窗框** | frame | 有厚度的实体边框（40 mm 挤出），不是装饰线条。 | 边框 | 同上 §2.6 |
| **窗面** | face | 真正渲染宇宙的那一面（Portal 平面）。 | 玻璃、窗玻璃 | 同上 §2.2 |
| **背面玻璃** | back glass | 从墙的另一侧看进来时的呈现：**还是同一块窗面**，只是关掉 `PortalComponent.enable`、材质换成离墙玻璃（不另建网格、不隐藏窗面）；房间侧仍显示 Portal 星空。 | 背面窗面、背面玻璃片（旧实现曾有独立玻璃片，已废弃） | [cockpit-systems.md](design/cockpit-systems.md) §2.7 |
| **整墙舷窗** | full-wall viewport | 铺满可用墙面的标点凸包窗（最大墙、采样点定轮廓）。**只是视野大。** | 挡风窗、整墙标点窗 | [flight-controls.md](design/flight-controls.md) §4 |
| **离墙舷窗** | detached porthole | 从墙上拆下 / 编辑中的舷窗，使用离墙玻璃材质。 | 悬浮窗 | [porthole-editor.md](design/porthole-editor.md) |
| **Portal** | `PortalComponent` | 平台提供的"窗内渲染另一个世界"机制；成像点**永远是玩家眼睛**。 | 传送门（仅技术语境） | [cockpit-systems.md](design/cockpit-systems.md) §2.2 |
| **Portal 世界** | portal world | 窗内渲染的**那一个** ECS 世界。2026-11-07 起全场景只有 **1 个**（见下条），本节旧定义「每扇窗一份」已作废。 | 窗内世界 | 同上 |
| **共用宇宙世界** | `SharedUniverseWorld` | 全场景唯一的宇宙世界实体，锚在 **Stage 原点**（`Vec3.ZERO`），被 N 扇窗的 Portal 面共同引用。世界级内容（天球、星点 / 晕圈 / 深空、天体、导航球窗外侧、逃逸圈、轨道环）**全场景各一份**；窗口级内容（星尘、T2 地表壳、viewport）仍每窗一份。引用计数归零才销毁。 | Portal 世界（每窗一份，旧）、窗内世界 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §10 · [changes/2026-11-07-shared-universe-world.md](changes/2026-11-07-shared-universe-world.md) |
| **Portal 裁剪** | portal clipping · `allowClipping` | 平台在窗面上放的一块裁剪平面。**本项目取 `false`**（2026-11-07 起）：该平面只对竖直窗切对边，水平窗（地板 / 天花板）会切在反侧，把窗内**近场内容整层剔掉**，只剩 10 m 天球。窗框边界改由窗面网格 + 边框实体保证；需要「窗内看不到墙外」时**不能**靠打开它。 | 裁剪平面、裁剪开关 | [BUG-0056](bugs/BUG-0056-portal-clipping-horizontal-porthole.md) · [changes/2026-11-07-portal-clipping-off.md](changes/2026-11-07-portal-clipping-off.md) |
| **房间侧** | room side | 眼睛在窗法线正侧（正常看窗）。 | 正面 | 见 §4 |
| **驾驶观察屏** | ~~flight display~~ | **已取消**（2026-11-05）：舱内不再设观察屏，也不保留 B 观察窗模式。舷窗外景与 HUD 面板组承担全部对外视野。 | 曲面屏（已作废）、观察屏 | [changes/2026-11-05-design-audit-decisions.md](changes/2026-11-05-design-audit-decisions.md) |
| **传感器屏** | sensor display | 操纵台两侧 0.35×0.35 的仪表屏，**不占 Portal**。 | 小屏 | 同上 §4 |
| **操纵台** | cockpit console | 0.9×0.5×0.75 的 Compose 面板 + 物理按键映射。 | 控制台 | 同上 §5 |
| **舱内传送门** | cabin egress portal · `egress/` | 摆在**舱内地板**上的圆形装置（外径 1.2 m，白+金科幻边框，内盘紫色光晕）。站进内盘可经控制接口出舱。**玩家可摆放**（空间锚点持久化），2026-11-24 起取代「出舱区」。 | 出舱区（旧址：玩家自划矩形，已作废）、传送区 | [egress.md](design/egress.md) §3 |
| **成对矩形传送门** | paired rectangular gate | **立式矩形**门一对：舱内门 + 舱外门，同一份资产（`portal_frame_slim_v1.glb`，外廓 1.700 × 2.200 × 0.300 m、净开口 1.190 × 1.911 m）。舱内落位即在外星地表生成舱外门。**2026-12-06 用户要求停用**：产品不再建门，退回地面圆形盖（见上条「舱内传送门」）；下方 A1/B1/A2/B2、穿行/绕过、遮罩板、分侧呈现四条随之**只作历史口径**，不要按它们实现或排期。 | 矩形门、双门 | [egress.md](design/egress.md) 开头「2026-12-06 现行形态」 |
| **舱内门 / 舱外门** | cabin gate / surface gate | 成对门的两只：前者立在房间地板、玩家走过去出舱；后者立在地表、位于出舱点前方 **2.00 m**（2026-12-01 由初值 1.20 m 改定）。 | 上游门 / 下游门 | 同上 §4.2 |
| **A1 / B1 / A2 / B2** | gate faces | 四条**面**的编号：`A1` 舱内门朝玩家面（传送）、`B1` 舱内门背面（透明）、`B2` 舱外门朝玩家面（传送）、`A2` 舱外门背面（透明）。**只有 A1 ↔ B2 互相传送**。 | 正面 / 背面 | 同上 §5 |
| **洞（洞口）** | aperture | **不画任何虚拟内容**的窗面区域，露出底层视频透视（真实房间）。实现走 `PortalBackgroundMode.PASSTHROUGH`。**平台能力未验证（G1）**。 | 窗口、开口 | 同上 §6.3 |
| **净开口** | clear opening | 门框**内沿**围出来的那块可通行矩形（`1.190 × 1.911 m`，门槛 `0.124 m`），与「门框外廓 1.700 × 2.200」是两个量。判「人是不是从洞里过去的」只看净开口，不看外廓。 | 门洞、开口区 | 同上 §4.2 |
| **穿行 / 绕过** | traversal / around | **穿行** = 跨过门平面那一刻的位置落在净开口内 ⇒ 传送；**绕过** = 落在净开口外（从侧梁 / 上梁旁边过去）⇒ 只换观察侧、不传送。判据在 `portal/PortalTraversal`（纯函数）。 | 穿过、走过去、绕过去 | [plans/2026-11-30-paired-portal-verification.md](plans/2026-11-30-paired-portal-verification.md) §4.1 |
| **遮罩板** | occlusion sheet | 盖在洞口上的一块透明四边形，用 `opacity` 在"通透 / 磨砂"之间切换（按玩家到门的距离）。**不是**截图冻结图。 | 磨砂片、雾膜 | 同上 §7.5 |
| **裸房间** | bare room | 出舱态隐藏全部虚拟摆件后，透传里看到的**真实房间本体**（墙 / 家具 / 你室内的灯）。回望舱内看到的就是它。 | 空舱、真房间 | 同上 §6.5 |
| **分侧呈现** | side-based presentation | 同一块门面按**眼睛在哪一侧**换呈现：传送侧挂 `PortalComponent`；背面 `enable = false` **且**窗面不画。只关 `doubleSide` 或只隐藏实体都不算（前者留 `PortalMaterial` 黑底，后者挡不住 Portal）。舷窗同一套机制：`PortholeScene.updateFaceSide` + `PortholeVisual.setViewedFromRoom`。 | 单面材质、背面剔除、双面开关 | [plans/2026-11-30-paired-portal-verification.md](plans/2026-11-30-paired-portal-verification.md) §7.2 |
| **出舱口** | hull hatch | 飞船后机身上**三个蓝色圆形舱口**（联机时三人各一）。单机默认用**中间**那个。出舱点就是它的竖直投影。 | 舱门、蓝色圆孔 | [egress.md](design/egress.md) §2.1 |
| **接引光柱** | egress beam | 从**中间出舱口**沿飞船自身竖直方向打到地面的浅蓝光柱。出口点 = 光柱落点；**回舱也在这里触发**。 | 光柱、传送光束 | 同上 §2.2 |
| **天体唱片机** | celestial record player · `musicbox/adapter/MusicBoxTurntableRig` | **舱内那台物理装置**：中心乐器（钢琴 / 琵琶，装进 Ø20 cm 球）+ 12 条立体轨道（11 cm 步长、1° 面量化）+ 铃铛 + 1.52 m 逻辑边界球。**2026-12-08 起这是「天体唱片机」唯一所指**；不要用它指平板 app。 | 唱片机、转盘、天体音乐盒（旧整称） | [celestial-music-box.md](design/celestial-music-box.md) §8 |
| **天体唱片** | celestial records · 平板 app（代码仍在 `musicbox/ui`，`app_musicbox`） | **平板上的那个 app**：左边收藏天体列表（图标 / 改名 / 眼睛开全息），右边唱片编辑（加曲 / 生成 / 删除 / 播放模式）。玩家在这里**做**唱片，不在这里听。商城「天体收藏卡」收下的天体就落进这里的收藏库。 | 唱片工厂（用户旧称）、唱片工作室（2026-12-08 名，2026-12-11 作废）、音乐盒、Music Box | 同上 §7 |
| **天体唱片文件** | celestial record · `.jpg` 多义容器 | 生成出来的那一个文件：合法 JPEG 封面 + 尾部追加的 `body.json` / `albedo.png` / 曲目 / 清单。**自包含**（拿到别的机器上也能显示与播放）。2026-12-11 起不再单称「天体唱片」（那个名字归平板 app）。 | 唱片、唱片文件、天体唱片（文件义，作废） | 同上 §5 |
| **异空间高度解耦** | heterotopic altitude decoupling | 驾驶舱离地 **5 m** 与飞船起落架接地高度是**两个独立量**，永不互相计算。两个 Stage 不共享高度基准。 | 5 m 悬停、飞船悬停高度 | [egress.md](design/egress.md) §1 |
| **飞船整机** | starship exterior · `starship_v1_rigged` | 出舱后看到的飞船外形（14.19 × 6.06 × 17.44 m，含起落架收放动画）。**只在 `ON_SURFACE` 加载**。 | 飞船底部（旧：只做圆盘）、飞碟 | [egress.md](design/egress.md) §1.3 |
| **虚拟形象** | avatar | ~~出舱后代表玩家的人偶~~。**2026-12-12 起已整体删除**（模型破损、影响舱外地表截图）：无网格 / 蒙皮 / 动画 / 随身光源。出舱移动改为**指点瞬移**（只画落点弧与光圈），手部手势独立于形象继续工作。 | 人偶、角色模型（历史） | [avatar-and-locomotion.md](design/avatar-and-locomotion.md) §0、[changes/2026-12-12-remove-avatar-model-point-teleport.md](changes/2026-12-12-remove-avatar-model-point-teleport.md) |
| **刚性手臂链** | rigid arm chain | ~~第一人称下替代蒙皮手臂的三段刚体~~。**2026-12-12 起随形象一并删除**（历史）。 | 手挂件、刚体手、骨架 IK（历史） | 同上 §3.4 |
| **藏头半径** | hide radius · `AvatarHeadVisibility.HIDE_RADIUS_M` | ~~头的显隐判据~~。**2026-12-12 起随形象一并删除**（历史）。 | 第一人称隐头、切换藏头（历史） | 同上 §3.4.2 |
| **全息移动** | Holoport locomotion | 摇杆推 / 手势指向 → 地面抛物线落点与光圈 → 松杆 / 确认瞬间把**世界平移**到落点。**2026-12-12 起是「指点瞬移」**：形象已删除，不再有"人偶走过去"这一步。 | 第三人称移动、摇杆移动、指点瞬移 | 同上 §2.3 |
| **世界平移** | world shift | 平台没有相机控制权（无 `CameraComponent`），所以"把视野挪到某处"一律实现为**把地表世界根平移过去**，人始终站在自己房间的地板上。出舱落点对齐与松杆后视角对齐都用它。 | 移动相机、传送玩家 | [egress.md](design/egress.md) §5 |
| **出舱门** | egress gate · `egress/EgressGate` | 出舱/回舱的**唯一控制接口**（`availability()` / `request(action)` + 状态流）。UI 只调它，不直接改状态机。 | 传送接口 | [egress.md](design/egress.md) §3.5 |
| **空间音频喇叭** | spatial audio emitter | 挂在舱内物体上的音源（`ObjectAudioComponent` / `AmbientAudioComponent`）。**当前没有任何音频素材，只记录设计意图，不实现。** | 音响、音源 | [navigation.md](design/navigation.md) §5 M5 |
| **托盘地形六边形** | console terrain hex · `cockpit/CockpitTerrainHex` | 中央仪表台**左托盘**上的一块六边形地形网格（外接圆半径 **7.4 cm**，与托盘圆面内切），画出船正下方那块足迹的地形：绿 = 可降落、红 = 太陡或太崎岖。**显示尺寸与真实足迹解耦**（横向归一化、纵向按最大起伏归一化到 14%）。2026-12-03 起**舱内只有这一处地形读数**：原先悬空 `(0, 1.25, −0.62)` 的圆形全息盘已删除（用户："悬空的额外降落地形显示面"）。 | 降落盘、地形圆盘、网格盘、六边形 | [landing-and-terrain.md](design/landing-and-terrain.md) §7.4.3 |
| **中央仪表台中间屏** | console screen · `CockpitConsoleScreenRig` | 附着在 `console.glb` 中间显示屏玻璃前的**平台托管面板**（`AttachmentPanel` + Compose，声明 930 × 796 dp、承载实体缩 0.5 ⇒ 0.372 × 0.318 m、**2.5 px/mm**），顶部三个标签页：信息 / 定位 / 自动驾驶。文字视觉由面板托管（红橙描边面板、矢量字、滚轮选条），指针用**平台指针**；点击由平台派发进 Compose 再折回 UV，与调试通道共用同一个命中函数。收起 = 把承载实体搬到 `y = −30 m`（面板不认 `isVisible`）。 | 中间显示屏附着屏、仪表台屏、驾驶台屏、中间屏平台面板 | [cockpit-console-screen.md](design/cockpit-console-screen.md) · [changes/2026-12-04-console-screen-platform-panel.md](changes/2026-12-04-console-screen-platform-panel.md) |
| **降落足迹** | landing footprint · `landing/LandingFootprint` | 三个起落架接地点构成的三角形的**外接圆**：飞船落地只由三点支撑，外接圆是"任意朝向下都必须整片平整"的最小范围。**2026-11-24 实测值：半径 4.0221 m**（`starship_v1_rigged.glb` 在 `LandingGear_Deploy` 末帧、1:1 米制）。旧 3.333 m 由 `hull_v1.glb` 按"站立高度 5 m"放大 14.40 倍得到，**整条作废**。 | 降落区、落地区域 | 同上 §7.4.3 · [egress.md](design/egress.md) §1.4 |
| **降落判定** | landing verdict · `landing/LandingSite.Verdict` | 足迹内 37 点最小二乘平面拟合后的三态判定：`READY`（≤ 30° 且残差 ≤ 3 m 且离地 ≤ 200 m）/ `TOO_STEEP` / `TOO_ROUGH` / `TOO_HIGH` / `NO_TERRAIN`。「降落」按钮的可用性**只由它决定**，界面不另算一份。 | 能不能落、降落条件 | 同上 |

### 6.1 设置平板与操作说明（2026-11-23，`P3-C7`）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **画质预设** | graphics preset · `GraphicsPreset` | 设置页的三档整体取舍（**流畅 / 标准 / 精细**），**不单独存状态**：点选等于同时写「星空贴图」与「注视分区」两项，反过来由这两项**推导**当前档；玩家手工改过任一项就显示「自定义」。映射：流畅 = 2K + 注视分区开、标准 = 4K + 注视分区开、精细 = 8K + 注视分区关（**模拟器上精细落 4K**，8K 约 134 MB 撑不住，KB C30）。 | 画质档位、性能预设 | [修改报告](changes/2026-11-23-settings-completion.md) §2.2 |
| **平板字号** | tablet text scale · `TabletTextScale` | 设置页的**三档**字号倍率（小 0.90 / 标准 1.00 / 大 1.15），只灌进 `Density.fontScale` 缩放 `sp`，**行高与卡片内边距（dp）不动**；两端夹住不绕回。 | 字体大小、UI 缩放（都会改变 dp，禁止） | 同上 §2.1 |
| **天体视界圈** | world horizon ring | 舷窗外那条标出「天体世界视界」的太空黄实线；设置项只决定**画不画这圈线**，**限速与强制退跃迁 / 超巡一律照旧**。 | 干扰圈（禁止，旧称指逃逸圈）、视界限速圈（混淆） | 同上 §2.3 · §10「天体世界视界」 |
| **操作说明** | help / operation guide · `HelpAppScreen` | 设置页「帮助 → 操作说明」进入的**独立一页**，按载体分六段（平板 / 驾驶台 / 导航 / 舷窗 / 舱内与窗外 / HUD 四面板）；返回回**设置页**。只写已实现的入口，**不写调试指令**与未接线的手柄能力。 | 帮助文档、教程页面 | 同上 §2.4 |

### 6.2 界面语言与本地化（2026-11-23，`P3-C8`）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **界面语言** | UI language · `AppLanguage` | 平板界面用哪份文案：**中文（`zh-Hans`）** / **English（`en`）**，存 `app.language`，**没有"跟随系统"档**（第三档会造出"选了一个没有完整译文的档"）。切换只换 `LocalContext` 的 `Configuration.locale`，**不重启进程**；日志与调试读数**不随它变**。 | 应用语言、Locale、系统语言（都不是同一个概念） | [修改报告](changes/2026-11-23-ui-localization.md) §2.1 |
| **平板界面文案** | tablet UI strings · `values/strings.xml` + `values-en/strings.xml` | 玩家在平板与 2D 默认窗口上**看得见的静态文字**（组名 / 控件名 / 按钮 / 空态 / 页脚 / 说明）。界面侧一律经 `tabletString(R.string.…)` 取，只有语言真正的两份译文。 | 硬编码中文、界面文字 | 同上 §2.3 |
| **领域读数** | domain readout | 领域层**拼好的文本**（`FlightTelemetry` 的位置链、`LandingReadout.statusText`、`routeReadoutText`、`WarpTransit.statusText`、星图状态行）。**当前只有中文**，且被 JVM 断言与日志共用；本地化必须先改成结构化数据，属 `P3-C8b`。**不要**把它与「平板界面文案」混为一谈。 | 状态文本、遥测文案 | 同上 §2.4 |

### 6.3 天文望远镜（2026-11-30 方案，**2026-12-02 已实现 S1–S4 + 观察画面 / 刻度 / 握筒**）

> 本节只登记**口径**，不代表已实现。完整定义、公式与表见
> [plans/2026-11-30-telescope-development-plan.md](plans/2026-11-30-telescope-development-plan.md) §1 / §5。

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **天文望远镜** | telescope · `telescope/` 包（方案） | 舱内墙边的一架折射镜装置：**五份拆件 + 一份带关节整机**（底座 / 叉架 / 镜筒 / 连杆 / 控制屏）；四个关节 = 方位轴 + 俯仰轴 + 连杆根部球 + 屏幕腕球。 | 望远镜设备、观星镜 | 同上 §2 |
| **屏幕握持** | `TelescopeScreenGrab` | 玩家握住屏幕来调它：位置被连杆长度约束、姿态只绕腕球心转；松手停在原处，不自动回位 / 不对准眼睛 / 不随方位轴转。 | 调屏幕、拖屏、自动对准（都不是） | 同上 §5.9 |
| **连杆视向** | `armDirection` (u) | 根部球心指向腕球心的单位向量；静止 `u0 = (0.7063, 0.0482, 0.7063)`，模长恒 `0.2904 m`。 | 悬臂方向、连杆朝向 | 同上 §5.9 |
| **连杆约束球面** | arm constraint sphere | 以根部球心 `(0.0925, 1.105, 0.015)` 为球心、连杆长为半径的球面；屏幕只能落在它上面。玩家口语的"弧面"。 | 弧面、球面行程 | 同上 §5.9 |
| **腕关节角** | `qW` | 屏幕相对连杆的旋转，轴心 = 腕球心；屏幕姿态只由它决定。 | 屏翻转角、屏手腕 | 同上 §5.9 |
| **屏幕静止姿态** | `R0` | 资产常量 `RotY(+168°) · RotX(+23°)`；整机里挂在 `Screen` 网格节点，拆件路线由代码乘上。 | 屏初始朝向、屏 168° | 同上 §2.2 |
| **球冠舷窗** | spherical cap porthole | 外凸球面玻璃，**球心在望远镜转轴上**、半径 = 转轴到窗缘距离。与普通舷窗是两种几何（现有 `PortholeSolid` 只做平面挤出）。 | 凸面窗、球面窗 | 同上 §5.1 |
| **入瞳** | entrance pupil | 物镜（口径 0.190 m）。**决定窗要开多大的是它，不是玩家眼睛** —— 窗框不是视场光栏。 | 物镜、镜头 | 同上 §5.1 |
| **逻辑视向 / 物理视向** | `logicalAxis` (θ) / `physicalAxis` (φ) | θ 驱动**画面**（合成采样），φ 驱动**镜筒网格**。两者差 `Δ` 决定死区行为。 | 视线 / 镜筒朝向 | 同上 §5.5 |
| **指向死区** | mechanical deadband | `Δ < 0.5°` 时镜筒**完全不写** `TransformComponent`；0.5° 对应前端位移仅 4.8–6.2 mm。 | 死区、回差 | 同上 §5.5 |
| **虚拟相机前移** | virtual camera forward dolly · `d_v` | 放大的本体：`d_v = (d + 0.147)/M`；`M = 1` 时相机正好在**目镜处**。画面 = 求值"`d_v` 处、视场 `F` 的锥里有什么"。**不是**按档换内容表。 | 光学变焦（不是）、语义缩放 | 同上 §5.3 |
| **捕获相机** | `SceneCaptureComponent` · `TelescopeCaptureRig` | 平台真正的离屏相机：挂在实体上、前向是实体局部 **+Z**、输出渲染贴图。望远镜用它把"前移后的锥"直接画出来；前移量在**代理空间**取 `D_proxy / M`，不是物理 `d_v`。与"合成采样"是同一件事的两种实现（前者主路、后者退路）。 | 第二相机、离屏相机、截图相机（都不是"屏幕截图"） | KB [06-api-surface.md](knowledge-base/pico-emulator/06-api-surface.md) §7.7 |
| **视场 / 连续倍率** | `fieldDegrees` (F) / `magnification` (M) | `F = 30°/M`，`M` 连续（右条刻度对数映射 `M = 3000^f`，`f ∈ [0,1]`）。读数上的 30°/10°/3°/1°/0.3°/0.1°/0.01° 只是采样台阶。`F < 0.1°` 已过衍射极限：镜筒不转、无新星点、点源变 Airy 斑（半径 0.1035/F px）。 | 倍率档、视场档、空放大 | 同上 §5.4 / §5.10.3 |
| **目镜观察画面** | `TelescopeImageRig` · `TelescopeEyepieceView` | 目镜孔内的圆形像面（`r = 0.018 m`，沉在眼杯顶下 **4 mm**；孔深 106 mm / 内径 36 mm ⇒ 接收角 `atan(18/4) ≈ 77°`）。眼睛到眼杯顶 `≤ 0.75 m` 全显、`≥ 1.20 m` 全隐，中间线性淡入。画法见 `TelescopeImageStyle`（核心软边 + 光晕 + 星芒），**不含任何准星 / 文字**。 | 目镜画面、孔内画面 | 同上 §5.3 / §5.10.1 / §5.10.2 |
| **支架屏刻度** | `TelescopePanelControl` · `TelescopePanelLayout` | 支架屏上三块可滑区域：左=俯仰、下=方位、右=倍率（对数）。满行程 `2θ_max/M`；每格再乘 `8/112`（竖）/ `8/186`（横），所以两条刻度的每格角度不同。 | 屏幕滑条、刻度带、齿轮比 | 同上 §5.10.3 |
| **镜筒握持** | `TelescopeTubeGrip` · `TelescopeTubeGripRig` | 左右手握持键按住、手离镜筒轴线 ≤ `0.20 m × s` 即可直接转向；限位 = 指向锥 `θ_max`；**松开即锁定当前角度**。与握屏共用同一个按键，按距离仲裁。 | 握镜筒、抓筒、手动转向 | 同上 §5.10.4 |
| **安装组合** | `TelescopeMountScale` · `s` | `s = (眼高 − 0.10)/1.600`，整机 / 转轴高 / 窗心高 / 窗半径 / 球冠**共用一个 s**，改 s 必须原子重算。 | 缩放档、自适应大小 | 同上 §5.2 |
| **可达层级** | `TelescopeReach` | 望远镜能解析到哪一层，**只由** `childrenOf` / `isDockingTerminal` 决定；「开启虚拟天体」关掉就走不进星系内部。 | 可进入层级、解锁层级 | 同上 §5.6 |
| **配方版本** | `PROCEDURAL_RECIPE_VERSION` | 程序化宇宙的算法版本号（初值 1）。**不存 seed**（seed = `fnv1a64(id)` 纯函数），只记 `(id, recipeVersion)`。 | 种子版本、生成版本 | 同上 §5.7 |

---

### 6.4 舱内多媒体与系统显示屏（2026-12-06 新增；2026-12-07 **已实现并升级为浏览器**）

> 本节只登记**口径**。平台侧事实（窗口拖动/缩放/最小化/关闭的语义、
> 视频播放的两条通道与投影）见 [KB 07](knowledge-base/pico-spatial-runtime/07-window-and-video.md)；
> 播放器载体见 [design/media-player-app.md](design/media-player-app.md)，
> 浏览器现行设计见 [design/multimedia-browser.md](design/multimedia-browser.md)。

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **多媒体 App** | media app · `tablet/media/`（拟） | 平板首页上的**一个入口**（与驾驶 / 舷窗 / 导航 / 设置并列）。点它才产生「系统显示屏」；它自己不是播放器。 | 播放器、视频 App、浏览器 | [media-player-app.md](design/media-player-app.md) §3 |
| **系统显示屏** | system display panel · `MediaScreenRig`（拟） | 点开多媒体 App 后出现在玩家前方的**一块 2D 系统窗口**（Planar `WindowContainer`），带系统标题栏，因此拖动 / 缩放 / 最小化 / 关闭都由系统提供，不由我们自绘。 | 屏幕、播放器面板、系统窗口 | 同上 §3.2 |
| **播放器控制条** | player control bar · `MediaControlBar`（拟） | 挂在**系统显示屏下方**的一组**功能按钮**（播放 / 暂停 / 进度 / 音量 / 沉浸切换 / 隐藏 / 关闭）。走 `Toolbar`（Augment）而不是叠在 3D 画面上，避免 2D 压在 3D 上被遮住。**只装功能按钮**；窗口的拖动与缩放由系统 chrome（标题栏 / 边缘把手）提供，不在控制条内。 | 控制栏、按钮条、Augment | 同上 §3.3.1 |
| ~~**屏下抓手点**~~ | ~~grab dots~~ · **已停用（2026-12-06 同日）** | 曾计划在系统显示屏**下沿**自绘一排小圆点当拖动 / 缩放把手（`Augment`）。**不做**：① 系统 chrome 已提供拖动（标题栏）与缩放（窗口边缘）；② SDK 里没有这种组件；③ **没有窗口位姿 API**，自绘的点拖不动窗口。作废理由与证据见 [media-player-app.md](design/media-player-app.md) §3.3.2。 | 抓取小球、把手点、控制点 | 同上 §3.3.2 |
| **平面播放** | flat playback | 视频贴在一块平面网格上（`MeshResource.createVideoPanel`），左右眼同图或按 SBS/TB 拆半。 | 2D 播放、窗口播放 | 同上 §3.4 |
| **沉浸播放** | immersive playback | 视频贴在**球 / 半球内壁**，玩家在里面转头看（180°/360°）。与平面播放是**同一个播放器**的两个载体，不是一个新模式套另一个。 | 全景模式、VR 播放、全屏 | 同上 §3.4 |
| **多媒体浏览器** | media browser · `TabletAppId.MEDIA` · `browser/` | 平板首页上的入口（2026-12-07 起）。点开在玩家眼前展开**系统显示屏里的浏览器窗口**，视频播放只是其中一种形态（`BrowserMode.PLAYER`）。旧名「多媒体 App / 多媒体」只用于读旧文档。 | 多媒体 App、视频 App、播放器 | [multimedia-browser.md](design/multimedia-browser.md) §1 |
| **流媒体播放（标签）** | streaming media tab | 浏览器首页标签行里的**第一个标签**，永远在第一位、不可删除 / 替换。点开是原生页：本机视频 + SMB + WebDAV。 | 视频页、片库、首页标签 | 同上 §5 |
| **网页视频接管** | web video takeover | 页面负责发现 `<video>` 的地址，我们用自己的播放器**按同一地址重播**；网页像素本身不搬。只在用户点浮层按钮时发生，默认仍用网页自己的播放器。 | 抓网页画面、投屏、剥离视频 | 同上 §6 |
| **浮层按钮（3D / 180° / 全景）** | takeover buttons | 内置扩展贴在网页视频边上的三个按钮（3D / 180° 3D / 全景）。视频占视口不足 8% 时不出现；`blob:` / `data:` 源不给按钮并显示原因。 | 悬浮按钮、三个按钮、投影按钮 | 同上 §6 |
| **隐藏（窗口）** | hide / minimize | 系统标题栏的**最小化**：窗口进后台、**不销毁**，`ON_PAUSE → ON_STOP`；再打开 `ON_START → ON_RESUME`，播放位置与 Compose 状态都在。**不是**关掉播放器。 | 关闭（错）、退出、后台 | 同上 §3.5 |
| **关闭（窗口）** | close | 系统标题栏的**关闭**：窗口销毁，`ON_PAUSE → ON_STOP → ON_DESTROY`；播放器在这里释放，下次打开是全新的 `ON_CREATE`。 | 隐藏（错）、最小化、退出应用 | 同上 §3.5 |

---

### 6.5 抓握语义（2026-12-07 新增）

抓握动作统一是**手保持握拳**（`HandGesture.FIST`）。两种语义的差别是"什么时候算抓住 / 松手后留在哪"。

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **即时抓握** | instant grab · `GrabMode.INSTANT` | 握拳且手与部位**几何重叠**，当帧抓住；只驱动该部位的功能（摇杆四向偏转 / 推杆前后 / 平板跟手）；松拳立刻放开。**不移动整件**。 | 直接抓、即时抓取 | [grab-interaction.md](design/grab-interaction.md) §2 |
| **自锁定抓握** | self-locking grab · `GrabMode.SELF_LOCKING` | 握拳且手与部位重叠**连续 3 s** 才抓住整件（这 3 s 是"解锁"）；抓住后整件平移 + 旋转；松拳锁定在放下时的位姿，直到下次再握满 3 s。 | 长按抓握、锚定抓握（旧分类名）、锁定抓握 | 同上 §3 |
| **抓握部位** | grab part · `GrabPart` | 一个物体上可被抓的**面**，不是整个物体：摇杆有「杆（即时）」与「底座（自锁定）」两个部位。清单唯一来源是 `interaction/GrabCatalog`。 | 抓握点、抓握区 | 同上 §4 |
| **抓握确认进度** | grab progress | 自锁定抓握 3 s 的 `0..1` 计时；中途松拳 / 换部位即清零重来（防止"每件各握 1 s 攒满 3 s"）。 | 长按进度、蓄力 | 同上 §3 |
| **校准握持** | grip calibration · `GrabCalibrationHost` | 设置页里按物体 × 抓握类型单选，用食指手势点这件抓握区的八个顶点。八点收拢后给该部位记一个房间平移，抓握判定减去它。平移不跟物体偏航转。 | 标点校准、抓握校准 | [grab-interaction.md](design/grab-interaction.md) §4.5 |

---

## 7. 背景天空与天体渲染

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **天球** | sky sphere | 见 §1。 | 背景天空球、背景球、背景壳 | [universe-visuals.md](design/universe-visuals.md) §6.2 |
| **天球半径** | sky radius · `skyRadiusM` | **产品值 10 m**（`PORTHOLE_SKY_RADIUS_M`，2026-11-05 定档，按现行代码）。60 km / 20 km 的放大方案挂在 **V3 深度精度**上（远平面已由 KB C69 证明**不是**门槛），未定档。 | 背景壳半径 | [universe-visuals.md](design/universe-visuals.md) §2.1 |
| **天球跟眼** | sky follows eye | 每帧把天球根平移到眼睛位置。**太空段**：只平移、不随位置改变星的方向（惯性参照系）；**表面段**：平移之外还必须按**当地天顶**旋转（见 **地面天空**），否则走动时星空相对地平线不动。 | 跟眼 | [sky-backdrop-and-approach.md](design/sky-backdrop-and-approach.md) §2<br>[changes/2026-11-17-ground-sky-and-airless-stars.md](changes/2026-11-17-ground-sky-and-airless-stars.md) §2.1 |
| **天空剖面** | sky profile · `SkyProfile` | 窗外那片天属于哪一档：`HOME`（母星系档，程序化天球）/ `VOID`（团外虚空）/ `PROCEDURAL`（别的星系的程序化档）。 | 天空档位、**照片档**（2026-11-13 之前的叫法，那时底图是 ESO 照片） | [universe-visuals.md](design/universe-visuals.md) §2 |
| **天空交接** | sky handoff | 换剖面时的"闪光遮挡 → 换底 → 揭盖"五态机，避免闪一帧旧图。 | 背景切换 | [sky-backdrop-and-approach.md](design/sky-backdrop-and-approach.md) §1 |
| **闪光遮挡** | sky cover | 以眼睛为心的 0.92R 加法球壳，在换天空时盖住接缝。 | 闪光壳 | 同上 |
| **银河带** | milky way band | 全景贴图里的银河结构；**不透明**，会挡住其后的东西。 | 银河、银河带球 | [universe-visuals.md](design/universe-visuals.md) §6.5 |
| **星点** | star points | 星表驱动的几何亮星（HYG ≤6.5 等，8,920 颗）+ 贴图星点。 | 星星、星点层 | [star-catalog.md](astronomy/star-catalog.md) |
| **深空天体** | deep-sky bodies | 星系 / 星云 / 星团 / 星系团，2,068 个（OpenNGC + Abell）。 | 深空、DSO | [deep-sky-catalog.md](astronomy/deep-sky-catalog.md) |
| **天体 impostor** | body impostor | 远域天体的"实心圆面 + 外发光"代理贴片。 | 代理、贴片、billboard | [universe-visuals.md](design/universe-visuals.md) §6.7 |
| **星系光点** | galaxy point | **窗外**星系在角径 < 3 px 时的画法：一个带色调的各向异性高斯（早型偏黄红 / 晚型偏蓝白）。与沙盘上的「星图光点」不是一件事。 | 星系小点 | [galaxy-model-and-approach.md](design/galaxy-model-and-approach.md) §1 |
| **星系贴片** | galaxy sprite | 3 px ≤ 半角 < 6° 的星系：用子项目的星系生成算法离屏烘一张小图，贴在正对摄像机的四边形上。**不是**「天体 impostor」（那是实心圆面 + 外发光）。 | 星系 impostor、billboard 星系 | 同上 §1 |
| **星系点云模型** | galaxy point-cloud model | **只有跃迁目标**（或半角 ≥ 6°）才升级到的三维表示：底盘贴片（弥散光 / 尘埃 / 核球）+ 5–6 k 颗点云，一次建件、靠**原地放大**（距离恒定）逼近到贴脸。 | 星系 3D 模型、星系模型 | 同上 §2 |
| **光斑遮挡** | glow occluder | 逼近期盖在目标位置的程序化径向加法贴片，遮住模型第一次出现的接缝；随后变暗消失，露出模型。**不是**「闪光遮挡」（那是换天用的加法球壳）。 | 光斑、遮挡光斑 | 同上 §3 |
| **光晕面片** | glow quad | 发光天体外围的加法面片，**必须正对摄像机**。 | 光晕、glow | 同上 §6.12 |
| **系内天体** | system bodies | 当前行星系内的恒星、行星、矮行星与卫星（随跃迁抵达而换一批）。 | 体系内天体 | 同上 §2.3 |
| **行星** | planet · `PlanetKind.TERRESTRIAL / SUPER_EARTH / ICE_GIANT / GAS_GIANT` | 绕中心天体转、**能清空自己轨道附近**的天体。程序化生成器产出的**只有行星**，按半径分四档（<1.5 / 1.5–2.5 / 2.5–6 / ≥6 R⊕）。 | 星球（口语可，正文不用） | [universe-generation.md](design/universe-generation.md) §3.3 |
| **矮行星** | dwarf planet · `PlanetKind.DWARF_PLANET` / `WarpTargetKind.DWARF_PLANET` | 绕太阳转、质量够大近似球体、但**没清空轨道附近**的天体（谷神星 / 冥王星 / 妊神星 / 鸟神星 / 阋神星）。**是天文学分类，不是尺寸分类**：谷神星 0.074 R⊕ 按半径会被判成岩石行星，所以只能显式标出；生成器永不产出这一档。可锁定、可着陆（走岩质地表链）。 | 小行星（禁止）、微行星（禁止）、第九大行星（禁止） | [ADR-0018](architecture/ADR-0018-seeded-celestial-sources.md)、`universe/SolarSystem.kt` |
| **卫星** | moon · `Moon` / `WarpTargetKind.MOON` | 绕某颗行星运行的天体（太阳系目前只有月球，绕地球）。中心 = 母行星中心 + `r·[cos φ, 0, sin φ]`（确定性方位角、在黄道面内，不做真实轨道相位）。**可锁定、可着陆**：走与岩质行星同一条地表链，地貌由种子 `celestialBodySeedOf("<系统>/moon/<卫星名>")` 决定，无大气外壳；不画绕主星轨道线（`isPlanetLike=false`）。 | 月亮（禁止指代任意卫星）、月球（只指这一颗） | [ADR-0018](architecture/ADR-0018-seeded-celestial-sources.md)、[卫星报告](changes/2026-11-10-moon-body-and-seeded-surface.md) |
| **中心天体** | center body | 行星系里被绕转的那颗（恒星 / 中子星 / 黑洞 / 白矮星）。 | 主星（仅恒星时） | [universe-generation.md](design/universe-generation.md) §2 |
| **恒星眩光**（`恒星光斑`） | star glare · `StarGlare` / `StarGlareModel` | 发光中心天体在眼底形成的**圆形平面光源**：半角 `Θ = √(θ² + G²)`、亮度 `(G/Θ)²`（光通量守恒 ⇒ 越近越大越暗）；恒星角径到 2° 交给 3D 恒星球时淡出。`G = 0.8°` 是眩光下限半角。**不是**恒星球本体，也**不是**「光晕面片」（那张永远正对摄像机、不随距离变亮变暗）。 | 光源、恒星亮斑、billboard 光源 | [universe-visuals.md](design/universe-visuals.md) §6.7.3 |
| **主星** | primary star | 中心天体是恒星时的叫法；不是恒星的场合**只能用"中心天体"**。 | 太阳（禁止） | 同上 |
| **注视锥 LOD** | gaze-cone LOD | 以**每扇窗的外法线**为轴、±2° 回滞、0.4 s 停留，决定窗内天体渲染到多细。 | 锥 LOD | [ADR-0012](architecture/ADR-0012-gaze-proxy-lod.md) |
| **活跃度档（A / B / C）** | window activity tier · `WindowActivityTier` | 按**平滑后的注视方向**给整扇窗判档：`GAZE`（A，全效果）/ `PERIPHERAL`（B，Portal 照开、星尘重烘降到 **10 Hz**、曲壳带窗面按双条件节流）/ `DORMANT`（C，关 Portal、停星尘重烘、只留事件逻辑）。与「注视锥 LOD」不同：那个按**窗法线**管窗内天体细节，这个按**注视方向**管整扇窗的内容档（A 全效果 / B 星尘降频 / C 停渲染）。**眼位不可信时不判档**：头姿源没起来 / 平台零值占位时全部窗按 A 档，读数打「分级停用」（强制档例外）。**恢复判档有 0.4 s 防抖**：下降沿（→ 不可信）立即生效，上升沿要连续可信满 0.4 s；读数分三态 `眼位=可信` / `眼位=不可信` / `眼位=恢复防抖中 x.xx/0.40 s`，注入入口 `render trust drop`。 | 视锥裁剪、舷窗休眠、渲染分级 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §6.4 |
| **注视分区** | gaze partition | 玩家设置项（默认**关**）：开着时把"注视区"内判 A 档、注视区外到 69° 之间判 B 档。关闭时 69° 内一律 A 档。 | 注视点内容分级、分级渲染 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §3.4 |
| **注视区半角（P/2）** | gaze half angle · `gazeHalfAngleDeg` | 注视区**全角 P 的一半**，可调 **5–30°**、步长 0.5°。无眼动时默认 **15°**（全角 30°）、有眼动时 12°（未接入）。 | P 值、注视区半径 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §3.3 |
| **R 度** | margin angle | 头前向视锥**之外**再放宽的角度（现行 **10°**），即"进到这个范围才开始渲染"。判档上限 = 半 FOV + R + 双眼余量 = **69°**。 | 视锥余量、边缘角 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §6 |
| **世界内容档** | world content tier · `WorldContentTier` | 六扇窗共用同一个宇宙之后，天球 / 星点 / 晕圈只能**整层**降。`FULL`（全量）/ `LIGHT`（星点星等限额 4.0、晕圈关）。进 `LIGHT` 要「无 A 档窗且有 B 档窗」连续 **1.0 s**，回 `FULL` 是**当帧**。 | 整层降配、低配星空 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §6.5 |
| **曲壳带窗面** | T2 surface view quad | T2 带里每扇窗把窗外曲壳带烘成一张 128 px 级的小图再贴到窗面上。**外周窗**按「≥400 ms 且 ≥2 帧」双条件节流。**它是宇宙世界内的过渡档载体**（2026-11-21 澄清）：R-T3-1 禁止的是"把世界画在玻璃上"，不是"宇宙世界里存在四边形"；碰撞与落点永远读 `TerrainHeightField`，近域世界由 **T3 地形块**（`ChunkMesh`）承担。档位必须打日志。 | 窗面贴图、T2 窗面、窗面四边形 | [ADR-0017](architecture/ADR-0017-tiered-activity-rendering.md) §6.5<br>[landing-and-terrain.md](design/landing-and-terrain.md) §0.1 / §10.2<br>[changes/2026-11-21-design-review-rulings.md](changes/2026-11-21-design-review-rulings.md) §2.1 |
| **太空绘制尺度** | space draw distance · `spaceDrawDistanceM` | **未进入表面接管带之前**窗外太空内容的可见极限，能力门槛 **≥ 1e12 m**（KB C69 实测）。是"放到那么远不被裁"的能力证明，**不是**产品摆放距离（太空层天体实际在 10 m–9 km 量级）。**任何地形精度理由都不许降低它**。 | 太空视距、可见极限、远平面门槛 | [changes/2026-11-17-space-vs-ground-draw-distance.md](changes/2026-11-17-space-vs-ground-draw-distance.md) §2.1 |
| **表面接管带** | surface handover band · `surfaceHandoverBand` | 从**太空绘制尺度**平滑过渡到**地面绘制尺度**的张角区间 `θ_space ≤ θ < θ_ground`，现行与 **T2 曲壳带（60° 起）重合**，不新增起点阈值。由高度 / 张角算，**与大气无关**：无大气天体同样适用，大气只是这一段里的额外表现。 | 地面高度界限；**旧口语「视界」已停用**（现在「视界」专指 §10 的**天体世界视界**） | 同上 §2.1–§2.3 |
| **地面绘制尺度** | ground draw distance · `groundDrawDistanceM` | 接管完成后的地形视距 = `min(1.2 × D(h), 40 km)`（`k = 1.2`，2026-11-17 拍板），**每帧由 `h` 重算**。判据 **≥ 地平线距离**（否则地平线外露出"世界尽头"）。**这一档允许、而且必须**为地面精度缩水。`k = 1.2` 的 40 km 上限只支撑到 **h = 87 m（θ ≈ 89.70°）**，不能直接取 T3 分带入口 85°（那时 h = 24.3 km、地平线 557 km）。**它是"从眼睛算起、地面画多远"的距离，不是摄像机高度** | 地面视距、地形视距、远壳、**摄像机高度**（禁止） | 同上 §2.3 |
| **参考天空球** | sky reference sphere · `SkyReference` | **该天体所在位置**的宇宙天空辐亮度（方向函数 + 星表 + 深空），**不直接作为画面**。在太空段它就是窗外那片天；在表面世界它是"地面天空"的**数据源**。**一颗天体一张**：星系侧重烘阈值 0.30 kpc 与天体周长差 13 个数量级，走到天体任何地方都不需要重烘 | 太空天空球（禁止：把实体当数据） | [changes/2026-11-17-ground-sky-and-airless-stars.md](changes/2026-11-17-ground-sky-and-airless-stars.md) §2.4 |
| **地面天空** | ground sky · `GroundSky` | 以**当地天顶**为极、仰角 ∈ [−1.5°, 90°] 的半球表现，内容取自**参考天空球**。朝向 = `StageFromENU ∘ ENUFromBody ∘ BodyFromSky`，**每帧转基**。无大气天体 = 星空（不纯黑）；有大气天体 = 散射 + 星空（靠近地平线渐亮属散射） | 天空盒、天球（指那层容器时） | 同上 §2.3 / §2.5 / §2.9 |
| **空气透视层** | air dome · `AirDomeMesh` / `AerialPerspective` | **T3** 里"云前面那段空气"的独立球层：顶点色 = 该仰角的**天空份额 RGB + 消光 α**，基色 = 当帧地平线色 ⇒ 远处云被洗向天空色，而**空白天区逐像素不变**（恒等性质；前提是与天穹同一套球面剖分）。半径份额 **0.25**（在云团粒子之内、地形之外）。 | 雾穹顶（禁止）、霾层（禁止）、大气雾（禁止） | [changes/2026-11-28-aerial-perspective-air-dome.md](changes/2026-11-28-aerial-perspective-air-dome.md) |
| **体积云** | volume cloud · `VolumetricCloud` | 有大气天体在**地表段**上空的 raymarch 云层（真机版；模拟器版降级为 2D 程序化云）。与「云量」(`cloudCoverage`，指 T2 球面外观配方里的平面云覆盖度) **不是**一回事。 | —— | [changes/2026-11-18-real-solar-system-and-black-hole-test.md](changes/2026-11-18-real-solar-system-and-black-hole-test.md) |
| **云穹顶** | cloud dome · `CloudDomeMesh` / `CloudDomeShading` | **T3 模拟器版**的云载体：以眼位为心、按仰角剖分的网格，`CloudDomeShading` 在 CPU 上沿视线步进同一份云场，把**不透明度 + 自阴影亮度**烘进顶点色，配透明混合的 `UnlitMaterial`。它的分辨率上限 = 顶点格（方位 `DOME_VERTEX_FOOTPRINT_RAD` ≈ 2.8°、仰角近地平 0.45° / 12° 以上 3.6°），边缘能否再软取决于采样方式（见 `design/tellux-reference-analysis.md` §7 C5）。**不是**「体积云」（真机逐像素版）、**不是**「贴身云团」（粒子）。 | 体积云（泛指）、云层穹顶、天空盒云 | [design/tellux-reference-analysis.md](design/tellux-reference-analysis.md) §4 |
| **气候档** | surface climate · `SurfaceClimate` / `SurfaceClimateRules.of` | 决定一颗天体**外观走哪一档**的判据：`TEMPERATE`（类地）/ `ARID`（冷或热、无液态水，走 `MARTIAN`）/ `CLOUDED`（反照率 ≥ 0.55 的厚云）/ `AIRLESS`（无大气）。由「有大气 + 反照率 + 平衡温度」三个**既有物理量**判定，不引入生成参数，所以同一颗天体在任何会话里都是同一档。**不要与「有没有大气」混用**：火星有大气但属 `ARID`。 | 外观档、生物群系档（禁止） | [bugs/BUG-0132](bugs/BUG-0132-mars-rendered-with-earth-template.md) · [changes/2026-11-18-surface-climate-and-terrain-takeover-gate.md](changes/2026-11-18-surface-climate-and-terrain-takeover-gate.md) §2.1 |
| **天体基准姿态** | body sky orientation · `BodySkyOrientation` | 把**天体固定系**映到**参考球基**的纯旋转，由 `BodyScale.seed` 确定性派生（同一天体任何会话同一姿态）。**叙事用**，不是真实自转轴；天体自转引起的时间变化不覆盖 | 天体自转轴 | 同上 §2.8 |
| **表面角位移** | surface angular travel · `surfaceAngularTravelRad` | 玩家在球面上的角位移 `σ = s/R`（弧度）；**地球走 111.2 km = 1°，1 km 小行星走 17.5 m = 1°**。星空相对当地地平线的转角**就等于它**，与天体半径无关 ⇒ **阈值必须用角度，不能用米** | 行走距离、位移米数（当阈值用时） | 同上 §2.2 |

---

## 8. 天体尺度分带（近距离渲染）

| 统一名 | 条件（半角 θ） | 画什么 | 碰撞 | 详见 |
| --- | --- | --- | --- | --- |
| **T0 远域贴片** | `θ < 12°` | impostor 圆面 + 光晕 | 无 | [landing-and-terrain.md](design/landing-and-terrain.md) §2 |
| **T1 球面代理** | `12° ≤ θ < 60°` | 低模球（icosphere L4/L5），角径与相位保真 | 无 | 同上 |
| **T2 曲壳带** | `60° ≤ θ < 85°` | 球面分块低频壳 + 真 3D 地形块（2026-11-17 起；窗面贴图只作兜底） | 无 | 同上 §10.2 |
| **T3 地形带** | `θ ≥ 85°` | 真实分块地形（`ChunkMesh`）+ 片元光照（GPU 优先） | **解析高度场** | 同上 |
| **T4 落地 / 出舱** | `h ≤ 5 m` | 5 m 悬停俯瞰；出舱后在虚拟地表行走 | 同上 | 同上 |

> **半角**公式：`θ(h) = asin(R / (R + h))`；反算 `h(θ) = R · (1/sinθ − 1)`。
> 分带判据一律用**张角**，不用绝对高度——这样小天体与巨行星自动成立。

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 | 详见 |
| --- | --- | --- | --- | --- |
| **地形接管闸门** | terrain takeover gate · `TerrainTakeoverGate.canTakeOver` | 进 T3 之前的**内容就绪**判据：已上屏块数 ≥ `min(9, 计划块数)`（9 = 最内环 3×3）。不通过时**不**写 `terrainOwnedBody`、**不**隐藏 T1/T2，本帧继续画 T2 曲壳带，并打一行 `T3-GATE 退：地形未就绪`。为什么要它：36 块地形是分帧异步建的（ANR 修复的后果），交权早于就绪会让整窗只剩星点。 | 接管判据 | [bugs/BUG-0133](bugs/BUG-0133-t3-takeover-before-chunks-ready.md) |
| **地平线图** | horizon map · `HorizonMap` | 玩家周围 **4096 m × 4096 m**（512×512、8 m/纹素）的**地平线仰角**栅格：每个纹素每个方位存"朝该方向看出去，地形能挡住的最大仰角"，8 个方位分装 2 张 `RGBA8` 贴图。片元按自身水平位置取 2 个方位、按太阳方位插值、与太阳仰角比较得阴影项。**存仰角不存高度**：省掉高低字节拆分的插值条带，且"取不到 = 0 = 无遮挡"。覆盖半径**必须等于**地形实际绘制范围，否则会出现没有山的山影。 | 视界图、skyline 贴图、遮挡图（旧稿） | [terrain-horizon-shadow.md](design/terrain-horizon-shadow.md) §2 |
| **地形自阴影** | terrain self-shadow | 地形自己挡太阳形成的明暗，判据是「太阳仰角 vs 地平线仰角」。**只乘直射项**，不乘环境光（山影里不是全黑）。与 **假 AO**（`TC 假AO`，只看 8 m 局部起伏，与太阳无关）和 **微法线**（0.6 格细节法线）是三件事。 | 阴影贴图、shadow map（禁止：那是深度图方案，本项目不用） | 同上 §4 |

### 8.0 地貌类型（2026-11-23，`P2-B5`）

| 统一名 | 英文 / 代码 | 一句话定义 | 不要写成 | 详见 |
| --- | --- | --- | --- | --- |
| **地貌** | landform · `LandformKind` | 地面**长成什么样**（坑 / 谷 / 锥 / 丘），与"形状从哪来"（程序化频带 / 真实 DEM）正交。四类：**陨石坑场** `CRATER_FIELD` · **峡谷** `CANYON` · **火山** `VOLCANO` · **沙丘** `DUNE` | 地形类型、地貌纹理（它改几何不改反照率） | [landing-and-terrain.md](design/landing-and-terrain.md) §5.2.7 |
| **地貌成形器** | landform shaper · `TerrainLandformField` | 一组 `LandformRecipe` 的求值器：`球面方向 + 足迹 → 天体振幅的比例`。契约三条：纯函数、零分配、没有地貌时精确返回 `0.0` | 地貌生成器（生成器是"怎么变成几何"那一步，只有 `TerrainHeightField`） | 同上 |
| **地貌巡测** | landform survey · `LandformSurvey` / `[地貌巡测]` | 2048 个 Fibonacci 球面点上的**可断言统计量**：覆盖占比 / 峰 / 谷 / 均值 / 糙度（高差谱的粗代理）。同种子同数字 ⇒ JVM 单测钉死，日志一行/天体 | 地貌采样、地貌统计（都不够具体） | 同上 |
| **地貌闸门** | landform GPU gate · `supportsGpuPath` 的地貌分支 | `planetSurface.glsl` 里没有四类公式 ⇒ **地貌还看得见时拒绝 GPU 接管**（足迹 < 特征尺度 / 0.6）。日志 `地貌闸门(特征 Xm，足迹 Ym)` | 地貌 LOD（那是淡出规则）、地形接管闸门（那是 T3 就绪判据） | 同上 |

### 8.1 深度分辨档（按距离）

深度量子随距离按 `q ∝ z²` 退化（实测，见 KB `pico-emulator/06-api-surface.md` §4.0.6 / §4.0.7）。
下表是**可分辨的前后间隙**，与"看得见多大的起伏"是两个量（后者由像素足迹决定）。

| 统一名 | 距离段 | 该段内的深度量子 | 典型用途 | 详见 |
| --- | --- | --- | --- | --- |
| **毫米档** | **0–30 m** | 0.03–0.5 mm | 贴地薄壳让位、近带常驻、接触判定；**不承诺"看得见 1 mm 起伏"** | [millimeter-tier.md](design/millimeter-tier.md) §4.1 |
| 亚米档 | 30 m–1 km | 0.5 mm–1 m | 座舱仪表、手柄、贴地薄壳外层 | 同上 §4.1 |
| 米档 | 1–4.65 km | 1–25 m | 地形块之间的前后、站在地表的物体 | 同上 §4.1 |
| 公里档 | 4.65–40 km | 25 m–2.5 km | 只分"大块"；40 km 是靠深度分前后的上限 | 同上 §4.1 |

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 | 详见 |
| --- | --- | --- | --- | --- |
| **深度量子** | depth quantum · `quantumM` | 该距离上"一个深度单位"对应多少米；小于它的一对表面无法靠深度缓冲分前后。 | 深度精度 | [millimeter-tier.md](design/millimeter-tier.md) §4.1 |
| **薄壳让位** | thin-shell let-off · `requiredNormalOffsetM` | 贴地薄壳沿地表法线相对地表让开的最小距离；**沿视线**的深度差才是判据（掠射时法线让位更大）。 | 深度偏移 | 同上 §3.1 |
| **薄壳审计** | shell audit · `auditShell` / `ShellAudit` | 拿某层薄壳**实际用**的让位去对契约：判"合规 / 让位不足（含差额）/ 本就不该画"。入口 `surface mm used <毫米>`。 | （无） | 同上 §4.4 |

### 8.2 天体表面导航读数（`navigation/SurfaceGeography.kt` · `navigation/SurfaceAttitude.kt`）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **表面纬度** | surface latitude · `SurfaceGeo.latitudeOf` | 位置方向与**极轴**的夹角，`asin(d̂·POLE)` ∈ [−90°, +90°]。极轴 `+Y`、本初子午线 `+Z` 是**叙述性**约定，不追求真实自转轴倾角。 | （无） | [changes/2026-11-18-surface-navigation-target-search-and-tier-control.md](changes/2026-11-18-surface-navigation-target-search-and-tier-control.md) §2.1 |
| **表面经度** | surface longitude · `SurfaceGeo.longitudeOf` | `atan2(d̂·East₀, d̂·Prime)` ∈ [0°, 360°)，与当地 ENU 的东向同源。 | （无） | 同上 |
| **航向** | heading · `SurfaceAttitudeReadout.headingDegrees` | 机头水平投影相对**当地北**的方位角，向东为正。**不要写"朝向"**——那是船体姿态的整体说法。 | 朝向（单独出现时） | 同上 §2.2 |
| **俯仰** | pitch | 机头相对**当地地平线**的上下角，抬头为正；仅用于**飞船姿态**。HUD 面板的仰角一律写「仰角」。 | （无） | 同上 |
| **翻滚** | roll | 右翼相对当地地平线绕机头轴的转角，右压为正；投影基必须**垂直于机头**，否则高俯仰会把 pitch 混进来。 | 滚转（旧稿） | 同上 |
| **表面带** | surface band | `surface where` 里"是否已经在 T2/T3 带内"的那一栏；`否` 时读数仍有效（只是没有地形可看）。 | 贴地带 | 同上 §2.1 |
| **飞行模式** | flight mode · `SurfaceContactMode.FLIGHT` | 贴到地面 **100 m** 就自动把船重置回该高度、**不锁存**，可以继续飞。离地读数按 `表面半径 + 地形高度` 算，方向取**天体固定系外法线**（`SurfaceBandGeometry.outwardDirectionUnit`），与碰撞刷回同一个方向。 | 飞行态、非降落 | [changes/2026-11-19-flight-floor-and-landing-mode-split.md](changes/2026-11-19-flight-floor-and-landing-mode-split.md) |
| **降落模式** | landing mode · `SurfaceContactMode.LANDING` | 固定在地面上方 **5 m**，锁存后无法移动（需要"背对天体 + 杆位 ≥ 0.60"才能起飞）。5 m 那一档只属于这个模式；2026-11-19 起由驾驶台「降落」按钮 / `landing start` 进入。 | 落地模式、着陆模式 | 同上 |
| **接触面高度** | contact height · `TerrainHeightField.contactHeightM` | "能停的那个面"离平均球面的高度（米）：有液态水海洋的天体上，地形高 < 0（海床）一律按**海面 0 m** 算；陆地与干天体上等于 `heightM`。碰撞、刷回、两种地板、`surface where` 的离地、降落判定与全息盘、自动下降、T3 锚点全读它；几何与画色仍读 `heightM`（水色按真实水深）。**非岩质天体**（气巨 / 冰巨 / 恒星 / 中子星 / 白矮星）用**平坦伪高度场**：`contactHeightM` 恒 **0**，落点判定恒 `READY`（2026-11-21 口径，2026-11-23 已实现；黑洞仍未开放）。气巨 / 冰巨的接触半径本身 = **流体层顶（10 bar）**，不是云顶（2026-11-23）。 | 海面高度、可站立面；**不要**与"地形高"混用 | [changes/2026-11-20-ocean-surface-landing.md](changes/2026-11-20-ocean-surface-landing.md) · [changes/2026-11-23-gas-giant-deep-atmosphere.md](changes/2026-11-23-gas-giant-deep-atmosphere.md) · [landing-and-terrain.md](design/landing-and-terrain.md) §5.2.6 / §11 #22 |
| **地形生成途径** | terrain relief pathway · `TerrainRelief` | 决定"地表高程从哪来"的**可插拔机制**，三条：`procedural`（程序化）/ `earth-dem`（真实高程当基座 + 程序化补细节）/ `blend:<程序化>:<真实>`（混合）。**按天体选**：已有天文资料的天体（地球等）走真实数据，没有资料的**默认程序化**（2026-11-21 澄清）。每条是独立模块，不互相依赖；可运行时切换做单变量 A/B。 | 地形途径、高程来源；**不要**说成"默认必须程序化" | [changes/2026-11-20-terrain-relief-pathway.md](changes/2026-11-20-terrain-relief-pathway.md) · [changes/2026-11-21-design-review-rulings.md](changes/2026-11-21-design-review-rulings.md) §2.7 |
| **表面正上方** | surface up (navigation) · `SurfaceFrame.up` / `SurfaceBandGeometry.outwardDirectionUnit` / `lastGroundNormalStage` | **导航语义的"上"**：以**天体中心为起点、指向玩家位置**的单位方向（= 外法线）。判据只此一条，与相机、天球、星空、房间格子都无关；贴地时它就是 `T3-DIAG` 的 `地法线Stage`、`ring status` 的 `地法线Stage`。 | 上方向、当地天顶、外法线方向（在**导航**语境下） | [landing-and-terrain.md](design/landing-and-terrain.md) §4.1 · [BUG-0145](bugs/BUG-0145-ring-axes-frame-mismatch.md) |
| **表面正下方** | surface down (navigation) · `−SurfaceFrame.up` | **导航语义的"下"**：以**玩家位置为起点、指向天体中心**的单位方向（= 表面正上方的反向）。低头/俯冲/朝向地面一律按它判定。 | 下方向、地心方向 | 同上 |
| **外法线方向** | outward direction · `SurfaceBandGeometry.outwardDirectionUnit` | **球心 → 眼**的单位向量，**天体固定系**，双精度算出来。地形高度、当地 ENU、经纬度、T3 锚点、碰撞刷回都用它。**不要**与 `centerDirection`（天球系"眼 → 球心"，T2 着色器用）互换，两者差一个符号 + 一个坐标系旋转（[BUG-0138](bugs/BUG-0138-surface-direction-frame-mix.md)）。 | 上方向、局部法线 | 同上 |

### 8.3 渲染目标与渲染层级（2026-11-26 新增）

> 注意：这里**不使用 `L0–L6` 编号**（§16.3 已禁用裸 `L`）。一律用下表的**中文名 + 英文代号**。

| 统一名 | 英文 / 代码（拟定） | 一句话定义 | 不要写成 | 详见 |
| --- | --- | --- | --- | --- |
| **渲染目标** | render target · `RenderTargetClassifier` | 本帧需要**独立渲染实体**的候选天体 / 结构。判据只有一条：**显示全角 ≥ 1°**（半角 ≥ 0.5°）。不满足的只进背景层（星点 / 深空图集），不建独立实体。 | 可视目标、可见天体（都不够具体） | [render-target-tiers-and-leg-pacing.md](design/render-target-tiers-and-leg-pacing.md) §5 |
| **主渲染目标** | primary render target · `PRIMARY` | 至多 **1** 个。导航目标在视野内（或预判窗内会进入）时就是它；否则取视野内显示角径最大者。**主渲染目标通常等于导航目标，但不总是**（无目标飞行时更要分开）。 | 主要目标（那是导航语汇）、焦点天体 | 同上 §5.2 |
| **次渲染目标** | secondary render target · `SECONDARY` | 非主、但在视野内或预判提前量内会进入视野的渲染目标，至多 **6** 个，按"多久进视野"升序。**层级上限 = `PROXY`**（团内其他星系因此只到贴片 / 光点）。 | 次要天体、背景天体（后者是 `AMBIENT`） | 同上 |
| **背景候选** | ambient · `AMBIENT` | 不满足 1° 全角门槛的候选：只进星点层 / 深空图集。**层级上限 = `BLOB`**。 | 背景天体（口语可以，但代码里别用） | 同上 |
| **渲染层级** | render tier | 七档：`POINT` 光点 / `BLOB` 光斑 / `PLATE` 贴片 / `LOW` 低模 / `PROXY` 球面代理 / `SHELL` 曲壳 / `WORLD` 世界。阈值沿用 T 分带（2° / 12° / 60° / 85°）。 | 画质档、LOD 等级（LOD 是手段，层级是产品名词） | 同上 §4 |
| **层级上限** | tier ceiling · `roleCeiling` | 由角色决定的**最高**层级：`PRIMARY → WORLD` · `SECONDARY → PROXY` · `AMBIENT → BLOB`。最终层级 = 角径档、角色上限、帧预算三者**取严**。 | 优先级（优先级是三段时间的，不是渲染的） | 同上 §4.1 |
| **入场级别** | arrival tier | 抵达表演开始前**必须就位**的最低层级。缺它就不开抵达表演（宁可待命），有它就可以"边演边换"。 | 最低画质、降级档 | 同上 §6.4 |
| **抵达帧定档** | arrival tier pin · `ArrivalTierPin` | 抵达表演里天体层级**只在到站那一帧决定一次**（那一帧白闪满盖），之后整段扑面 5 s 不再分类、不再换档。定档依据是**扑面终点**角径，不是本帧角径。 | **装配窗口**（旧称，指已删除的"表演内热替换时间窗"）、换件（那个指一次层级改写） | [render-target-tiers-and-leg-pacing.md](design/render-target-tiers-and-leg-pacing.md) §16 |
| **换件** | swap | 主目标**计划层级的一次改写**（`PLATE → LOW` 这类）。落地形态是**到站帧的那一次定档**：一段抵达表演恰好一次，发生在白闪里；扑面 5 s 内不再有。只改"画法"，不改位置与角径。 | 切档、升级（那两个指跃迁档位） | 同上 §16.5 |
| **装配窗口冻结** | ✝ 已删除（assembly freeze） | 旧设计的"抵达剩余 ≤ 2 s 锁已画层级"已随装配窗口一起删除：定档期间计划恒定，不存在"要冻结的变化"。仍保留的历史说明见 [BUG-0208](bugs/BUG-0208-assembly-window-never-opens-on-real-warp.md)。 | 定档（现行做法） | 同上 §16.2 |
| **装载流水线** | load pipeline · `LoadPipeline` | 按渲染层级分级的装载队列：每级独立 ETA 与就位事件，主目标全级优先、次目标封顶贴片、每帧 6 ms 预算、失败即降级。 | 预加载（那指"提前装载"这件事，不是这条流水线） | 同上 §8 |
| **物理半角** | physical half angle · `θ_phys` | `asin(天体半径 / 距离)`，**不截断**。只用于**渲染层级判定**（`SHELL`/`WORLD` 靠它才可达）与 `tGrow` 预判。 | 半角、角径（都要说清是物理还是显示） | 同上 §4 |
| **显示半角** | display half angle · `θ_disp` | 物理半角与显示下限取大、再截到 `MAX_HALF_ANGLE_DEG = 60°`。只用于摆位、1° 渲染目标门槛、探针读数。 | 半角、角径 | 同上 §4 / §5.1 |
| **显著目标** | salient · `SALIENT` | 视野渲染目标里**角径最大、但不是导航目标**的那一个。至多 1 个，**层级上限 `PROXY`**（真球），拿不到 `WORLD`。存在理由：无目标飞行时别为路过的行星建真地形、开降落判定。 | 主渲染目标（`PRIMARY` 只给导航目标） | 同上 §5.2 |
| **天体类型上限** | type ceiling · `typeCeiling` | 由天体**类型**决定的最高层级：恒星 / 黑洞 → `LOW`、气巨 / 冰巨 → `SHELL`（无地表，永不到 `WORLD`）、岩质行星 / 卫星 → `WORLD`。 | 角色上限（那个按主次分） | 同上 §4.1 |

### 8.4 生成路径（2026-11-28 新增）

> **分带 ≠ 路径 ≠ 载体**。分带是"玩家现在离天体多远"（T0–T4，由张角与高度定）；
> 路径是"这一带里画什么由谁生产"；载体是"画在什么几何上"。
> 一带可以有多条路径，一条路径可以跨带。**路径不新增 T 编号**（不会出现 `T5`）。

| 统一名 | 英文 / 代码（拟定） | 一句话定义 | 不要写成 | 详见 |
| --- | --- | --- | --- | --- |
| **生成路径** | generation path | 某一带（或某一类天体）的内容由谁生产。外观路径用 `APP-n`，表面世界路径用 `SURF-n`。删路径只标"已废弃"，不删行。 | 分带、渲染层级、LOD 档（三者都是别的东西） | [generation-paths-inventory.md](design/generation-paths-inventory.md) |
| **环带地形路径** | ring-band terrain · `SURF-2` / `TerrainLodPolicy` | 以**脚下**为中心取 4 环、每环 3×3 块，向外每环粗 2 级；覆盖 **1948 m**（5 m 眼高），地平线以外没有地面。槽位 36，`DEGRADED` 时冻结最外环。 | 地形带（那是分带 T3）、地形 LOD（LOD 是手段） | 同上 §2.3 |
| **瓦片流地表世界路径** | tiled terrain · `SURF-12` / `TiledTerrain`（**已实现，`T3` 默认**） | 从**立方球四叉树**根开始，按**屏幕空间误差**（顶点间距 / 距离，**目标 1 px**）细化，视锥外只保基础层；瓦片有 LRU 缓存，子级未就位时**父级兜底**（不出现空洞）。瓦片源仍是程序化高度场，不接网络、不接**逐瓦片影像**（允许单张全局细节贴图，见下条）。 | 瓦片流地形（可以，但要说清"不接 Cesium"）、四叉树地形（不够具体） | [tiled-terrain-path.md](design/tiled-terrain-path.md) |
| **细节贴图** | detail texture | **单张、全局、可平铺**的纹理，按物理边长（现 3.0 m）平铺，**只贡献相对亮度**（灰度），色相仍由天体决定。宏观变异是同一张图的第二次采样（3.7× ≈ 11.1 m）。 | 影像贴图（那是逐瓦片、带色相、来自卫星影像）、反照率贴图 | [tiled-terrain-path.md](design/tiled-terrain-path.md) §8.1.1 |
| **影像贴图 / overlay** | imagery overlay | **逐瓦片**合成、带色相与层叠（10 层上限、昼夜透明度）的卫星影像贴图。我们**不接**：没有可商用数据源，且逐瓦片重建材质与每槽一份 `ShaderGraphMaterial` 的成本相乘。 | 细节贴图（单张全局、只进亮度）、反照率贴图 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §4.3 |
| **云光栅步进路径** | cloud raymarch · `SURF-13`（**已实现，`cloud gpu on` 默认**） | `T3` 云穹顶换成 **GPU 逐像素 16/12/4 步**（主步进 + 向阳光学厚度），取代顶点烘焙穹顶（`SURF-8`，降为兜底）。形态与光照参数对齐 tellux 后按本项目实测重标。 | 体积云（那是 T2 窗外那条）、云穹顶（那是 `SURF-8`） | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §2 |
| **云层组** | cloud layer group | 云的**可分别配置的一组**：云底高度、厚度、密度尺度、形状/细节量、剖面、是否投影。tellux 用 4 组（低 / 中 / 高 / 卷云），**不是"四层贴图"**。 | 云层（含糊）、云带（那是气巨的旧几何口径，已作废） | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §1.1 |
| **形状腐蚀** | shape erosion | 用低频 3D 噪声把"均匀的天气图密度"啃掉一部分：`density = remap(density, (1 − shape)·shapeAmount, 1)`。这是云"有被咬过的边"的唯一来源，**不是**靠提高分辨率。 | 侵蚀（太泛）、噪声位移 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §1 |
| **覆盖度映射** | coverage mapping | 先按半圆剖面算 `factor = 1 − coverage·shape`，再把天气值 remap 进 `[factor, factor + 滤宽]`。它让云"从边缘开始消失"而不是"整体变淡"。 | 云量（那是 `coverage` 这个数）、不透明度 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §1 |
| **云影级联图** | cascaded cloud shadow map · BSM | 从太阳方向对云层做一次低分辨率步进，按 3 级联存"到云顶的光学厚度"；主步进查表代替逐像素向阳光学厚度。我们**不做**这张图，改用 2 步向阳光学厚度近似。 | 阴影贴图（那是地形阴影）、云阴影 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §1.1 |
| **预补偿 LUT** | tone-mapping precompensation LUT | 平台对材质的色调映射曲线是固定的（KB C56 六点实测）⇒ 想让屏幕出目标色，就把"反解出来的输入"写进材质。**不是**曝光补偿，**不是**改色调映射。 | 反色调映射（那是 tellux 的 AgX 解析反求）、提亮 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §5 |
| **父级兜底** | parent fallback | 子级瓦片未就位期间**保留父级可见**（粗一档，但没有洞），子级全部 `RESIDENT` 后才允许父级退场。这是"槽位不够时还能降级"的前提。 | 降级（太泛）、保留旧块（不准） | [tiled-terrain-path.md](design/tiled-terrain-path.md) §5 |
| **屏幕空间误差** | screen-space error · `ε` | `顶点间距 / (距离 × 每像素张角)`，单位像素。超过目标值就细分。**不是**屏幕上的几何误差像素数（那是量出来的，这是判据）。 | 几何误差（那是三维量）、LOD 偏差 | [tiled-terrain-path.md](design/tiled-terrain-path.md) §4.3 |
| **细节 ε** | detail screen-space error · `ε_detail` | `细节格宽 / (距离 × tan θ_px)`，单位像素。它衡量"程序化细节在屏幕上还剩几个像素"，> 1 px 必须淡出该八度。tellux 用"影像 ε"（影像地距 / resolution / 距离）做同一件事。 | 屏幕空间误差（那是几何的 `ε`）、纹理 LOD 偏差 | [tellux-visual-alignment.md](design/tellux-visual-alignment.md) §4.5 |
| **带宽限制** | band-limiting · M1 | 用像素足迹（实现取 `min(|dFdx|, |dFdy|)`，**不是** `fwidth`）求"这一格在屏幕上占几像素"，足迹 > 1 格就淡出该噪声八度。它是纹理 mip 三线性的**程序化替代**，同时给出"细节 ε"。**不是**模糊（模糊只降对比，不消除混叠）。 | 抗锯齿（那只是目的）、雾化 | [tiled-terrain-path.md](design/tiled-terrain-path.md) §8.2 |
| **曲率 AO** | curvature AO · M2 | 用高度场二阶差分 `∇²h` 在沟谷压暗、山脊提亮，替代影像贴图里天然存在的沟谷阴影。钳到 `[0.55, 1.12]`，随细节 ε 淡出。 | 环境光遮蔽（那是全向的 `aoMap`）、阴影 | [tiled-terrain-path.md](design/tiled-terrain-path.md) §8.2 |

---

## 9. 飞行档位与速度

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **档位** | tier · `ThrottleTier` | 速度量级的分级，共 5 档（见下）。 | 速度档 | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §3 |
| **档位机** | tier machine · `TierController` | 负责升降档的状态机；**不在 `FlightDynamics` 里**。 | 档位状态机 | 同上 §4 |
| **亚光速** | sublight · `SUBLIGHT` | 第 0 档：舱内 ~ 近域 20 km，前进 0→200 km/s，后退 0→−50 km/s。 | 低速飞行 | 同上 §3.1 |
| **行星系超巡** | supercruise · `SUPERCRUISE` | 第 1 档：0.01–100 AU 的"接近"档，速率 0.001–200.1 c，来回同值。 | 系内巡航、行星系巡航模式 | 同上 §3.1 |
| **行星系跃迁** | system jump · `JUMP_SYSTEM` | 第 2 档：4 ly–2 kly，0.55–4.0 ly/s。 | 恒星系跃迁、L1 | 同上 §3.1 |
| **星系跃迁** | galaxy jump · `JUMP_GALAXY` | 第 3 档：0.1–10 Mly，2.8–20.0 kly/s。 | L2 | 同上 §3.1 |
| **星系团跃迁** | cluster jump · `JUMP_CLUSTER` | 第 4 档：10 Mly–1.8 Gly，0.5–3.6 Mly/s（最高档）。 | L3 | 同上 §3.1 |
| **三级跃迁** | three jump tiers | 上面第 2–4 档的合称。**级别由速度档位决定，与目标距离无关**（2026-11-05 定）；「三级」只是三档的名字，不是第几个门槛。 | 3 级跃迁、三级跃迁 | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §3.1 |
| **越界档** | overdrive | 推力滑块 0.96–1.00 段：速度保持本档 `v_max`，按住 1.8 s 且本档速度 ≥97% 才升档。 | **无限加速档**、无限加速引擎 | 同上 §4.3 |
| **降档档位** | downshift notch | 推力滑块 0.00–0.03 段：杆停在这里 = 请求降档（不是"刹到 0 并停死"）。 | 退档区 | 同上 §5.1 |
| **杆位** | lever position | 推力滑块在 0–1 上的物理位置（含四段分区）。 | 油门位置 | 同上 §5.1 |
| **油门倍率** | throttle fraction · `setThrottle()` | 乘到目标速度上的系数，与杆位**刻意分开**：杆位表达"要哪一档"，倍率表达"力度"。 | 油门 | 同上 §5.3 |
| **推力滑块** | thrust slider | 纵向、不回中的控件；平板上的那根杆。 | 推力杆、油门杆 | 同上 §5.1 |
| **姿态轮盘** | attitude pad | 2D 圆盘 + 手柄点，输出 `YAW` / `PITCH`，松手回中。 | 转向盘 | 同上 §5.1 |
| **平移轮盘** | translation pad | 2D 圆盘 + 手柄点，输出横向 / 垂直平移，松手回中。 | 平移盘 | 同上 §5.1 |
| **翻滚滑块** | roll slider | 横向滑块，居中复位，偏移量 = 翻滚角速度。 | 翻滚条 | 同上 §5.1 |
| **接近自动减速** | approach braking | 实际速度取 `min(油门速度, 剩余距离 ÷ 到达缓冲时间)`，跃迁档也遵守。 | 到站减速 | 同上 §3.3 |
| **引力井限速** | gravity-well cap | 行星系超巡的窗外半角积分步长上限，避免到站时一帧把真球甩成像素点。 | 井限速 | 同上 §3.2 |
| **档位锁定** | locked tier · `TierControlMode.LOCKED` | 第 1 类：**只有指令能改档**。杠杆推过 97% 不升、杆拉回不降、到站不减速；贴地强制亚光速、跃迁到站退档、逃逸锥起飞三条物理出口仍然生效。入口 `tier lock <档>`。 | 锁死档位 | [debug-command-channel.md](architecture/debug-command-channel.md) §3.1 |
| **档位保持** | held tier · `TierControlMode.HOLD` | 第 2 类：指令先把档改到目标档，之后**系统仍可覆盖**（靠近天体自动减速、距离降档）。 | 半锁档位 | 同上 |
| **档位自动** | auto tier · `TierControlMode.AUTO` | 默认状态：杠杆与自治升降档照常。入口 `tier auto`。 | 解锁档位 | 同上 |
| **跃迁准备** | warp ready | 有锁定目标、处在巡航档（超巡及以下）、且目标在准星圈（指向环外沿 5.2°）**外**时，**准星下方**出现的提示。推杆进越界档即开始自动朝向；对准期间玩家不能改姿态。 | 准备跃迁（"准备跃迁"是口语，提示文字就是「跃迁准备」） | [nav-sphere.md](design/nav-sphere.md) §14、[throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §6.3.1 |
| **跃迁升级** | warp tier-up | 充能 3 s 期间在准星下方显示的倒计时：「跃迁升级 x 秒」，`x` = **充能剩余**（2026-11-25 拍板，不是"距下一速度档"）。`TRANSIT` 期间不显示。 | **跃迁升档**（改为「升级」）、升档倒计时 | 同上 |
| **自动朝向** | auto facing | 跃迁准备流程里的一次转向：`加速 → 恒速 → 减速 → 锁定` 四段，期间玩家姿态输入被闸住。与「跃迁对准」不同 —— 后者是 `slerp` 位置控制，只在跃迁流程启动后生效。 | 自动转向、自动对准（**易混，见 §15**） | [flight-controls.md](design/flight-controls.md) §2.2 |

---

## 10. 跃迁导航与天体跃迁干扰

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **跃迁** | warp / jump | 跨行星系及以上的高速档位飞行；**不是一个过场动画**，而是可随时跳出的飞行态。 | 跳跃、传送 | [navigation.md](design/navigation.md) §3 |
| **船头候选** | heading candidate · `FlightSession.headingCandidate` | **只读**的"船头正对着谁"：本系星体 8° 锥优先，锥内没有就退到上层结构（8° 锥 + 60° 兜底）。它只用于显示与按钮判据，**不等于锁定**。 | 候选目标、自动捕获（旧） | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §6.1 |
| **锁定** | lock · `WarpTransit.target` | 玩家**手动**确认的目标（平板驾驶台的「锁定」按钮 / 导航页点行）。全手动：星体、行星系、星系、星系团都只能点按钮锁定，导航球不再自动锁。 | 目标捕获（旧口语） | 同上 §6.1 |
| **瞄准锥** | aim cone | 半角 **8°**：候选检索时先看的范围（星体与上层结构都用它）。 | 捕获锥 | 同上 §6.1 |
| **兜底锥** | fallback cone | 半角 **60°**：瞄准锥没结果时，取当前层级最近目标作为候选。 | —— | 同上 §6.1 |
| **确认锥** | confirm cone | 半角 **60°**：已锁定目标时判断"是否在前方、要不要自动转向"。 | —— | 同上 §6.1 |
| **跃迁三段** | warp entry phases | ① 对准（0.4–1.2 s）② 充能（现行入口按 3.0 s 倒计时；分级方案是 1.8–3.0 s）③ 入档。 | 进入跃迁流程 | 同上 §6.3 |
| **10 秒退出窗口** | exit window | 目标已加载且距离匹配完成后开出的锁存窗口，窗口内拉杆即抵达。 | 退出窗口 | 同上 §6.4 |
| **三道门** | three gates | ① 目标加载门 ② 距离匹配门 ③ 10 秒退出窗口。 | —— | 同上 §6.4 |
| **落点** | landing point | 跃迁抵达时飞船停的位置（取路径与结构边缘交会处的行星系）。 | 着落点 | 同上 §7.2 |
| **跃迁航点** | warp waypoint | 跃迁途中锚定的**上级结构**（星系团 / 星系）。抵达它**不开** 10 秒窗口、不算落点，只降一档并转向最近的成员继续飞。**与「航线航点」不是一回事**：裸称「航点」时，跃迁语境指它、航线语境指航线航点，两处正文必须加限定词。 | 中转站、途经目标；**旧裸称「航点」** | [galaxy-model-and-approach.md](design/galaxy-model-and-approach.md) §4.1 |
| **分级下潜** | tiered descent | 抵达上级结构后每级降一档（团跃迁 → 星系跃迁 → 行星系跃迁），前进速度按新档区间**重标定、不清零**，每降一档抖一次；只有行星系终点开窗口。 | 逐级降档、自动降档 | 同上 §4 |
| **触界降档** | waypoint descent · `WAYPOINT_DESCENT` | 抵达航点（团 / 星系）时**必须降 1 档**，并且**重新起算**距离降档的 5 s 节拍。 | 结构降档、到站降档 | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §4.5.5 |
| **距离降档** | distance descent · `APPROACH_DESCENT` / `DISTANCE_DESCENT` | 触界降档之后每 **5 s** 检查一次"剩余距离是否已装进下一档的 60 s 行程"，成立就降 **1 档**，降完重新计时；自动降档的地板是**恒星际跃迁**。 | 按距离降档、逐档降档 | 同上 §4.5.5 |
| **拉杆降档** | lever downshift · `DOWN_LEVER` | 玩家把杆压在降档档位：亚光速 / 超巡 **1 s** 一档；**跃迁途中 2 s** 一档（速度按新档重标定），到恒星际跃迁再按住一拍才退出跃迁（落虚空、保留锁定）。 | 手动降档、退档 | 同上 §4.2 · §7.2 |
| **途中落点** | mid-way drop | 跃迁途中拉杆取消后停下的虚空位置；层级截到当前档能跨到的那一级。 | 中断落点 | [navigation.md](design/navigation.md) §3.3 |
| **停靠姿态** | docking attitude | 抵达时船头正对目标（由对准段保持），不是随便一个姿态。 | 到站朝向 | 同上 §7.2.1 |
| **天体跃迁干扰** | body warp interference | 靠近天体时被禁止升档的状态；判据是**天体物理半角**（不是高度）。 | 干扰范围、干扰状态 | [navigation-hud.md](design/navigation-hud.md) §6 |
| **干扰范围** | interference range | 天体物理半角 ≥ **72.5°** 进入、≤ **60°** 退出（回滞）。 | 干扰半径 | 同上 |
| **逃逸锥** | escape cone | 背离干涉天体、全角 **60°**（半角 30°）的锥；锥内允许升档。 | 逃生锥、60 度范围 | 同上 |
| **升档锁** | upshift lock | 干扰范围内禁止升档的状态位；锥内自动解除。 | 禁升档 | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §4.2 |
| **语义船位** | semantic ship position · `SystemCruiseState` | 系内"相对主星的位置（AU）"，与 Stage 里的房间位置无关；窗外半角由它积分。 | 船位 | [universe-visuals.md](design/universe-visuals.md) |
| **天体世界视界** | world horizon · `horizon/WorldHorizon` | 每颗天体都有的**大气包络球面**：`R_h = R_地表 + 1.2 × H_atm`（`H_atm` = 12 个标高，夹在 `[0.2%, 2%]R`）。进界时导航画一**圈太空黄细线** = 这颗球在眼前的**轮廓**（球面切锥与球面的接触圆），角半径 `asin(R_h/d)`、从**指向球心**的方向量起。它与天体本体临边**同轴同心、半径比恒为 `R_h/R`**（地球 1.0166）⇒ 永远在临边**外侧**（离地 1 万 km 实测差 10.1 px），这就是"在太空中把天体圈起来"。**眼在壳内（`d ≤ R_h`，地球 = 离地 ≤105.6 km）不画**：看见的是壳的内壁，没有外轮廓。`θ < 0.5°` 也不画（与 impostor 圆面无法区分）。界内按高度梯度限速、`≤ 1.15·R_h` 强制退巡航。**所有天体都有这层**，无大气天体只是大气全透明、无体积云。 | **视界**（口语；注意与「表面接管带」的旧口语"视界"区分）、大气边界；**旧称「过球心大圆 / `atan` / 切点圆 / 切线锥 / 地平线上空一条线」均已作废** | [landing-and-terrain.md](design/landing-and-terrain.md) §7.4 |
| **视界梯度限速** | horizon speed cap · `WorldHorizon.speedCapKmPerSecond` | 视界内的**合速度**上限：贴地 50 m/s → 视界外沿 30 km/s，`cap(h) = 50 + (30000−50)·(h/1.15H_h)^1.5` m/s。进界那一帧同时强制退跃迁 / 超巡。 | 视界限速、进界减速 | 同上 §7.4.2 |
| **自动驾驶** | autopilot | 拿到**航线**后自行完成「规划跃迁 → 对准 → 飞行 → 减速 → 调整姿态 → 降落」的模块。与 `DEBUG_FLIGHT_AUTOPILOT`（15 s 固定时间表演示）**不是一回事**：那个只摆姿态、没有目标概念。 | 自动导航、自动飞行 | [四项拍板](changes/2026-11-20-autopilot-route-decisions.md)（已设计未实现） |
| **航线** | route | 一条**有序目标表**：每个目标带「是否降落」与「降落位置」两个设置。航线是输入，自动驾驶是执行者。 | 航路、飞行计划 | 同上 |
| **航线航点** | route waypoint · `RouteTarget` | 航线上的一项 = **某个天体附近**（不是一个具体高度点）+ **动作**（无动作 / 降落）；`LAND` 额外挂**降落点坐标**（纬度 / 经度）。与**跃迁航点**（上级结构）不是一回事。 | 目标点、途经点；**旧裸称「航点」** | [autopilot.md](design/autopilot.md) §2.1 |
| **航线草稿** | route draft · `RouteDraft` | 玩家在导航页里一点点拼出来、**还没开始跑**的那条航线。只描述"想飞什么"，不启动任何东西；与**航线**（`RoutePlan`，已交给执行器、不可变）一一对应、可无损互转。重启后恢复，但**不会自动起飞**。 | 未启动的航线、草稿航线 | [autopilot.md](design/autopilot.md) §4.2 |
| **航线区** | route section | 平板 → 导航页里的那一块：顶部一句话执行读数 + 「加入锁定目标 / 开始航线 ⇄ 停止航线 / 清空」+ 逐行航点（序号 · 天体 · 动作 · 落点 · 当前 / 已跳过 · 移除）+ 一行操作反馈。**不是**「航线」「航线航点」「航段」中的任何一个。 | 航线列表、航线面板 | 同上 |
| **星图搜索区** | starmap search section · `StarMapNavSection` | 平板 → 导航页里输入 **PGC 数字**、挑候选并锁定星图目标的区块：查询行 + 0–9 键盘（`⌫` / 清空）+ 候选行（`距离 · ETA`）+ 书签 + 最近访问 + 一行反馈。**不是**星图沙盘本身（沙盘只画几何，不画列表）。 | 星图搜索框、搜索面板 | [navigation.md](design/navigation.md) §2.3 |
| **星图书签** | starmap bookmark | 玩家在星图搜索区按 `★` **主动收藏**的星图目标，上限 32 条，落盘保留、重启不丢。与**最近访问**分开：书签是显式选择，访问是自动记录。 | 收藏、常用目标 | [修改报告](changes/2026-11-23-starmap-search-bookmarks-eta.md) |
| **最近访问** | recent targets | 玩家**锁定过**的星图目标，最近 16 条、最近在前、落盘保留。只记目标 id，**不记锁定状态**：重启后不会自动锁定或起飞。 | 历史记录、搜索历史 | 同上 |
| **路过** | flyby · `RouteAction.FLYBY` | 航线航点的「**无动作**」：靠近天体但**不停靠、不锁输入**，继续飞下一个航点。与跃迁里的「**飞越**」（10 秒窗口到期错过）不是一回事。 | 无动作、不降落 | 同上 §2.1 |
| **航段** | route leg | 航线里相邻两个目标之间的一段飞行（含跃迁 / 超巡 / 亚光速的分段与减速时机）。**不是**「航点」。 | 行程段 | 同上 |
| **绕行段** | detour leg · `DetourLeg` | 背面落点接近时的一段**绕行飞行**：从当前船方向朝落点转 ≤ 78°，飞到半径 `6 × 接近壳` 的一道**绕行门**上。每段是直线，段与段之间是可见转折（不是连续盘旋）。**不是**「航段」（航段是两个航线航点之间），也不进航线草稿。 | 绕飞、绕路、背面航路 | [autopilot.md](design/autopilot.md) §3.3 |
| **绕行门** | detour gate | 绕行段的**终点**（天体固定系的一个方向 + `6 × 接近壳` 的半径）。门一旦算出就**静态**不动 —— 这是它能收掉分离角的原因（夹取式瞄准点会跟着船头转，形成极限环）。 | 门、绕行点、走廊点 | 同上 |
| **飞船操作接口** | ship control interface · `ShipOperations` | 自动驾驶与飞控之间的**唯一意图通道**：姿态 / 推力杆、档位、导航（去 / 取消）、起降（降落 / 起飞 / 中止）+ 只读遥测。**不含** `setPosition` / `setAltitude` / `teleport`；参数是操作台杆位，不是角度或位移。 | 操作契约、飞控接口 | [ADR-0027](architecture/ADR-0027-ship-control-interface.md) |
| **停靠输入闸** | docked input gate · `DockedInputGate` | 地表停靠时把转动 / 平移 / 推力 / 档位 / 跃迁 / 降落请求全部拒掉，只放行起飞；判据是纯函数，意图层（`DockedShipOperations`）与杆位层（`FlightSession` 输入过滤）同源调用。 | 输入锁、停靠锁 | 同上 |
| **意图生产者** | intent producer · `ShipIntentProducer` / `ShipManeuverProducer` | 任何"想开船"的输入源（玩家轮盘、手柄重映射、虚拟操纵杆、演示脚本）的身份与采集口：`producerId` + `priority`，每帧 `pollManeuver()` 返回杆位口径的 `ShipManeuverIntent`，返回 `null` = 本帧没握杆（**不是**回中）。它只发意图，不认识飞控。 | 输入源、操作源 | [autopilot.md](design/autopilot.md) §1.1.5 |
| **操纵混音器** | maneuver mixer · `ShipManeuverMixer` | 把多个意图生产者的杆位合成**一帧一条**命令交给 `ShipManeuverControl`：`priority` 大者胜、同优先级后注册者胜、不叠加；认领者松手或注销时补**一帧**回中且不动推力杆；契约拒绝时不锁存。与"输入过滤"（`FlightSession.inputFilter`，改原始 `FlightInput`）不是同一层。 | 杆位混音、输入合并 | 同上 |
| **自动降落** | auto landing | 自动驾驶把船摆到目标天体的表面上方并停住的那一段；降落位置取自航线该项的设置。与手动 `land` 指令共用同一套贴地几何。 | 自动着陆 | 同上 |
| **地表停靠** | surface dock · `SurfaceContactMode.LANDING` 的 `DOCKED` 段 | 飞船停在天体接触面上方 **5 m** 并**锁死**：除非起飞，转向 / 加减速 / 跃迁全部禁止。与「**停靠**」（跃迁到站停在天体旁）不是一回事：那个在太空里、离表面几千公里，这个贴着地面。 | 停靠（口语）、落地停靠、着陆停靠 | [changes/2026-11-20-landing-dock-and-takeoff.md](changes/2026-11-20-landing-dock-and-takeoff.md) §2.2 |
| **位姿锁定** | pose lock | 停靠时锁住的是**位置与姿态两者**：位置钉在 5 m，姿态 = 到点那一刻**与地面水平倾角贴合**的姿态（不是"当地水平面"）。只有起飞能解。**2026-11-21 口径**：姿态贴合**未实现**（现在停在 `LEVEL` 段的调平结果）。 | 锁定飞船位姿、落地锁死 | [autopilot.md](design/autopilot.md) §3 |
| **起飞** | takeoff | 从地表停靠解除锁死并**自动升空到 100 m**（起飞流程的**最后一步**），之后交回自动控制。升空速率 = `max(h/5, 1 m/s)`，`h` = 到 100 m 的剩余距离 ⇒ 5→100 m 约 **20 s**。与"背对天体 + 杆位 ≥ 0.60"的手动出口是同一件事的两个入口。**不是航线动作**：航线最后一个航点是「降落」时，落地即航线结束，船停在 5 m 不会自己起飞。**2026-11-21 更正**：有下一个航点时，自动驾驶也必须先走**同一个 100 m 起飞流程**，只是到 100 m 立刻续飞、不设停留节拍——不存在"停靠状态下直接续飞"。 | 离地、升空 | 同上 §2.5 / §2.5.1 / §2.5.2 · [autopilot.md](design/autopilot.md) §3 |
| **落点扫描** | landing site scan | 降到 **200 m 以下**时先停止下降、调平船体、慢速水平飞行，边飞边判船下方的降落足迹，直到出现 `READY` 才垂直下降。判读画面就是座舱里那块**全息地形盘**（绿/红）。 | 找落点、扫地面、选点 | 同上 §2.2 |
| **反应时间限速** | reaction-time speed cap | 到目标距离 ÷ **5**（m/s）⇒ 恒定速度下"还有 5 s"才到。**下降**用"到接触面的距离"，**起飞**用"到 100 m 目标高度的剩余距离"。必须配末速下限（1 m/s），否则指数逼近永远到不了终点。 | 距离/5、5 秒反应 | 同上 §2.3 / §2.5.2 |

---

## 11. 星尘与座舱反馈

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **星尘** | star dust · `StarDustField` / `StarDustRig` | 船外**近处**尘埃光点层，表达"在飞"。**一份**粒子在 Stage（相对锚点）按 `−(Δv+Δω×p)` 积分；粒子只养在各窗的**孔径视锥**里，每窗烘网格；**完全静止时不可见**。 | 尘埃、粒子 | [star-dust-tuning.md](design/star-dust-tuning.md) |
| **拖尾** | streak | 每颗粒子沿 `v_rel` 拉出的一条细光带；长度是**速度档 × 5 档离散值**（1 档 = 0.006 m，每升一档 +0.30 m），不是"视觉流速 × 时间"的连续量。 | 流光、速度线 | [star-dust-tuning.md](design/star-dust-tuning.md) §2 |
| **活动度** | activity | 由速度与角速度合成的 0–1 标量，同时驱动拖尾长度与亮度。 | 速度感强度 | 同上 |
| **视觉代理速度** | visual proxy speed | 0.6–9.0 m/s 的**显示约定**速度，不是飞行读数；真实 100 km/s 无法用于尘埃模型。 | 视觉流速 | 同上 §6.2 |
| **座舱抖动** | cockpit shake | 换挡 / 启停时**只给天球**叠的几度以内小角度摆动 `S`；星尘不叠。 | 抖动、震动 | 同上 §6.5 |
| **星尘体空间** | dust volume | **各窗孔径视锥的并集**（玻璃外 0.8–3.0 m）；实际积分 `2 × Σ各窗预算`（典型 ≈800，容量 4096）。 | 尘埃体积 | [star-dust-tuning.md](design/star-dust-tuning.md) §1 |
| **孔径视锥** | aperture frustum · `StarDustAperture` | 眼睛穿过这扇窗的孔能看到的锥形空间：眼→窗面矩形的四条射线围成的四棱锥，玻璃外延伸 `3.0 m`、横向外扩 `1.15`。**取代**旧的"窗心固定球"。 | 窗裁剪球（旧）、可见锥 | [star-dust-tuning.md](design/star-dust-tuning.md) §1.2 |
| **窗面立体角** | solid angle · `solidAngleSr` | 这扇窗的孔在眼睛里占多大（球面度 Ω）。面积 × 距离 × 倾斜一次吃完，是分配条数的**唯一**依据。 | 张角、视场角（都不是） | 同上 §1.2 |
| **条数预算** | streak budget · `streakBudget` | 单窗该烘多少条：`clamp(round(215 × Ω), 40, 160)`。上限 160 是顶点预算，下限 40 是美术让步。 | 每窗 160 条（旧，已废） | 同上 §1.2 |

---

## 12. 宇宙层级与生成

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **星系团** | galaxy cluster · `cluster` | 星系的集合（如室女座星系团），本项目最高档。 | 星团（禁止，星团是另一回事） | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §1 |
| **星系** | galaxy · `galaxy` | 恒星、气体、暗物质的引力束缚系统，如银河系。 | 河系、河系星系 | 同上 §1 |
| **行星系** | planetary system · `planetarySystem` | 一颗（或多颗）恒星 + 其行星系统。**天文规范名。** | 恒星系（UI 保留）、恒星系统（禁止） | 同上 §1 |
| **天体** | body | 行星系内的恒星 / 行星 / 卫星等。 | 星体 | [universe-generation.md](design/universe-generation.md) |
| **层级链** | hierarchy | `星系团 ⊃ 星系 ⊃ 行星系 ⊃ 天体`；捕获与锁定**绝不跨级**。 | 层级 | 同上 §1 |
| **程序化生成** | procedural generation | 用显式种子 + 参数表生成宇宙，同种子必得同一宇宙。 | 生成、随机生成 | [ADR-0002](architecture/ADR-0002-universe-generation.md) |
| **种子** | seed | 生成的确定性入口；同种子 → 同一结果，可单测。 | random seed | 同上 |
| **重力井 / 引力井** | gravity well | 天体周围的引力影响区，用于限速与干扰判据。 | 引力场 | [navigation.md](design/navigation.md) §1.1 |

### 12.1 舱内 3D 模型资产（资产 id）

模型资产的名字只在这里登记一次，其余文档一律引用资产 id。

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **乘员角色** | crew member · `character/crew_member` | ~~舱内的人形角色资产（Tripo 图生模型，1.60 m 静态站姿，**面朝本地 +X**）。~~ **2026-12-12 整体删除**：模型破损不可用且影响舱外地表截图；出舱移动改「指点瞬移」，不再需要人形形象。 | ❌「NPC」❌「主角」（都没定，别提前用） | [changes/2026-12-12-remove-avatar-model-point-teleport.md](changes/2026-12-12-remove-avatar-model-point-teleport.md) |
| **低空飞行器**（地面载具） | low-altitude vehicle · `vehicle/hover_lowalt` | 地面 / 低空悬浮的整机载具（Tripo **纯文本**生成，7,120 面，**机头 −Z**、底面 `y=0`、机长 4.6 m）。**不是飞船**：不进舱、不走跃迁、不共用 `starship` 的资产 id。2026-11-29 只有资产，**没有代码加载、没有驾驶物理**。 | ❌「悬浮车」（形体的长宽比是 1:1 飞翼，不是车）❌「飞行器」单独出现（会与飞船混） | [assets/vehicle/SOURCE.md](../app/src/main/assets/vehicle/SOURCE.md) |

### 12.2 抵达、节拍与数据真实性（2026-11-16 新增）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **贴脸表演** | in-face performance | 跃迁最后 10 s 里"目标从光点长到糊满舷窗"的整套演出。**2026-12-11 起是"原地放大"**：模型中心恒在 9.2 m，只把倍率推到 3.8 倍（盘面半角 18°→51°）并沿视线向后拉伸，不再收缩距离。 | 逼近表演、过场 | [galaxy-model-and-approach.md](design/galaxy-model-and-approach.md) §3 |
| **原地放大** | in-place scale-up | 贴脸段的现行做法：**距离恒定、只放大**。旧做法"从 9.2 m 收到 2.4 m"已作废（2D 底盘会被拉成一张糊脸海报）。放大过程中逐层填出新光点、盘缘合并成软团块。 | 贴脸、靠近贴脸（均指旧做法） | [galaxy-model-and-approach.md](design/galaxy-model-and-approach.md) §2.3 |
| **红移壳** | redshift shell | 包住整艘船的一圈加法几何（前后两个 90° 半球，赤道重合），顶点贴在梭形外壁上、亮度由逐顶点相对论多普勒取色给出。**不是遮罩**：加法只加光，挡不住前景。2026-12-11 起取代"前后各 30° 锥的水幕"。 | 水幕、红移遮罩、蓝移遮罩 | [warp-vision-filter.md](design/warp-vision-filter.md) §3.1 |
| **噪声滚动** | scrolling noise | 红移壳上"从前向后循环滚动"的明暗条纹：五分量各向异性正弦叠成，横向频率 3–20、轴向 0.62–2.36（被拉长 5–20 倍），对相位严格 2π 周期（永不重置）。**只改顶点色，不动顶点**。 | 水波纹（旧做法，2026-12-11 取消） | 同上 §3.1 |
| **飞越** | pass-by · `PASSED_BY` | 10 s 窗口到期仍未拉杆：飞船穿过行星系、目标在船尾缩小消失，**不落点**。 | 错过（"错过"另指越界档冲过航点） | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §6.4.2 |
| **动作节拍** | action beat | 两次"飞船状态切换"之间的最小间隔，基准 **1.5 s**；自动接管期间一帧只允许一个动作。 | 表演时间、冷却 | 同上 §6.4.2 |
| **刹车表演** | braking performance | 白光之后 **4 s `CB` 震动**；恒星从"停稳角径 − 10° 全角"涨到停稳角径，表示"急刹仍向前滑行"。**那 10° 是视场余量，不是到站时天体占的角径**。 | 到站抖动 | [galaxy-model-and-approach.md](design/galaxy-model-and-approach.md) §3 |
| **降档预算** | descent tier budget | 先按"还剩几层结构"给触界降档**预留**档位，剩下的才轮到距离降档。 | 档位分配 | [throttle-tiers-and-warp.md](design/throttle-tiers-and-warp.md) §4.5.5.1 |
| **轨道可绘制性** | orbit drawability | 一条轨道在动力学上是否站得住；站不住**只画天体、不画线**。 | 轨道有效性 | [planetary-orbit-model.md](design/planetary-orbit-model.md) |
| **星表基线** | catalog baseline | 星图里**真实观测量**那一层（群位置 / 距离 / 成员数 / 类星体）。 | 真实层 | [changes/2026-11-16-chart-data-authenticity-and-lazy-targets.md](changes/2026-11-16-chart-data-authenticity-and-lazy-targets.md) |
| **生成层** | generated layer | 星表没有、由种子生成的那一层（星场 / 颜色 / 行星系 / 密度雾）；**必须标注，不得冒充观测**。 | 假数据（口语，禁止当设计名） | 同上 |
| **目标记录** | target record | 目标表里一行，含 `seed` / `source` / `parentId`，保证"下次再去还是那一系"。 | 目标条目 | 同上 §4 |
| **惰性展开** | lazy expansion | 只展开**当前锁定那一条链**（群 → 星系 → 行星系 → 天体），无关子结构只留光点 / 贴图。 | 按需生成 | 同上 §4 |
| **虚拟天体** | virtual designation | 没有观测数据、由种子生成的天体 / 结构，名字固定为 `(虚拟)未知<类型>-<分区罗马数字>-J<坐标>-<五位校验>`（如 `(虚拟)未知恒星-IV-J183742+422911-A9F2K`），**不附任何天文资料**。 | 假天体、占位天体 | [changes/2026-11-16-sixty-degree-docking-and-virtual-designation.md](changes/2026-11-16-sixty-degree-docking-and-virtual-designation.md) §2.2 |
| **停靠全角** | docked full angle | 跃迁到站停稳后中央天体占的视场全角：**60°**（半角 30°）。刹车表演从 50° 长到 60°，那 10° 是滑行余量。 | 抵达角、到站张角 | [universe-visuals.md](design/universe-visuals.md) §6.16 |
| **虚拟天体开关** | virtual bodies toggle | 平板设置项「开启虚拟天体」，默认 **开**。开：用生成物把宇宙填满，可一路落到行星系；关：**只停靠到有真实数据的最高层级**。 | 假数据开关、模拟天体 | [virtual-body-mode.md](design/virtual-body-mode.md) §1 |
| **停靠层级** | docked level | 关闭虚拟天体时，一次跃迁的**终点落在哪一级结构**（星系团 / 星系 / 行星系），由该目标在星表里"有真实数据的最高层级"决定，不再固定为行星系。 | 终点层级、抵达级别 | [virtual-body-mode.md](design/virtual-body-mode.md) §2 |

### 12.3 位置、地址与存档（2026-11-22 新增，P1-A7）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称 | 详见 |
| --- | --- | --- | --- | --- |
| **全局位置** | universal position · `UniversalPosition` | 飞船（或任意点）**在哪**：三个 `Double`，单位光年，原点 = 星图原点（银河系中心）。**不要求对应任何天体**。 | 世界坐标、全局坐标（都别用） | [ADR-0003](architecture/ADR-0003-space-scale-and-coordinates.md) §2.1.1 |
| **天体地址** | body address · `BodyAddress` | 指名"哪一个天体"：`clusterId` / `galaxyId` / `systemId` 三级字符串。**不承担"我在哪"**。 | 层级、路径（太泛） | 同上 |
| **换系出口** | address conversion · `WarpAddress` | `WarpLocation` ⇄ `BodyAddress` 的**唯一**双向转换点；解析不出的层级**显式返回 `null`**，不猜。 | 地址转换器 | 同上 §6.1 |
| **返航目标** | home return targets · `HomeReturnTargets` | 离开母星系后，把「银河系 + 太阳系」算成一对可跃迁目标（方向 = `-positionLy`，距离 = `lengthLy`）；离原点 1 ly 内不生成。 | 回家、返航点 | 同上 §6.1 |
| **参考轴** | frame forward · `frameForward` | 行星系 +Z 在天球上的单位向量。存档不存它，恢复后行星系平面会绕视线任意旋转。 | 朝向参考、天球 Z | 同上 §6.3 |
| **飞行存档** | flight save · `FlightSave` v1 | 只存重启后**无法重算**的六样：地址 / 全局位置 / 系内船位 / 船头 / 参考轴 / 锁定目标。 | 存档、进度（都太泛） | 同上 §6.3 |
| **写盘闸** | save gate | 跃迁途中与到主星 > 1 ly 时**不写**（伪积分船位会毁掉有效落点）；层级变化当场写，其余 3 s 一次且内容没变不写。 | 存档节流 | 同上 §6.3 |
| **补锁** | pending lock restore | 存档里的星表目标在重建那一刻还没解析完时，挂 30 s 待办、星表就绪后补锁，**不直接丢锁定**。 | 锁定重试 | 同上 §6.3 |

### 12.4 沉浸式立方体星图（2026-12-03 新增）

| 统一名 | 英文 / 代码 | 一句话定义 | 旧称 / 别称（别用） | 详见 |
| --- | --- | --- | --- | --- |
| **沉浸星图** | immersive star map · `ImmersiveChart*` | 新的 3D 星图：2 m 立方体区域，玩家走进去用；只平移 / 缩放，不旋转。 | 新星图、3D 星图新版 | [design/immersive-star-map.md](design/immersive-star-map.md) |
| **桌面沙盘星图** | tabletop sandbox star map · `StarMapRig` | 旧的 3D 星图（有底座、球面截面、可绕桌看）。现在的位置是**兜底**。 | 旧星图、沙盘 | [design/starmap-linkage.md](design/starmap-linkage.md) |
| **星图立方体** | chart cube · `cubeEdgeM` | 沉浸星图的显示与碰撞区域，默认边长 2 m。 | 星图区域、立方体空间 | 同上 §3 |
| **天文结构展开边界** | structure expansion boundary · `boundaryRadiusM` | 圈住被选中结构的黄色细圈半径，默认 21 cm；圈始终正对玩家。 | 展开边界、边界球、黄圈 | 同上 §3.2 |
| **被选中结构半径** | marked structure radius · `markedStructureRadiusM` | 边界半径 − 1 cm（默认 20 cm）；1 cm 间隙用来让圈与球面不共面。 | 选中半径、光球半径 | 同上 §3.2 |
| **挤压坍缩进程** | squeeze collapse progress · `squeezeDistanceM` | 在最小展开尺度上双手向内挤的长度，默认 10 cm；达到即快速坍缩。 | 挤压长度、收缩阈值 | 同上 §4.5 |
| **层内展开 / 坍缩** | tier expand / collapse | 被选中结构放大到填满立方体，画面换成它内部的下一层；坍缩沿姿态栈回退。 | 缩放层级、进入下一层 | 同上 §4 |
| **姿态栈** | pose stack | 每次展开压入父层取景，坍缩弹回，保证"退回去还是刚才那一层"。 | 历史栈、撤销栈 | 同上 §4.2 |
| **立方体 HUD** | cube face HUD · `ImmersiveHud` | 玩家在立方体外靠近某个竖直面时，离面 5 cm 出现的两页面板（星图设置 / 航线编辑）。 | 侧面屏幕、面板 | 同上 §10 |

---

## 13. 天文专业词汇（本项目实际用到的）

| 统一名 | 英文 / 符号 | 一句话定义 |
| --- | --- | --- |
| **恒星** | star | 自身发光的天体；本项目中心天体的常见类型。 |
| **行星** | planet | 绕恒星运行、不发光的天体。 |
| **卫星** | moon / satellite | 绕行星运行的天体。**不要用"月亮"指代任意卫星**；设计名与代码名见 §7「卫星」。 |
| **气态巨行星** | gas giant | `Rp ≥ 6 R⊕`；落地方式是**流体层顶（10 bar）**悬停，不是云顶。那一层**画成光谱海**（液态海面 + 天体光谱色），天空是**云墙** + **贴身云团**（2026-11-23 第二版，见 §「气巨 / 冰巨：深度剖面与光谱海」）。 |
| **海王星类** | neptune-like | `2.5 ≤ Rp < 6 R⊕`。 |
| **岩质行星 / 冰质行星** | rocky / icy | `Rp < 2.5 R⊕`，按平衡温度 240 K 分界。 |
| **矮行星** | dwarf planet | 介于行星与小天体之间；**是分类不是尺寸**（见 §7「矮行星」）。可锁定、可着陆。 |
| **黑洞** | black hole | 中心天体的一种；**暂不开放地表停靠**（2026-11-23，`P2-B7`）：阴影球面没有可画的"地面"（`ACCRETION_SHADOW` 不接管 T2），画面口径未定；机制上仍走平均球面 + 间隙，与"所有天体都可降"的**待补**项一致。 |
| **中子星** | neutron star | 中心天体的一种；致密天体。**可地表停靠**（2026-11-23 接入）：接触面 = 星体半径，平坦伪高度场，画面用 `PhotosphereSurfacePainter`。 |
| **白矮星** | white dwarf | 恒星演化末期的致密残骸（≈0.6 M☉、≈R⊕）：可作中心天体，也可作黑洞行星系里的绕转体；自身发光、**可地表停靠**（2026-11-23 接入，接触面 = 星体半径）。 |
| **两极射流** | polar jet · `compact/CompactStructure` | 中子星沿**磁轴**向两极伸出的可辨识结构：轴向 48 × 星体半径，核锥（tan 0.40 ≈ 22°）+ 暗鞘（tan 0.58 ≈ 30°），两层加法混合网格。抵达时两条射流分列本体两侧、铺满 60° 全角，本体只剩约 1.4° 视直径。**不是**日冕 / 日珥 / 吸积盘。 | 射流（口语）、喷流、jet |
| **日珥 / 针状体** | prominence / spicule · `star/StarLimbStructures` | 恒星圆面**之外**的两类结构，烘在一张 1024² 加法灰度贴图里：日珥 = 2–6 条磁拱（每条 2–4 股柔边细丝，弧顶 0.03–0.13 R）；针状体 = 轮廓上 96 根短毛刺（0.004–0.018 R）。与光球**同速同向**自转，只在有对流的恒星上出现。**没有任何弧几何**（旧的三块硬边板是 `BUG-0202`）。 | 立体结构（负责人截图用词）、火焰、毛边；**不要**与「日冕」（冕流 / 盔状结构）混用 |
| **谱斑 / 耀斑 / 暗条** | plage / flare / filament · `star/StarSurfaceDisc` | 圆面**之内**的三类磁活动特征：谱斑 = 活动区里的亮斑网（活动区噪声 × 纤维网络，+34%）；耀斑 = 带柔晕的亮点（约 65% 恒星有，+55%）；暗条 = 3 条大圆暗带（−16%）。全部乘 `magneticActivity`，致密残骸为 0。 | 亮斑、太阳黑子旁边的亮圈、暗纹；**不要**把「暗条」说成「黑子」（黑子是本影/半影的圆斑） |
| **结构包络** | structure envelope · `CompactStructure.structureRadii` | 天体"看起来占多大"的半径，单位 = 星体半径：射流全部顶点里离原点最远的距离（中子星 ≈ 72.9R）；无射流天体 = 1（本体）。**深度压缩 / 近域安全**按它摆位；**构图（抵达距离）**按 `framingRadii`（射流横向 48R，两端落在 30° 半角上）。 | 包络球；**不要**与"光球半径"混用 |
| **伴生天体** | companion body · `CompanionBody` | 绕中心天体转的**致密残骸**（中子星 / 白矮星），与「行星」不同：公里级半径、自发光（无昼夜相位）；**可地表停靠**（2026-11-20 拍板）。目前只出现在 authored 的黑洞测试行星系（`BlackHoleTestSystem`）。 | 伴星（口语）、绕转致密体 | [changes/2026-11-18-black-hole-test-system.md](changes/2026-11-18-black-hole-test-system.md) |

> **2026-11-20 拍板「所有天体都可以降落」**：上表四类的"不可着陆"表述**全部作废**。
> 落地方式 = 每种天体给一个**接触半径**（岩质 = 地表 / 气巨 = **流体层顶（10 bar）** / 恒星 = 光球 / 致密 = 视界或星体半径）
> + 除了岩质类以外的**平坦伪高度场**（起伏 0 ⇒ 落点判定恒 `READY`）。见
> [修改报告](changes/2026-11-20-landing-dock-and-takeoff.md) §2.6。
> 仍未定的是**画面**：黑洞的"地面"看不见（视界不发光），需要单独立视觉口径。
>
> **2026-11-23 状态（`P2-B7`）**：气巨 / 冰巨 / 恒星 / 中子星 / 白矮星**已接入**平坦伪高度场与 5 m 停靠
> （模拟器已验证：太阳 5.000 m 停靠、判定 `READY`）；**黑洞仍不开放**，等上面的画面口径拍板
> （`PlanetLanding.centerProfileOf` 对黑洞返回 `null`，单测 `CenterBodyLandingTest` 钉住这条）。
>
> **2026-11-30 状态（登陆许可）**：上两条的"已接入"描述的是**机制可用**，不是"产品开放"。
> 已验收登陆效果的天体只有**类地行星**，其余四类的近域画面仍在研发。主分支由
> **登陆许可**（`planet/LandingPermission`）关闭它们：不接管 T2/T3、降落返回
> `BODY_NOT_PERMITTED`、不产生出舱交接单。口径见 [设计 §3.1](design/landing-and-terrain.md)、
> 研发在 `lab/celestial-lab` 分支（[规范](labs/celestial-lab-branch-spec.md)）。

| 统一名 | 英文 / 代码名 | 一句话定义 | 旧称 / 不要写 |
| --- | --- | --- | --- |
| **登陆许可** | landing permission · `LandingPermission` | **这一版**允许降落并进入近域（T2/T3）的**天体类别**集合，代码常量、用户不可见。主分支只含「类地行星」；四类未验收天体在 `lab/celestial-lab` 分支研发。关掉一类 ⇒ 该类天体的近域不接管、接近请求返回 `BODY_NOT_PERMITTED`、不发出舱交接单。 | 降落白名单、天体开关、解锁表（都是口头说法，不要写进文档） |

### 气巨 / 冰巨：深度剖面与光谱海（2026-11-23，同日两版）

> 第一版动因（**仍然是事实**）：气巨没有固体表面，氢在 33 K / 13 bar 以上是超临界流体，
> 气 / 液之间没有分界面；"1 bar"只是科学界的约定零点。
> 第二版动因（**用户口径**）：「当前气态行星效果很差」——超临界那套画出来是一片灰蓝霾，
> 改成 **光谱海 + 全云天空 + 贴身云团**。详见
> [第一版报告](changes/2026-11-23-gas-giant-deep-atmosphere.md) ·
> [第二版报告](changes/2026-11-23-gas-giant-liquid-sea-and-clouds.md)。

| 统一名 | 英文 / 符号 | 一句话定义 | 旧称 / 不要写 |
| --- | --- | --- | --- |
| **流体层顶** | fluid layer top | 气巨 / 冰巨的**接触面**：10 bar 层（木星约 −90 km、T≈340 K），可见光光学厚度 ≈ 1。降落 5 m 停靠停在这里。**这一层画出来就是光谱海**（同一高度，一个说高程、一个说画面） | 云顶（作接触面时）、"表面" |
| **光谱海** | spectral sea · `GasGiantSeaSkin` | 气巨 / 冰巨**表面 100% 的液态海面**：解析涟漪（45 m 波长）+ 涟漪亮部 + **随眼高的距离雾**（流体层顶 4 500 m → 云底 900 m，2026-11-30 起；此前恒 900 m）。颜色 = 天体的**光谱色**（由 `BodyScale.seed` 确定性取深红 / 深琥珀 / 深绿 / 深青 / 深蓝 / 深紫之一），不是云顶反照率 | 液面（口语）、超临界流体、海洋（岩质的） |
| **云墙** | cloud wall | 气巨天空的**完全不透明**底：任何方向都只有云，没有星空、没有太阳盘、没有地平线亮边。`skyColorInto` 恒返回 true | 天空盒、大气霾、渐变天 |
| **贴身云团** | local cloud blobs | 玩家身边 84 m 格子里的云团（半径 26–62 m）：格子锚在**眼位**、z 用**绝对高程** ⇒ 任何高度身边都有云，玩家是**穿过**它们而非抬头才有 | 体积云（泛指）、云层带、贴图云 |
| **流体层** | fluid layer | 流体层顶以下的流体（气液不分）。**只保留高程 / 接触语义，画面口径已作废**（2026-11-23 第二版不再做软相位过渡） | 海洋、液态表面、熔岩海 |
| **深度剖面** | depth profile · `DeepAtmosphereProfile` | 以流体层顶为 0 m、向上为正的高程轴：标高、1 bar 高程、光学厚度倍数。**只回答"高程 ↔ 气压"，不再决定画面** | 大气参数表 |
| ~~**软化带**~~ | ~~fluid boundary half width~~ | **作废**（2026-11-23 第二版）：原设计是流体层顶上下 30 / 25 km 的 `fluidPhase` 平滑带，替代"弯月面"。现在这里就是光谱海的液面 | 雾层、过渡层（口语） |
| ~~**光谱滤镜**~~ | ~~spectral filter · `filterInto`~~ | **作废**（2026-11-23 第二版）：原设计按高程逐通道算透射 `T(λ)=exp(−τ(λ)·exp(−h/H))`。它把画面压成一片灰蓝霾，现由光谱海 / 云墙各自带色 | 深色滤镜（口语）、色调 |
| ~~**云层带**~~ | ~~cloud layer band~~ | **作废**（画面层，2026-11-23 第二版）：气巨 95 / 58 / 22 km、冰巨 57 / 42 km 的天文事实仍成立，但不再用于画云；云改由贴身云团 + 云墙表达 | 云顶球壳（旧几何口径） |

| **光谱型** | spectral class | O B A F G K M（按有效温度从高到低）。 |
| **有效温度** | `Teff` | 由 Stefan–Boltzmann 反解的表面温度，单位 K。 |
| **光度** | `L/L☉` | 相对太阳的辐射功率；主序中段 `L ∝ M^3.5`。 |
| **质量函数** | IMF | 恒星质量的分布（本项目用 Kroupa 2001 三段幂律）。 |
| **轨道半长轴** | `a` | 行星轨道的平均半径；由周期按开普勒第三定律反推。 |
| **轨道相位（恒定）** | orbital phase (constant) | 行星在轨道上的初始角度。本项目**由 `(systemId, 天体序号)` 确定性给出，游戏时间推进不会让它变化**；没有"当前时刻"，也没有自转角（2026-11-22 定，见 [`planetary-orbit-model.md`](design/planetary-orbit-model.md) §5）。 |
| **平衡温度** | `Teq` | 行星接收辐射的平衡温度，决定岩质 / 冰质 / 熔岩。 |
| **宜居带** | habitable zone | `0.95√L < a/AU < 1.37√L` 的保守区间。 |
| **角径 / 半角** | angular diameter / half-angle | 天体在眼里张开的角度；分带判据用**半角** `θ`。 |
| **张角** | angular size | 与"角径"同义，口语词。 |
| **红移** | redshift `z` | 星系退行导致的光谱偏移；深空星表用它估距离。 |
| **类星体** | quasar · `StarMapFillSample.quasarMpc` | 可观测宇宙星图里、星系群表覆盖不到的那层实测点（Quaia）。坐标是 Mpc。不要叫「星点」或「星系」。 |
| **统计延续** | continuation · `continuationMpc` | 类星体样本之外、直到微波背景壳的密度格心。来自冻结的线性场，**不是观测到的星系**。画出来的样子叫**絮状结构**。 |
| **絮状结构** | flocculent web | 统计延续在体积雾里呈现出的密度起伏。位置来自直角格子，不是按半径堆出的同心壳。不再单独画成光点。 |
| **体积雾** | volume fog · `StarMapVolumeFog` | 星系级以上的半透明淡紫。有密度的地方都留下一层淡底，密处更亮，整片同样密时压在淡底上，避免又叠成实心球，也避免缩小后只剩中心一小块。单片覆盖度上限 0.12。星系级及更近不画。颜色与沙盘上的星系点无关。模拟器版是密度薄片，真机版是同一密度的视线步进。壳不透明时和内部一起藏。 |
| **星图航点** | star map waypoint · `StarMapWaypoint` | 航线航点（或锁定目标）在星图沙盘上的**几何表示**：世界坐标 + 层级（行星系 / 星系 / 团 / 天体）。团档时下层航点折到祖先、放大后连续裂开；被瞄准的那一站由锁定圈替换。**不是**「跃迁航点」，也**不是**「航线航点」本身（那是飞行输入，星图航点只是它的投影）。 | 航点（星图语境）、导航点、光点 |
| **导航联动** | star map linkage | 有目标飞行时，程序驱动星图**平移 / 缩放**去对准下一个星图航点、每到一层结构取景一次。玩家抓握 / 拖动时让位。**不是**锁定机制，也**不是**玩家手势。 | 星图联动、地图跟随 |
| **联动序列** | linkage sequence | 一次联动由最多 4 段组成：**缩小 → 平移 → 取景 → 锁定**，相邻段共用端点，整条可被玩家一次性取消。**不是**「一段动画」：段可以按前置判断跳过，也可以把"缩小"并进"取景"。 | 联动动画、过场 |
| **起点段** | ship-origin link | 星图航点虚线里 `[飞船标志] → 下一个星图航点` 的**那一段**。颜色与飞船标志同源：途中红、非途中绿；**后续航点之间的段恒绿**，不受它影响。 | 飞船连线、第一段导航线 |
| **赤经 / 赤纬** | RA / Dec | 天球赤道坐标，单位度；星表与贴图的基准。 |
| **银道坐标** | galactic coordinates | 以银河系盘面为基准的经纬度（`l` / `b`）。 |
| **银心** | galactic center | 银河系中心方向；开局**窗外正前方**是它（银纬 −3°），由开局船体姿态 `A₀ = galacticAimAttitude()` 保证 —— 于是锚点模型水平朝 Stage −Z 与"窗外正前方是银心"同时成立（`R₀ = A₀⁻¹`）。 |
| **光年** | ly | `9.461×10¹² km ≈ 63,241 AU`。 |
| **天文单位** | AU | `1.496×10⁸ km`；行星系内距离单位。 |
| **秒差距** | pc | `3.2616 ly`；星表常用单位（kpc / Mpc）。 |
| **千光年 / 百万光年 / 十亿光年** | kly / Mly / Gly | 跃迁三档的量级单位。 |
| **光速** | c | `299,792.458 km/s`；速度档上限的参考量。 |
| **太阳质量 / 地球半径** | M☉ / R⊕ | 生成参数的归一化单位；**不要写成"M_sun"或"R_e"**。 |

---

## 14. 数据、调试与验证

| 统一名 | 英文 / 代码 | 一句话定义 | 详见 |
| --- | --- | --- | --- |
| **星表** | star catalog · `STC2` | 运行时二进制星表（HYG v4.1，8,920 颗 ≤6.5 等）。 | [star-catalog.md](astronomy/star-catalog.md) |
| **深空星表** | deep-sky catalog · `DSC3` | 2,068 个深空天体的二进制星表（OpenNGC + Abell）。 | [deep-sky-catalog.md](astronomy/deep-sky-catalog.md) |
| **HYG** | HYG v4.1 | 公开星表数据源（CC BY-SA，已署名）。 | [astronomy/README.md](astronomy/README.md) |
| **OpenNGC / Abell** | —— | 深空天体数据源；许可与署名见源目录。 | 同上 |
| **调试指令** | debug command | 通过 8766 端口 HTTP 通道发进 App 的一行命令（`nav status` / `porthole force back` …）。 | [debug-command-channel.md](architecture/debug-command-channel.md) |
| **JVM 单测** | unit test | 不需要设备、2 秒内跑完的纯函数测试；`.\gradlew.bat :app:testDebugUnitTest`。 | —— |
| **模拟器已验证** | emulator-verified | 在 PICO 模拟器上跑出的结论（数值 / 日志 / 判定层）。 | [KB 规则](../.cursor/rules/shared-knowledge-base.mdc) |
| **真机已验证** | device-verified | 在真机上跑出的结论；**观感类只能到这一档**。 | 同上 |
| **未验证** | unverified | 既没实测也没真机；不得当作结论使用。 | 同上 |
| **KB 编号** | KB C15 / C20 … | `docs/knowledge-base\` 里的实测结论编号，引用时带编号。 | 同上 |

---

## 15. 易混对照（必须区分的成对名词）

| 容易混的一对 | 区别 | 判据 |
| --- | --- | --- |
| **天体唱片机 ↔ 天体唱片 ↔ 天体唱片文件** | 天体唱片机 = **舱内那台装置**（听）；天体唱片 = **平板 app**（做，2026-12-11 改名）；天体唱片文件 = **那个 `.jpg`**（被做、被放上去）。 | "打开唱片机"只能指装起来；"生成唱片"发生在天体唱片 app 里；说"唱片坏了"指文件 |
| **恒星系 ↔ 行星系** | 同义，**但只能用一个**：UI 写"恒星系"，设计与代码写"行星系 / `planetarySystem`"。 | "恒星系统"专指双星 / 多星，**禁止**用来指行星系 |
| **星系 ↔ 银河系** | 星系是**类别**，银河系是**某一个**星系的名字。 | 说"河系星系"就是错 |
| **星系团 ↔ 星团** | 星系团 = 星系的集合（Mly 级）；星团 = 一个星系内恒星的集合（pc 级）。 | 本项目最高档是**星系团** |
| **注视锥 LOD ↔ 活跃度档** | 前者按**每扇窗的外法线**管"窗内那颗天体画多细"；后者按**平滑后的注视方向**管"这整扇窗的内容档（A 全效果 / B 星尘降频 / C 停渲染）"。 | 判据输入不同：一个要窗法线，一个要注视方向；两者可以同时处于不同档 |
| **注视方向 ↔ 头朝向** | 判档用的**注视方向**是头朝向经 200 ms 一阶低通平滑后的结果；原始头朝向带心跳 / 颈肌抖动，直接判会让档位在阈值上每帧翻转。 | 两者在静止时相同、转头时差一截；"我要不要平滑"不能改成"看头就行" |
| **天球 ↔ 天空盒** | 天球是内翻球 + 程序化 / 贴图分层；本平台**没有天空盒组件**。 | 说"我们的天球是天空盒"即为错；但"平台没有 Skybox 组件"是平台事实，写平台限制时可以出现这个词 |
| **地形自阴影 ↔ 假 AO ↔ 微法线** | 自阴影看**太阳仰角 vs 地平线仰角**（4 km 范围，跟太阳转）；假 AO 看 8 m 局部起伏（与太阳无关）；微法线是 0.6 格细节法线（只改受光方向）。 | 转太阳时只有自阴影那项会变；假 AO 与微法线不变 |
| **地平线图 ↔ 高度场 ↔ 阴影贴图** | 地平线图存**仰角**（1 字节/方位，只读不比较深度）；高度场存**高程**（米）；阴影贴图是**深度图**方案，本项目不用。 | 量纲不同：角度 / 米 / 深度值 |
| **导航球 ↔ 中央球** | 导航球 = 第三层读数（球心在锚点模型）；中央球 = HUD 的抓握把手（在脸前 0.95 m）。 | 一个在船体外，一个在眼前 |
| **准星 ↔ 指向光标 ↔ 中央球** | 准星 = 船头指示（在导航球上，跟着姿态转）；指向光标 = 手柄落点（跟着射线走）；中央球 = 抓握把手。 | 三者都是"黄的东西"，但**跟谁动**不同：姿态 / 射线 / 头 |
| **自动朝向 ↔ 跃迁对准** | 自动朝向 = 跃迁准备流程里的一次转向（四段剖面、玩家姿态输入被闸住、**在跃迁流程启动之前**）；跃迁对准 = `applyWarpAlignment` 的 `slerp` 位置控制（**在 `ALIGNING` / `CHARGING` / `TRANSIT` 期间**）。 | 判据：谁写的姿态 —— 前者按角速度剖面发轴位，后者按时间进度直接插值；两者不能同一帧都写 |
| **跃迁准备 ↔ 跃迁升级** | 准备 = 还没推越界档（或还没对准）时的提示；升级 = 对准之后、升档倒计时的提示。 | 两个提示都用准星下方那一块，**互斥**，不同时出现 |
| **目标光点 ↔ 指向光标** | 目标光点 = 被锁定目标在导航球面上的**真实方位**（跟 `R`，随天球转）；指向光标 = 手柄落点（跟射线，落空停 1.15 m）。 | 两者都是小光点，但**跟谁动**不同：天球 / 射线 |
| **星系光点 ↔ 星图光点** | 星系光点 = **窗外**真实星系在角径 < 3 px 时的画法（一个高斯点，随距离长成贴片、再长成模型）；星图光点 = **沙盘**上表示星系/类星体的点云。 | 同名不同层：一个在窗外世界，一个在舱内沙盘 |
| **目标指向箭头 ↔ 指向光标** | 箭头在指向环上、恒围绕准星，回答"往哪转"；光标是手柄往哪儿指。 | 箭头跟 `Δ`，光标跟射线 |
| **星点 ↔ 星尘** | 星点 = 天球上的远景几何星（球面，随天球转）；星尘 = 舱内近处的 3D 拖尾团（以锚点为中心，**不随天球转**）。 | 星点在球面上，星尘在球内；日志键分别是 `CATALOG` 与 `STAR-DUST` |
| **锚点模型 ↔ 空间锚点** | 前者的位姿刚性绑定飞船本体（是标定用的替身模型）；后者是平台的空间定位点。 | 裸说"锚点"一律指空间锚点 |
| **锚点模型 ↔ 飞船本体** | 锚点模型**不是**飞船本体，只是"位姿刚性绑定"它：飞船位姿是唯一的真值源，模型是它在舱内的可抓握显示。 | 写成"等价于本体 / 本体的映射"会引出"移动模型 = 移动飞船在空间里的位置"这类错误推断 |
| **舷窗 ↔ 窗面 ↔ 窗框** | 舷窗是装置整体；窗面是 Portal 平面；窗框是有厚度的实体边。 | "玻璃"只指窗面材质 |
| **姿态 ↔ 朝向 ↔ 方位** | 姿态 = 三轴旋转（四元数）；朝向 = 某一轴指向；方位 = 水平角。 | 说"转 90°"必须说绕哪个轴 |
| **界面文案 ↔ 专名（数据名）↔ 专名显示名** | 界面文案（标题 / 行标签 / 读数 / 单位说明）跟界面语言变；**专名数据名**（`水星` / `星系群 PGC 1014` / `(虚拟)未知恒星-…`）是数据，两种语言里必须指向同一个 id，**永不改**；**专名显示名**是渲染时由 `ReadoutTexts.displayName` 映射出来的那一个（`Mercury` / `cluster PGC 1014` / `(virtual) unknown star-…`）。 | 改语言时变的是界面文案与显示名；数据名出现在 `PlanetSeed.name` / `StarMapTargets.name`，也是 `StarMapSearch` 的输入格式与存档 / 航线草稿的匹配键（2026-11-23 `P3-C8c` 定边界、`P3-C8d` 定映射） |
| **毫米档 ↔ 毫米级细节** | 毫米档 = **深度契约**（0–30 m 内前后差 1 mm 不闪）；毫米级细节 = **看得见的起伏**，只在 1–2 m 内（30 m 处 1 mm = 0.03 px）。 | 一个管时间域闪烁，一个管空间分辨；写成"毫米档保证看得见 1 mm"即为错 |
| **超巡 ↔ 巡航** | 本项目只有"行星系超巡"（supercruise）；**不存在**普通"巡航"。 | 写"巡航"即含糊 |
| **跃迁 ↔ 传送** | 跃迁是飞行态（可随时跳出）；传送是瞬移。 | 本项目**不做**瞬移 |
| **越界档 ↔ 无限加速** | 越界档是**档位机的边界段**，不是真的无限加速；它只把速度保持在本档 `v_max` 并请求升档。 | "无限加速档"是它的旧称 |
| **干扰范围 ↔ 逃逸锥 ↔ 逃逸圈** | 范围 = 禁升档的状态（72.5°/60° 回滞）；锥 = 允许出去的方向（**全角 60°**，2026-11-05 定）；圈 = 这个锥与导航球面相交画出的虚线圆（现行唯一可见形态）。 | 三者同源但不是一个东西；**全角口径只有一种**，不再写"半角 30°/全角 60°待定" |
| **船头候选 ↔ 锁定目标** | 候选 = 每帧只读算出的"船头正对着谁"（界面那一行显示它）；锁定 = 玩家点按钮确认的结果（`warp.target`）。 | 两者常常相同，但**只有点按钮**才把候选写成锁定；候选变化不会改动锁定 |
| **目标锁定 ↔ 跃迁落点** | 锁星体只用于对齐 / 显示（星体没有落点语义）；跃迁档只能锁三层结构（行星系 / 星系 / 星系团）。 | 锁着星体时推满油门升不到跃迁档，HUD 那行会写"星体，不参与跃迁" |
| **落点 ↔ 着陆地** | 落点 = 跃迁抵达停下处；着陆地 = 真正接触地表。 | 本项目落点停在"天体旁"，不接触表面 |
| **光晕 ↔ 自发光** | 光晕是外圈加法面片；自发光是材质属性。 | 观感问题先分这两类 |
| **impostor ↔ 代理** | impostor 特指"圆面 + 外发光"的远域贴片；"代理"是更宽的说法（含球面代理 T1）。 | 指向具体实现时用 impostor |
| **天空层 ↔ 星图层 ↔ 跃迁档** | 三套东西以前都用 `L` 编号，现已改名：天空层用**名字**（天球底 / 星点 / 深空 / 系内），星图用**「星图 N 级」**，跃迁用**档位名**。 | **禁止再写裸 `L0`–`L3` 指任何一套**；见 §16.3 |
| **表面接管带 ↔ 大气层 ↔ 地平线 ↔ 天球半径** | 四件不同的事：接管带是**尺度过档的张角区间**（由高度算，无大气天体同样有）；大气层是有大气天体在这一段的**额外表现**（雾色 / 临边），不参与判定；地平线是 `sqrt(2Rh)` 的**距离**，是地面尺度的**下限判据**；天球半径是**容器**尺寸，改它不影响太空绘制尺度。 | 四者的量纲不同：角度区间 / 物质层 / 距离 / 半径。把接管带说成"大气层"即错（月球没有大气但同样有接管带） |
| **地面绘制尺度 ↔ 摄像机高度** | `groundDrawDistanceM` 是"从眼睛算起、地面画多远"的**距离**；摄像机高度 `h` 只是它的**输入**（`= min(1.2 × D(h), 40 km)`，每帧重算）。高度变化由 `D(h)` 吸收，`1.2` 不碰高度。 | 一个是距离、一个是高度。问"视距是不是相机高度"即错；把 `k` 当成"高度倍数"也错 |
| **天球跟眼（太空）↔ 地面天空（表面）** | 太空段：天球**只平移不旋转**，星空相对惯性系不动 —— 「无限远应有行为」只在**惯性参照系**成立。表面段：参照系是**当地地平线**（`SurfaceFrame.up`），玩家走一段弧 `up` 就转，同一片星空必须跟着转 ⇒ 朝向改由 `GroundSkyOrientation` 给。 | 两条约定都叫"天空跟眼"，但参照系不同。把太空那条搬到地表，表现为"怎么走星空都不变" |
| **跃迁航点 ↔ 航线航点 ↔ 星图航点 ↔ 航段** | **跃迁航点**是跃迁途中锚定的**上级结构**（星系团 / 星系），抵达它只降一档、不开 10 秒窗口、不算落点；**航线航点**是航线上的一项（天体附近 + 动作：无动作 / 降落）；**星图航点**是航线航点（或锁定目标）在**星图沙盘上的几何表示**（世界坐标 + 层级，可折叠、可被锁定圈替换）；**航段**是航线里两个航点之间的一段飞行。 | 裸称「航点」有歧义：跃迁语境指第一个、航线语境指第二个、星图语境指第三个，正文必须加限定词；航段是**一段过程**，不是航点 |
| **绕行门 ↔ 逃逸锥 ↔ 安全锥** | 绕行门是背面落点绕行段的终点（方向 + `6 × 接近壳` 半径，执行细节）；逃逸锥是允许升档的朝向（全角 60°）；安全锥是 `WaypointAim` 允许直线瞄准的最大偏轴（80°，超出会穿天体）。 | 三个都叫"锥 / 门"但一个管**绕行航路**、一个管**升档条件**、一个管**直线安全**；别把绕行门说成"逃逸门" |
| **自动驾驶 ↔ 调试自动演示** | 自动驾驶吃**航线**、会规划与降落；`DEBUG_FLIGHT_AUTOPILOT` 是 15 s 固定时间表，只驱动姿态轮盘，没有目标、不落任何位置。 | 看有没有"目标"：有 = 自动驾驶，没有 = 调试演示 |
| **停靠 ↔ 地表停靠** | **停靠** = 跃迁到站停在天体**旁**（离表面几千公里，速度三轴归零）；**地表停靠** = 贴着**接触面上方 5 m** 并锁死（转向/加减速/跃迁全禁）。 | 看离地高度：几千公里 = 停靠，5 m = 地表停靠；"停靠姿态""停靠全角""停靠层级"里的停靠一律是前者 |
| **表面角位移 `σ` ↔ 天空重烘阈值** | 转角恒等于 `σ`（与半径无关），所以**任何阈值都必须用角度**；"走多少米"在小天体与巨行星上差 200 倍。 | 地球 111.2 km = 1°，1 km 小行星 17.5 m = 1°。用米写阈值即错 |
| **全局位置 ↔ 天体地址** | 位置 = 连续坐标（"我在哪"，可以不在任何天体上）；地址 = 离散编号（"指哪一个天体"）。 | 把"存档位置"说成"存档层级"即错；跃迁中途跳出的船位**没有**对应地址 |
| **飞行存档 ↔ 舱内摆位存档** | 飞行存档（`FlightSave`）= 层级 / 船位 / 姿态 / 锁定；舱内摆位存档（`CabinLayoutStore`）= 星图桌与平板的位姿。两份文件、两个模块。 | 问"重启后回到哪"指前者，问"平板在哪"指后者 |
| **舱内传送门 ↔ 出舱口 ↔ 接引光柱** | 传送门在**舱内地板**（虚拟装置）；出舱口在**飞船机身**（外形的一部分）；光柱是连接两者的**光**，落点是地表上的**位置**。 | 三者在两个不同的 Stage 里：传送门 = 房间 Stage，出舱口 / 光柱 / 落点 = 地表 Stage。写"走回传送门"指屏幕上的光圈，写"回到光柱"指地表落点 |
| **驾驶舱离地 5 m ↔ 起落架高度** | 前者是**房间 Stage 相对接触面**的高度（俯瞰视野）；后者是**飞船模型接地点到地形**的高度（由模型量出）。 | 两个数**永不相减、永不相加**。"5 m 太高所以起落架悬空"即错 |
| **全息移动 ↔ 传送/瞬移** | 全息移动 = 人偶**沿地表走过去**，视角在松杆时才对齐；瞬移 = 位置直接改变。 | 看中间有没有"走路"这一段。没有走路过程的就是瞬移（本项目不做） |
| **虚拟形象 ↔ 锚点模型** | 虚拟形象 = **玩家**出舱后的替身（跟头/手/脚）；锚点模型 = **飞船**位姿的替身。 | 一个代表玩家，一个代表飞船；两者互不绑定 |
| **眼手协同（Gaze-Pinch）↔ 直接捏合（DirectPinch）↔ Poke ↔ 手部射线** | 四者都是官方交互方式，按 `InteractionKind` 区分：眼手协同 = **注视选目标 + 捏合确认**（远/近都行，系统默认）；直接捏合 = 手靠近物体后捏合（近场）；Poke = 食指指尖戳（近场，不做空间拖拽）；手部射线 = 手掌发射线 + 捏合（远场）。 | 判据是"目标怎么选的"：眼睛选 = `GazePinch`；手够过去 = `DirectPinch`；指尖碰 = `Poke`；手掌指 = 手部射线。**不要用"手势操作源"一言以蔽之**；口语的「手眼交互 / 手眼协同」一律写 **眼手协同**（2026-12-08 定，见 [design/hand-eye-interaction-lessons.md](design/hand-eye-interaction-lessons.md)） |
| **平台眼手落点 ↔ 我们自算的注视射线** | 前者是平台用真眼追射线算出的命中（`SpatialTapValue.targetEntity` + 换算后的 `position`），**判定以此为准**；后者是我们自己读 `EyeTrackingProvider` 拼的射线，平台不开放 hover 细节（隐私），所以**只能做悬停反馈**。 | 判据是"谁在判"：点击/选择 = 平台；高亮/展开 = 我们。把后者拿去判"点了哪一行"即错（[BUG-0307](bugs/BUG-0307-hud4-tap-lands-one-row-low.md)） |
| **抓握键（握拳）↔ 官方 pinch** | 捏合是官方语义（选中 / 点击 / 拖动，由平台派发）；本项目**握拳**是自定的抓握键（走手部关节 + 自建壳）。两者分工不同、不抢同一个手势。 | 看到"抓握"写握拳，看到"点击/拖动面板"写捏合。写"捏合 = 抓握"即错 |
| **系统豆包 ↔ 豆包大模型 API ↔ 豆包助手 API** | **系统豆包** = PICO OS 6 内置的语音助手（悬浮球、唤醒词，**第三方零接口**）；**豆包大模型 API** = 火山方舟 `responses/chat`（**原生 Function Calling**）；**豆包助手 API** = 方舟的"豆包 App 同款"接口（`ark-beta-doubao-app`，**仅文本、单功能、不能与自定义 FC 混用**）。 | 说"接入豆包"必须指明是哪一个；把"系统豆包"当可调用的 API 即错（[ADR-0032](architecture/ADR-0032-doubao-perception-and-voice-agent.md) §1.1、§1.4） |
| **豆包悬浮球 ↔ 蜂鸟代理体** | 悬浮球是**系统豆包**的 UI（应用无权隐藏/移动/塞进模型）；蜂鸟代理体是本项目自建的**应用内语音代理**，没有球、可被 FC 驱动、声音用 `SpatialAudioTrackExtension(OBJECT)` 绑在自己身上。 | 判据是"谁在画"：系统进程 / 本应用。写"把豆包塞进蜂鸟"即错（系统窗口不开放，[ADR-0032](architecture/ADR-0032-doubao-perception-and-voice-agent.md) §1.1、§2 D4） |
| **"豆包的空间音频" ↔ 空间音频接口** | 不存在"豆包的音频"这回事：`SpatialAudioTrackExtension` 是 **PICO Spatial SDK** 的能力，作用对象是**本应用进程里的 `AudioTrack`**；云豆包的 PCM 落进本进程，所以能绑；系统豆包的声音在系统进程，**没有句柄**。 | 判据是"这条 PCM 是谁产的"：自己产的 = 能绑；系统豆包的 = 绑不上（[ADR-0032](architecture/ADR-0032-doubao-perception-and-voice-agent.md) §8 Q2） |
| **PSP ↔ Space Pro** | 本项目文档统一写 `PICO Space Pro`（正文可简称 `Space Pro`）；`PSP` 在业界通用指 PlayStation Portable，**不要用在文档里**，日志键与代码名里也不要出现。 | 看到 `PSP` 一律替换为 `Space Pro` |
| **「小蜂小蜂」↔ 系统豆包的唤醒** | 「小蜂小蜂」是本项目**本地 KWS** 的唤醒词（sherpa-onnx 开放词表），只唤我们进程里的蜂鸟代理；系统豆包的唤醒词归 OS，第三方改不了也听不到。 | 判据是"谁在听"：本项目 `AudioRecord` / 系统助手进程。说"用唤醒词唤起豆包"时，必须写清是**蜂鸟代理**还是**系统豆包**（[ADR-0033](architecture/ADR-0033-hummingbird-companion.md) §2.3） |
| **悬停 ↔ 栖停** | 悬停（`HOVER`）= 在空中定点拍翅（片子 `Fly`）；栖停（`PERCH`）= 落在物体表面附近不动（片子 `Idle`，说话时 `Call`）。 | 判据是有没有"落下去"这一步。写"停下来说话"必须说是哪一种 —— 两种播的片段不同（[design/hummingbird-companion.md](design/hummingbird-companion.md) §7.1 · §8） |
| **`Fly` ↔ `Glide` ↔ `Call` ↔ `Peck`** | 四个**片段名**，来自蜂鸟 GLB 的 `animations[].name`：`Fly` 悬停 0.1 s 循环（10 Hz 振翅）、`Glide` 滑翔 3.0 s、`Call` 栖停张嘴 1.6 s、`Peck` 低头啄 1.8 s。 | `Call` 的通道**只有 rotation 且翅膀收拢** ⇒ 悬停中播不了；"说话"不等于播 `Call`（[ADR-0033](architecture/ADR-0033-hummingbird-companion.md) §2.2 D2a） |
| **跟随 ↔ 带路** | 跟随（`FOLLOW`）= 悬停在玩家眼前，随玩家移动重算；带路（`LEAD`）= 依次飞向 `fly_to` 给出的锚点，每到一处停 1.2 s 回头看。 | 判据是"目标点从哪来"：玩家头位 / 锚点清单。两者都用同一套弹簧运动学（[design/hummingbird-companion.md](design/hummingbird-companion.md) §7.1） |

---

## 16. 弃用词与新旧对照

### 16.1 已删除的概念（不要再写）

| 弃用词 | 现状 | 为什么 | 替代 |
| --- | --- | --- | --- |
| **主窗** | **删除** | 舷窗只是观察口；"哪扇窗是主窗"会导致换墙 / 多窗 / 无窗时船头跟着变 | 船头只由锚点模型姿态决定 |
| **每窗 160 条 / 固定球裁剪** | **删除**（2026-11-05） | 160 条与窗大小、距离无关：整墙风挡刚好，0.5 m 舷窗 160 条里只有 1–12 条真穿过窗孔，其余全是白花的顶点 | **条数预算**（`clamp(215·Ω, 40, 160)`）+ **孔径视锥** |
| **星尘平移走廊 / 走廊远端 `FAR`** | **删除**（2026-11-05） | 走廊是为了让固定球裁剪有料可裁；粒子改到孔径视锥里养之后"走廊"与"远端按窗距抬高"都不再有意义（BUG-0040 / BUG-0041 的成因随结构消失） | **孔径视锥** |
| **舷窗 = 船头** | **删除** | 同上；这是"主窗"的另一种写法 | 船体姿态 = `ShipAnchorPose.attitude` |
| **舷窗坐标系 / `portholeFrame`** | **改名** | 名字暗示"从窗推坐标系" | 一度改为**舱室标定基准 `cabinFrame`**，2026-11-04 起该常量也**删除**（Stage 坐标即舱室坐标） |
| **沉浸度（immersion 0→100）** | **删除**（2026-11-05 终局拍板） | 平台代码不可设（`internal`），产品决定不做 | 舱内固定 `StageStyle.Mixed`。**不要在任何设计里重新引入 immersion 驱动** |
| **曲面屏** | **改名** | 形态已定为 2D 平面 | **驾驶观察屏** |
| **方位滑块** | **删除** | 已由中央球取代 | **中央球** |
| **收起态图标**（`renderCollapsedIcon`） | **删除**（2026-12-03） | 中央球不再兼任图标；展开入口是面板原位置的标称矩形 | **单屏展开** |
| **整组自动收起 3 s**（`HudDeckAutoCollapse`） | **删除**（2026-12-03） | 四块不再同时开合，改成每块独立计时 | **单屏展开**（5.0 s） |
| **屏幕外目标箭头**（`ScreenEdgeArrow` / `EdgeArrowAdapter`） | **删除**（2026-11-06） | 它只覆盖"目标在该窗窗外"这一种情形：目标在船后、在房间另一侧时有窗贴不上，而六扇窗各画一份就会同时冒出六个箭头，且看不出"该往哪边转" | **目标指向箭头**（导航球指向环）+ **目标光点** |
| **超星系团（作为最高档）** | **不做** | 本项目最高档停在星系团 | 星系团跃迁 |
| **目标捕获** | **改名 / 语义拆开**（2026-11-08） | "捕获"暗示飞船自己挑目标；现在飞船只算**只读候选**，写成锁定必须玩家点按钮 | 显示用 **船头候选**（`headingCandidate`），写入用 **锁定**（`warp.target`） |
| **导航球自动锁定 / 自动重锁** | **删除**（2026-11-08） | 玩家只是转头看风景，目标就被换掉，抵达点与预期不符（负责人要求全手动）。**2026-11-21 口径**：「手动」约束的是**游戏机制**，不是调用点——玩家 / 测试模块 / 自动驾驶控制器都可以显式写 `warp.target`，机制本身不得自动写 | 平板驾驶台「锁定」按钮（写入仍走单一入口） |
| **航点**（裸用指航线目标时） | **改名**（2026-11-21） | 一个词指了两件事：跃迁里的上级结构、航线里的一项 | 跃迁语境写**跃迁航点**，航线语境写**航线航点** |
| **跟随系统语言**（作为界面语言的第三档） | **不做**（2026-11-23） | 只有中 / 英两份完整译文，第三档会造出"选了一个没有完整译文的档"，设置页无法自洽 | **界面语言**只有 中文 / English 两档 |
| **本地化 = 全界面双语** | **收窄**（2026-11-23） | 领域读数与 HUD 面板仍是中文；把"切了英文"说成"全部英文"会让玩家反复切换排查 | **平板界面文案**双语；**领域读数** / HUD 见 `P3-C8b` |
| **「手势操作源」/「只开手势」/「HAND 单源」** | **作废**（2026-12-08 同日修正） | 用户原话是"当前仅开放手势操作源"，但官方口径下 Space Pro 的**默认交互模式就是眼手协同（Gaze-Pinch）**：注视选目标 + 捏合确认。写成"只开手势"会让人以为要绕开平台的注视射线、自己拿手去点，与官方设计相反 | **眼手协同（Gaze-Pinch）为唯一开放源**；近场 `DirectPinch` / `Poke` 一并允许；点击判定归平台、悬停反馈与抓握归我们（`design/interaction-standard.md` §2.4） |

### 16.2 改名对照（旧文档里见到，按右列理解）

| 旧名 | 现行统一名 | 备注 |
| --- | --- | --- |
| **天体音乐盒** / Celestial Music Box（整个功能） | **天体唱片机**（舱内装置）+ **天体唱片**（平板 app） | 2026-12-08 负责人定名，并明确"天体唱片机只指舱内那台装置，平板 app 另起名"。一个词原来同时指 app 与装置，"打开唱片机"会歧义。见 [changes/2026-12-08-record-player-naming.md](changes/2026-12-08-record-player-naming.md) |
| **手眼交互** / **手眼协同** / 手眼互动 | **眼手协同（Gaze-Pinch）** | 2026-12-08 开发人员口语用"手眼交互"，项目正文与代码注释一律写"眼手协同"；见 [design/hand-eye-interaction-lessons.md](design/hand-eye-interaction-lessons.md) 开头 |
| **音乐盒**（平板 app 名）/ Music Box / **唱片工作室** / **唱片工厂** | **天体唱片** / Celestial Records | 2026-12-11 开发人员要求"原来的唱片工厂需要改为天体唱片"，与商城商品名（天体唱片机）对齐。代码名仍为 `musicbox`（`app_musicbox` 键名不改），只改用户可见文案。**「天体唱片」从此只指平板 app**，那个 `.jpg` 容器改称**天体唱片文件** |
| **天体唱片**（指 `.jpg` 文件时） | **天体唱片文件** / celestial record | 同上：app 占用了「天体唱片」这个名字，文件必须另起名，否则"唱片坏了"与"打开天体唱片"会互相歧义 |
| **照片档** / `SkyProfile.PHOTO` / `usesPhotoBackdrop` | **母星系档** / `SkyProfile.HOME` / `usesBakedPanorama` | 2026-11-13 天球换成子项目程序化渲染（用户决定"全部替换"），窗外已不是照片，旧名会让读者以为仍是 ESO 全景。见 [ADR-0019](architecture/ADR-0019-star-map-as-universe.md) |
| `P`（设计文档里的舱室常量） | **已删除** | 2026-11-04 起 `cabinFrame` 也一并删除（它恒为单位阵）；`P` / `cabinFrame` 只允许出现在"旧称"这类溯源句里 |
| `FlightState.attitude`（单一姿态字段） | **拆成 `modelAttitude`（`Δ`）+ `skyRotation`（`R`）**，只读导出 `shipAttitude`（`A`） | 2026-11-04 [ADR-0015](architecture/ADR-0015-delta-sky-rotation-split.md)：一个 3 自由度变量装了三件事；**不保留 `attitude` 别名** |
| `skyMount` / `skyMountFrame()` | **已删除** | 开局"窗外正前方是银心"改由开局船体姿态 `A₀` 表达（`Δ₀ = I` ⇒ `R₀ = A₀⁻¹`） |
| `resetAttitude(...)` | **拆成 `setModelAttitude(Δ)` 与 `resetShipAttitude(A)`** | 抓握标定只能写 `Δ`；跃迁对准 / 重定位写 `R`（经 `withShipAttitude`） |
| `escapeAxisStageDirection` | **`escapeAxisUniverseDirection`** | 它从来都是**天球方向**，名字里的 Stage 是历史遗留（[BUG-0034](bugs/BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md)） |
| 背面玻璃片 / 独立的背面玻璃网格 | **背面玻璃** | 旧实现是另建一块玻璃网格，同日第二次修正后改为**同一块窗面换材质** |
| 背景天空球 / 背景球 / 背景壳 | **天球** | 同一个东西；"背景壳"仅指它的几何 |
| 导航球面 / 球面导航层 | **导航球** | "球面"可作几何描述，不作主名 |
| 虚拟面板系统 / 虚拟信息面板 | **HUD 面板组** | 代码包名 `hud` |
| 飞船标定物 | **锚点模型** | 只在强调"标定动作"时用"标定物" |
| 出舱区 / 传送区 | **舱内传送门** | 2026-11-24：位置与大小不再由玩家"划一块"，而是摆放一个圆形装置；见 [egress.md](design/egress.md) §3 |
| 飞船底部 / 底部圆盘 / 飞碟 | **飞船整机** | 2026-11-24：整机 `starship_v1_rigged` 已交付；"底部圆盘"只作为历史说法 |
| 起落架设定高度 5 m / 飞船底部距地 5 m | **驾驶舱离地 5 m** | 2026-11-24：5 m 归驾驶舱；飞船按起落架真实接地高度落地，两者解耦 |
| 手挂件 / 刚体手（指第一人称手臂） | **刚性手臂链** | 2026-12-05：一只手挂件（原点在手腕）会让前臂绕腕摆、与上臂裂开；现在每侧是三段链 |
| 第一人称隐头 / 按观察方式藏头 | **藏头半径** | 2026-12-05：头的显隐只由"眼睛离头中心 < 0.50 m"决定，与第一 / 第三人称无关 |
| 第三人称观察形象 / 全息移动看整机 | **已移除**（不写进正文） | 2026-12-10：全息移动段整机不画；形象只在玩家与形象重合时出现。见 [changes](changes/2026-12-10-remove-third-person-avatar.md) |
| 虚拟形象 / 出舱人偶 / 角色模型 | **已移除**（不写进正文） | 2026-12-12：整具形象删除（模型破损、影响舱外截图），出舱移动改指点瞬移。见 [changes](changes/2026-12-12-remove-avatar-model-point-teleport.md) |
| 返舰标记 | **接引光柱落点** | 地表上的回舱触发位置，不是舱内装置 |
| 飞船本体 / 本体的映射 / 锚点即飞船 | **位姿刚性绑定飞船本体** | "等价于本体"是错的读法：位置只在锚点状态里，不写回飞行会话 |
| 无限加速 / 无限加速引擎 / 无限加速档 | **越界档** | 口语可保留"无限加速档" |
| 行星系巡航模式 / 系内巡航 | **行星系超巡** | `SUPERCRUISE` |
| 3 级跃迁 / 三级跃迁 | **三级跃迁**（写全称时用三档名字） | 见下行 |
| L1 恒星系跃迁 / 恒星系跃迁 | **行星系跃迁** | `JUMP_SYSTEM` |
| L2 星系跃迁 | **星系跃迁** | `JUMP_GALAXY` |
| L3 星系团跃迁 | **星系团跃迁** | `JUMP_CLUSTER` |
| 天体干扰圈 / 干扰圈 / `EscapeConeGuide` | **逃逸圈** | 画在导航球上的那 60° 虚线圆 |
| 干扰半径 | **干扰范围** | 判据是半角，不是半径 |
| 恒星系（设计 / 代码语境） | **行星系** | UI 文案仍可写"恒星系" |
| 河系星系 | **星系** | 银河系只是其中一个 |
| 天空盒 | **天球** | 平台无天空盒 |
| 推力杆 / 油门杆 | **推力滑块** | 2D 面板上的纵向滑块 |
| 传送门（指面板动画） | **传送门动画** | 与平台 `PortalComponent` 区分 |
| 光点（手柄） | **指向光标** | —— |

### 16.3 编号体系：`L` 系列的五种含义与替换名（2026-11-05 重定）

旧文档里的 `L0`–`L3` 是**需求草稿的混乱遗留**：同一个符号被五件事共用，而且互相盖章
（天空层用 `L0–L2`、星图用 `L0–L3`、跃迁用 `L1–L3`、星尘锁用 `L1–L3`、降落计划用 `L0`）。
**现行规则：裸 `L` 编号一律不再用于产品名词。** 每件事改用自己的名字：

| # | 旧写法 | 原来指什么 | **现行名字** | 代码名 |
| --- | --- | --- | --- | --- |
| 1 | `L0 / L1 / L2` | 天空三层（天球底 / 星点星云 / 系内天体） | **天球底层 / 星点层 / 深空层 / 系内层**（四层；"星云"归深空层） | `SkyLayerRadii` 的 `STAR_POINT_RATIO` / `DEEP_SKY_RATIO` / `BODY_IMPOSTOR_RATIO` |
| 2 | `L0–L3` | 星图四级（星系团 / 星系 / 恒星系 / 天体） | **星图 1 级（星系团）/ 2 级（星系）/ 3 级（行星系）/ 4 级（天体）** | 未实现；定名 `StarMapLevel.CLUSTER / GALAXY / PLANETARY_SYSTEM / BODY` |
| 3 | `L1–L3` | 跃迁级别（行星系 / 星系 / 星系团） | **行星系跃迁 / 星系跃迁 / 星系团跃迁**（= 档位 2 / 3 / 4） | `ThrottleTier.JUMP_SYSTEM / JUMP_GALAXY / JUMP_CLUSTER` |
| 4 | `L1–L3` | 星尘"方向感锁"三条回归锁 | **方向感锁 D1 / D2 / D3**：D1 粒子同号锁 · D2 残转轴锁 · D3 天球同轴锁 | `StarDustDirectionSenseTest` 的 `D1` / `D2` / `D3` 用例名 |
| 5 | `L0` | 降落计划里的"分类型视觉档"阶段 | **近域视觉档**（`LandingVisualProfile`），不带编号 | `surface/LandingVisualProfile.kt` |
| — | `L1–L10` | `celestial-generation-research.md` 里的文献关系编号 | **保留，但只在该文内部使用**，不进产品名词、不进设计正文 | —— |

**四条硬规矩**：

1. 写天空层时用**层名**（"星点层"），不要写"L1"。
2. 写星图时用**「星图 3 级」**（3 级 = 行星系视图），数字前必须带"星图"。
3. 写跃迁时用**档位名**；要编号就写"档位 2/3/4"，不写"跃迁 1/2/3 级"
   （旧规范里"跃迁 1 级"与星图 1 级也会撞）。
4. 写星尘锁时用 **D1–D3**；这三条是**回归锁的名字**，不是产品行为名。

> 历史文档里的裸 `L` 按上表读，不必回改历史记录；但**新增内容一律用新名**。

---

## 17. 新增 / 修改名词的流程

1. **先加表**：在本文对应章节加一行（统一名 / 英文 / 代码 / 定义 / 旧称 / 详见）。
2. **再写正文**：设计文档与需求记录直接用新名，旧名最多在"旧称"列出现一次。
3. **代码同步**：只改名不改行为时，允许一次提交内全局替换；**改行为**则另写
   [`docs/changes/`](changes/README.md) 的修改报告。
4. **改名词也算改口径**：如果新旧名会让读过旧文档的人产生错误预期（例如"主窗"），
   必须在变更报告里写清"原来叫什么、现在叫什么、为什么"。
5. **不要造同义词**：同一概念出现第二个中文名时，先判"是不是真的是同一件事"；
   是 → 合并到本文；不是 → 分成两条并写清区别。
