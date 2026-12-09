# 修改报告：可抓握区域改为模型外扩 1 cm 近似壳 / 交互源收敛为眼手协同 / 星图手势补全

- 日期：2026-12-08
- 触发：用户反馈（2026-12-08 06:04，真机第三轮验收结束时的 5 条建议 + 2 个问题）
- **同日修正（06:17）**：用户指出"交互控制源的描述不准确，当前应该是开启**手眼控制源**，
  交互策略和逻辑参考官方资料" ⇒ 本报告 §1 第 5 行与 §2.5 已改为「**眼手协同（Gaze-Pinch）
  为唯一开放源**，点击判定归平台、抓握与姿态判定归我们」；首稿"只开 `HAND`"作废。
- 影响面：需求 · 设计 · 代码（`interaction` · `tablet` · `hud` · `starmap/immersive`）
- 状态：**全部「已定口径、未实施」**。本轮按用户指令"先记录，不做处理"，交下一轮实施。

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 交互口径（抓握几何） | 手球与**部位球**相交（半径按资产包络取） | 手球与「**模型网格外扩 1 cm 的近似壳**」相交；每件物品登记 1–N 个凸体 | 用户建议 1、2；真机实测"平板只有正面一片区域能抓、背面抓不到" |
| 2 | 交互口径（覆盖范围） | 部分物品只登记了部分部位（平板只登记本体、舷窗已拆两段） | **所有可交互模型**都要有外扩壳；同一物体可同时有即时子部位与自锁定母部位 | 用户建议 2 |
| 3 | 交互口径（优先级） | 同帧多部位重叠取**离手最近** | **即时抓握 > 自锁定抓握**；自锁定那一路当帧不计时 | 用户建议 3（推杆杆 / 底座卡在缝里） |
| 4 | 交互口径（双手） | 只有右手有抓握；无"单手一次一件"限制；无双手仲裁 | 左右手独立；单手同时只抓一件；同件可双手；无双手语义时**后到者接管**、松手交回 | 用户建议 4 |
| 5 | 交互架构（输入源） | 指向按"手柄 → 眼球 → 头显"自动降级（`HUD pointer=auto`），平台点击另算一条 | **①** 交互源收敛：详见下方 **2.5**（首稿写成"只开 `HAND`"，**2026-12-08 第二稿已修正为「眼手协同 Gaze-Pinch 为唯一开放源」，点击判定归平台、抓握与姿态判定归我们**） | 用户建议 5 + 同日口径修正；官方 motion-based-interaction / switch-interaction-modes；[BUG-0307](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) 第 2 次复现 |
| 6 | 需求（沉浸星图） | 抓握手势已有领域实现，但输入源是**手柄腕位姿**；HUD 只认手柄射线 | 食指触碰选中 / 单手抓握平移 / **区域内任意位置**双手拉伸挤压；HUD 接统一源开关 | 用户"需求重提" |
| 7 | 设计（星图 HUD 平移面板） | 十字四键（上 / 下 / 左 / 右），每次一格、只能单轴 | **模拟轮盘**：方向 + 半径连续输出，可斜向，圆心 15% 死区 | 用户问题 2 |
| 8 | 缺陷（星图 HUD 不可交互） | — | 立案 [BUG-0314](../bugs/BUG-0314-immersive-chart-hud-not-interactable.md)：指向源只有手柄 + `frame()` 被 `reprojectDue` 门控 | 用户问题 2 |

---

## 2. 每条变更的展开

### 2.1 可抓握区域 = 模型外扩 1 cm 的近似壳

- **原来的设计**（`design/grab-interaction.md` §2 与 §5.6）：手近似成半径 0.055 m 的球，
  部位近似成**以抓握点为心、半径按资产包络取的球**，两球相交即命中；平板另写了一版
  "手球与长方体（0.624×0.432×0.012 m）的距离场，`z` 轴取背板正面"。
- **新的设计**：判据基准从"抓握点 / 某个面"改成**模型自己的网格**；沿表面法线向外
  **1 cm**（`GRAB_SHELL_MARGIN_M`）；构型是 1–N 个**凸体近似**（OBB / 胶囊 / 球 / 圆柱）
  把整件模型裹住再外扩；手球与这些凸体相交即"手贴到了"。禁止逐三角形距离场。
- **为什么改**：用户真机实测「可抓握区域在平板电脑前面一片区域（背面无法抓握）」——
  旧判据只认了一个面，手指从背面伸进去永远判不到。这不是容差问题，串到所有物体上就是
  "侧面 / 背面抓不到"的一整类手感缺陷。
