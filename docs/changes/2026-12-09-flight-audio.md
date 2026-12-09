# 修改报告：飞行音频接入（全局音效 8 条 + 中央天体空间音频）

- 日期：2026-12-09
- 触发：开发人员口述需求第 1–9 条（含一段"把恒星停靠背景音乐算法集成进主项目"的交接提示词）
- 影响面：需求（新增）· 设计（新增 [`../design/flight-audio.md`](../design/flight-audio.md)）·
  代码（新包 `sound/`、`audio/`；`tablet/PortholeEditorHost` 5 处接线）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新需求 | 全项目**没有任何运行时音频**（`assets/media` 是视频样例、`musicbox` 是玩家唱片，与飞行无关） | 8 条飞行全局音效 + 1 条空间音频 BGM | 开发人员 2026-12-09 第 1–9 条 |
| 2 | 素材 | `docs/music/*.mp3` 只作素材仓 | 8 条裁进 `app/src/main/res/raw/sfx_*`（"前 N 秒"物理裁剪） | 同上 + 补充句"凡涉及播放前 xx 秒的，都需对音频文件做裁剪" |
| 3 | 新包 `sound/` | — | `SoundCue` / `SoundDirector` / `SystemMusicSeed` + `adapter/CuePlayer` / `adapter/StarMusicRig` | 需求第 1–9 条 |
| 4 | 新包 `audio/` | 算法在只读参考仓库 `E:\pico\labs\pre_dev_navigator_voice` | 8 个生成器文件 + `DockedMusicRender` 搬入主项目 | 交接提示词「把算法搬进来并接上播放」 |
| 5 | 组合根 | `PortholeEditorHost` 无音频 | 一个 `FlightSoundHost` 句柄，5 处接线（构造 / bindContent / 预生成 / 每帧推进 / 关闭） | 需求 + `modular-decoupling.mdc` |
| 6 | 设计文档 | 无 | 新增 [`../design/flight-audio.md`](../design/flight-audio.md) | `design-change-report.mdc` |

## 2. 每条变更的展开

### 2.1 全局音效 8 条

