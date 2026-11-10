# 审查：按官方运行时知识库对账（2026-11-02）

- 审查对象：`app/src/main/java/com/spacetraveler`（155 文件 / 32 600 行）
- 审查依据：本轮新建的 [`docs/knowledge-base\pico-spatial-runtime\`](../knowledge-base/pico-spatial-runtime/00-index.md)
  —— 官方 agent-vault **6.1 / spatial** 的架构文档、性能预算、**32 条官方经验**（下文以 `EXP-` 指代）
- 方法：把官方条目逐条对到代码；静态阅读 + 调用链追踪 + 常量核算
- **未做**：真机测量、Perfetto 抓取、模拟器帧率对比。本文所有性能数字都是**估算**，标注为「估算」
- 前一份审查：[`code-review-2026-10-31.md`](code-review-2026-10-31.md)（规范与架构合规），本文不重复其结论

---

## 0. 结论

| 维度 | 结论 |
| --- | --- |
| Compose 重组纪律 | ✅ **优于官方要求**（HUD 已 10 Hz 节流） |
| 场景图有界 / 实体生命周期 | ✅ 合规（星体走 detach，不靠隐藏） |
| 头位采样 | ✅ 已免疫官方那条 warm-resume 坑（用常量眼高 + 双兜底） |
| **每帧 ECS 写入** | ❌ **最该改的一处**：星体动画每帧 5 次写，未降频 |
| **不透明材质关剔除** | ⚠️ 窗框 PBR（OPAQUE）用 `NONE`，与官方建议相反 |
| **可观测性** | ❌ 全工程 0 处 Trace 埋点，真机上无法定位"谁占了帧" |
| 贴图显存 | ⚠️ 4K 默认 33 MB，与 C30 池子耗尽是同一个瓶颈，但 4K 是**写明的需求** |
| 多窗口成本 | ⚠️ 每加一扇窗 = 多一整座宇宙（5 层球 + 3 层星体），无按窗降级 |

**一句话**：架构与 Compose 纪律这块比官方建议还保守，问题全集中在「**每帧往另一个进程写了什么**」
和「**真机上能不能看见它写了多少**」这两件事上。

---

## 1. 已经符合官方经验的（不要重复劳动）

先列这一节的目的很实际：这几条**不用再改**，下次审查也不该重新提。

| # | 官方条目 | 我们的做法 | 证据 |
| --- | --- | --- | --- |
| 1 | `EXP compose-recomposition-can-compete-with-frame-driving-work`：每帧写 Compose 状态 = 重组风暴 | HUD 快照 `telemetry` 用 **10 Hz** 节流，`FlightState` 走 `StateFlow` 且只在 10 Hz 采样点读 `.value` | `tablet/PortholeEditorHost.kt:975-979`（`HUD_REFRESH_INTERVAL_NANOS`）、`flight/FlightSession.kt:154-157` |
| 2 | `EXP give-runtime-entities-explicit-lifecycle-ownership`：隐藏 ≠ 释放 | 星体是 **`detach` 摘掉**（`parentWorld.removeChild`），不是隐藏；`dispose()` 逐个 `close()` 共用网格 | `universe/PortholeSpace.kt:744`、`929-940`；`star/adapter/StarLayer.kt:352-356` |
| 3 | `EXP warm-resume-can-expose-stale-pre-recenter-hmd-height`：别拿最先出现的头位高度 | **根本没采头位高度**：`playerEyePositionM()` 直接返回常量 `(0, 1.6, 0)`；平板摆放另有零值 + 低高度双兜底 | `universe/GalacticAim.kt:84,99`；`tablet/TabletPlacement.kt:117-126` |
| 4 | `EXP avoid-synchronous-asset-loading-on-cold-start` | 4K 解码放 `Dispatchers.IO`，GPU 注册留主线程；资源用 `remember(editor)` 只建一次 | `content/UniverseStage.kt:207,213,165` |
| 5 | `EXP budget-persistent-mesh-and-texture-memory`：共享引用不证明只存一份 | 星点/晕圈/深空网格 **跨窗共用一份**，`close()` 显式归还；贴图所有权单点（`closeSkyTexture`） | `universe/PortholeSpace.kt:97-99,1216-1230`；`content/UniverseStage.kt:560-568` |
| 6 | `EXP do-not-infer-performance-from-api-shape` | 每个"看起来便宜"的调用旁边都留了实测依据（如 `replaceWithMeshModel` 11.5 ms/千顶点） | `star/adapter/StarLayer.kt:38-46` |
| 7 | 官方 draw call 建议：相同 mesh 应实例化 | 1638 颗星点**烘成一个 mesh**（1 次 draw call），而不是 1638 个实体 | `universe/StarPointMesh.kt:109-114` |
| 8 | `EXP keep-spatialruntime-scene-graphs-bounded` | 探针实体全部放在 `initial`（只跑一次）或编译期开关后，踩过"面板越攒越多"并已修 | `content/UniverseStage.kt:301-333` |
| 9 | 引擎会降**非焦点窗口**帧率 | 多窗口性能对比要锁焦点 —— 我们的验证记录里还没有这一条，见 §5 |

---

## 2. P1：真机上必然吃亏，且改动局部

### P1-1 星体动画每帧 5 次 ECS 写入，没有降频

**官方依据**
- `EXP only-submit-materially-changed-ecs-values`（severity **high**）：高频 ECS 写入会产生
  **客户端提交 + Binder + 引擎侧同步**工作；应用只能控制"改不改、改多频"，且必须**对非关键状态降频**。
- `EXP avoid-main-thread-binder-ipc`：同步 Binder 可能让主线程 Running/阻塞超帧预算。

**我们的代码**

```startLine:299:308:app/src/main/java/com/spacetraveler/star/adapter/StarLayer.kt
    private fun applyRotations(elapsedSeconds: Float?) {
        val seconds = elapsedSeconds ?: 0f
        val sky = skyRotation ?: Quat.identity()
        val photosphereSpin = spinZ(seconds * PHOTOSPHERE_SPIN_DEG_PER_SECOND)
        val coronaSpin = spinZ(seconds * CORONA_SPIN_DEG_PER_SECOND)
        setRotation(photosphere, sky.times(photosphereSpin))
        setRotation(corona, billboardRotation.times(coronaSpin))
        // 日珥锚在光球表面，跟光球同步转（它不该相对表面滑动）
        setRotation(prominences, billboardRotation.times(photosphereSpin))
    }
```

`pulse()`（`StarLayer.kt:317-340`）再补两次 `setBaseColor`。合计 **5 次跨进程写 / 帧 / 窗**。

**调用链**：`UniverseStage.kt:239` → `advanceFlight` → `PortholeEditorHost.kt:953-955`（`deltaSeconds > 0` 即每帧）
→ `PortholeSpace.kt:767`（`skyRigs.forEach`，**乘窗数**）。

**为什么这是浪费**（我们把数算出来）

| 量 | 值 | 一帧的变化量 |
| --- | --- | --- |
| 光球自转 | 0.25 °/s（`PHOTOSPHERE_SPIN_DEG_PER_SECOND`） | 90 fps 下 **0.0028°** |
| 日冕自转 | −0.06 °/s | 0.0007° |
| 日珥脉动 | 周期 7 s、幅度 ±0.25 | 每帧 ±0.0008 |
| 日冕脉动 | 周期 11 s、幅度 ±0.08 | 每帧 ±0.0002 |

**这些量在 12 Hz 下的相邻帧差仍然远低于人眼阈值**（12 Hz 时光球每步 0.021°，脉动每步 0.006）。

**建议动作**
- 只对 `applyRotations` + `pulse` 加一个 **1/12 s 节流**（用 `elapsedSeconds` 找真实时间，动画速度不变）。
  → 每窗每秒 450 次降到 **60 次**，砍掉 **87%**。
- **不要**把节流套到 `setApparentScale` / `applyLayout`：抵达放大只有 1.4 s，必须逐帧（`PortholeSpace.kt:823-836`）。
- 眼睛位置变化的判定已经在 `StarLayer.kt:235-239` 做了（且 `eye` 现在是常量，等于永远不会触发）——保持。

**验证手段**（官方要求的是"同窗口三个量一起降"，不是"看起来没变"）
- 真机：`SPR_sync_time`、`binder transaction` 计数、`frameDrop`，改前改后各抓一段**等价窗口**（`EXP analyze-performance-by-local-time-windows`）。
- 模拟器：只能验"动画速度不变"（录一段对比自转角度），**不能**验性能收益（KB C31）。

**风险**：如果以后给自转加"跃迁时快速旋转"这类高速效果，12 Hz 会看出跳步 —— 届时按角速度动态决定频率。

---

### P1-2 窗框是不透明实体，却关掉了背面剔除

**官方依据**
- `EXP imported-opaque-usd-materials-may-disable-back-face-culling`（**zh-CN 原文**）：
  > 部分 USD 资产导入后会自动关闭剔除……`NONE` 不会剔除背向观察者的面，
  > 使原本可以提前排除的几何继续进入后续渲染处理。**视觉一致会掩盖这项额外成本。**
  建议：封闭且无需双面的物体用 `CullingMode.BACK`。

**我们的代码**：`window/render/FrameMaterialPalette.kt`

| 行 | 材质 | 混合 | 剔除 | 判断 |
| --- | --- | --- | --- | --- |
| 63 / 70 | **窗框**（PBR 磨砂金属） | **OPAQUE** | **NONE** | ⚠️ **候选问题** |
| 93 | 轮廓细线 | OPAQUE | NONE | 可接受（细线多为单面片） |
| 85 | 虚拟窗面填充 | TRANSPARENT | NONE | 正确（薄片要双面可见） |
| 127 / 140 | 离墙玻璃 | TRANSPARENT | NONE | 正确（同上） |
| 148 | 控制点小球 | OPAQUE | — （默认 BACK） | 正确 |

窗框是 `PortholeSolid.buildBandOutline` 挤出的**闭合环带**，理论上背向面完全不可见 → 按官方建议应当 `BACK`。

**为什么不能直接改**：环带是多边形并集（`PolygonUnion`）算出来的，**可能产生非流形边或缺口**。
一旦有缺口，`BACK` 会露出"看得见里面"的洞 —— 而这种洞在**部分视角**才出现。

**建议动作**
1. 只在**窗框带**上试 `BACK`，`outline` 保持 `NONE`。
2. A/B 判据：绕窗走一圈（含斜视、近距离、窗角），逐角度对比；**不要只站在正面看**。
3. 若出现缺口 → 回滚，并把"我们试过、因为非流形不能剔除"写进本文件，避免下次重试。

**档位**：官方建议 = 官方文档；我们的实际情况 = **未验证**。所以这条是**候选改动**，不是缺陷。

---

### P1-3 全工程 0 处 Trace 埋点，真机上定位不了"谁占了帧"

**官方依据**（`performance-optimization.md`「识别性能问题」原文）
> 你甚至可以使用 Android 提供的 Trace API 添加自己的 Trace 记录，
> 分析 app 中重要过程的运行时长与状态。

以及 `EXP map-frame-producers-and-rendering-handoffs`：**不要**从回调或类名推断渲染归属，
必须先确立 producer / consumer / 线程 / 节奏。

**现状**：`rg "android.os.Trace|beginSection"` → **0 命中**。

我们每帧做得最多的四件事全都挤在一个 `withFrameNanos` 回调里（`UniverseStage.kt:234-240`），
而在 Perfetto 上它们只是**一个没有内部结构的 Slice**：

| 子步骤 | 位置 | 估算性质 |
| --- | --- | --- |
| `advanceSession`（动力学 + 状态机） | `PortholeEditorHost.kt:932` | 纯 CPU，未知占比 |
| `handleWarpExit` / `preloadArrivalBodies` | `:940-944` | 偶发重活（建网格） |
| `updateShake` + `skyRig.apply` | `:948-950` | 写 ECS |
| `updateStarAnimation` | `:955` | 写 ECS |

**建议动作**（成本极低，收益极高）
- 在 `advanceFlight` 的这四处各包一个 `Trace.beginSection("ST/xxx")` / `endSection()`，
  并用一个 `const val ENABLE_TRACE = BuildConfig.DEBUG` 兜住（release 里零成本）。
- 命名沿用官方 Trace 风格（`ST/` 前缀不会与 `Choreographer#`、`SPR_` 撞名）。
- 这样真机上第一个问题「是我们的 `advanceFlight` 慢，还是引擎在等我们」就能**一眼分开**
  （对应 `EXP app-producer-lateness-causes-spatialruntime-backpressure` 的确认条件①）。

---

## 3. P2：需要负责人决定，或需要真机数据

### P2-1 4K 贴图 33 MB vs 官方 2048² ≈ 16 MB，且 C30 池子耗尽是真实故障模式

**官方依据**：`performance-optimization.md`「纹理大小」
> 512×512 约 **1 MB**；2048×2048 约 **16 MB**；建议用 ASTC / ETC2 压缩。
`EXP budget-persistent-mesh-and-texture-memory`：按可见角色定尺寸。

**我们的现状**（KB 侧已有实测支撑）

| 档 | 尺寸 | ARGB_8888 解码 | 含 mipmap |
| --- | --- | --- | --- |
| 4K（**默认**，需求写明） | 4096×2048 | **33 MB** | 约 43 MB（KB C30） |
| 8K（仅真机） | 8192×4096 | 134 MB | — |
| 兜底 | 2048×1024 | 8 MB | — |

而 KB C30 记录的就是**这张贴图**把 `com.pico.spatial.runtime` 的资源池吃到
`Usage 1122 MB / Available 2 MB`，随后 `TextureResource.create` 抛 `NO_MEMORY`。

**冲突点**：`SkyPanoramaQuality.kt:70` 的注释写着「需求写明"4K 为默认"，不要为了好看改成 8K」。
所以**默认档不能我单方面改**。

**建议动作（三选一，需要你定）**

| 方案 | 代价 | 收益 |
| --- | --- | --- |
| A. 默认档不变，加"模拟器自动降 2K"运行时开关 | 多一个环境差异 | 模拟器不再撞池子；真机仍是 4K |
| B. 把 `FALLBACK_MILKYWAY_ASSET_PATH` 真正接上：4K 注册失败 → 改注册 2048 | 代码多一条路径 | 失败仍看到**真实银河**，而不是程序化贴图 |
| C. 什么都不做 | 零成本 | C30 会继续复现 |

**我建议 B**。这里要修正一个我原先以为存在的降级链——**它其实没有接上**：

| 声明 | 位置 | 实际状态 |
| --- | --- | --- |
| `FALLBACK_MILKYWAY_ASSET_PATH`（"贴图注册失败时的兜底路径"） | `universe/SkyPanoramaQuality.kt:90` | **死代码**：全工程无引用（`rg` 只命中它自己的声明与索引） |
| 注册失败时的真实行为 | `content/UniverseStage.kt:545-553` | 回退到 `createStarMapTexture`（**程序化**星空），不是 2K 照片 |

也就是说现在的降级是"**退回程序化**"——不会黑屏，但玩家会突然看不到真实银河，
而且这次降级是**静默的**（只在 logcat 里有一行 `回退到程序化星空`）。
把 2048 接上之后，同一次失败只掉一档画质，观感损失小得多。

### P2-2 `DEBUG_START_IN_FRONT_OF_STAR = true` 还在产品路径上

| 项 | 内容 |
| --- | --- |
| 证据 | `debug/DebugSwitches.kt:170` |
| 效果 | ①强制开局姿态为 `FlightQuat.IDENTITY`（`PortholeEditorHost.kt:827`）→ **真实天空朝向被覆盖**；②额外挂一颗调试恒星（`:849`） |
| 冲突 | [`handoff-2026-11-02.md`](../handover/handoff-2026-11-02.md) §5「不要做」明确列了这条 |
| 其余 22 个开关 | 全部 `false` ✅ |

**需要你确认**：这是留给验收的临时态，还是漏改？
如果是临时态，建议改成"从平板设置页可切"，而不是编译期常量 —— 编译期常量的代价是
**每次验收都要改代码并重新打包**，而这正是它被忘在 `true` 的原因。

### P2-3 每多一扇舷窗 = 多一整座宇宙，没有按窗降级

**官方依据**
- `EXP reduce-spatialruntime-draw-call-submission-overhead`：独立渲染的实体需要独立的 CPU 提交
- `EXP diagnose-spatialruntime-scene-complexity-gpu-pressure`：几何峰值要与坏帧在**同一窗口**对齐
- 官方预算：DrawCall **Shared ≤ 80 / Full ≤ 90**、三角面 **350k（整场景）**

**我们的结构**：每扇窗一套**完整**天球（`universe/SkyLayerRadii.kt` 的五层比例就是证据）

| 每窗图层 | 实体数 |
| --- | --- |
| 背景银河带球 | 1 |
| 星点（1638 颗，1 mesh） | 1 |
| 星点晕圈（1638 颗，1 mesh） | 1 |
| 深空天体 | 1 |
| 系统天体 impostor | 1 |
| 星尘 | 1 |
| 星体：光球 + 日冕 + 日珥 | 3 |
| **合计** | **最多 9** |

**估算对账**（**未实测**，方法写出来便于真机核）

| 项 | 每窗估算 | 1 窗 | 3 窗 | 6 窗 |
| --- | --- | --- | --- | --- |
| 三角面（星点 3.3k + 晕圈 3.3k + 深空 ~4k + 背景球 + 光球 20k） | ≈ 34k | 34k | ≈ 102k | ≈ 204k |
| DrawCall（宇宙层 9 + 窗框/窗面/轮廓 ~4） | ≈ 13 | 13 | ≈ 39 | ≈ 78 |
| 半透明覆盖层（星点/晕圈/深空/星尘/日冕/日珥） | 6 层 | 6 | 18 | 36 |

**读数**：三角面到 6 窗才接近 350k 的一半；**DrawCall 到 6 窗就贴着 80 的线**。
而官方还要求「多窗口是基本要求」（赛事侧）。所以真正紧的是 **draw call 与半透明层数**，不是面数。

**建议动作**
- 先量再改：真机 `3D Mesh Draw Call Count` + `Spawned Draw Calls`，1/2/3/6 窗各测一次。
- 如果确实紧张，**按窗做 LOD**（这是官方 `Number of models` 里"分区加载"的直接应用）：
  - **焦点窗**：全 9 层；
  - **非焦点窗**：去掉深空层与系统天体层（远看分不出），只留背景球 + 星点 + 星体。
  - 系统本来就会**降非焦点窗口帧率**，我们主动减层与它同向，不冲突。
- 星点 + 晕圈**同半径、同球面**（`SkyLayerRadii.haloRadiusM === starPointRadiusM`），
  能不能合成一张贴图？—— 会牺牲"晕圈单独呼吸"，属于**表现取舍**，需要你定，我不擅自合并。

---

## 4. P3：低优先 / 观察项

### P3-1 两处死代码，且都指向"降级/隐藏"这两条易误用的语义

| 位置 | 内容 | 为什么算问题 |
| --- | --- | --- |
| `star/adapter/StarLayer.kt:342-350` | `StarLayerEntities.setVisible()` | 语义（"隐藏"）与现行做法（`detach` **摘掉**）冲突。留着它，下一个人做"离开行星系时隐藏恒星"就会顺手用它，于是得到一个**隐藏但仍参与场景遍历**的实体 —— 正是 `EXP keep-spatialruntime-scene-graphs-bounded` 说的"隐藏的实体不是免费的" |
| `universe/SkyPanoramaQuality.kt:90` | `FALLBACK_MILKYWAY_ASSET_PATH` | 注释承诺"注册失败时的兜底路径"，实际**无引用**。见 P2-1 |

**建议**：删掉 `setVisible`，在 `detach()` 注释里写明"星体一律摘除，不用可见性"；
`FALLBACK_*` 按 P2-1 方案 B 接上，或一并删除。

### P3-2 天体层用"隐藏"而不是"摘除"

`PortholeSpace.kt:849`（`clearSkyBodies`）把 impostor 实体 `setEntityVisible(false)`，实体留在场景里。
**为什么这次可以接受**：每窗只有 1 个实体，且网格要复用（重建 0.5 s 更贵）。
但按官方口径它不是零成本 —— 记在这里，等真机 `SPR_traverse_time` 有数再说，现在不该动。

### P3-3 帧时间截断：不是 bug，但要写清"它有两个后果"

`FlightDynamics.MAX_STEP_SECONDS = 0.1`。`EXP validate-frame-time-parameter-semantics` 要求
"确认来源时钟、单位、单调性、首次值" —— 我们这条**做得比官方要求还好**（有注释、有实测）。

但它同时产生两个后果，而文档只写了第一个：

| 后果 | 是否已记录 |
| --- | --- |
| 防止切后台回来的大 dt 把积分冲出界 | ✅ `flight/FlightSession.kt:359` |
| **模拟时间会慢于墙钟**（低帧率时被截断） | ✅ KB C31 / `docs/design/throttle-tiers-and-warp.md:712` |

**结论：不用改代码**。只是提醒：任何"等 N 秒"的验收必须按模拟秒算，不能按墙钟（C31 已吃过一次）。

---

## 5. 判定「官方条目与我们无关」的（附理由，免得下次重新讨论）

| 官方条目 | 为什么无关 |
| --- | --- |
| `EXP avoid-leaving-objects-partially-outside-volumetric-windowcontainer-bounds` | 舷窗是 **Stage 里的实体**，Stage **无边界**；我们不走 Volumetric WindowContainer（`docs/architecture/ADR-0004`） |
| `EXP choose-alpha-clipping-or-transparent-blending` | 星点/日冕/日珥是**连续亮度**加法混合，属于"真半透明"，用 Transparent 正确；且已按"法线正对眼睛"解决穿帮，不是靠 render order |
| `EXP physics-collision-configuration-and-performance-checklist` | 当前无物理。**着陆阶段引入碰撞时必读** |
| `EXP frequent-short-sound-effects-...` | 当前无空间音频 |
| `EXP prefer-findskeletonrootentity-...` | 当前无骨骼动画 |
| 官方「immersion = 0 时虚拟实体不渲染」 | ADR-0004 已取消沉浸度参数化，直接 Full |
| 官方「3D 超出 WindowContainer 会被裁切」 | 同上，我们在 Stage |
| `EXP diagnose-spatialruntime-shader-and-pipeline-compilation-stalls` | 我**们没有**新增材质变体（星体三层材质在建层时一次建好）；但**抵达放大**若将来换贴图/换材质就会踩到 —— 记一笔 |

---

## 6. 建议执行顺序

按"改动局部性 ÷ 收益"排：

| 序 | 动作 | 需要什么 | 预期收益 |
| --- | --- | --- | --- |
| 1 | **加 Trace 埋点**（P1-3） | 无（纯代码，`BuildConfig.DEBUG` 兜住） | 让后面所有优化都有据可依 |
| 2 | **星体动画降频到 12 Hz**（P1-1） | 无（纯代码 + 单测） | 每窗 ECS 写 −87% |
| 3 | **确认 `DEBUG_START_IN_FRONT_OF_STAR`**（P2-2） | 你的一句话 | 消除"天空朝向被覆盖" |
| 4 | **4K 失败降级到 2048**（P2-1 方案 B） | 你的批准 | C30 不再导致黑屏/崩溃 |
| 5 | **窗框试 `BACK` 剔除**（P1-2） | 模拟器能看画面（9 种调试模式里的「模型包围盒」可辅助） | 减少背面几何（未测） |
| 6 | **量 1/2/3/6 窗的 draw call**（P2-3） | **真机** | 决定要不要做按窗 LOD |
| 7 | 删两处死代码（P3-1） | 无 | 防止"降级/隐藏"被误用 |

**第 1 项必须排第一**：官方整套经验的前提是"先找到最早变慢的那一段"（`EXP triage-global-bottlenecks-before-category-diagnosis`）。
没有 Trace 的话，第 2 项的收益在真机上**无法证明**，我们只能靠"应该会快"来下结论 —— 那正是
`EXP do-not-infer-performance-from-api-shape` 明确禁止的。

---

## 7. 这次没做的

| 项 | 为什么 |
| --- | --- |
| 任何真机测量 | 没有 Space Pro |
| 模拟器帧率对比 | KB C31：模拟器帧率不能当真机数字；且省电模式会让静止画面掉到 1 Hz |
| 改代码 | 本次是审查；P2-1 / P2-2 / P2-3 需要你拍板，P1 也建议等 Trace 就位后一起做 |
| PICO Spatial Profiler / Perfetto 抓取 | 需要真机 + `adb shell setprop debug.sprt.fps.log 1`（KB 新域 03 §3.4） |

---

## 附：本文引用的知识库条目

| 编号 | 位置 |
| --- | --- |
| 架构与容器 | [`pico-spatial-runtime/01-architecture.md`](../knowledge-base/pico-spatial-runtime/01-architecture.md) |
| 模拟器 9 种调试模式 / 与真机差异 | [`pico-spatial-runtime/02-emulator.md`](../knowledge-base/pico-spatial-runtime/02-emulator.md) |
| 预算与 Trace 名称 | [`pico-spatial-runtime/03-performance-budget.md`](../knowledge-base/pico-spatial-runtime/03-performance-budget.md) |
| 32 条经验 | [`pico-spatial-runtime/04-official-experience.md`](../knowledge-base/pico-spatial-runtime/04-official-experience.md) |
| C30（资源池）/ C31（1 Hz） | [`pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) |