- **影响**：`interaction/GrabCatalog`（每个部位登记近似构型）、`tablet/TabletGrab`、
  `cockpit/adapter/CockpitFixtureGrab`、`starmap/adapter/StarMapTableGrab`、
  `portal/adapter/PortalFrameGrab`、`window/render/PortholeGrabGeometry`、
  `telescope/adapter/TelescopeInstallationRig`。设计文档 §2.1 新增近似构型表。
- **没覆盖的**：本轮不实施。1 cm 是否合适（手指厚度 + 抖动）需真机手感复验；
  环状物（舷窗框）用 4 段 OBB 是近似，四角会略松。

### 2.2 全部可交互模型都要有外扩壳

- **原来的设计**：只有部分物品登记了抓握点，且部位粒度不一致（舷窗拆了玻璃 / 外框两段，
  平板只有本体）。
- **新的设计**：**所有可抓模型**都必须登记外扩壳，且"同一物体可同时有即时子部位 +
  自锁定母部位"（摇杆杆 / 底座、推杆杆 / 底座）是常态，不是特例。
- **为什么改**：用户建议 2 明确要求"为所有模型绘制外扩近似 1 cm 的可抓握区域"。
- **影响**：`GrabCatalog` 成为唯一清单（已有约束），新增/修改物品必须同时登记构型。
- **没覆盖的**：本轮只登记口径（表格），不改代码。

### 2.3 即时抓握优先于自锁定抓握

- **原来的设计**（§2）：同一帧多个部位都重叠时取**离手最近**的那个。
- **新的设计**：同一次抓握判定里，**只要碰到即时部位就只认即时部位**，自锁定部位当帧
  不计时、不累积。
- **为什么改**：用户建议 3 的形态是"手卡在推杆与底座之间" —— 取最近会在手略偏下时抓到
  底座并开始 3 s 计时，玩家以为在推杆，推了 3 s 结果家具被搬走。这是**不可逆**的误操作。
- **影响**：选部位的那一处（由 `GrabCatalog` 派生优先序），不写进各 rig。
- **没覆盖的**：本轮不实施。

### 2.4 双手规则

- **原来的设计**：只有右手有抓握；没有"单手一次一件"的限制；没有双手仲裁。
- **新的设计**（§4.4）：左右手独立（各有去抖器）；单手同时只抓一件（已抓物体时该手
  不再对其他物体判定）；同件可双手；**无双手语义时后到者接管、松手交回**；有双手语义时
  （沉浸星图）双手共同构成一个手势、不接管。
- **为什么改**：用户建议 4。玩家第二只手伸过去通常就是换手 / 微调，先到者继续控制会
  表现成"手在动、物体不动"。
- **影响**：`interaction/GrabHold`（手柄 → 手）与各宿主适配器；调试读数要打"当前控制手"。
- **没覆盖的**：本轮不实施；"两次抓握间隔多短算同时"需要定一个去抖窗口（建议 0，即纯
  LIFO，先按最简做再调）。

### 2.5 交互源收敛：**眼手协同（Gaze-Pinch）为唯一开放源**

- **原来的设计**（`design/interaction-standard.md` §2.3）：指向按 `手柄 → 眼球 → 头显`
  自动降级；平台点击（`SpatialTapValue`）是另一条不受控的链路。
- **新口径（2026-12-08 第二稿，取代本节首稿）**：开发人员修正了原话 ——
  「我的对交互控制源的描述不准确，当前应该是开启**手眼控制源**，交互策略和逻辑参考官方资料」。
  按官方资料落地成四类分工：

| 交互 | 判定方 | 源 |
| --- | --- | --- |
| 点击 / 选择 / 拖动（HUD 按钮、面板行、星图 HUD） | **平台**（`detectSpatialTapGesture` → `SpatialTapValue`） | 眼手协同 `GazePinch`（主），近场 `DirectPinch` / `Poke` |
| 悬停高亮 / 面板展开 / 行预览 | **我们**（平台不开放 hover 细节，隐私） | 自建射线，**只做反馈、不参与判定** |
| 抓握（即时偏转 / 自锁定搬件） | **我们** | 手部追踪 26 关节 + **握拳** + 模型外扩 1 cm 壳 |
| 滑动（剑指显隐 HUD）/ 双手拉伸挤压 | **我们**（或官方 `Scale` / `Transform` 检测器） | 手部关节 |

