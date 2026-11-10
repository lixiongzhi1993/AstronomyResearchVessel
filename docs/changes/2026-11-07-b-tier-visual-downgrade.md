# 修改报告：B 档视觉降档 —— T2 曲壳带窗面外周节流 + 世界级内容档（星点限额 / 晕圈关）

- 日期：2026-11-07
- 触发：用户指令「T2 + 世界级『本帧无 A 档窗时整层降配』（关晕圈 / 星点限额），规则要我写清」
- 影响面：设计（B 档到底降什么、降档的进入/退出时序、玩家可见的画面变化）· 代码（`window/activity/` · `universe/` · `tablet/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（B 档语义补齐） | B 档只降星尘重烘频率（ADR-0017 §6.4），**画面元素一个没减** | B 档在 T2 曲壳带里额外做**窗面节流**；世界级再按「无 A 档窗」降星点与晕圈 | 用户 2026-11-07 选择 `t2_plus_layers` |
| 2 | 设计（新增判据） | — | 外周窗窗面光栅化 = **≥400 ms 且 ≥2 帧**双条件（非外周仍是 ≥200 ms） | 模拟器单帧 ~1.2 s，只按时间永不触发 |
| 3 | 设计（新增概念） | — | 新增**世界内容档** `FULL` / `LIGHT`；`LIGHT` = 星点星等限额 **4.0** + **关星点晕圈** | 共享世界：星点与晕圈全世界一份，只能整层降 |
| 4 | 设计（时序） | — | 进 `LIGHT` 需「无 A 档窗且有 B 档窗」连续 **1.0 s**；回 `FULL` 是**当帧**；全休眠（无 B 也无 A）不降 | 不对称防抖：少画可以慢，多画必须立刻恢复 |
| 5 | 观测（新增） | 只能看 logcat 里"曲壳带窗面"那行有没有变 | `render gaze` 尾巴打累计「画 N、外周节流省 M（省 P%）」 | 节流的帧不产生新读数，日志天然静默，必须靠累计计数取证 |
| 6 | 名词（新增） | — | 词汇表加「世界内容档」「曲壳带窗面」两条 | `glossary.mdc`：新概念先入表 |

## 2. 每条变更的展开

### 2.1 为什么不能「只把外周窗的星点关掉」

- **原来的设计**（ADR-0017 §6.4 结尾「明确未做」）：把「B 档视觉降档（低模壳、星点限额、晕圈关）」
  当成一项待办，隐含地假设它是逐窗的事。
- **架构事实**：Phase 3 之后六个舷窗共用 `SharedUniverseWorld`（ADR-0017 §10），
  天球、星点、星点晕圈、深空天体、行星本体都是**全世界一份实体**。
  任何"只对某扇窗生效"的层开关都不存在 —— 关一扇就是六扇一起黑。
- **新的设计**：B 档能动的分两类：
  - **逐窗**：T2 曲壳带窗面的光栅化频率（每窗各烘一张图，天然可以分开）；
  - **整层**：星点与晕圈，只能按「当前有没有任何一扇窗在 A 档」决定整层要不要降。
- **为什么不做低模壳**：T2 窗面本身就是 128 px 级小图，没有证据说它是瓶颈；
  先做有证据的两项，低模壳留给真机帧探针之后再定（ADR-0017 §9 #3）。
- **影响**：`window/activity/WorldContentTier.kt`（新）· `universe/PortholeSpace.kt` ·
  `universe/StarPointMesh.kt` · `tablet/PortholeEditorHost.kt`。
- **没覆盖的**：B 档低模壳 / 换贴图；C 档之外的整层关停（天球、天体、星尘一律不动）。

### 2.2 T2 曲壳带窗面：外周双条件节流

- **原来的设计**：`showSurfaceView` 只有一条闸门 —— 距上次光栅化 ≥ `SURFACE_VIEW_MIN_INTERVAL_MS`（200 ms），
  不分档位。
- **新的设计**：
  ```kotlin
  val throttled =
      if (rig.peripheral) {
          nowNanos - lastNanos < SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS ||  // 400 ms
              frameIndex - lastFrame < SURFACE_VIEW_PERIPHERAL_FRAME_GAP     // 2 帧
      } else {
          nowNanos - lastNanos < SURFACE_VIEW_MIN_INTERVAL_NANOS            // 200 ms
      }
  ```
  两个条件**都要**满足才画（`||` 在"该节流吗"这个问法下 = 任一未达标就跳过）。
- **为什么必须加帧间隔**：模拟器上 T2 曲壳带单帧光栅化 ~1.2 s，`now − last` 天然 > 400 ms，
  只按时间**永远不会节流**（第一版实测 `外周节流省 0 扇`）。帧间隔把判据拉回"跨了几帧"：
  - 慢设备（~0.8 fps）：2 帧 ≈ 2.4 s，比 400 ms 更严 → 由帧间隔主导；
  - 快设备（72 Hz）：2 帧 ≈ 28 ms，400 ms 才是主导 → 避免按帧刷。
- **影响**：`universe/PortholeSpace.kt`（`SURFACE_VIEW_PERIPHERAL_INTERVAL_MS = 400` ·
  `SURFACE_VIEW_PERIPHERAL_FRAME_GAP = 2` · 逐窗 `surfaceRasterNanosByWindow` / `surfaceRasterFrameByWindow`）。
- **没覆盖的**：真机上 400 ms 是否让外周窗"看着卡"（模拟器无外周视觉，只能真机定）。

### 2.3 世界内容档 `WorldContentTier`

- **原来的设计**：不存在这个概念。星点恒定限额 5.0（约 1638 颗 / 6552 顶点），晕圈恒开。
- **新的设计**（`window/activity/WorldContentTier.kt`）：
  | 项 | 规则 |
  | --- | --- |
  | 进 `LIGHT` | `gazeWindowCount == 0` **且** `peripheralWindowCount > 0`，且这段状态连续 ≥ **1.0 s** |
  | 回 `FULL` | `gazeWindowCount > 0` → **当帧**返回（不对称：掉效果比掉画面更容易被察觉） |
  | 全休眠 | `peripheralWindowCount == 0` → 不降（否则醒来第一瞬先看到低配再跳回全量） |
  | 时钟异常 | 非有限值 / 回拨 → 重置停留计时，宁可多画 |
- `LIGHT` 的实际动作（`PortholeSpace.applyWorldContentTier()`）：
  - 星点从 `STAR_POINTS`（星等 ≤ **5.0**）换绑到 `STAR_POINTS_LIGHT`（星等 ≤ **4.0**，约 500 颗 / 2000 顶点）；
  - 星点晕圈实体 `isVisible = false`；
  - **不重建世界**，只切实体可见性与图层绑定 —— 与 C 档关 Portal 同一套写法。
- **轻量星点什么时候建**：打开注视分区时把 `SharedSkyLayer.STAR_POINTS_LIGHT` 排进
  `pumpSkyLayers` 分帧预建（实测 **27 ms**）。不能在降档那一帧现场建 —— 降档瞬间掉帧
  正好是最容易被注意到的时刻。
- **为什么停留 1.0 s**：转头扫过时"全是外周窗"的状态通常只有几百毫秒；
  1 s 的门槛把"扫过"和"停在侧后方看"分开。这个值是首版建议值，未做主观标定。
- **影响**：`window/activity/WorldContentTier.kt`（新）· `universe/StarPointMesh.kt`
  （`PERIPHERAL_STAR_MAGNITUDE_LIMIT = 4.0f` + `magnitudeLimit` 形参）·
  `universe/PortholeSpace.kt`（`SharedSkyLayer.STAR_POINTS_LIGHT` · `setWorldContentTier` ·
  `prepareLightStarPoints` · `applyWorldContentTier`）· `tablet/PortholeEditorHost.kt`（每帧喂门控）。
- **没覆盖的**：`LIGHT` 是否还该降深空天体 / 天球贴图；星点限额 4.0 是否该在真机上微调。

### 2.4 读数：累计计数，不看日志有没有打印

- **原来的设计**：验证节流只能看 logcat 里 `SURFACE-VIEW: 曲壳带窗面` 这行有没有出现。
- **问题**：被节流的那一帧**不产生新读数**，日志就不会打 —— 于是"没日志"既可能是节流，
  也可能根本没进 T2 带，无法区分。
- **新的设计**：`PortholeSpace` 累计 `surfaceRasterCount` / `surfaceThrottleCount`，
  `render gaze` 尾巴输出：
  ```
  · 曲壳带光栅化：画 186、外周节流省 180（省 49%）
  ```
  **必须取两次读数求差** —— 这两个数是累计值，单看没有意义。
- **影响**：`universe/PortholeSpace.kt`（`surfaceRasterStatsOf()`）· `tablet/PortholeEditorHost.kt`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0017-tiered-activity-rendering.md` | 新增 §6.5 落地记录（双条件节流的理由、`WorldContentTier` 状态表、实测差值、未验证项）；§6.4 的「明确未做」第一条改为指向 §6.5 |
| `docs/changes/README.md` | 本报告索引一行 |
| `docs/glossary.md` | 新增「世界内容档」「曲壳带窗面」两条；「活跃度档（A/B/C）」的 B 档描述补上外周节流 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿（新增 `WorldContentTierGateTest` / `StarPointMagnitudeLimitTest`） | `模拟器已验证`（JVM） |
| `render tier force b` | 1 s 后 logcat `世界内容档=LIGHT（星点=限额 晕圈=关）`，`render gaze` 同步显示 `LIGHT` | `模拟器已验证` |
| `render tier force auto` | **下一帧**即 `世界内容档=FULL（星点=全量 晕圈=开）` | `模拟器已验证` |
| 轻量星点预建 | `分帧补图层 轻量星点 建成 挂到 1 处 剩余请求=0 本层最坏=27ms` | `模拟器已验证` |
| T2 外周节流（`surface` 摆位，`force b`） | 两次读数相隔 8 s：画 **66→186**、省 **60→180**（`Δ画 = Δ省`，即外周窗画一帧省一帧） | `模拟器已验证` |
| 恢复 A 档 | `force auto` 后 5 s：Δ画 **129** / Δ省 **75**，注视窗恢复逐帧 | `模拟器已验证` |
| 冷启动后复测（渲染池耗尽修好） | `force b`：Δ画 **132** / Δ省 **132**；`force auto`：Δ画 **166** / Δ省 **32**（只剩两扇外周）；银河贴图恢复注册，`FRAME` 间隔 17–300 ms（不再是 6–8 s） | `模拟器已验证` |
| 外周掉效果是否被察觉 | **未验证**：模拟器头位挪不动（KB C34），造不出"转头扫过外周窗" | `未验证` |
| 真机帧率收益 | **未验证**：模拟器 GPU 不可比（KB） | `未验证` |

> 判据说明：`Δ画 = Δ省` 恰好说明外周窗按"画一帧省一帧"走 —— 这是帧间隔条件（≥2 帧）在
> 当前帧率下的直接结果，不是时间条件。时间条件在快设备上才会成为主导，需要真机复测。

## 5. 未决问题

- **1.0 s 停留是否合适**：首版建议值，没有针对"转头扫过"做主观标定；若真机上发现
  侧后方停留时星空跳变太频繁，往上调（代价是降档更迟钝）。
- **星点限额 4.0 够不够**：约 500 颗与 1638 颗的差别在外周是否看得出来，只能真机定。
- **`LIGHT` 是否还该降别的层**：深空天体与天球贴图当前不动；先看真机帧探针再决定。
- **外周窗 400 ms 的观感**：模拟器无法判断"看着卡不卡"。
- **眼动**：`eyeTrackingAvailable` 仍恒 `false`，与 §6.4 的报告一致，本轮未动。