- **原来的设计**：无。
- **新的设计**：见设计文档 §2 / §3。要点：
  - 第 1 条拆两段：`TAKEOFF_LOOP`（循环，覆盖整段起飞；素材口径后被改为源 1.0–3.0 s，见 [§6.8](#68-素材口径修正同日第三轮起飞循环剪掉前-1-s)）+ `TAKEOFF_END`（飞起来后响一次）；
  - 第 4 条口径按开发人员在澄清里选定的选项：**"亚光速 → 行星系超巡"升档时起播**，
    不是跃迁充能倒计时；
  - 第 3 条"从 0 启动"要求相位为 `IDLE`（不含起飞 / 降落），并加 2 s 冷却避免降档清零后误响；
  - 第 6 条与第 8 条同帧冲突时，**到站急停独占**，降档不播（听感上否则是糊掉的一次噪音）。
- **为什么**：需求原文；`SoundDirector` 的边沿判定是"变化即触发"，避免帧率变化 / 暂停恢复重复出声。
- **影响**：新增两条播放通道与一套状态机；不改任何既有飞行判定（音频只读状态，
  写不回去 —— 符合"单一所有者"）。
- **没覆盖的**：音量设置项、静音开关、音频焦点（`AudioFocusRequest`）都没有做；
  系统级"来电 / 通知"打断播放的行为未处理。

### 2.2 素材入库与裁剪

- **原来的**：素材仅存在于 `docs/music/`。
- **新的**：见设计文档 §2 表格。`起飞前半段循环.mp3` 与 `降落.mp3` 源文件同为 192,768 字节、
  `巡航.mp3` 与 `起飞结束.mp3` 同为 143,778 字节 —— 是开发人员的素材事实，按需求各自使用。
- **为什么**：运行时 `seek` / 定时停播会漏尾部残响，且多一个可能写错的计时器。
- **影响**：`res/raw` 新增 8 个资源（合计约 1.0 MB；改前口径见 §6.8）。
- **没覆盖的**：没有做 ogg 响度归一，各条音效的电平关系是素材原样；真机试听后若不一致，
  在 `CuePlayer` 里按 cue 给音量（**不要**重新裁素材）。

### 2.3 中央天体背景音乐（空间音频）

- **原来的**：无。
- **新的**：算法 8 文件搬入 `audio/synth/`（包名替换、零桌面依赖）；`DockedMusicRender`
  固定 30 s 无缝循环 + 16 bit 小端交织；`SystemMusicSeed` 用 FNV-1a + 域盐把行星系 id 换成 64 位 seed；
  `StarMusicRig` 在**独立 `MIN_PRIORITY` 线程**预渲，结果经平台 `prepareAudioStream` 拉模式播放，
  音源实体摆在中央天体方向 2 m 处（`FIXED` 衰减，`volume = 0.55`）。
- **为什么**：
  - 30 s 而不是 72 s：36 s 渲染期 `StereoMix` 约 55 MB，72 s 是 110 MB+，Android 普通堆扛不住；
  - 固定 2 m：中央天体真实距离是 AU 级，摆真实位置会被平台衰减到听不见；
  - 预生成放在 `preloadArrivalBodies`：那里落点已定、抵达未到，是唯一"提前"的窗口。
- **影响**：新线程、5.76 MB 常驻 PCM、每帧一次方向摆位。
- **没覆盖的**：
  - 沿用源仓库的 `soundLab` 烘焙流程**没有**搬进主项目（我们选运行时生成，故不需要 Gradle 任务）；
  - 未做"多个已访问星系缓存多首"：换系即重渲，回访旧系会再花约 3 s；
  - 交付物第 4 项"真机内存峰值与首次出声耗时"未测（属真机班次）。

### 2.4 组合根接线

- **原来的**：`PortholeEditorHost` 无音频字段。
- **新的**：见设计文档 §5。关键顺序：`advance` **必须在 `handleWarpExit` 之后**，
  否则抵达帧读到的是旧档位 / 旧星系 id，到站音与 BGM 都晚一帧。
- **为什么**：`HostBudgetRules` 限制 import 与可变字段；把整体封进 `tablet/FlightSoundHost`
  后新增 **0** 个 import、**0** 个可变字段（`flightSound` 是 `val`）。
- **影响**：删除音频 = 删 `sound/` + `audio/` + `FlightSoundHost.kt` + 组合根 5 行。
- **没覆盖的**：地表 Stage（`SurfaceStage`）没有接音频 —— 起飞 / 降落音效当前只在舱内宿主里响。
  这是**已知缺口**：玩家在地表场景完成起降时听不到第 1 / 第 2 条音效。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`../design/flight-audio.md`](../design/flight-audio.md) | 新增：两条通道、素材表、判定表、BGM seed 与预生成、接线、预算、验证档位、局限 |