- **为什么改（三条官方依据，缺一条都会走回"多源打架"）**：

  1. **眼手协同是 Space Pro 的默认交互模式**，官方原文："The default eye-hand interaction
     in the system enables users to quickly select targets through **gaze and pinch**
     operations"；流程是"注视选目标 → 捏合确认 → 保持捏合移动 = 拖动"。所以"
     只开手势"既不符合官方，也丢掉了平台校准过的注视射线。
  2. **平台按事件来源类型给标签**（`.gazePinch` / `.directPinch` / `.poke`），应用只该按
     `InteractionKind` **过滤**；OS 6 还会按用户设置 / 外设 / 意图**自动切换模式**，
     应用"不应假设只有一种输入"。
  3. **平台 pinch 的激活范围不由 collider 决定**：官方明确 "Its activation range does not
     necessarily strictly correspond to the size of the collider"；需要"手指真的碰到某个
     体积才算"时，官方指定路径是 **hand tracking + 应用自己配碰撞与交互逻辑**。
     ⇒ 所以我们那套"1 cm 外扩壳"只能是自建的，平台 pinch 帮不上（[KB 06 §4.7](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md)）。

- **受影响的结论（首稿里作废的部分）**：
  - 源枚举从 `HEAD / CONTROLLER / HAND / PLATFORM` 改为
    `GAZE_PINCH（开）/ DIRECT_PINCH + POKE（开）/ RAY_BASED_PINCH（关）/ POINTER（关）/
    HEAD_GAZE（仅悬停，不判定）`；
  - "`HAND` 捏合上升沿 = 点击"作废：点击由平台派发，我们不另写检测器；
  - "退化时降级成只读 + 提示"保留，但不能改成"偷偷用头朝向判命中"。
- **影响**：`tablet/EyeRaySource`（补零值拒用，**仅用于悬停**）、
  `hud/adapter/ControllerRaySource`（受开关约束）、`tablet/PortholeEditorHost.hudPointerCandidate`、
  `content/SurfaceStage`、`media/adapter/MediaImmersivePage`、
  `starmap/immersive/adapter/ImmersiveStarMapHost`；HUD 各面需按行 / 按按钮拆实体（BUG-0307 H8）。
- **没覆盖的**：本轮不实施。`PLATFORM` 派发我们关不掉，只能选择"采用它的落点"（现行）
  或"只当确认动作"；这个取舍按"落点唯一"原则在实施时定。系统级眼追校准（5 点）
  应用侧无法做，只能提示玩家。

### 2.6 沉浸星图手势补全

- **原来的设计**：`ImmersiveGesture`（纯函数）已有单手握持平移、双手间距缩放 / 挤压；
  但输入来自 `ControllerRaySource.currentHandPoses()`（**手柄手**腕位姿），HUD 只认手柄射线。
- **新的设计**（`design/immersive-star-map.md` §10.1 / §10.1.1b）：食指指尖触碰结构 ⇒ 选中
  （新增；**优先用平台 `Poke`**，`SpatialTapValue.targetEntity` 直接给结构）；
  单手区域内握拳拖动 ⇒ 平移（已有，换源 / 或官方 `detectSpatialDragGesture`）；
  **区域内任意位置**双手握拳 ⇒ 拉伸 / 挤压（已有，明确不要求先选中；官方等价物是
  `detectSpatialScaleGesture` / `detectSpatialTransformGesture`）；HUD 点击走平台 `GazePinch`。
- **为什么改**：用户"需求重提"。补官方依据：官方 OS 6 已有 Tap / Drag / Scale / Transform
  四个空间手势检测器，星图不该全部自建 —— 自建只保留官方不给的语义（挤压坍缩进程、
  握拳、模拟器注入）。
- **影响**：`starmap/immersive/adapter/ImmersiveStarMapHost`（`localRayOf` 降级为悬停）、
  `PortholeEditorHost.advanceImmersiveChartInput`（输入源换成手部关节 / 官方检测器）。
- **没覆盖的**：本轮不实施；食指触碰的"指尖半径"需真机标定；官方 `dragAmount` 是像素，
  换算成米的口径要按 [BUG-0300](../bugs/BUG-0300-spatial-tap-view-pixel-unit.md) 同款方式处理。

### 2.7 星图 HUD 平移面板改轮盘

- **原来的设计**（§10）：十字四键，方向以当前 HUD 附着的立方体面为参照，每按一次一格。
- **新的设计**：一个圆盘（方向 + 半径连续）→ `panM` 速度，圆心 15% 死区；写路径仍是
  `ImmersiveChartSession.dragChartBy()`。
- **为什么改**：用户问题 2 —— 四个独立按钮"只能同时单方向移动"，想斜着挪只能先按一次
  再按另一次。
- **影响**：HUD 光栅化（`ImmersiveHudPanel`）与命中（`ImmersiveHudPointer`）。
- **没覆盖的**：`V_MAX` / 死区 / 半径上限的具体数值实施时按面板实际尺寸标定。

