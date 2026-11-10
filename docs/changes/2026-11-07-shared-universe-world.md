# 修改报告：6 扇舷窗改为共用 1 个宇宙世界；天空层三份网格分帧补建

- 日期：2026-11-07
- 触发：用户指令「先将 1.4 s 那一帧拆分，然后执行 phase3」
- 影响面：设计（窗口 ↔ 世界的对应关系、层级的归属）· 代码（`universe/` · `window/render/` · `tablet/` · `content/` · `platform/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 架构（ADR-0017 §10 Phase 3） | 每扇舷窗各自建一个 `UniverseWorld` 实体，锚在该窗窗心；天球、星点、晕圈、深空、天体、逃逸圈、轨道环**每窗一份** | 全场景**唯一**的 `SharedUniverseWorld`，锚在 **Stage 原点**（`Vec3.ZERO`），被 N 扇窗的 Portal 面共同引用；世界级内容全场景各一份 | 用户指令；ADR-0017 §10.1 目标形态 |
| 2 | 架构（引用计数） | 关一扇窗就销毁它自己的世界 | `SharedUniverseWorld.openWindowCount` 计数，**归零才**销毁世界与其上所有实体 | 同一世界被 N 个 Portal 引用，早关会把别人的画面一起拆掉 |
| 3 | 接口 | `createWorldAt(world: Entity …)` / `removeWorld(world: Entity)` / `updateWorldViewport(world, …)` 以**世界实体**为键 | 全部改成以 `windowId: Long` 为键 | 6 扇窗现在返回**同一个** `Entity`，用实体当键无法区分窗口 |
| 4 | 分帧（Phase 1.5） | 第 1 扇窗的 `attachSkyLayers` 在同一帧里建完星点 / 晕圈 / 深空三份网格 | `requestedSharedLayers` 队列 + `PortholeSpace.pumpSkyLayers()`：**每帧最多建一份**，建成后立刻补挂到所有活跃窗 | 三份网格各约 127–651 ms（模拟器），同帧建完就是那次 1.4 s 尖峰 |
| 5 | 休眠判据 | `cullInactiveWindows` 返回 `dormantWorlds: Set<Entity>` | 返回 `dormantWindowIds: Set<Long>` | 世界共用后「世界在休眠集合里」会把**所有**窗一起判休眠 |
| 6 | 坐标 | 星尘 / T2 壳直接写在各自世界原点附近 | 星尘位置 = `窗心 − 世界原点 + 残余位移`；T2 壳位置 = `viewport.centerM − 世界原点` | 世界原点从「窗心」变成「Stage 原点」，不减这一项星尘会整体偏到房间中央 |
| 7 | 观测（新） | 只能用 Perfetto 看帧内分布 | 新增帧探针 `FRAME: 间隔=… ms 帧体=… ms`（慢帧才打，1 Hz 限流）+ 每帧切片耗时明细 `FrameSectionRecorder` | 上一次「1.4 s 在哪一段」只能靠推理；这条日志直接给答案 |

## 2. 每条变更的展开

### 2.1 每窗一个世界 → 全场景一个世界

- **原来的设计**（ADR-0017 §10.1 之前的实现，也是 `docs/glossary.md` 旧条目）：
  「Portal 世界 = 每扇窗内部的独立 ECS 世界（天球、星尘、导航球窗外侧都挂在这里）」。
  6 扇窗 = 6 个 `UniverseWorld` 实体、6 个 `SkyAnchor`、6 份天球姿态计算。
- **新的设计**：
  - `SharedUniverseWorld` 只有一份：`world` 根实体（Stage 原点）+ `skyAnchor`（跟眼）+ 星空球 + 星点 / 晕圈 / 深空 + 天体 / 行星代理 + 导航球窗外侧 + 轨道环 + 逃逸圈 + 背景壳。
  - `SkyRig` 变成**窗口级**：`windowId` · `worldState` · `windowCenterM` · `viewport` · `dormant` · 星尘（每窗一份网格）· T2 壳（每窗一份四边形）。
  - 世界级更新走 `worldRigs`（`skyRigs.distinctBy { it.world }`），**每帧只写一次** ECS，而不是 6 次。
- **为什么改**：用户指定的 Phase 3；世界级内容本来就只有一份（星空球网格已经在 Phase 1 共享），每窗再算一遍天球姿态、再挂一遍星点实体纯属浪费，且每窗建世界的 70–200 ms × 6 直接叠在启动路径上。
- **影响**：`universe/PortholeSpace.kt`（`SharedUniverseWorld` / `SkyRig` / `worldRigs` / `createUniverseWorld(windowId, …)`）· `window/render/RealPortholeUniverse.kt`（接口改 windowId 键）· `window/render/PortholeScene.kt`（建窗 / 删窗 / 活跃度）· `tablet/PortholeEditorHost.kt`（适配 + 帧探针）。
- **没覆盖的**：真机上的 GPU 差值（同一世界被 6 个 Portal 引用是否省绘制调用）未量；「进出行星系时切回每窗世界」这条退路（ADR-0017 §10.1 提到）**没有**实现，因为 T2 壳在共用世界里暂未观察到串扰。

### 2.2 星空三层网格改成分帧补建

- **原来的设计**：`attachSkyLayers` 在第 1 扇窗创建时同步建完星点 / 晕圈 / 深空。
- **新的设计**：`attachSkyLayers` 只把缺的层登记进 `requestedSharedLayers`；`advanceFlight` 每帧调一次 `pumpSkyLayers()`，建 **1 份**后立刻给所有活跃窗补挂；失败按 `SKY_LAYER_REPAIR_INTERVAL_NANOS`（500 ms）节流重试。
- **为什么改**：这三份网格在模拟器上各 127–651 ms，合起来就是第 1 扇窗剩余的那 1.4 s 尖峰。
- **影响**：观感变化是「星点 / 晕圈 / 深空可能晚 1–2 帧出现」（窗与银河带先出现）。
- **没覆盖的**：三份层仍是**各 1 份网格**、全场景共用；如果以后要 B 档低模（ADR-0017 §6.1），低模层要在这条队列后再加一级。

### 2.3 帧探针（新增观测手段）

- **为什么加**：上一轮的结论「1.4 s 在图层网格」是从建窗分段日志**推理**出来的，没有帧级证据；而模拟器上抓 Perfetto 再解析的成本远高于打一行日志。
- **做法**：`content/UniverseStage.kt` 的帧循环里量「帧间隔」（`withFrameNanos` 时间戳差）与「帧体」（我们执行回调的耗时），任一超过 50 ms 才打一行，1 Hz 限流；明细来自 `platform/PerfTrace.kt` 的 `FrameSectionRecorder`（`ENABLE_FRAME_SECTIONS` 开关）。
- **判读口径**：帧体大 = 我们的逻辑重；帧体小、间隔大 = 在等引擎 / 渲染。两者修法完全不同。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/glossary.md` §6 | 新增「共用宇宙世界」条目；「Portal 世界」旧定义（每窗一份）标注作废 |
| `docs/architecture/ADR-0017-tiered-activity-rendering.md` | §6.2 补「三份图层网格已分帧」；§10.2 标注落地状态；新增 §10.5 落地记录（as-built + 实测） |
| `docs/bugs/BUG-0049-anr-startup-porthole-world-creation.md` | §4.1 增加 Phase 1.5 / Phase 3 两行；新增 §4.3 实测；§5 验证、§6 复测清单、§7 踩坑教训、§9 未决同步 |
| `docs/changes/README.md` | 本报告索引一行 |
| `docs/knowledge-base\pico-emulator\05-observed-limits.md` | 新结论：宿主机上模拟器窗口被遮挡 / 最小化时，运行时掉到 2–4 fps，`screencap` 会拿到黑帧 —— 这期间的帧率与截图**都不能用** |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `FRAME:` 探针（模拟器冷启动，窗口在前台） | 第 1 帧帧体 **685 ms**（HUD 362 + 建窗 162 + 图层 127）；第 2 帧 **787 ms**（图层 651 + 建窗 77）；之后无慢帧 | `模拟器已验证` |
| `建窗耗时` 日志 | 第 1 扇 **100 ms**，第 2–6 扇 **0 ms**；`共用世界窗数` 1→6 | `模拟器已验证` |
| `PxrMetric`（`com.pico.spatial.runtime`） | 稳态 **54–57 fps**，`Stuck=0` | `模拟器已验证`（模拟器帧率不代表真机） |
| `porthole side` | 6 扇窗侧位判定一致；4 扇 Portal 开（星空）、2 扇休眠（玻璃） | `模拟器已验证` |
| `adb logcat -b events` | `am_anr` **0 次** | `模拟器已验证` |
| 截图 `.tmp-shots/phase3-final.png` / `phase3-aim-window.png` | 窗内星空与房间正常，无整层缺失 | `模拟器已验证`（人眼） |
| 真机 | 未上机 | `未验证` |

## 5. 未决问题

- **真机 GPU**：一个世界被 6 个 Portal 引用是否比 6 个世界更省，只能真机量（ADR-0017 §11）。
- **多相机串扰**：目前 T2 壳按窗摆没有观察到串位；如果真机上出现，按 ADR-0017 §2.2 出路 2 在进地表时切回每窗世界 —— 这条退路还未实现。
- **1 fps 假象**：宿主机窗口被遮挡时模拟器整体降到 2–4 fps，`withFrameNanos` 一秒才来一次。上一轮「截图全黑 + 单帧 7 s」的读数全部作废，重测需保证模拟器窗口在前台（见 KB）。
