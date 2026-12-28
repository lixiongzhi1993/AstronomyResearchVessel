# 飞行音频：全局音效 + 中央天体空间音频

- 日期：2026-12-09
- 需求来源：开发人员口述第 1–9 条（见 [`../changes/2026-12-09-flight-audio.md`](../changes/2026-12-09-flight-audio.md)）
- 现行代码：`sound/`（领域 + `adapter/`）· `audio/synth/`（合成内核）· `tablet/FlightSoundHost.kt`（组合根句柄）
- 口径来源：名词统一按 [`../glossary.md`](../glossary.md)；优先级按 [`first-principles.mdc`](../../.cursor/rules/first-principles.mdc)

---

## 1. 两条通道，不许混

[地球示例唱片](celestial-music-box.md#56-随包的地球示例唱片)沿用天体唱片机的播放和仲裁机制。它不占用下表两条飞行音频通道，默认收藏也不会触发中央天体背景音乐的压低。

| 通道 | 需求原文 | 实现 | 特征 |
| --- | --- | --- | --- |
| **全局音效** | "设备双扬声器共同播放，无远近空间感" | `sound/adapter/CuePlayer`（`SoundPool`） | 不进空间音频总线、不做 HRTF、不做衰减；音量左右都是 `1.0` |
| **空间音频** | 地球开场曲、中央天体抵达音乐和地表起降声随声源定位 | `EarthOpeningMusic`、`StarMusicRig` 与地表飞船声源 | 平台负责方向，天体背景音乐另按飞行距离控制音量 |

**为什么不能把 BGM 塞进 `SoundPool`**：`SoundPool` 没有空间化入口，硬塞就退化成"全局音效"，
与需求"从中央天体位置发出来"矛盾；**为什么不能把音效塞进空间流**：起降 / 换档音必须与动作
同帧起，而空间流是拉模式 + 平台缓冲，延迟不可控（几十到几百毫秒），听感上"声音慢半拍"。

**空间音频的三类声源**

| 声源 | 谁用 | 声源位置 | 见 |
| --- | --- | --- | --- |
| 地球 | 首次进舱 | 当前地心在舷窗天球中的投影位置 | §4.3 |
| 行星系中央天体 | 房间驾驶舱 | 中央天体方向 × 2.0 m | §4 |
| 飞船本体 | **天体地表**（起降声，联机兜底） | 船体中心（真实米） | §4.5 |

---

## 2. 素材表（需求第 1–6、8 条）

裁剪口径：**凡"播放前 XX 秒"的，一律在入库时用 ffmpeg 物理裁掉尾部**，
不在运行时 `seek` 或用定时器停播 —— 后者会漏出尾部残响，且多一个可能写错的计时器。

| # | 需求 | 源文件（`docs/music/`） | 入库资源（`app/src/main/res/raw/`） | 时长 | 裁剪 | 循环 |
| --- | --- | --- | --- | --- | --- | --- |
| 1a | 起飞前半段 | `起飞前半段循环.mp3` | `sfx_takeoff_loop.wav`（PCM 16 bit，循环素材不压有损） | 2.00 s | 源 1.0–3.0 s（**剪掉前 1 s 起音**，见下） | ✅ `loop = -1` |
| 1b | 起飞完成 | `起飞结束.mp3` | `sfx_takeoff_end.ogg` | 4.49 s | 整段（需求未限期） | — |
| 2 | 天体降落 | `降落.mp3` | `sfx_landing.ogg` | 6.02 s | 整段（"播放到结束"） | — |
| 3 | 从 0 启动 | `飞船启动.mp3` | `sfx_ship_start.ogg` | 4.00 s | 前 4 s | — |
| 4 | 加速到巡航 | `巡航.mp3` | `sfx_cruise.ogg` | 4.49 s | 整段 | — |
| 5 | 跃迁升档 | `跃迁升挡.mp3` | `sfx_warp_upshift.ogg` | 5.00 s | 前 5 s | — |
| 6 | 速度降档 | `降档.mp3` | `sfx_downshift.ogg` | 6.00 s | 前 6 s | — |
| 8 | 跃迁抵达急停 | `跃迁抵达.mp3` | `sfx_warp_arrival.ogg` | 8.00 s | 前 8 s | — |
| 9 | 中央天体 BGM | — （算法生成） | 无素材，运行期渲 PCM | 30.00 s | — | ♾ 无缝 |

**素材来源**：全部由开发人员提供（`docs/music/`），无第三方许可，无需署名。
`起飞前半段循环.mp3` 与 `降落.mp3` 源文件字节数相同是开发人员的素材选择，不是拷贝错误。
`巡航.mp3` 与 `起飞结束.mp3` 源文件也同为 143,778 字节（同一段素材的两次导出），
所以第 1b / 第 4 条听感相同 —— 这是素材事实，不改。

### 2.1 为什么 1a 要剪掉前 1 s（开发人员 2026-12-09 指出）

源素材 0–0.5 s 是淡入起音：实测 0.0 s 处 20 ms 窗口 RMS≈5（近乎静音），
0.5 s 才到≈4022。原实现取 0–3 s，**循环回绕点正落在"静音→起音"上**，
于是每转一圈都像发动机被重新启动一次，听感不连贯。

改为取 **1.0–3.0 s**：回绕点落在稳定段（1.0 s RMS≈3958，2.9 s≈4287，同量级），
起音只在第一次进入循环时出现一次。素材是物理重裁的，播放侧不改（仍是 `loop = -1`）。

裁剪命令（采样点级，避免 mp3 输入端 seek 的帧边界误差）：

```powershell
ffmpeg -y -i "docs/music/起飞前半段循环.mp3" -af "atrim=start=1:end=3,asetpts=N/SR/TB" `
       -ac 2 -ar 48000 -c:a pcm_s16le app/src/main/res/raw/sfx_takeoff_loop.wav
```

### 2.2 抖动对齐用的"峰值时刻"怎么量（2026-12-10 实测）

抖动要"与音频同窗口"时需要一个时刻做锚点：`CB` 的 1.70 s 就是**第二段起飞音频起点到其
能量峰值**的间隔。量法：ffmpeg 解成 48 kHz 单声道 f32，滑动 RMS 取最大。

```powershell
ffmpeg -v quiet -i app/src/main/res/raw/sfx_takeoff_end.ogg -f f32le -ac 1 -ar 48000 -
```

| 素材 | 时长 | 瞬时峰值 | RMS 0.02 s | 0.05 s | 0.10 s | 0.20 s | 0.50 s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `sfx_takeoff_end.ogg` | 4.493 s | 1.811 s | 1.696 s | 1.686 s | 1.696 s | 1.628 s | 1.468 s |
| `sfx_landing.ogg` | 6.024 s | 0.247 s | 4.199 s | 4.194 s | 4.197 s | 1.360 s | 1.249 s |
| `sfx_ship_start.ogg` | 4.000 s | 0.097 s | 0.146 s | 0.265 s | 0.216 s | 0.146 s | 0.080 s |
| `sfx_warp_arrival.ogg` | 8.000 s | 0.060 s | 0.058 s | 0.057 s | 0.054 s | 0.057 s | 1.606 s |

**读法**：峰值时刻是**窗口的函数**，不是素材常数。`CB` 取 1.70 s（0.02 / 0.10 s 窗都是
1.696 s，两条细窗互证）；换成 0.5 s 窗会读到 1.468 s。改窗口就得重新对锚点，不要拿
"大概是 1.7"当依据。

同时说明两件没有接线的事：

- `landing` 的能量峰值在 4.2 s（不是开头），而 `AA` 抖动是慢起 0.35 s 的持续型 ——
  贴合的是**整段时长**（6.024 s），不追峰值，这是需求"持续时间为音频播放时间"的口径；
- `warp_arrival` 的能量在开头 0.06 s 就峰值化，5.0–8.0 s 是衰减尾段。`BC` 只占这 3.0 s
  尾巴，**不与峰值对齐**（需求要的是"与音频同时收尾"），不要误判成"贴错点"。

---

## 3. 判定表（`sound/SoundDirector`）

全部判据都是**边沿触发**（上一帧 vs 这一帧），不是"状态持续就播"：
帧率变化、暂停恢复、重复进入同一状态都不重复出声。

| # | 音效 | 触发条件 | 抑制 / 冷却 |
| --- | --- | --- | --- |
| 1a | `TAKEOFF_LOOP`（循环） | `DOCKED → TAKEOFF` | 起飞被打断（`TAKEOFF → DOCKED`）也要先 `Stop` |
| 1b | `TAKEOFF_END` | `TAKEOFF → 非 DOCKED`（真的飞起来） | 回 `DOCKED` 不响（那不是"起飞完成"） |
| 2 | `LANDING` | `非 DOCKED / 非 TAKEOFF → DOCKED` | 起飞被打断（`TAKEOFF → DOCKED`）不算降落 |
| 3 | `SHIP_START` | 前进速度跨越 `isStartStopCrossing` 的阈值（1 km/s），且相位为 `IDLE`、档位非跃迁 | 起播后 **2.0 s 排程 `Stop`**：与 `CA` 抖动同窗口（`START_AUDIO_SECONDS`）；不再有"距上次启动 ≥ 2 s"的冷却 —— 那会把推杆在 0 附近来回晃时的第二次起播压掉（需求 2026-12-10 第 1 条） |
| 4 | `CRUISE` | 档位升到 `SUPERCRUISE`（亚光速 → 行星系超巡） | 与第 5 条互斥（跃迁档走第 5 条） |
| 5 | `WARP_UPSHIFT` | 档位升进任意跃迁档（`tier.isJump`） | — |
| 6 | `DOWNSHIFT` | 档位向低速档回落 | **抵达那一帧不播**（由第 8 条独占） |
| 8 | `WARP_ARRIVAL` | 所在行星系 id 变化（`null → 非 null` 的首帧不算） | 同一帧抑制第 6 条 |

阈值依据见 `flight/isStartStopCrossing` 与 `START_STOP_SPEED_THRESHOLD_KM_PER_SECOND`：
1 km/s 是亚光速上限的 0.03%，满行程斜坡穿过它只用约 2 ms —— 等价于"从 0 起步的瞬间"。
**抖动（`CockpitShake` 的 `CA`）与这条音效共用同一个判据**，两边不再各写一套阈值
（各写一套的后果是"船在震、没有声音"，见 [`../bugs/BUG-0341`](../bugs/BUG-0341-ship-start-missing-when-shake-fires.md)）。

**为什么到站要独占**：抵达那一帧同时发生"档位落回超巡"与"所在星系变化"，
降档 + 急停两条一起响会糊成一次噪音，且"到站"这件事听不清。

**`Stop` 对一次性音效也生效**：`CuePlayer` 按 `cue` 记在播的 `streamId`（`activeStreamIds`），
所以第 3 条能在 2.0 s 切掉 4.0 s 的 `ship_start` 素材。旧实现里 `stop` 有一句
`if (!cue.loop) return`，是"只停循环音效"的隐式契约 —— 调了等于没做，
接"按窗口停"之前必须先确认这个前提（[BUG-0341](../bugs/BUG-0341-ship-start-missing-when-shake-fires.md) 踩过）。


---

## 4. 空间音频：中央天体背景音乐（需求第 9 条）

### 4.1 生成什么

算法整体从 `E:\pico\labs\pre_dev_navigator_voice` 原样搬入 `audio/synth/`（8 个文件，
零第三方依赖、零采样文件、零网络）。入口 `DockedGrand.render(seed, controls, plan)`，
八层叠加（次低音 → 铺底和弦 → 高八度光晕 → 旋律 → 主奏 → 合唱 → 星风 → 星尘/潮汐）
+ Freeverb + 母带。

搬运的硬约束（写进代码注释，别再犯）：

- `seededPick` / `seededInt` 的**调用顺序不许改、不许新增抽样**：换 `Random(seed)`
  会让所有既有 seed 的旋律与人声全部变样；
- 不加鼓、不加固定 BPM、不加侧链（这段素材的定义就是"无拍"）；
- 先母带再折尾（`foldTail`）：压缩器与去直流有状态，先折后母带会在接缝留阶跃。

### 4.2 seed 怎么来

`sound/SystemMusicSeed`：对 `systemId` 做 64 位 FNV-1a，再异或域盐
`0x4D5553494353454D`（"MUSICSE M"），得 64 位 seed。

- 同一行星系**任何一次运行都得到同一首**（不含坐标、不含时间）；
- 不同行星系的底色不同（算法内部每个维度各有独立盐，见交接文档表格）。

### 4.3 触发与播放范围（2026-12-16）

启动星空出现时，从 `docs/musics/startsence/` 的《Wayfarer》《The Miracle of Flight》《Arcadia》中随机播放一首。停留到曲终会随机换到另一首，淡出期间曲终则停止。进入后台时暂停，回到前台时按实时时钟恢复音量。若淡出时间已过，直接释放播放器。启动曲不随天体定位，用 10 秒线性淡出。进入[新手教程](core-experience.md#从新手教程开始)时即开始淡出。未选教程时等到黑幕和圆环完全消失后开始。

首次进入且无飞行存档时，正式座舱揭幕完成后在地球方向播放一次 Scott Buckley 的《Age of Wonder》。使用原版 MP3，禁止循环，自然播完即释放。鸣谢见[开场离线页](../../app/src/main/assets/browser/credits.html)。[启动场景](../../app/src/main/java/com/spacetraveler/content/LaunchScene.kt)仅在此时仍有可淡出的启动曲时安排交叉淡入。读档进舱时不播放《Age of Wonder》。

行星系音乐只由真实跃迁抵达事件触发。预生成、恢复同一行星系存档和开场曲结束都不会触发它。唱片已经播放时跳过本次起播。

地球开场曲和行星系音乐都按飞船到发声天体中心的真实距离计算。令 R 为该天体物理半径，10R 内距离增益为 1，10R 到 20R 线性减为 0，20R 起释放播放器。回到范围内不重播。唱片机开播时，正在播的背景音乐立即减至当时音量的一半，随后 30 秒线性降到零。即使提前取下唱片也不恢复。距离、曲目结束或离系可以提前终止播放。

**距离与声源位置**。[EarthOpeningMusic](../../app/src/main/java/com/spacetraveler/sound/adapter/EarthOpeningMusic.kt) 将声源放在眼位沿地心方向 2 m 处，平台距离衰减设为 `FIXED`。起播与逐帧跟随共用这一位置算法，避免受天球半径影响（[BUG-0401](../bugs/BUG-0401-earth-opening-silent.md)）。[BodyMusicDistance](../../app/src/main/java/com/spacetraveler/sound/BodyMusic.kt) 以双精度 AU 坐标计算两类音乐的距离增益。舱内声源的米数只用于空间定位。§4.6 的 120 秒上限仅适用于抵达音乐。

**随包音频与署名**。开发人员指定使用完整原曲。[打包任务](../../app/build.gradle.kts) 将 `docs/musics/earth/cc-by/Scott Buckley - Age of Wonder.mp3` 原样复制为 `assets/opening/age_of_wonder.mp3`。本地原曲和包内文件的 SHA-256 一致。播放器报告 350,981 ms（约 5 分 51 秒），保留全曲，未按需求描述中的 3 分 25 秒截取。原始发布页见[来源台账](../musics/SOURCE.md)，[许可及署名](../asset-attribution.md)和开场鸣谢页均随项目维护。

### 4.3.1 什么时候生成

**抵达之前**，在后台线程：组合根在 `preloadArrivalBodies`（落点已定、抵达还没发生）里
调一次 `prefetchArrivalMusic(landing.system.id)`。

接到抵达事件且在播放范围内时，若预生成缺失，`StarMusicRig.advance` 补请求渲染（30 s 节流）。`ArrivalMusicGate` 保持本次请求直至播放器就绪、离系、超距或唱片机接管。

**线程可重启**：渲染线程把手上的活儿做完就退出（不留空转线程），下一次 `prefetch`
按 `isAlive` 判据重新起线程 —— 只看"非空"会让第二个行星系永远渲不出来（同日实测踩到）。

本机 JVM 21 渲染 30 s 循环约需 3 至 5 s。36 s 母带的四条 `DoubleArray` 共 55.30 MB，
已含 6 s 的尾音。母带处理后在原缓冲的头部交叉淡化，有效长度收至 1,440,000 帧。
归一化和转换 PCM 都只读有效帧。转换期间另需 5.76 MB 输出，转换后只保留 PCM。
受限堆复现和逐字节核对见 [BUG-0425](../bugs/BUG-0425-star-music-fold-memory.md)。

| 决定 | 取值 | 理由 |
| --- | --- | --- |
| 时长 | 30 s 无缝循环 | 72 s 峰值 110 MB+，普通堆直接 OOM；30 s 折完只剩 5.76 MB |
| 线程 | 独立 `star-music-render`，`MIN_PRIORITY` + daemon | 宁可晚 2 s 出声，也不跟渲染帧抢 CPU |
| 并发 | 一次只渲一个系；新请求覆盖"下一首" | 同时两个渲染线程 = 峰值内存翻倍 |
| 失败 | 只记 `STAR-MUSIC: 生成失败`，不放声 | 没有背景音乐不影响飞行（原则 1 优先） |

### 4.4 怎么放

- 一个实体（`StarMusicEmitter`）挂 `TransformComponent` + `ObjectAudioComponent`；
- `DistanceAttenuationMode.FIXED` + `volume = 0.55`：平台固定音量，游戏层另算距离、生命周期与唱片机压低；
- 位置 = 内容空间眼位 + 窗外中央天体当前的**内容空间单位方向 × 2.0 m**。2026-12-27 经斜向进场复核，星表的系内基方向不能代替眼前星体方向。先取系内当前船位看到的天体方向，再套用可见的天空姿态。每帧更新。
  真实距离是 AU 级，直接摆真实位置会被平台衰减到 0；2 m 只为让平台算出方位；
- 播放走 `Entity.prepareAudioStream(AudioStreamConfig, AudioStreamDataCallback)`：
  `INT16` / 立体声 / 48 kHz，拉模式回调从内存里的循环缓冲顺序取字节，
  **回调里不分配内存**（避免音频线程触发 GC）；
- 起播 2 s 渐入、离系（`systemId → null`）1.2 s 渐出、换系直接停
  （那一帧有跃迁急停音效盖住，不需要再叠一次淡出）。
  渐入 / 渐出 / 生命周期 / 唱片机压低**全部由 `applyVolume` 每帧算一条总比例**再 `setVolume`：
  平台 `fade()` 一次只能表达一条曲线，多段衰减叠两条就会互相覆盖（2026-12-10 改写）。

### 4.6 抵达后 2 分钟生命周期与唱片机压低（需求 2026-12-10 第 5 条）

| 时刻（起播后） | 音量 | 实现 |
| --- | --- | --- |
| 0–2 s | 0 → 满幅 | 渐入斜坡 |
| 0–60 s | 满幅 | `lifecycleFraction = 1` |
| 60–120 s | 线性降到 0 | `lifecycleFraction = (120 − t) / 60` |
| 120 s | 0，**释放播放器** | `finishPlayback`，消耗过的抵达事件不会再触发 |
| 唱片机开始播放那一刻 | **立刻减半**（当前生命周期音量 × 0.5） | `BodyMusicMix` |
| 之后 30 s | 线性降到 0，走完释放播放器 | `BodyMusicMix.level` |

- **判定来源**：`MusicBoxSystem.isRecordPlaying`（转发 `PlaybackArbiter.playingRecordId`），
  由组合根每帧作为 `musicBoxPlaying` 传给 `FlightSoundHost.advance` —— 音频层不依赖唱片机模块。
- **不会自动重播**。`ArrivalMusicGate` 在起播时消耗本次抵达事件。
- **生命周期用帧时钟差值累加**，单帧夹到 0.5 s：Stage 暂停 30 s 回来不会直接跳过衰减段。
- **可观测读数**（`StarMusicRig.statusLine`，不是周期日志，由调试指令 `sound star` 取）：
  `中央天体背景音乐：当前系=Sol 状态=正在播 … 已播=42.4s/120s 阶段=满幅|衰减|— 唱片机压低=是|否 音量=0.25`
  —— 判"生命周期是否走到 120 s""压低是否生效"只看这四项，不要靠听。


### 4.5 地表 Stage 的起降声：从飞船位置发（联机兜底）

需求原文（开发人员 2026-12-09）：

> 地表 Stage 的起降音效和舱内起降音效，对于同一个玩家来说，只会有一处播放。
> 玩家处于房间内时，使用全局音效，玩家位于天体世界时，音效从飞船位置空间音频播放
> （这是预留给局域网联机使用的兜底功能，当前阶段实际用不上）。

#### 归属表（唯一裁决：`sound/ShipCueRoute`）

| 音效 | 玩家在**房间驾驶舱**（`CABIN`） | 玩家在**天体地表**（`SURFACE`） |
| --- | --- | --- |
| 起飞前半段 `takeoffLoop` | 全局音效（`CuePlayer`） | **飞船位置空间音频**（`ShipSpatialCues`） |
| 起飞完成 `takeoffEnd` | 全局音效 | **飞船位置空间音频** |
| 降落 `landing` | 全局音效 | **飞船位置空间音频** |
| 从 0 启动 / 巡航 / 升档 / 降档 / 到站急停 | 全局音效 | 不播（`SILENT`，不回退到全局） |

#### 为什么"只会有一处播放"

三层保证，缺一层都会退化成双声：

1. **裁决是单值函数**：`ShipCueRoute.channelFor(cue, stage)` 的返回值只有一个出口，
   不存在"两边都播"的编码方式（`ShipCueRouteTest` 逐条钉住）；
   **舱内那一侧也查这张表**（`FlightSoundHost` 只播裁决为 `GLOBAL` 的音效），
   所以口径只有一份，不会"表里改了、舱内照旧响"；
2. **两个 Stage 不共存**：出舱 / 回舱都是 `closeStage()` + `openStage()`，
   前一个 Stage 的宿主连同它的播放器一起销毁 —— 全局 `SoundPool` 与地表空间音源
   不可能在同一时刻都活着（`content/EgressStageTransition`）；
3. **地表不回退**：地表不做空间音频的音效是 `SILENT`，**不是** `GLOBAL`。
   回退到全局就是"贴着耳朵响"，正是这次要修掉的形态。

#### 当前阶段为什么用不上

单机流程里玩家要起飞只能先回舱（`DockedInputGate`），所以起降声永远发生在驾驶舱；
地表这条通道是**联机兜底**：联机时别的玩家站在地表，起降声应来自那条船的位置。

它因此没有产品触发点，唯一入口是调试通道 `sound ship [音效键]`
（`sound ship` 无参数 = 只读状态行）。舱内执行会被明确拒绝，不是静默无反应。

#### 实现

| 项 | 取值 | 理由 |
| --- | --- | --- |
| 播放器 | `AudioResource.load(name, 缓存文件, FROM_STORAGE)` + `entity.playAudio(...)` | 平台自带的"资源 → 播放器 → 空间化"整条链路，音乐盒的唱片已在本项目跑通；比自建 PCM 解码少一层时钟与缓冲 |
| 素材落盘 | `cacheDir/ship-cues/<cue.key>.<ext>`，`res/raw` 拷一次 | `AudioResource.load` 吃文件路径；写 `.tmp` 再改名，避免半个文件 |
| 声源 | 一个 `ObjectAudioComponent` 实体，每帧摆到**船体中心**（`SurfaceWorldRig.shipCenterStageM()`） | 与影子用同一组量，"影子在哪、声音就在哪" |
| 衰减 | `DistanceAttenuationMode.INVERSE_SQUARED` + `soundRadiusLevel = 1.0` | 需求就是"从飞船发出来"，走近变响、走远变轻；半径档位真机再调，**只改一个常量** |
| 失败 | 拷文件 / 载入 / 建实体任一失败 → 记 `SOUND-SHIP` 日志、返回 `false` | 没有地表起降声不影响走动与地形（原则 1 优先） |
| 素材表 | 与全局音效**共用** `sound/adapter/CueResources` | 两份表必然漂移：改一条素材只改一处

---

## 5. 接线（组合根 `tablet/PortholeEditorHost`）

| 时机 | 调用 | 为什么在这里 |
| --- | --- | --- |
| 宿主构造 | `flightSound = FlightSoundHost.create(context)` | 与其它宿主句柄同批；建不出来就整块降级为 `null` |
| `bindContent` | `flightSound?.bindContent(content)` | 空间音频要往场景容器里加实体 |
| `preloadArrivalBodies` | `flightSound?.prefetchArrivalMusic(landing.system.id)` | 落点已定、抵达未到 = "提前生成"的窗口 |
| `advanceFlight`（**在 `handleWarpExit` 之后**） | `flightSound?.advance(...)` | 抵达那一帧的档位与星系 id 由 `handleWarpExit` 写入，提前一帧读就是旧值（到站声与 BGM 都会晚一帧） |
| 调试通道 `sound star [id]` | `flightSound?.starMusicLine(...)` | 调试直达会绕过预加载；没有这条口子就分不清"没生成 / 渲染中 / 已就绪没起播 / 正在播" |
| `dispose` | `flightSound?.close()` | 停渲染线程、释放播放器与实体 |

`SoundDirector.reset()` 只给"换船 / 重开场景 / 调试传送"用：不重置会把传送当成跃迁抵达。

---

## 6. 预算与降级

| 项 | 数字 | 口径 |
| --- | --- | --- |
| 音效解码常驻 | 8 条素材合计 40.00 s ⇒ **约 7.3 MB PCM**（48 kHz × 立体声 × 16 bit = 192 KB/s） | `SoundPool.load` 后按解码 PCM 常驻；文件本身只有 1.0 MB。2026-12-09 实测重算（原表写 0.7 MB，把文件字节当成了内存占用） |
| BGM 常驻 | 5.76 MB PCM（30 s × 48 kHz × 4 B） | 每个已渲染系只留一份；换系重新渲 |
| BGM 主要数组 | 母带 55.30 MB，转换期间加 PCM 共 61.06 MB | 原地折尾省去 46.08 MB 第二套总线。数字不含运行时、混响和其他临时对象 |
| BGM 渲染耗时（模拟器实测） | 59–86 s / 系 | 4 核模拟器、`star-music-rend` 约 47% 单核 + JIT；真机数字未测。正因为耗时不短，才必须"抵达前预生成" |
| 帧内开销 | 每帧一次 `director.update` + 一次方向摆位 | 无分配（`ArrayList(3)` 在判定里复用；摆位只写一个 `Vector3`） |

降级：`SoundPool` 建不出来 → 全局音效整块静音；平台拒绝音频流 → 该系 BGM 放弃；
渲染 OOM → 记日志、下次换系再试。**任何一条都不许把异常抛进帧循环。**

---

## 7. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 首次进舱与读档对照 | 全黑后地球曲进入播放态，地心距约 1.283R，距离增益 1。恢复距主星 4.13R 的旧档时，中央天体音乐为「未请求」、已播 0 秒 | 模拟器已验证播放状态，真机空间听感待验 |
| [BodyMusicTest](../../app/src/test/java/com/spacetraveler/sound/BodyMusicTest.kt) | 连续距离衰减、超距结束、唱片压低后提前取下仍淡出、近星读档不触发 | JVM 已验证 |
| `SoundDirectorTest` | 触发 / 抑制 / **起播 2.0 s 停** / **每次 0 速跨越都起播** 各有用例，全绿 | JVM 已验证 |
| `ShakeModelTest` | 幅频分级、包络、六条配方的幅频与时长（`AA` 6.024 s / `CB` 1.70 s / `BC` 3.0 s）、保持型松开与覆盖 | JVM 已验证 |
| `CockpitShakeHostTest`（2026-12-10 新增） | 降落 / 起飞两段 / 贴脸结束 / 启停 / 换挡五类事件成对；事件→配方→`SHAKE:` 日志一一对应 | JVM 已验证 |
| 抖动与音效同帧（模拟器，2026-12-10） | ① 启停：`03:55:49.763 SOUND: play cue=shipStart` + `49.770 SHAKE: 触发 引擎启停 CA 2.0s`，`51.779 SOUND: stop cue=shipStart`（2.016 s）；② 降落：`02:57:18.986 SHAKE: 触发 降落到位 AA 6.024s` + `19.127 SOUND: play cue=landing`；③ 起飞：`37.795 play takeoffLoop` + `37.825 SHAKE: 开始保持 起飞前半段 AA`，`56.789 SHAKE: 松开保持` + `56.789 SHAKE: 触发 起飞完成 CB 1.7s` + `56.811 stop takeoffLoop` + `56.812 play takeoffEnd` | 模拟器已验证（1 / 2 / 3） |
| 贴脸表演结束 `BC`（模拟器） | 未做：`arrival` 调试直达绕过扑面（`installDebugArrival` 不置 `arrivalApproachElapsedSeconds`），需真实跃迁窗口；JVM 侧锁住 pending → `ARRIVAL_TOUCHDOWN` → `BC` 3.0 s | 部分（JVM 已验证，端到端未验证） |
| BGM 2 分钟生命周期与唱片机压低（模拟器，2026-12-10） | ① 生命周期：`03:02:00.975 起播 system=Sol` → `03:04:00.998 播放结束（抵达背景音 120s 生命周期结束）` = 120.02 s；中途读数 `已播=68.7s 阶段=衰减 音量=0.47`（= 0.55 × 51.3/60）；② 唱片机：`02:59:40.498 唱片机开始播放 → 背景音立刻减半 基准=1.00`，读数 `已播=42.4s 唱片机压低=是 音量=0.25`（≒ 0.55 × 0.5），`03:00:10.515 播放结束（唱片机已接管，30s 内消失完毕）` = 30.017 s | 模拟器已验证 |
| `SystemMusicSeedTest` | 同输入同输出、不同星系不同种子、FNV-1a 金值 | JVM 已验证 |
| `DockedMusicRenderTest` | 长度、字节序、静音与量化边界 | JVM 已验证 |
| `DockedMusicDeterminismTest` | 与源仓库 `dock-48231-30s-loop.wav` 载荷逐字节一致（SHA-256 `904992AF…6223`） | JVM 已验证 |
| `ShipCueRouteTest` | 舱内全全局 / 地表只有三条走空间音频 / 其余 `SILENT` / 每条 `(音效, Stage)` 恰好一个出口 | JVM 已验证 |
| `DebugCommandParserTest` | `sound ship` 无参数读状态、音效键大小写不敏感、未登记键与多余参数被拒 | JVM 已验证 |
| `sound ship <cue>`（模拟器）：音源实体 / 素材载入 / 播放器 | 2026-12-09 实测：`ObjectAudioComponent` 挂上（`volume 1.0` / `soundRadiusLevel 1.0` / `INVERSE_SQUARED`）、`loadFromStorage success`（wav 与 ogg 都成）、`Entity.PlayAudio … isValid 1`；`sound ship cruise` 被明确拒绝（`SILENT`） | 模拟器已验证（通道）；**出声与方位未验证** |
| 地表三条空间音效 + 非空间五条静音（模拟器） | 2026-12-09 实测：`takeoffLoop` 循环 8 s 仍在播；`landing` 起播后 6.22 s 报"播完"（素材 6.02 s，含轮询粒度）；`takeoffEnd` 4.68 s（素材 4.49 s）；`cruise / warpUpshift / shipStart / downshift / warpArrival` 五条逐条被拒并说明理由 | 模拟器已验证（通道与时长） |
| 音源是否跟着**飞船**（不跟玩家）（模拟器） | `avatar travel 8 90` 后：音源随世界平移到 `(8.00, 4.65, -6.25)`（船高随新地形 +0.59 m），`scene objects` 读到 `音频 n=1 ShipCueEmitter 最近=10.64 m 仰角=+17°` | 模拟器已验证（摆位） |
| 回舱时地表音源释放（模拟器） | `board` 后 `scene objects` 的音频类为"未出现"，`SOUND-SHIP: 已释放` 一条；舱内 `sound ship` 被拒 | 模拟器已验证 |
| 全局音效走**产品路径**（模拟器） | `landing start` → DOCKED 那一帧 `SOUND: play cue=landing`；`landing takeoff` → `takeoffLoop`（19.8 s）→ `stop takeoffLoop` + `play takeoffEnd`；`lever 0.5→0.9`（速度 0→1.8 km/s）→ `play cue=shipStart`；`tier jump_stellar` → `warpUpshift`；`tier super`（回落）→ `downshift`；`bh` 换系 → `warpArrival`（同帧无 `downshift`） | 模拟器已验证（事件与通道） |
| BGM 全链路（模拟器） | `sound star BH-Test` → `渲染开始` → 80.9 s 后 `渲染完成 1440000 帧` → `起播 system=BH-Test 距离=2.0m`；`sound star` 连续两次读数 `已喂=9.6s → 21.8s`，间隔 12.2 s 与墙钟一致 = 平台确实在按实时拉 PCM | 模拟器已验证（生成 / 起播 / 拉流） |
| 换系重渲（模拟器） | `arrival` 换到 `debug-star-ahead-0` → 补请求 + 渲染 85.9 s + 起播；再 `bh` 换到 `BH-Test` → 线程重启（新 tid）、渲染 59.1 s + 起播 | 模拟器已验证（线程重启 / 换系直接停） |
| 播放完毕回收（模拟器） | 非循环音效播完后状态行回落 `未播 播放器=无`，日志 `SOUND-SHIP: 播完 …`；不回收时读数会永远显示"正在播" | 模拟器已验证 |
| 模拟器实际出声 / 空间方位听感 | 未做：模拟器没有可听的扬声器输出，也没有人工听感 | 未验证 |
| 真机听感（音量比例、发射点方位、渐入渐出） | 未做 | 未验证 |

---

## 8. 已知局限与未决

1. **模拟器不出声不能证明"没接上"**：`SoundPool` 与空间音频总线在模拟器上的行为未实测；
   判断"接没接上"看日志（`SOUND: play cue=…`、`STAR-MUSIC: 起播 …`），不要靠耳朵。
2. **BGM 不带 HRTF 之外的定向感**：音源只有方位，没有仰角跟随的"从上方/下方来"的额外处理
   —— 平台空间化给多少就是多少。
3. **女声是共振峰合成**：元音清楚但"人味"有限，这是算法已知局限，不是缺陷。
4. **换系直接停、不淡出**：依赖跃迁急停音效盖住接缝；如果将来把第 8 条音效换短，
   这里要补 0.3–0.5 s 交叉淡化。
5. **没有音量设置项**：当前只有 `StarMusicRig.MASTER_VOLUME = 0.55` 一个常量，
   真机听感定了之后再决定是否进设置页（不进设置页就不做 UI，原则 3）。
6. **地表飞船空间音频单机不触发**：它是联机兜底（§4.5），当前没有产品触发点；
   联机事件源接进来时只调 `ShipSpatialCues.play(cue)`，不需要改别处。
7. **地表音源半径未真机标定**：`ShipSpatialCues.SOUND_RADIUS_LEVEL = 1.0` 只是平台默认档，
   `INVERSE_SQUARED` 下多近算"响"、多远算"听不见"还没量过；真机上只调这一个常量。

## 9. 飞行状态播报（2026-12-14）

`PortholeEditorHost` 每帧将当前实际档位和跃迁时间线交给 `FlightVoice`。`FlightAnnouncements` 只观察状态变化，不改变飞行时序。系统语音无需叫名，独立于蜂鸟显隐和静音。全局等增益输出，单路 SoundPool 播放新提示时停止上一条系统提示。与教程同时出声时的听感待真机确认。

- 锁定。空闲阶段导航目标 ID 改为非空时播报一次，目标几何刷新不重播。第一帧建立档位基线，已有锁定目标仍会播报。
- 档位。按实际迁移方向选择进入或退入。超巡读作巡航，八级跃迁按 ThrottleTier 顺序编号。回到亚光速另播一句。最高档的退入录音仅预留。
- 终点停靠（2026-12-21）。收到抵达记录时结束倒计时。若同帧已是亚光速，直接播一次“退入亚光速”。若捕获后仍在超巡，等实际降至亚光速时再播，期间不插播“退入巡航”。普通降至超巡或在虚空中退出跃迁仍播“退入巡航”。播报不改变档位和速度。
- 准备。仅需充能的对齐触发。准备句以 1.2 倍速播放，留 1600 毫秒后按充能剩余时间每 0.75 秒一档，最多读三、二、一。对齐不充能的航段跳过。
- 退出。只有允许开启退出窗口的最终航段能预告。剩余时间进入 3.6 秒内播出提醒，给语音留 3450 毫秒。窗口打开后对实际剩余秒数向上取整，从十读到一。正常到站不追加零。提前量不足时从当前读数接续，不补读、不延长窗口。
- 并发。准备与退出提示优先于同帧换档，换档优先于锁定。取消、换目标、离开窗口会清除旧状态，连续帧不重复读同一个数字。阶段切换没有独立后台倒计时。

生成、资源清单和验证见[修改报告](../changes/2026-12-14-flight-voice.md)。改动提示音后应复核时长与上述时间预算。