### 2.8 星图 HUD 不可交互（缺陷）

见 [BUG-0314](../bugs/BUG-0314-immersive-chart-hud-not-interactable.md)：指向源只有手柄
（真机手部追踪模式下不存在）+ 指向被 `reprojectDue` 节拍门控。这两条都不属于"设计变更"，
是缺陷，所以正文写在 bug 记录里。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/grab-interaction.md`](../design/grab-interaction.md) | 新增 §2.1（抓握区域 = 外扩壳 + 每件物品近似构型表）、§4.3（即时优先）、§4.4（双手规则）、**§1.4（为什么"抓握键 = 握拳"不与官方 pinch 冲突）**；§5.6 平板命中行改为指向 §2.1；头部加"2026-12-08 三项未实施" |
| [`design/interaction-standard.md`](../design/interaction-standard.md) | **重写 §2.4：开放源改为「眼手协同 Gaze-Pinch」**（官方七条事实 F1–F7、四类交互分工、落点唯一、源开关含义、与 BUG-0307 的对应）；§2.3 补"自建射线只做反馈"；准入闸 R6 的源枚举同步更新 |
| [`design/immersive-star-map.md`](../design/immersive-star-map.md) | 新增 §10.1（手势与 HUD 的交接）、**§10.1.1b（官方 Tap/Drag/Scale/Transform 能给什么）**、§10.1.5（HUD 点击必须走平台眼手协同）；头部日期补记 |
| [`bugs/BUG-0307`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) | 第 2 次复现：状态退回观察中、次数 1→2、新增 §8.1 证据、§8.2 假设 H4–H8（H8 = 行拆实体）、**§8.3 官方口径** |
| [`bugs/BUG-0314`](../bugs/BUG-0314-immersive-chart-hud-not-interactable.md) | 新建（星图 HUD 不可交互）；§4 修复顺序改为"点击走平台 `detectSpatialTapGesture`" |
| [`bugs/README.md`](../bugs/README.md) | 症状表新增"星图 HUD 点了没反应"一行、扩写 BUG-0307 的关键词；索引表新增 BUG-0314、更新 BUG-0307 |
| [`requirements/notes-2026-12-08.md`](../requirements/notes-2026-12-08.md) | 追加 §5（5 条建议 + 2 个问题逐条记录）；**§5 S5 按同日修正改写成年手协同口径** |
| [`requirements/index.md`](../requirements/index.md) | 新增一行索引指向 notes §5 与本报告 |
| [`knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md`](../knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md) | 新增 **§4.7**（官方原文：捏合激活范围不由 collider 决定；严格接触判定要用 hand tracking 自建）+ CHANGELOG 一行 |
| [`glossary.md`](../glossary.md) | 新增交互源相关名词与"手势源 → 眼手协同"的弃用对照 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机（2026-12-08 05:5x） | 平板抓握可用（说明抓握链路已通）；平板背面抓不到（用户人眼）；hud-4 眼追"只能碰运气"；星图 HUD 无反应 | 真机已验证（现象） |
| 真机日志 | `EYE-RAY: 眼球 起点=(0.00, 0.00, 0.00) 方向=(0.00, 0.00, -1.00)`；`HUD 平台点击：屏=hud-4 uv=(0.24,0.50)/(0.25,0.50)` | 真机已验证 |
| 代码审计 | 星图 HUD 指向只有 `debugRay` 与 `lastRealPointerRay`；`immersiveChartHost.frame(...)` 被 `if (reprojectDue)` 包住 | 读代码确认 |
| 本报告的所有口径 | 全部**未实施** | 未验证 |

---

## 5. 未决问题

1. **1 cm 外扩**是否足够（手指厚度 + 追踪抖动）——需真机手感复验；数值集中在
   `GRAB_SHELL_MARGIN_M`，一处可调。
2. **`PLATFORM` 源怎么处理**：平台的点击落点关不掉。是"采用它并停掉自算判定"，
   还是"自绘面自己判命中、平台点击只当确认动作"，需要在实施 `HAND` 单一源时一并定。
3. **双手接管的去抖窗口**：纯 LIFO（0 窗口）在两只手同时握拳时可能来回抢；
   是否需要 50–100 ms 的最小持有时间，等真机看手感。
4. **食指触碰选中的阈值**：指尖半径 0.012 m 是估计值，需真机标定；触碰与"抓球拖动"
   会不会互相误触，需在实现时用"握拳才拖动"把两者分开。
5. **星图 HUD 节拍门控的拆法**：`frame(...)` 同时干了三件事（重投影 / 指向 / 过渡），
   拆成两个入口时要保证过渡（`advance`）不被重复推进。