| [`../design/README.md`](../design/README.md) | 新增一段指向 `flight-audio.md` |
| [`README.md`](README.md) | 本报告一行索引 |
| `docs/index/files.md` / `modules.md` | 新文件探针、新一级包 `audio` / `sound`、第 2 节新增"飞行音频"链路 |
| [`../index/modules.md`](../index/modules.md) | 同上 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SoundDirectorTest` | 起飞两段 / 起降互斥 / 升档 / 降档 / 到站独占 / 启动冷却 / 速度回差 全绿 | JVM 已验证 |
| `SystemMusicSeedTest` | FNV-1a 金值、同输入同输出、不同星系不同种子 | JVM 已验证 |
| `DockedMusicRenderTest` | 长度 / 字节序 / 静音 / 量化边界 | JVM 已验证 |
| `DockedMusicDeterminismTest` | 与源仓库 `dock-48231-30s-loop.wav` 载荷逐字节一致（SHA-256 `904992AF…6223`） | JVM 已验证 |
| `:app:compileDebugKotlin` + `:app:testDebugUnitTest` | 编译通过、全量单测 0 失败 | JVM 已验证 |
| 模拟器实际出声 | 未做 | 未验证 |
| 模拟器空间音频方位 | 未做 | 未验证 |
| 真机听感（电平比例、方位、渐入渐出、内存峰值、首次出声耗时） | 未做 | 未验证 |

> 判定"接没接上"看日志：`SOUND: play cue=…`、`SOUND: stop cue=takeoffLoop`、
> `STAR-MUSIC: 预生成请求` / `渲染完成` / `起播`。模拟器的扬声器行为不具备判据力。

## 5. 未决问题

1. ~~**地表 Stage 无音频**（§2.4）：要不要把 `FlightSoundHost` 也接进 `content/SurfaceStage`？~~
   **已定（同日追加，见 §6）**：不接 `FlightSoundHost`；地表单独一条"飞船位置空间音频"通道，
   归 `ShipCueRoute` 裁决；单机阶段不触发（联机兜底）。
2. **音量是否有设置页**：现在只有一个 `MASTER_VOLUME = 0.55` 常量。真机听感定下来再决定
   （按原则 3，不做没有需求的 UI）。
3. **音频焦点**：其它应用正在播放音乐时，我们的音效是否要申请瞬时焦点？本轮不做，
   可能与播放器的媒体音量互相干扰。
4. **`music` 调试指令扩展**：是否要加 `audio status` / `audio play <cue>` 便于模拟器取证？
   本轮没加（会动 `DebugCommand` 密封接口与解析器、测试），录音效触发路径由真实飞行事件覆盖。
   同日追加只加了 `sound ship [音效键]`（只服务地表那条兜底通道，见 §6）——
   舱内全局音效仍由真实飞行事件覆盖，**没有**加 `audio play`。

---

## 6. 追加变更（同日，开发人员第二轮口径）：地表起降声的归属

### 6.1 用户原话

> 地表 Stage 的起降音效和舱内起降音效，对于同一个玩家来说，只会有一处播放。
> 玩家处于房间内时，使用全局音效，玩家位于天体世界时，音效从飞船位置空间音频播放
> （这是预留给局域网联机使用的兜底功能，当前阶段实际用不上）。

### 6.2 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求澄清 | 地表 Stage 没有起降声（§5 未决项 1） | 地表起降声**从飞船位置**发空间音频；舱内仍走全局音效 | 用户 2026-12-09 第二轮 |
| 2 | 归属裁决 | 散落在两个 Stage 各自判断（无） | 新增纯领域 `sound/ShipCueRoute`：`(音效, Stage)` 恒单值出口 | 同上（"只会有一处播放"要能被断言） |
| 3 | 素材表 | `CuePlayer` 内部一张私有 `mapOf` | 抽出 `sound/adapter/CueResources`，全局 / 地表两条通道共用 | 两份表必然漂移 |
| 4 | 地表通道 | 无 | `sound/adapter/ShipSpatialCues`：`AudioResource` + `entity.playAudio` + `ObjectAudioComponent`，声源每帧摆到船体中心 | 同上 |
| 5 | rig 读数 | 飞船位置只在内部给影子用 | `SurfaceWorldRig.shipCenterStageM()` 公开同一组量 | 声源与影子必须同源 |
| 6 | 调试通道 | 无 | `sound ship [音效键]`（地表）；舱内明确拒绝 | 兜底通道无产品触发点，必须能取证 |
| 7 | 设计文档 | §4 只有中央天体 BGM | 新增 §4.5（归属表 / 三层不双响保证 / 实现 / 未验证项） | `design-change-report.mdc` |

### 6.3 为什么不是"把 `FlightSoundHost` 也接进地表"

那样会**同时**存在两条全局音效通道（`SoundPool` 不分 Stage），且地表的播放还要再判一次
"这条是不是该响"，等于把归属规则复制两份。现在的形态：

- 舱内：`SoundDirector` 判 → `CuePlayer`（全局）；
- 地表：`ShipCueRoute` 判 → `ShipSpatialCues`（飞船位置）；
- 两个 Stage 由 `closeStage()` + `openStage()` 串起来，宿主连同播放器一起销毁 —— 结构上不共存。

### 6.4 影响面

| 文件 | 改动 |
| --- | --- |
| `sound/ShipCueRoute.kt` | 新增（裁决 + `SHIP_LOCAL_CUES`） |
| `sound/adapter/CueResources.kt` | 新增（素材表，唯一来源） |
| `sound/adapter/ShipSpatialCues.kt` | 新增（地表飞船空间音效） |
| `sound/adapter/CuePlayer.kt` | 改用 `CueResources`，删掉私有表 |
| `content/SurfaceWorldRig.kt` | 存 `lastShipGroundY` + 公开 `shipCenterStageM()` |
| `content/SurfaceStage.kt` | 建 / 绑 / 每帧摆位 / 释放；`sound ship` 回执 |
| `debug/command/DebugCommand.kt` · `DebugCommandParser.kt` | `SoundShip` + `sound` 动词 + `describe()` |
| `tablet/PortholeEditorHost.kt` | 舱内对 `SoundShip` 明确拒绝（1 个分支，无新字段） |
| `tablet/FlightSoundHost.kt` | 舱内播放入口查 `ShipCueRoute`（只播 `GLOBAL`），裁决表成为唯一口径 |

### 6.5 验证（追加）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `ShipCueRouteTest`（6 例） | 舱内全全局 / 地表仅三条空间音频 / 其余 `SILENT` / 每条恰好一个出口 | JVM 已验证 |
| `DebugCommandParserTest`（+1 例） | `sound ship` 解析、大小写不敏感、非法键与多余参数被拒 | JVM 已验证 |
| `:app:compileDebugKotlin` + 定向单测 | 通过 | JVM 已验证 |
| `sound ship` 在模拟器（debug 包） | 舱内明确拒绝；地表 `sound ship` 读到音源位置 `(0.00, 4.06, -6.25)`（= 船体中心，船在 −Z 6.25 m）；`takeoffLoop`（wav）/ `takeoffEnd`（ogg）/ `landing`（ogg）三条都载入成功并 `PlayAudio isValid 1`；`cruise` 被拒（SILENT） | 模拟器已验证（通道，读回执 + 平台日志） |
| 2026-12-09 补充全量验证（同轮） | 见 `docs/design/flight-audio.md` §7 新增六行：地表三条循环/时长（6.22 s / 4.68 s，与素材一致）、五条静音逐条被拒、音源跟飞船（`avatar travel 8` 后 `最近=10.64 m 仰角=+17°`）、回舱释放（场景音频类"未出现"）、全局音效产品路径（landing / takeoff / shipStart / warpUpshift / downshift / warpArrival）、BGM 全链路（渲染 80.9 s → 起播 → `已喂` 12.2 s 内长 12.2 s） | 模拟器已验证 |
| `sound ship landing` 在模拟器上真出声 / 有方位 | 未做（模拟器听不出方位，音量比例也未测） | 未验证 |

### 6.6 没覆盖的

- **单机没有产品触发点**：这是需求给定的边界（联机兜底）。将来联机事件源只需调
  `ShipSpatialCues.play(cue)`，不动裁决表。
- **没做"多船"**：声源实体只有一个；真要联机时按船 id 建多个实体，`ShipSpatialCues` 的
  `play` 需要加一个"哪条船"参数（届时是本轮结构的第一次扩展点）。
- **地表其它飞行音效仍不播**：升档 / 降档 / 到站急停描述的是"我正在开的那条船"，
  地表 Stage 没有飞行操作，目前也没有"别人的船在旁边施工"的玩法。

### 6.7 验证中修掉的三处缺陷

模拟器实测暴露的问题，都在同轮修掉并复测：

| # | 现象 | 根因 | 修法 | 复测 |
| --- | --- | --- | --- | --- |
| 1 | 地表起降音效播完后，`sound ship` 永远显示"正在播" | 平台在非循环音效自然播完时不给回调，本类只记 `playingCue` 标记 | 每帧 `reapFinishedPlayback()` 用平台真值 `isCompleted()` 回收；状态行也改读 `isCompleted` / `isPlaying` | `landing` 6.22 s、`takeoffEnd` 4.68 s 后回落 `未播 播放器=无` |
| 2 | 换到第二个行星系后 BGM 永远不响 | 渲染线程取不到任务就退出；`ensureRenderThread` 只判 `!= null`，死线程挡住重启 | 判据改 `isAlive`；`renderingSystemId` 单独记"手上正在渲哪一系"，状态行不再误报"未请求" | `debug-star-ahead-0` → `BH-Test` 两次渲染 + 两次起播，第二次线程 tid 不同 |
| 3 | 调试直达（`bh` / `arrival`）抵达后没有音乐、也没有任何日志 | `tryStart` 在缓冲未就绪时静默返回，补请求只写在"同系等待"分支，换系分支提前 `return` 绕过了它 | 抽 `requestRenderIfNeeded`，换系与同系两处都调；30 s 节流防日志刷屏 | 启动即补请求 + 渲染 80.9 s + 起播；换系再补请求 + 渲染 59.1 s + 起播 |

附带加的取证入口：`sound star [系统id]` 读 `已渲好 / 渲染中 / 渲染请求 / 线程 / 已喂秒数`，
并可按 id 补请求；`已喂` 随墙钟增长就是"平台真的在拉 PCM"的判据。

### 6.8 素材口径修正（同日第三轮）：起飞循环剪掉前 1 s

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 素材裁剪 | `sfx_takeoff_loop.wav` = 源 0–3.0 s（3.00 s / 576,078 B） | 源 **1.0–3.0 s**（2.00 s / 384,078 B） | 开发人员 2026-12-09：「起飞音乐的第一段循环需要剪掉前 1 秒，当前循环前 1 秒的起始音效导致音效不连贯」 |
| 2 | 文档 | 预算表写"8 条素材共约 0.7 MB" | 8 条合计 41.00 s ⇒ 解码 PCM 约 7.5 MB（文件 1.0 MB） | 2026-12-09 实测重算：0.7 MB 是把文件字节当成了内存占用 |

**为什么剪掉 1 s 就顺了**：源素材 0–0.5 s 是淡入起音（0.0 s 处 20 ms 窗口 RMS≈5，
0.5 s 才≈4022）。旧段从 0 s 起，循环回绕点落在"静音→起音"上，每转一圈都像发动机
重新启动一次；新段回绕在稳定段（1.0 s RMS≈3958，2.9 s≈4287）。

**没覆盖的**：没有做波形级交叉淡化 —— 开发人员没提接缝咔哒，且现有接缝（3.0 s → 1.0 s）
两处包络同量级；真要消除瞬时跳变需要另做等长交叉淡入淡出，属于素材加工，不在本轮。
播放侧逻辑零改动（仍是 `loop = -1`），所以不需要改 `SoundDirector` / `CuePlayer` 的判定。

### 6.9 素材口径修正（同日第四轮）：从 0 启动改为前 4 s

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 素材裁剪 | `sfx_ship_start.ogg` = 源前 5.0 s（5.00 s / 71,524 B） | 源**前 4.0 s**（4.00 s / 60,127 B，Vorbis q5 / 48 kHz 立体声） | 开发人员 2026-12-09：「飞船速度从 0 到非 0 需要播放此音频前 4 秒」 |

**触发条件不变**：仍是 `SoundDirector` 第 3 条 —— 前进速度跨过 `0.05 → 0.5 km/s` 回差带、
相位为 `IDLE`、档位非跃迁，且距上次启动 ≥ 2.0 s、距上次换档 ≥ 2.0 s。
本轮**只动素材长度**，判定与播放通道零改动。

**为什么切在 4 s 是干净的**：源素材自带衰减收尾（实测 20 ms 窗口 RMS：0.5 s≈19,413、
2.0 s≈4,904、3.5 s≈1,096、3.9 s≈650），4 s 处已接近静音，截断不会产生可听的断音。

**没覆盖的**：真机听感（4 s 是否够覆盖"起速"这一下）未验证；若听感偏短，
优先按新时长重裁源素材，**不要**改成运行时定时停播（会漏尾部残响）。
