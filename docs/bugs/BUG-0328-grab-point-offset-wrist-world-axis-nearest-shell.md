# BUG-0328：抓握判定区错位（手要放在别处才抓得到、推杆方向反、即时区只剩杆心）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-10 |
| 状态 | **已修（真机已确认）**：三处判据已改（掌心 / 局部轴 / 即时优先）+ §12 的 Stage→content 换算；§12.6 记一次恢复事故回吐并已补回 |
| 复现次数 | 2（2026-12-09 真机一轮；05:01 补充决定性读数） |
| 影响模块 | `interaction` / `cockpit` / `tablet` / `telescope` |
| 回归锁 | `HandGrabPointTest`（4 例）· `GrabPartPriorityTest`（5 例）· `GrabLeverAxisTest`（5 例）· `CabinFistKeysTest`（5 例）· `StageSpaceRulesTest`（6 例，含"追踪访问器必须同行换算"的静态闸） |
| 相关文档 | [`design/grab-interaction.md`](../design/grab-interaction.md) §2.1 · [BUG-0304](BUG-0304-tablet-grab-wrist-instead-of-palm.md) · [BUG-0322](BUG-0322-telescope-grip-skipped-when-eye-far.md) · [BUG-0320](BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md) · [07:25 视觉偏移调研](../review/2026-12-09-grab-visual-offset.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「你绘制的抓取判定区域与实际抓取位置存在偏移……平板电脑正常亮起抓握判定颜色显示，但是实际上手的抓握位置在平板的其他位置，这个位置始终朝向房间一侧偏离」
> 「我找到了速度推杆的即时抓握位置，与自锁定抓握位置存在同样的偏移，并且手移动的的方向与速度推杆移动的方向相反，并且速度推杆的即时抓握区域太小」
> 「飞行摇杆的抓握区域除了同样绘制区域与手的实际位置偏移之外，功能基本正常」

| 关键词 | 说明 |
| --- | --- |
| `偏移` / `朝向房间一侧` | 判定点与手不在同一处，且方向固定 ⇒ 不是随机抖动，是常量偏置 |
| `手移动方向和推杆方向相反` | 位移投影用错了轴，符号被部位朝向翻掉 |
| `即时抓握区域太小` | 只有"手把杆身包住"的那一小段算即时抓握，其余被底座壳抢走 |
| `摇杆功能基本正常` | **反证**：摇杆与推杆共用同一份代码，差别只有"底座/杆的壳"与"整件朝向" |
| `COCKPIT-GRAB` / `wrist.positionM` / `hand.z - start.z` / `CockpitGrabEnvelope` | |

**可观察的行为**：

- 真机上抓平板、推杆、摇杆、仪表台都要把手放在"看得见的模型之外"，且偏离方向固定（用户：始终朝房间一侧）。
- 抓住推杆后手往前推，推杆往后走（方向相反）。
- 推杆只有杆头很小一块能触发即时抓握；其余位置触发的是自锁定（黄色 3 s 蓄力）。

**不成立的行为**（用来排除误解）：

- **不是**"抓握体积层画歪了"。2026-12-09 模拟器实测：`grab volume status` 的壳心 `(0.024, 1.570, -0.824)` 与 `tablet status` 的背板位置 `(0.02, 1.57, -0.82)` 相差 **5.7 mm**（这 5.7 mm 是"背板正跟着调试手走、两条读数之间隔了一帧"），A/B 截图里体积足迹与平板重合。
- **不是**手部关节坐标不是 Stage 米（BUG-0305 §3 已反证：掌宽 4.1 cm 是真人量级）。
- **不是**"只在真机出现"的追踪质量问题：下面三条根因都能在 JVM 上静态复核。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（PICO Space Pro，`192.168.31.124:8020`） |
| 前置 | 舱内 Stage；三件套已放出；手部追踪可用（26 关节） |
| 步骤 | 1. `grab volume on` 2. 右手握拳贴推杆杆头，推 / 拉 3. 右手握拳贴摇杆杆身 4. 右手握拳贴平板 |
| 触发概率 | 必现（偏移方向固定；推杆反向 100%） |

## 3. 根因

**一句话**：**判定用的"手的位置"和判定用的"部位的坐标系"有两处口径不一致** —— 座舱/望远镜喂的是**腕关节**（掌心后方 4–6 cm），杆位/杆倾输入按**世界轴**投影（整件转过 −145° 后符号翻转）；再加上底座壳与杆身壳互相抢"最近"，即时抓握区只剩杆心那一圈。

### 根因 A：座舱与望远镜把**腕**当**掌心**（单独成立）

- 路径：`tablet/PortholeEditorHost.kt:4932`

  ```kotlin
  val handPosition = handFrame?.wrist?.positionM ?: hudControllerRay.currentHandPoses()...
  ```

  以及 `PortholeEditorHost.kt:5360`（望远镜 `TelescopeHandPose(positionM = wrist.positionM…)`）。

- 量值：项目自己的合成手把 `WRIST` 放在 `PALM` 的 **+0.040 m**（`avatar/gesture/HandGestureSynthesis.kt:78`）；
  BUG-0304 在真机上量的 4–6 cm 是同一量级。也就是说判定点比玩家真实掌心**恒定后退 4–6 cm**，
  方向 = 前臂方向（伸手时朝身体一侧 / 斜下）⇒ 就是"始终朝一个方向偏"。
- 与平板/家具/舷窗的差别：那几处 2026-12-08 已统一改成 `HandFrame.palmM`
  （`PortholeEditorHost.kt:6029 / 6075 / 6120 / 6169`），只有座舱和望远镜两处**漏改**。
- **单独成立**：即使不动根因 B / C，座舱的抓握点也系统性偏 4–6 cm。

### 根因 B：即时输入的位移按**世界轴**投影（单独成立；这是"方向相反"的直接原因）

- 路径：`cockpit/adapter/CockpitFixtureGrab.kt:339`（摇杆）与 `:348`（推杆）

  ```kotlin
  lastStickPitch = ((hand.z - anchor.z) / LEVER_TRAVEL_M)...
  lastStickYaw   = ((hand.x - anchor.x) / LEVER_TRAVEL_M)...
  val delta = -(hand.z - start.z)                       // 推杆
  leverOutput = (grabStartLever + delta / TRAVEL_M)...
  ```

- 推杆滑架的**物理行程沿部位局部 +Z**（`CockpitThrottleMotion.slideOffsetM`：`z = 0.035 − 0.070 × 杆位`），
  而这里用的是世界 `hand.z`。整件一转过 `yaw`，投影系数就变成 `cos(yaw)`：
  - 摇杆：真机 `COCKPIT · joystick:0°` ⇒ `cos 0° = 1` ⇒ **正常**（与用户"摇杆功能基本正常"吻合）；
  - 推杆：真机 `COCKPIT · throttle:-145°` ⇒ `cos(−145°) = −0.819` ⇒ **符号翻转、只剩 82% 灵敏度**，
    正是"手往前推、杆往后走"。
- 整件为什么会转到 −145°：自锁定抓握把**手腕相对旋转**写进整件姿态（`GrabRotation.following`，
  1° 量化、无夹紧），拖一次就把推杆拧成斜的 —— 这本身是 2026-12-08 要的"跟手腕转"，
  但它把根因 B 从"潜在"变成"必现"。
- **单独成立**：只要部位朝向不是 0°，输入的方向/比例就错。

### 根因 C：底座壳与杆身壳互相抢"最近"（单独成立；这是"即时区太小"的原因）

- 路径：`cockpit/adapter/CockpitFixtureGrab.kt:618-635`（`hitFixture` 取 `shells.minOf { gap }`）
  + `cockpit/CockpitGrabEnvelope.kt`（底座 `Box` 顶面 = 局部 `y = 0.110`；推杆 `Capsule` = `y 0.115…0.170`、半径 `0.030`）
- 机制：手在杆身**外壳 3 cm 环带以内**时，杆身间隙 = 0；一旦手离开 3 cm 环带但仍在底座顶面 6.5 cm
  判据内（`y − 0.11 ≤ 0.065`），**底座的间隙更小**，于是"命中底座 = 自锁定 3 s"，杆身拿不到。
  可用的即时区 = 杆身轴线 3 cm 半径 × 杆高 5.5 cm 的一小圈（推杆尤甚；摇杆杆身高 13.5 cm，所以"基本正常"）。
- 附带两处几何漂移（同一条根因的多部位表现）：
  1. 杆身壳**不跟滑架**：`CockpitThrottleMotion` 让推杆沿局部 Z 走 `±0.035 m`，壳恒在 `z = 0` ⇒ 端点处偏 3.5 cm；
  2. 推杆杆身壳只到 `y = 0.170`（+半径 = 0.200），握把顶端的手掌没有专属壳。
- **单独成立**：即使抓握点与轴都改对，只要"取最近"不变，即时区仍然只剩杆心。
- **口径已经定了，不是待定**：[`design/grab-interaction.md`](../design/grab-interaction.md) §4.3
  早在 2026-12-08 就写明「即时抓握优先于自锁定抓握（未实施）」，用户原话
  「横跨了两个判定区域时，即时抓握生效，自锁定抓握失效」。所以这一条是**设计已定、实现没跟上**，
  不需要重新决策。

**为什么以前没发现**：座舱只有 `COCKPIT-GRAB: 手贴到 <id>` 一行日志（命中才打），
没有"手在哪、到每个部位的间隙各是多少"的读数；而模拟器从来不给可动的手（KB C37），
`cockpit aim/grab` 调试通道绕过命中判据 ⇒ 上面三条在模拟器上一条都验不出来。

## 4. 修复

**2026-12-09 本轮已修三处**（第四处留待下次，见下）：

| # | 改什么 | 关键路径 | 锁 |
| --- | --- | --- | --- |
| 1 | 抓握判定点收成**唯一出口** `HandFrame.grabPointM`：手部追踪 / 调试注入取真实掌心，手柄取握持点（手柄只有腕位姿，且那就是握持点）。座舱与望远镜改用它 | `avatar/HandPose.kt` · `PortholeEditorHost.kt`（座舱 / 望远镜 / 平板 / 舷窗 / 家具 / 锚点 / 音乐盒） | `HandGrabPointTest` |
| 2 | 杆位 / 杆倾改为按**部位当前姿态**投影（`GrabLeverAxis`：世界位移 → 局部 `x/z`） | `cockpit/GrabLeverAxis.kt` · `CockpitFixtureGrab.updateStickLever/updateThrottleLever` | `GrabLeverAxisTest`（含真机 `−145°` 用例） |
| 3 | 命中改为**即时优先**（§4.3 已定口径）：跨语义不再按"取最近"，即时部位全排在自锁定之前 | `interaction/GrabPartPriority.kt` · `CockpitFixtureGrab.hitFixture` | `GrabPartPriorityTest` |

**同时补的两件可观测性**（不然下次仍然只能猜）：

- 座舱**第一次**有了"握拳但未够到"读数（1 s 限频）：`COCKPIT-GRAB: 握拳但未够到 座舱件（最近=throttle）：手=(…) 距=… 判据≤6.5cm 左手=掌(…) 腕(…) 右手=掌(…) 腕(…) 控制手=右 头=(…)`。
- `cockpit status` 追加 `最近=<部位> 距=…cm` 与 `控制手=左|右`。

**仍未修**（需要下一次真机读数才定）：

| # | 要改什么 | 为什么还要等 |
| --- | --- | --- |
| 4 | 杆身壳跟滑架（`slideOffsetM` 进 `shellsOf`）、握把上界补到 `y = 0.200` | 壳形是"看得见的体积"的另一半，改它要配合 `grab volume` 的 A/B，先把本轮三处验过上真机再说 |

**本轮对 §10.2 三个候选的结论**（用官方文档 + 代码复核，不靠推测）：

| 候选 | 判定 | 依据 |
| --- | --- | --- |
| B 关节与 Stage 不同系 | **原判「不成立」不完整 ⇒ 改判「机制成立、量值未测」**（见 §11） | 官方原文只说「数据就是**当前 Stage** 坐标系」，**没有说 Stage 与 `SpatialView` 内容空间是同一个空间**；官方要求写进实体 / 与实体比较之前必须 `convertPositionFrom(pos, null)`，而本项目六处入点一处都没做。掌宽 4.1 cm 只能反证"追踪服务内部是自洽米制"，反证不了两个原点相同 |
| A 控制手选了另一只手 | **座舱成立**：写死 `isFist(RIGHT)` + 判定点取右手。左手握拳时抓握键恒假、判定点永远是另一只手 | `PortholeEditorHost` 座舱段；真机 `CABIN-HAND: 握拳开始 · 左手` 与 `GRAB-ARB … 换手=196` 同时出现 |
| C 该帧没进判定 | **未定**：本轮已加读数，下次复测可判 | 新读数里 `手=` 为空 / 不打印 = C 成立 |

**不变式**：

> 同一帧里，`GrabVolumeEntry` 画出来的体积与命中判据必须来自同一份 `GrabShell`；
> 且该壳的世界位置与"玩家真实掌心"的差 ≤ 1 个 `GRAB_HAND_RADIUS_M`（5.5 cm）。
>
> 写进实体 `TransformComponent`、或与实体几何比较的追踪值，必须是**内容空间**量；
> `DataProvider` / `sense` 给的 Stage 量必须先经唯一换算入口（§11.7），不允许直接当内容坐标用。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机读数 | `COCKPIT · throttle:-145° / joystick:0°`；`持有失效帧=2090 闪断=17`（10 s 一行 `GRAB-ARB`） | `真机已验证` |
| 模拟器 A/B | 壳心 vs 背板位置 5.7 mm（同一帧序内可视为 0）；截图体积足迹与平板重合 ⇒ **不是画歪** | `模拟器已验证` |
| 静态复核 | 三处口径（腕 / 世界轴 / 取最近）逐行确认 | `未验证` → 本轮已改为代码 + 锁 |
| JVM 回归锁 | `HandGrabPointTest` / `GrabPartPriorityTest` / `GrabLeverAxisTest` / `CabinFistKeysTest` 共 19 例；全量 `:app:testDebugUnitTest` 绿 | `未验证`（JVM 只能锁口径，锁不了手感） |

**未验证的部分**：

- 改成掌心 + 即时优先之后，真机上"手贴模型能不能抓"还剩多少偏差（本轮已布好读数，一次复测即可判）。
- 杆身壳跟滑架 / 握把上界（§4 第 4 条）仍未改。
- 本轮没有重新量"握拳判定的稳定性"：旧日志里 CABIN-HAND 的握拳开始/结束各 610 次（右手）、464 次（左手），
  握手 3 s 能不能连续成立仍是独立问题（B 与 C 之外的第三个变量），下一次复测要一起看。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.cockpit.*"
```

人工 / 日志判据：

- 推杆 `throttle` 任意 yaw 下：手往前推 ⇒ `推杆杆位 →` 递增（`COCKPIT-GRAB: 推杆杆位`）。
- 手贴推杆杆身中段 ⇒ 日志必须是"即时抓握"，不许出现"握拳 3 s 自锁定"。
- 手贴摇杆/推杆底座侧面 ⇒ 仍是自锁定。
- 手贴在看得见的杆身上 ⇒ `grab volume` 点亮的是**绿色**（即时），不是黄色。

## 7. 踩坑教训

1. **同一口径漏两处 = 整条链路失效**：掌心 vs 腕在 2026-12-08 已经统一过（BUG-0304/0305），
   但只改了 4 个适配器；座舱与望远镜漏掉，症状就变成"所有东西都要放在别处才抓得到"。
   → 判据应该是"`wrist.positionM` 在抓握路径里出现就是缺陷"，而不是逐个模块记着改。
2. **输入轴必须用部位自己的坐标系**：任何"手相对某物"的位移，只要那件东西能被转动，
   世界轴投影就一定会翻符号。转一次物件就能自证。
3. **"取最近"在相邻部位上不是仲裁，是吞并**：底座与杆身物理相邻，用同一把距离尺子量，
   小的那块永远输。相邻部位必须按"手包住了谁"判，不能按距离。

**如果只能留一句**：抓握判据的每一处都要回答"这是谁的手、哪个坐标系"，漏一处就是恒定偏移。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 真机 | 手部追踪 + 三件套放出；握拳贴推杆/摇杆/平板 | —（首次） | 首次有 `grab volume` 可视化，偏移第一次"看得见" |
| 2 | 2026-12-09 05:01 | 真机 | 同上；用户按 §10 的判据复核 | 上一次只停在"腕 vs 掌心 4–6 cm"，没有验证"腕压在模型上还能不能抓"这一步 | 用户给出决定性读数：**腕与绘制区距离远大于 6 cm**，且**腕与模型重合时仍抓不到** |

## 9. 未决 / 边界

- 平板那一处偏移（用户点名）在本记录写完时**没有复现到 4 cm 级**。2026-12-09 07:25 的真机采集
  把「握拳抓住」和「手指点屏」拆开记了：抓住时数字点进了 6.5 cm 判据，点屏走平台自己的二维事件，
  两条路径对不上同一只食指的三维坐标。视觉偏移还剩多少厘米，这次日志量不出来。
  原始行与能下的结论见 [调研报告](../review/2026-12-09-grab-visual-offset.md)。
  同日晚间二次调研把候选 B 落到「**Stage 坐标 ↔ `SpatialView` 内容空间**」这个具体口径上，
  并给出四条"看一眼就能判"的预测与修复设计（§11）；**厘米数仍未测**。
- 自锁定抓握把整件拧到任意 yaw（本例 −145°）是否该夹紧，属于设计口径问题，不在本记录内。

---

## 10. 第 2 次复现：腕压在模型上也抓不到（2026-12-09 05:01）

### 10.1 用户读数（原话）

> 「确实是手腕判定，但是手腕与抓握绘制区之间的距离远大于 6 cm，并且手腕与模型重合时无法抓握。」

### 10.2 这条读数排除了什么

`grab volume` 画的就是**判定真正用过的那份壳**（各模块 `debugShells`，不重算），而用户看到的
体积**盖在模型上**（模拟器读数也逐项吻合，5.7 mm）。于是把两件事放在一起：

| 已知 | 推论 |
| --- | --- |
| 壳（判定体）在模型上（目视 + 读数） | 壳的世界位置 ≈ 模型 |
| 判定点是腕（代码确证） | 判据用的点 = 平台报的那个腕关节 |
| **腕压在模型上仍然判不到** | `gap(判定点, 壳) > 11 cm` |
| 而真人腕压在模型上时，真实腕到模型 ≈ 0 | **平台报给我们的"那只手腕"不在玩家真实手腕上** |

**结论：4–6 cm 的"腕 vs 掌心"解释不够。** 腕与掌心差 4–6 cm 只会让判定点**后退一点**，
不可能造成"腕压在模型上还差 11 cm 以上"。能造成这个量级的只有两种：

| # | 候选 | 形态 | 判别方法 |
| --- | --- | --- | --- |
| **A** | **判握的那只手不是玩家正在用的那只手**（控制手仲裁选了另一只） | 偏移方向固定 = 另一只手所在的方向；另一只手通常在体侧 40–80 cm 外 | 日志同时打**两只手**的掌心 / 腕 + `控制器=左/右`：若判握用的那只是另一只手 ⇒ A |
| **B** | 关节坐标与 Stage 不同系（原点 / 朝向不一致） | 偏移随站位与转身变化；把真实腕放在模型上时，报上来的点仍在别处 | 同一帧打 `掌 − 头` 向量：真手在身前 40–60 cm 时该向量应是这个量级；若报出 1 m+ 或方向反 ⇒ B |
| C | 该部位这一帧根本没进判定（`handM == null` / 冻结档早退 / 换手帧） | 完全没反应，且 `距=` 一行都不打 | `GrabProbe.noHandLine` 已能区分 |

A 与 B 都能解释"偏移始终朝房间一侧"和"两只手有效范围不一样"；**A 已被代码指认**：
座舱读 `isFist(HandSide.RIGHT)` + 右手腕（BUG-0330），控制手仲裁"右优先 + 上一任继续持有"
（`HandOwnership`）会让左手的拳在右手被判成拳时全局失效。B 尚未排除，也尚未证实。
二次调研（§11）已把 B 落到"**Stage 坐标被当成 `SpatialView` 内容空间**"这个具体口径上：
机制由官方原文 + 六处入点的代码审查确立，**量值仍未测**。

### 10.3 下一次上机必须先做的一步（不要先改行为）

在 `GrabProbe.missLine` 那条读数上补三个字段（只加日志，不动判据）：

```text
握拳但未够到 <目标>：手=<被判定那只手的掌心> 距=%.1fcm 判据≤%.1fcm
  控制手=<左|右> 左手=掌(…) 腕(…) 右手=掌(…) 腕(…) 头=(…)
```

一次贴板 + 一次贴推杆，就能把 A / B / C 三者之一钉死：

- 被判定那只手 ≠ 手里正在用的那只 ⇒ **A**（改仲裁与取手口径，见 BUG-0330）；
- 被判定那只手就是正在用的那只，且 `手` 三轴明显偏离玩家实际位置（拿 `头` 做参照）⇒ **B**（另立记录，量出常值偏移与是否随转身变化）；
- `手=无` 或该部位一行都不打 ⇒ **C**。

### 10.4 回归锁（第 2 次复现触发；**2026-12-09 本轮已落地**）

第 2 次复现按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc) §三
要求「只要能写成纯函数锁就必须当场补」。本轮已补：

| 锁 | 断言 |
| --- | --- |
| `HandGrabPointTest`（4 例） | 手部追踪取 `PALM`、缺掌心判 `null`（不拿腕冒充）、手柄位姿即握持点、调试注入同口径 |
| `CabinFistKeysTest`（5 例） | 只有左手握拳时 `grabKey` 成立且 `grabHand()` 返回左手；双手都握拳右优先；换手当帧 `grabKey=false` |
| `GrabLeverAxisTest`（5 例） | 部位 yaw = −145° 时，手沿部位局部 −Z 前推 1 cm ⇒ 杆位必须**增加**；拉向自己仍是抬头；右移仍是右偏航 |
| `GrabPartPriorityTest`（5 例） | 手横跨杆 + 底座 / 推杆 + 底座时选即时部位；同语义按登记序；空候选不选 |

---

## 11. 候选 B 落到具体口径：Stage 坐标被当成 `SpatialView` 内容空间（2026-12-09 二次调研）

> 本节是**调研结论**，不是新的复现：现象与次数沿用 §1 / §8（07:25 那场采集按
> [调研报告](../review/2026-12-09-grab-visual-offset.md) 的约定不另开编号、不加次数）。
> 用户 2026-12-09 决定本轮**只落文档、不改代码**，所以本节所有条目都是 `未验证`（除标注为官方文档 / 代码审查的）。

### 11.1 一句话

项目里"手在哪"是 **Stage 坐标**，而"模型在哪"是 **`SpatialView` 内容空间坐标**；
两者只有在"内容空间恰好与 Stage 重合"时才相等，而那不是契约而是巧合。
中间该做的那一次官方换算 `convertPositionFrom(pos, null)`，全仓库**一次都没做**。

### 11.2 官方契约（原文）

| 事实 | 原文 | 位置 |
| --- | --- | --- |
| 追踪数据在 **Stage** 系 | "the tracking data retrieved through `DataProvider` is in the coordinate system of the current Stage, you need to convert the coordinate system of the data before using it in ECS" | `documentation/spatial-sdk_tracking_use-dataprovider.md:7` |
| 内容空间原点在**视图几何中心** | "The origin of the coordinate space in `SpatialView` is at its geometric center, and `rootEntity` is located at the origin (World Transform = Local Transform = 0)" | `documentation/spatial-sdk_content-layout-and-presentation_add-3d-content-in-spatialmodelview-and-spatialview.md:227` |
| `convertPositionFrom(…, null)` 的方向 | "If null, the position is converted **from the SpatialContainer** where the current entity is placed"；返回"relative to the current entity" | `api-reference/com.pico.spatial.core.ecs.md:1708` |
| 必须是单位阵实体 | 返回值是"相对调用者"⇒ 调用者变换非单位阵会多减一层 | 同上 |
| 线程 | `@MainThread` | 同上 |
| 平面锚点同样要换 | `entity!!.convertPositionFrom(it.anchor.transform.position, null)` | `documentation/spatial-sdk_environmental-awareness-(mixed-reality)_plane-detection.md:72` |

官方示例没有一处是把 `joint.position` / `controller.position` / `pose.position` 直接写进实体：
手（`sample_tracking.md:703` / `:715`）、头（`:295`）、柄（`:359` / `:368`）、眼（`:988`）、
手柄射线（`sample_raycast.md:305` / `:317` / `:348`）**全部先换**。

### 11.3 本项目的六处入点（`rg` 可复核）

| 入点 | 代码 | 现状 |
| --- | --- | --- |
| 手部 26 关节 | `avatar/adapter/HandPoseSource.kt:230`（`frameOf`） | 原样 `joint.position.toVec3()` |
| 手柄腕位姿 | 同文件 `sampleControllers` | 原样 |
| 头姿（眼位） | `tablet/HmdPoseSource.kt:109` | 原样，日志还写着"按 Stage 坐标解释" |
| 手柄射线 | `hud/adapter/ControllerRaySource.kt:202` | 原点原样 |
| 眼追射线 | `tablet/EyeRaySource.kt:127` | 原点原样 |
| 房间平面（墙） | `room/adapter/RoomScanSources.kt:338`（`fromSense`） | `centerSdk.toVec3()` 直接当内容坐标 |
| 像素 → 3D | `interaction/adapter/SpatialTapSource.kt` | ✅ 唯一用了 API 的一处（`convertPosition`） |

判定侧则完全按内容空间假设在算：`cockpit/adapter/CockpitFixtureGrab.kt:733`
（`shells.minOfOrNull { it.gapM(sample) }`，壳由 `fixture.positionM()` + `rootQuat()` 得出），
而 `sample` 是 Stage 坐标的手点。

### 11.4 为什么这条能解释 §1 的三个现象

| 现象 | 解释 |
| --- | --- |
| 手必须放到**模型外面**才抓得到 | 绘制在 `R·E+T`、判定在 `E` ⇒ 差 \|T\|，玩家必须越过看得见的模型再走这一段 |
| 偏移**朝房间一侧**、**不跟偏航转** | `T` 是"内容空间被摆进房间"的刚体量，锚在房间里；物体自己怎么转都不影响 |
| 抓得住但看着不对（或反过来） | 判定与绘制同时被 `T` 平移，两者关系不变；错的是**手**与这一对的关系 |

### 11.5 为什么点屏对齐、握拳不对

- **点屏**：面板是 `AttachmentPanel`，由平台合成。指尖经**合成器视图变换**投到面板平面，
  指尖与面板都被同一次变换处理 ⇒ 像素上必然对齐。07:25 点屏期间 `CABIN-GESTURE` 的
  "平台点击"计数保持 0，说明这条路不经过本项目。
- **握拳**：应用拿 Stage 里的手点，跟内容空间的壳比距离 ⇒ **只变换了一边**。

同一个身体动作，一条"两边同变换"、一条"只变换一边"，结果必然一条对齐、一条偏。
这个不对称不依赖任何假设，也不需要先知道 `T` 多大。

### 11.6 四条"看一眼就能判"的预测（最省事的验证顺序）

| 预测 | 判据 | 成立说明 |
| --- | --- | --- |
| **舷窗不贴墙** | 真机舱内看一面实墙上的舷窗：离墙 \|T\|（嵌进去或浮出来），方向与抓握偏移一致 | §11.3 第 6 行被当内容坐标用 |
| 手柄/眼追落点偏 | 指 HUD 上一个按钮，光标点落在同一侧、偏 \|T\| | `ControllerRaySource` / `EyeRaySource` 没换 |
| 召唤平板不在预期距离 | 平板按"眼位 + 0.75 m"摆，实际多/少 \|T\| | 摆位读了原始头姿 |
| 手部挂件是"鬼手"（若舱内画了手） | 虚拟手与真实手错开 \|T\| | 挂件同样用原始关节 |

**第一条最便宜：只看一面墙上的舷窗，不需要新代码、不需要标定。**
舷窗齐平 ⇒ `T ≈ 0`，本节假设被推翻，转查盒 vs 网格 / 面板 depth；
舷窗明显离墙 ⇒ 机制成立，且 \|T\| 可直接从"离墙多少"读出来。

### 11.7 修复设计（若确认要动）

1. 组合根建一个**变换为单位阵**、直接挂在 `content` 下的根实体（官方也是这样做的：
   `SpatialView` 内部的 `rootEntity` 取不到）。
2. 六个入点全部经它换算（位置 + 四元数），`@MainThread`；领域层仍然不 import SDK。
3. 先只加**诊断**（一帧里同时打 `raw` / `converted` / 壳心），再切判定入点；
   两者别同时改，否则量不出来是哪一半起的作用。
4. `GrabPointCorrection`（按部位的房间平移绕行）在换算落地后应退成**诊断**：
   这时 8 点标出来的 shift 应收敛到 ≈ 0，不收敛就说明还有旋转/尺度差。

**不要做**：把壳反算到 Stage 空间去贴手。壳是内容空间的东西，反算会让舷窗、指针、平板摆位
继续各错一份，只是把错误摊到四个地方。

### 11.8 还差哪一步才能把厘米数写成根因

`GrabProbe.missLine` 那条读数上再补一组（只加日志，不动判据）：

```text
握拳但未够到 <目标>：手=<判定点> 距=%.1fcm 判据≤%.1fcm
  空间：raw=(…) converted=(…) Δ=%.1fcm 壳心=(…)
```

一次贴板 + 一次贴推杆，按下表分型：

| 观察 | 结论 |
| --- | --- |
| `converted − raw` 是同一个常量向量（与偏航无关，各部位一致） | 平移型坐标系差 ⇒ 本节成立，\|T\| = 该向量模 |
| 该差值随**位置**变化（离某点越远越大） | 还有尺度差 ⇒ 必须整条 `convertPositionFrom`，不能减常向量 |
| 差值为 0 但壳与可见网格仍偏 | 坐标系没问题 ⇒ 转查盒 vs 网格 / 面板 depth |
| 8 点标定 spread > 2 cm | 同上：不是纯平移（`CLUSTER_TOLERANCE_M`） |

### 11.9 档位

| 结论 | 档位 |
| --- | --- |
| 官方要求 Stage 量写进实体前必须换算；`null` = 从容器坐标换 | `官方文档` |
| 官方全部示例都做了这一步 | `官方文档` |
| 本项目六处入点都没做 | `代码审查`（§11.3） |
| 点屏走平台合成器、不经过本项目 3D 判定 | `真机已验证`（07:25 日志 + 平台点击计数 0） |
| 该缺失会造成"固定房间方向、不随偏航"的偏移 | 代码 + API 契约推导（§11.4 / §11.5） |
| 真机 \|T\| 的厘米数 | **`真机已验证`（25.6 cm，§12.1）** |
| §11.6 四条预测 | **`未验证`**（一次人眼即可判） |

## 12. 真机实测：|T| = 25.6 cm 纯平移，换算已落地（2026-12-09 19:40）

本节是 §11 的收口：把"两者差一个 T"从推导变成了**同帧读数**，并把换算接进手部入点。

### 12.1 实测读数（真机 PB3110MGLB140225B，19:40:46）

新建的 `interaction/adapter/StageToContentFrame` 每 1 s 打一行同帧读数（`SPACE-FRAME:`）：

```text
SPACE-FRAME: 换算=开 锚点=有 raw=(-0.21, 0.51, 0.17) content=(-0.21, 0.51, -0.08) Δ=(0.000, 0.000, -0.256) |Δ|=25.6cm
```

| 判据（§11.8 的分型表） | 观测 | 结论 |
| --- | --- | --- |
| X/Y 分量 | `0.000, 0.000` | 不是尺度差、不是旋转差 |
| Z 分量 | `-0.256 m`，多次读数同一值 | **纯平移常量向量** ⇒ §11 的"两个空间"成立 |
| 与手的位置关系 | 换一个手位姿仍是同一个 Δ | 与手、与物体偏航无关 ⇒ 命中"不跟偏航转"的报障形态 |

`Δ` 的方向是 **−Z**：内容空间的原点在 Stage 前方 25.6 cm 处（`SpatialView` 原点在视图几何中心，
而视图中心离玩家站位本身有偏移）。玩家观感就是"手要再往前伸 26 cm 才抓得到"。

### 12.2 修复（本次改动）

| 文件 | 改了什么 |
| --- | --- |
| `interaction/adapter/StageToContentFrame.kt`（新增） | 换算锚点（挂在 `content` 下的单位变换空实体）、`toContent(point)` / `toContentRotation(quat)` / `toContentDirection(dir)` / `toContent(HandFrame)`、1 s 节流的 `SPACE-FRAME:` 读数、`setEnabled` 开关、非法结果闸（NaN / 全零） |
| `tablet/PortholeEditorHost.kt` | `bindContent` 建换算器（换容器时重建、保留开关状态）；`sampleCabinHand()` 采完立刻换算**一次**，下游七处抓握判据 / 手势分类 / 日志共吃这一份；新增 `contentControllerPoses()` 让手柄位姿走同一条换算（座舱兜底 + 望远镜握屏） |
| `debug/command/DebugCommand.kt` / `DebugCommandParser.kt` | `spaceframe on\|off\|status`：不重装就能做 A/B |
| `architecture/HostBudgetRules.kt` | 组合根 +1 import / +1 字段 / +1 函数，按棘轮规则显式登记并写明理由 |

**不变式**（可断言）：

```text
同一台真机上，SPACE-FRAME 的 Δ 对任意手位姿都是同一个向量；
换算开启时 |Δ| 恒等于该向量模，关闭时恒为 0。
```

### 12.3 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机同帧读数 | Δ=(0,0,−0.256)，多次一致 | `真机已验证` |
| 真机抓握日志 | 换算开启后 `TABLET-GRAB: 抓住平板（即时抓握）` 连续成立，`COCKPIT-GRAB: 抓住 console` 成立 | `真机已验证`（功能未回归） |
| 视觉是否已对齐（"手贴到模型就抓住，不用越过"） | **用户 2026-12-09 19:43 戴头显确认：问题成功解决** | `真机已验证` |
| `spaceframe off` 后应重新出现"要越过模型" | 未做（会重现缺陷，只在需要再取一次 A/B 读数时做） | `未验证` |

### 12.4 复测清单（新增，每次动到追踪入点都要跑）

1. `.\gradlew.bat :app:testDebugUnitTest`（`HostBudgetTest` 会卡住"组合根又悄悄长大"；
   `StageSpaceRulesTest` 会卡住"追踪访问器原样进判定"，见 §12.6）。
2. 真机进舱后 `adb logcat -s SpaceTraveler | Select-String "SPACE-FRAME"`：Δ 必须是一个**常量**向量。
3. 手贴平板握拳：日志出现 `TABLET-GRAB: 抓住平板`，且 `距` 在判据内（≤6.5 cm）。
4. 调试通道 `spaceframe off` 后重复第 3 步：同一姿势应抓不到，`距` 增大约 \|Δ\|（A/B 判据）。
5. 再 `spaceframe on` 恢复。

### 12.5 还没覆盖的入点（同一根因，下一步）

> **2026-12-09 晚已收口**：下表三处后来都由
> [坐标空间审查](../review/2026-12-09-coordinate-space-audit.md) §11–§13 补齐
> （`currentEyePositionM()` / `controllerRayOf()` / `toContentRoomScan()`，
> 外加 6 个入点白名单的静态闸 `StageSpaceRules`）。本节保留为"当时的边界"记录，
> **不要再照它判断现状**。

| 入点 | 当时的现状 | 对应预测 |
| --- | --- | --- |
| `HmdPoseSource` / `EyeRaySource`（头姿、眼追射线） | 仍是 Stage 量 | 召唤平板的落点、目镜距离闸、HUD 悬停偏 25.6 cm |
| `ControllerRaySource.currentRay()`（瞄准射线） | 仍是 Stage 量 | 手柄指向 HUD / 座舱按钮偏 25.6 cm |
| `RoomScanSources`（墙面平面心） | 仍是 Stage 量 | 舷窗离墙 25.6 cm（嵌进去或浮出来） |

### 12.6 第 7 处入点：恢复事故回吐过一次（2026-12-10，未出厂）

| 项 | 内容 |
| --- | --- |
| 怎么发现的 | `PortholeEditorHost.kt` 被一次 PowerShell 索引运算截断后恢复，逐方法**字节码比对**（事故前 09:34 的 class vs 恢复后的 class）发现 `advanceCabinEgress()` 的方法体从"有 `toContentPointer`"变成"没有" |
| 形态 | 出舱弹窗（`EgressPromptRig.tick(pointer=…)`）的**眼球注视射线**原样进判定：`controllerRayOf() ?: hudEyeRay.currentRay()`。手柄分支已换算、眼追分支没换 ⇒ 只动眼不转头时悬停高亮落在偏 `|T|` 的位置 |
| 为什么代码审查没拦住 | 它**不违规**：`PortholeEditorHost` 不 import tracking 模块，6 项白名单闸不响；`stageFrame` 字段与 `bindContent` 都在（§12.2 那两处没丢），丢的是**某一处调用点** |
| 为什么单测没拦住 | 换算器依赖 SDK 类型（`SpatialViewContent`），JVM 侧没有它的测试；既有 19 例锁的是抓握点 / 杆轴 / 命中优先级 |
| 为什么模拟器看不出来 | 模拟器 `|Δ|=0.0 cm`（与真机同 U 也一致），换算与否的读数完全一样 |
| 修复 | `?: stageFrame.toContentPointer(hudEyeRay.currentRay())`；恢复后重比 797 个方法，只剩"预热抽取"一处有意差异 |
| 新增的锁 | `StageSpaceRules.rawAccessorViolations`（2026-12-10）：`hudEyeRay.currentRay()/currentGaze()`、`hudControllerRay.currentRay()/currentHandPoses()` 必须**同行**过 `toContent`，否则按 `文件\|访问器` 计数比对 `RAW_ACCESSOR_ALLOWED`（超了红、少了也红）；4 条用例含"恢复事故形态"的负例 |
| 复现次数 | **不 +1**：不是用户可见复现，是恢复期引入、构建期自查拦下的回归。计入会让人以为真机上又坏了一次，反而失真 |

**教训（如果只能留一句）**：换算的**字段与函数**能从字节码差集补回来，
**调用点**补不回来 —— 签名一致不代表行为一致；大文件改写后要用"逐方法字节码比对"兜底，
而不是"编译过了 + 单测绿了"。
