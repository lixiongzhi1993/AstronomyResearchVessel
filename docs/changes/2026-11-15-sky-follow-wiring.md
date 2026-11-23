# 修改报告：天球跟随接线（P1 后半前半段）+ 视觉时间线接可变表演时长（P2 尾巴）

- 日期：2026-11-15
- 触发：用户「开始实施并测试验证」；实施 [`approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) 的 P1 接线与 P2 尾巴
- 影响面：设计（位移尺子与方向的取法）· 代码（`flight` / `galaxy` / `universe` / `tablet` / `debug`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 天球跟随的位移尺子 = `FlightSession.warpTravelledLightYears`（航段里程） | 新增单调累计里程 `travelledLightYearsTotal`（含巡航与跃迁） | 模拟器实测：星系档巡航 1.9×10¹⁷ km/s 时航段里程恒 0（[BUG-0100](../bugs/BUG-0100-sky-follow-dead-in-cruise-and-rebake-storm.md)） |
| 2 | 设计修正 | 位移方向 = 锁定目标方向；无目标时为零向量、本帧不积分 | 位移方向 = **船头在天球里的方向**（`FlightState.headingDirection()`） | 同上：无目标巡航时零向量让积分器整帧早退 |
| 3 | 设计修正 | 高度读数无上界（"盘外仍合法"） | 夹到 `±MAX_READ_HEIGHT_KPC`（4.2 kpc，见 §2.3） | 模拟器实测：高度 −3.8×10⁵ kpc，高度桶每帧跳几百个 |
| 4 | 设计新增 | 只要越过阈值就排烘焙 | 待烘槽占着时不排新单，正常靠"上一张换上"解锁，兜底超时 900 帧 | 模拟器实测：一帧一条 `越过阈值`，4.6 s 一张追不上 |
| 5 | 需求修正（尾巴） | 逼近视觉时间线固定 10 s，`WarpApproachRig` 没传 `durationSeconds` | 时钟取 `approachPerformanceSecondsLeft()`、总时长取 `approachPerformanceSeconds()`（5–10 s 可变，六段按比例压缩） | 方案 §2 P2 验收判据"`PERFORMANCE` 5–10 s 各出现一次" |
| 6 | 设计新增（调试） | 程序化档演示只能靠编译开关 `DEBUG_PROCEDURAL_SKY_DEMO` | 新增调试指令 `sky procedural` / `sky follow status` | 模拟器无法自动输入、真实跃迁几十秒；每验一次重装一次的代价不值得 |
| 7 | 缺陷修复（附带） | 星表晚于会话就绪时 `warpTargeting` 永远为 `null` | 新增 `warpTargetingOrBuild()` 按需补建 | [BUG-0074](../bugs/BUG-0074-chart-targets-not-in-session-table.md) 复现 2 |

## 2. 每条变更的展开

### 2.1 位移尺子：航段里程 → 累计里程

- **原来的设计**：`SkyFollow` 的 KDoc 明确写"里程取 `FlightSession.warpTravelledLightYears`，
  因为它已经被夹到目标距离、并在换段时归零"。
- **新的设计**：`FlightSession` 新增 `odometerLightYears`（`travelledLightYearsTotal` 只读暴露），
  在每帧 `advanceBy` 的 ⑤.5 步按**前进分量 × dt** 累加，不夹紧、不归零、不看有没有锁定目标。
  航段里程 `warpTravelledLightYears` 保留原语义（剩余时间 / 到站门还在用它）。
- **为什么改**：`accumulateTravelledDistance` 第一句就是
  `if (!warp.isInTransit && !warp.isChargingUp) return`。星系档巡航不属于两者，
  里程恒 0 → `step == 0` → 积分器一次都没被调用。模拟器读数：
  `里程起点=0.000 ly` 在飞了 1.75×10¹⁰ AU 之后仍是 0。
- **影响**：`FlightSession`（新增字段与函数）、`PortholeEditorHost.advanceSkyFollow`（改取数）、
  `SkyFollow` / `GalacticOdometry` 的 KDoc（改口径）。
- **没覆盖的**：后退与平移不算位移（沿用旧口径）；若以后加横向推进要重看。

### 2.2 位移方向：锁定目标方向 → 船头方向

- **原来的设计**：`heading = session.warpTarget()?.direction ?: ZERO`。
- **新的设计**：`heading = session.state.value.headingDirection()`（船头在天球里的方向，
  与前进分量同向）。锁定目标时两者在自动对准完成后一致；未对准时以船头为准才是真实位移方向。
- **为什么改**：无目标（星系档巡航常用）时零向量让 `GalacticOdometry.advance` 直接返回；
  而目标方向与真实位移在自动对准完成前差一个夹角，乘上几十 kpc 就是几十 kpc 的误差。
- **影响**：`PortholeEditorHost.advanceSkyFollow`；`GalacticOdometry.advance` 的参数注释。
- **没覆盖的**：无。

### 2.3 高度读数夹紧

- **原来的设计**：`currentHeightKpc() = entryHeight + offsetY`，注释写"不夹紧 —— 薄盘 slab 半高 4 kpc，盘外仍合法"。
- **新的设计**：夹到 `±MAX_READ_HEIGHT_KPC = 4.2`（子项目积分器步进层半高 4 kpc + 5% 余量）。
  夹紧只作用于**读数**，`offsetY` 仍继续累加（飞回来时读数会跟着回来）。
- **为什么改**：实测高度 −3.8×10⁵ kpc，而高度桶是 `floor(h / 0.40)` —— 每帧差几百个桶。
  盘外 4 kpc 以上只剩低 3 个数量级的晕，再烘也没有可看的变化。
- **影响**：`GalacticOdometry`（读法 + 常量）。与 `InteriorGalaxySky.SLAB_HALF_HEIGHT_KPC` 是**两个常量**，
  注释互相指向，改一个要同步另一个。
- **没覆盖的**：没有把两个常量合并成一个公共常量（跨包依赖方向不允许 `galaxy` 的算法层反向依赖外层常量；
  合并需要提到双方都依赖的位置，留作后续整理）。

### 2.4 排烘焙节流

- **原来的设计**：`rebakeDue()` 为真且键不同 ⇒ 建新订单。唯一去重是"与上一张键相同"。
- **新的设计**：`isPendingStale(candidate)`：
  ①没有待烘 ⇒ 可排；②待烘键 == 本帧候选 ⇒ 不排；③待烘那张已经换上（`appliedKey == requestedOrder.key`）⇒ 可排；
  ④以上都不满足时，只有超过 `PENDING_TIMEOUT_FRAMES = 900`（≈15 s @60 fps）才允许覆盖（兜底：烘失败 / 缓存被挤掉）。
- **为什么改**：模拟器一帧位移几百 kpc ⇒ 桶号帧帧变 ⇒ 每帧一条请求、一张图 4.6 s，
  队列永远清不空、只留 2 张的缓存反复淘汰。
- **影响**：`universe/SkyFollow`（新增 `framesSinceRequest` 与 `PENDING_TIMEOUT_FRAMES`）。
- **没覆盖的**：超时用**帧数**而不是秒（纯 JVM 类拿不到真实时间）；模拟器 1 fps 时这条超时会被拉长，
  但那一档帧率下更不该重排。

### 2.5 视觉时间线接可变表演时长（P2 尾巴）

- **原来的设计**：`WarpApproachRig.advance` 不传 `durationSeconds`，时间线按 `WINDOW_SECONDS = 10 s` 处理；
  时钟取 `session.warp.countdownSeconds`（10 s 退出窗口）。
- **新的设计**：`FlightSession` 新增 `approachPerformanceSeconds()`（= `approachRun.budget.performanceSeconds`）；
  组合根把「表演剩余 + 表演总时长」成对传给 rig；演示路径保持 10 s 墙钟不变。
- **为什么改**：预算缩到 5 s 时会出现"表演已经放完、时间线还在第 ③ 段"——白闪与换天落在表演之后。
- **影响**：`FlightSession`、`WarpApproachRig.advance`（新增带默认值的参数）、`PortholeEditorHost.advanceWarpApproach`。
- **没覆盖的**：**没有用真实跃迁验证**（模拟器无法自动输入、一次跃迁几十秒）。
  已用 `galaxy approach <id>` 演示确认六段仍按 10 s 正常播放（契约未破），
  但"5 s 预算下六段压缩"这条只在 JVM 的 `WarpApproachTimeline` 单测层面成立，标 `未验证`。
  另外：表演结束（`PERFORMANCE` → `DONE`）之后本函数的时钟变 `null` 并收起模型 / 清白闪，
  这是有意的（捕获窗口不该还有白闪），但**真实捕获窗口的观感没验过**。

### 2.6 新增两条调试指令

- `sky follow status`：打一行 `SKY-FOLLOW` 读数（星系 / 半径 / 高度 / 方位 / 桶 / 窗外键 / 待烘键 / 里程）。
- `sky procedural`：当场把窗外切到程序化档（与 `DEBUG_PROCEDURAL_SKY_DEMO` 同一个函数）。
- **为什么加**：跟随只在程序化档 + 有位移时才动，而真实跃迁要几十秒且模拟器无法自动输入；
  没有这两条，每次验证都要改编译开关 + 重装。
- **没覆盖的**：两条都只改调试通道，产品路径不变。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/approach-pacing-and-sky-follow.md`](../design/approach-pacing-and-sky-follow.md) | 状态行：P1 后半（组合根每帧推进、缓存键「星系 + 位置桶」）已落地；P2 尾巴已落地；新增 §3.5 位移尺子与方向的取法 |
| [`docs/bugs/BUG-0100-...`](../bugs/BUG-0100-sky-follow-dead-in-cruise-and-rebake-storm.md) | 新建：四根因（里程 / 方向 / 高度 / 节流）、修复、模拟器读数 |
| [`docs/bugs/BUG-0074-...`](../bugs/BUG-0074-chart-targets-not-in-session-table.md) | 复现次数 1 → 2，新增根因 C 与修复 5（按需补建表） |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加 BUG-0100 一行 |
| [`docs/changes/README.md`](README.md) | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | 新增 4 例（`SkyFollowTest` 2 / `FlightSessionTierTest` 2）、改 1 例（`entered()` 模拟抵达换图），全绿 | `模拟器已验证`（纯 JVM） |
| 模拟器：跟随链路 | `sky procedural` → `tier galaxy` → `lever 1`，4 s 内 `半径 8.150→10.511 kpc`、`高度 0→−4.200 kpc`、`方位 0→−10.7°`、`里程 32512 ly`；全程 `越过阈值` 2 条，两张都 `已换上跟随天图` | `模拟器已验证` |
| 模拟器：天图内容 | `galaxy sky` 落盘 1024×512，亮度峰值在赤道行（255/512），亮化后可见盘带 | `模拟器已验证` |
| 模拟器：逼近演示 | `galaxy approach chart:group/5064336/g0` 六段齐全（光点 → 光斑 → 模型显现 → 贴脸 → 拉线闪白 → 换天），烘焙 477 ms、建件 195 ms | `模拟器已验证` |
| 模拟器：补建目标表 | `WARP: 目标表补建完成（8000 个，星图=true）`，`warp lock chart:group/5064336/g0/s0` 回「已锁定」 | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

**未验证的部分**：

- 真实跃迁（`APPROACH` 10–100 s → `PERFORMANCE` 5–10 s）路径下的跟随连续性；
- 5 s 表演预算下的六段压缩观感；
- 真机帧率下的重烘节流是否够快（模拟器 1 fps 下每帧位移远大于设计）。

## 5. 未决问题

1. **`MAX_READ_HEIGHT_KPC` 与 `SLAB_HALF_HEIGHT_KPC` 两个常量**：现在靠注释互相指向，
   合并需要放在双方都能依赖的位置。暂不动（跨包依赖方向约束）。
2. **表演结束后的视觉收尾**：捕获窗口（10 s）里模型已收起、白闪已清。
   设计写"行星系捕获窗口无白闪"，但"窗口里窗外该显示什么"没在方案里定稿，
   现在的实现是"模型收起 + 天图保持"。
3. **需求 1b（离别缩成像素点）** 仍未实现，见方案 §3.4 与 BUG-0100 §9。
