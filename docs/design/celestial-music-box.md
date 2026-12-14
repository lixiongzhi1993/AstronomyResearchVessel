# 天体唱片机（Celestial Record Player）详细设计

- 状态：**设计已定，实施中（2026-12-08）· 未验证**
- 需求来源：项目负责人 2026-12-08 口述九条（收藏与全息 / 音乐盒布局 / 唱片文件 /
  唱片约束 / 唱片机 / 铃铛播放 / 播放仲裁 / 中心模型 / 空间音频）+ 同日两次补充
  （唱片需自包含天体信息以支持赠予、乐器模型与铃铛模型指定）
- 架构决策：[`ADR-0031`](../architecture/ADR-0031-celestial-music-box-module.md)（模块边界与宏开关）
- 变更报告：[`changes/2026-12-08-celestial-music-box.md`](../changes/2026-12-08-celestial-music-box.md)、
  定名 [`changes/2026-12-08-record-player-naming.md`](../changes/2026-12-08-record-player-naming.md)
- 名词口径：[`glossary.md`](../glossary.md) §6 · §15
- 已完成 / 未完成开放任务：[`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md)（**唯一清单**）

> **命名口径（2026-12-08 定）**
>
> | 名字 | 指什么 | 代码 |
> | --- | --- | --- |
> | **天体唱片机** | **舱内那台装置**（中心乐器 + 12 轨道 + 铃铛 + 边界球），§8 就是它 | `MusicBoxTurntableRig` |
> | **天体唱片** | **平板上的 app**（收藏列表 + 唱片编辑），§7 就是它。2026-12-11 前叫「唱片工作室」，再早叫「唱片工厂」 | `musicbox/ui`、`app_musicbox` |
> | **天体唱片** | 生成出来的那个 `.jpg` 文件，§5 就是它 | `musicbox/record` |
>
> 旧整称「天体音乐盒」/「音乐盒」只出现在历史文档与"旧称"列。代码名
> `musicbox` / `MusicBox*` / `music` 调试动词**不改**（改的是产品名，不是领域模型）。

> 本文只写**现在是什么**（可执行的数值、状态机、判据）。
> 从什么改到什么、为什么改，在变更报告里；平台事实在 `docs/knowledge-base/`。

---

## 1. 模块与文件

```text
app/src/main/java/com/spacetraveler/musicbox/            领域层（纯 Kotlin，JVM 可测）
  MusicBoxFeature.kt            宏开关（唯一）：ENABLED
  MusicBoxInstrument.kt         中心乐器取值与归一化（piano / pipa；唯一口径）
  CollectedBody.kt              收藏体 CollectedBody + 收藏库聚合根 CelestialLibrary（唯一写者）
  CelestialLibraryCodec.kt      收藏库 JSON 编解码（手写，不引第三方）
  JsonValue.kt                  JsonValue + JsonCodec（编解码的公共底座）
  body/
    BodyDescriptor.kt           自包含天体档案（BodyIdentity / BodyModelSpec / BodyBakeSpec）
    BodyDescriptorCodec.kt      档案 JSON 编解码
    BodyBake.kt                 albedo 贴图与图标像素（纯函数）
    BodyBakeKey.kt              贴图缓存键：外观 JSON + 配方版本 + 尺寸 → SHA-256（纯函数）
    BodySizeTier.kt             11 档缩略尺寸：radiusKm → tier → 直径（纯函数）
  record/
    RecordBuildStage.kt         生成阶段枚举（进度回报；声明顺序即时间顺序）
    RecordManifest.kt           唱片清单 / 条目 / 谱系 / 播放模式枚举
    RecordManifestCodec.kt      清单 JSON 编解码
    RecordContainer.kt          .jpg 多义容器布局 / footer / 解析（纯函数）
    RecordLayout.kt             写入布局规划（RecordWriteSpec：各段偏移与长度）
    RecordLimits.kt             10 首 / 500 MB / 名称与路径校验
    RecordImportGuard.kt        外来文件校验（类型化拒绝原因）+ 内容哈希
    RecordPlaybackState.kt      播放状态持久化（位置 / 曲目 / 模式）
  track/
    TrackCandidate.kt           曲目候选 + TrackImportRules（上限 / 时长 / 大小校验）
    TrackDraftCodec.kt          曲目草稿 JSON 编解码
  orbit/
    OrbitSlots.kt               12 轨 / 11 cm / 边界球 / 按松手距离选最近空槽
    OrbitQuantizer.kt           OrbitPlane + 1° 轨道面量化 + 方向判定
    OrbitKinematics.kt          公转相位 / 自转相位 / 表面经度 / 放置过渡
    CenterFollower.kt           1 s 延迟 + 加速-匀速-减速跟随
  playback/
    PlaybackBell.kt             铃铛几何：北极 / 纬度带 / 经度→播放比例
    TrackSequencer.kt           单曲 / 随机 / 折返循环
    PlaybackSession.kt          单张唱片状态机（BellState / PlaybackEffect）
    PlaybackArbiter.kt          全局唯一播放者
  hologram/
    HologramGeometry.kt         全息球 / 光束锥的几何常量与开合曲线
  grab/
    InstrumentGrab.kt           中心乐器即时抓握状态机（命中 / 跟手 / 1.2 m 夹取 / 1° 旋转量化）

app/src/main/java/com/spacetraveler/musicbox/adapter/   适配层（唯一 import SDK）
  MusicBoxSystem.kt             组合根内的子系统：生命周期 + 每帧推进 + 全部动作入口
  MusicBoxHologramRig.kt        平板全息球 + 光束锥 + 抓握脱离
  MusicBoxTurntableRig.kt       天体唱片机：中心乐器 + 轨道环 + 缩略/放大唱片 + 铃铛 + HUD 带
  MusicBoxAssets.kt             三件模型资产路径 + Bitmap→TextureResource + 材质三级降级
  MusicBoxBodyCache.kt          收藏体贴图 / 图标 / body.json 的磁盘读写
  BodyBakeCache.kt              唱片贴图缓存：反照率 PNG / 封面 JPEG 按配方键复用（32 个上限）
  MusicBoxRecordStore.kt        唱片容器读写、MediaStore 写入、音频解包缓存、生成分段计时
  MusicBoxPanelAdapter.kt       MusicBoxPanel 的实现：把系统状态翻成平板要的只读行
  LocalAudioLibrary.kt          本机音乐扫描（MediaStore.Audio，按存储卷和路径分层）
  MusicAudioAccess.kt           READ_MEDIA_AUDIO 权限判定与请求

app/src/main/java/com/spacetraveler/musicbox/ui/        Compose（只读状态 + 回调）
  MusicBoxAppScreen.kt          整页（左列表 + 右唱片编辑 + 本机音乐列表 + 改名对话框）
  MusicBoxPanel.kt              面板契约 + 三种只读行（天体 / 草稿曲目 / 本机曲目）

app/src/main/java/com/spacetraveler/settings/
  MusicBoxSettings.kt           中心乐器偏好（SharedPreferences；唯一写者；可注入 Store 供单测）
```

> 2026-12-08 校正：旧图里的 `CelestialLibrary.kt`、`MusicBoxGrab.kt`、`MusicBoxBellRig.kt`、
> `MusicBoxMeshFactory.kt`、`MusicBoxMaterials.kt`、`MusicBoxTextures.kt`、`MusicBoxAudio.kt`、
> `MusicBoxFilePicker.kt`、`MusicBoxBodyList.kt`、`MusicBoxRecordPanel.kt` **都不存在**：
> 前四项合并进 `CollectedBody.kt` / `MusicBoxTurntableRig.kt` / `MusicBoxAssets.kt`，
> 文件选择器随 [BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md) 删除，
> 两个面板文件合并进 `MusicBoxAppScreen.kt`。
>
> 2026-12-09 起 `settings/MusicBoxSettings.kt` **已存在**（中心乐器落盘 + 设置页入口），
> 旧校正里"它不存在、乐器设置只在内存"的结论作废；
> 同批新增 `MusicBoxInstrument.kt` / `body/BodyBakeKey.kt` / `adapter/BodyBakeCache.kt` /
> `record/RecordBuildStage.kt`，见上方两棵树。

### 1.1 与既有模块的唯一接缝

| 接缝 | 方向 | 形态 |
| --- | --- | --- |
| `PortholeEditorHost` | 宿主 → 模块 | 持有 `MusicBoxSystem?`，每帧 `advance` |
| `TabletApps` / `TabletShell` | 平板 → 模块 | 枚举项 + 一个 `when` 分支（`app_musicbox`） |
| `SettingsAppScreen` | 设置 → 模块 | 已接线（2026-12-09）：读 `MusicBoxSystem.instrument`（转发到 `MusicBoxSettings`），切换调 `MusicBoxSystem.setInstrument`；功能关闭时整组不显示 |
| 领域层 ← `celestial/appearance`、`celestial/shading` | 单向读取 | 只读 `PlanetAppearance` 与 `PlanetSurfaceShader.sample` |
| 领域层 ← `universe/SystemBodyTable` | 单向读取 | 只读 `SkyBodyDatum` 列表 |
| `debug/command` | 调试 → 模块 | `music` 动词（受 `ENABLED` 守卫） |

**没有**反向依赖：`celestial` / `universe` / `tablet` / `hud` / `interaction` 都不认识 `musicbox`。

---

## 2. 宏开关

```kotlin
object MusicBoxFeature {
    /** 整个功能的编译期开关。false = 不装配（无实体、无 app、无帧推进、无偏好读写）。 */
    const val ENABLED: Boolean = true
}
```

装配规则见 ADR-0031 §2.2。验收判据见 ADR-0031 §4。

---

## 3. 收藏（采集与烘焙）

### 3.1 可收藏判定

用与 `applyProximity` 同一张 `SystemBodyTable`：

```text
altitudeAu = |船位 − 天体中心| − 天体半径
可收藏 ⇔ altitudeAu ≤ max(20 × 天体半径, 0.0005 AU)
```

- 20 R 的量级依据：远带 T1 球面代理在此距离内仍能看清天体轮廓；
- 0.0005 AU（≈7.5 万 km）给小天体兜底，避免"卫星永远收不到"；
- 去重键：`fingerprint = sha256(systemId | bodyLabel | radiusKm | seed)`。

### 3.1.1 谁是「附近天体」（2026-12-09 实现口径）

一帧里可能有多颗天体同时满足上式（行星 + 它的卫星），横幅只有一行，所以必须**先挑一颗**：

| 项 | 口径 |
| --- | --- |
| 候选范围 | 当前行星系里的**行星与卫星**；中心天体（恒星 / 黑洞）不参与 —— 它们没有反照率地表，烘出来是黑的 |
| 挑选依据 | 本帧**离地最低**的那颗（同一套 `applyProximity` 算出的高度） |
| 高度用哪个量 | 有解析高度场时用**扫掠后的真实离地**（`SurfaceContact` 结果），否则用球面离地。两者在 20 R 判据上等价（地形起伏最多几十 km），但**读数**必须与 `status` / `landing status` 同源，否则站在盆地里会出现「`status` 报离面 100 m、收藏行却报 −2 km」 |
| 判据位置 | 只在 `musicbox/CollectRules`；宿主不重复写阈值，"挑候选"与"判可收藏"不各写一份 |
| 横幅何时出现 | 只在该天体**可收藏**时出现。飞在 3 AU 外也显示「附近天体：火星（不可收藏）」会让玩家以为坏了 |
| 读数格式 | `musicbox/NearbyBodyText`：`< 1 km` 按米（`820 m`）、`< 1000 km` 一位小数（`12.3 km`）、更远取整带千分位（`121,036 km`）。平板行与 `music nearby` 读数共用这一份 |

> 为什么高度分档要写进设计：20 R 的可收藏上限在小天体上是几十万 km 量级，
> 但**最先看到这个数字的场景**是贴在天体表面（几十 ~ 几百米），一个 `"%.0f km"` 的格式
> 会把 100 m 印成 `0 km` —— 数字没错、读起来像坏了。

### 3.2 收藏时烘焙的三件产物

| 产物 | 规格 | 用途 |
| --- | --- | --- |
| `albedo.png` | **1024 × 512**，等距柱状，**纯反照率**（无光照、无晨昏线） | 20 cm / 1–6 cm 球体表面 |
| `icon.jpg` | 512 × 512，正交球面投影 + 固定太阳方向 | 列表图标 / 唱片封面 / 文件管理器缩略图 |
| `body.json` | 见 §4 | 自包含档案 |

**为什么贴图不带光照**：天体在天体唱片机里会自转。若把太阳方向烘进贴图，用无光照材质渲染，
旋转时晨昏线会跟着表面一起转 —— 画面状态是错的（原则 2）。图标是静止 2D 图，带光照没问题。

### 3.3 烘焙入口

```kotlin
// 领域层纯函数：逐像素调用 PlanetSurfaceShader.sampleInto（零分配）
fun bakeAlbedo(appearance: PlanetAppearance, width: Int = 1024, height: Int = 512): IntArray
fun bakeIcon(appearance: PlanetAppearance, size: Int = 512, sunDirection: DoubleVec3): IntArray
```

- 像素格式 `ARGB_8888`，返回 `IntArray`（`width * height`），由适配层包成 `Bitmap`；
- 云层用 `CloudField.clearThresholdAt` 与 T1/T2 同一套阈值，保证"收藏前看到的"和"收藏后模型的"是同一颗；
- 图标着色：正交投影 + `Lambert` 主光 + 极淡的大气边缘光（复用 `AtmosphereSpec`），
  不做透镜畸变、不做星环投影。

### 3.4 存储位置

```text
filesDir/musicbox/bodies/<bodyId>/
  body.json
  albedo.png
  icon.jpg
```

`bodyId` = `fingerprint` 的前 16 个十六进制字符（可读、可去重、不含非法文件名字符）。

---

## 4. 自包含天体档案 `body.json`

唱片必须能在**没有本机宇宙**的机器上还原模型，所以档案存的是**已解算的参数 + 已烘焙的像素**，
不是"种子 + 请你去本机重算"。

### 4.1 结构

```json
{
  "formatVersion": 1,
  "identity": {
    "fingerprint": "<sha256 hex>",
    "originSystemId": "...",
    "originBodyLabel": "火星",
    "displayName": "火星",
    "bodyClass": "PLANET",
    "landingClass": "ROCKY_SURFACE",
    "radiusKm": 3389.5,
    "collectedAtMs": 0
  },
  "appearance": {
    "preset": "MARTIAN", "seed": 0, "kind": "ROCKY",
    "palette": [[0.028,0.007,0.002], ...],
    "seaLevel": 0.0, "continentScale": 1.9, "continentWarp": 1.25, "ridgeStrength": 0.7,
    "bandFrequency": 0.0, "bandTurbulence": 0.0, "stormStrength": 0.0,
    "cloudCoverage": 0.07, "cloudScale": 3.4, "cloudColor": [0.86,0.78,0.68],
    "subsurface": 0.0,
    "atmosphere": { "color": [1.0,0.41,0.19], "strength": 0.30, "rimPower": 4.2 }
  },
  "rings": {
    "pole": [0,1,0], "seed": 0,
    "bands": [ { "innerRadius":1.24, "outerRadius":2.27, "thickness":0.02,
                 "color":[...], "opacity":0.85, "dustDensity":1.0,
                 "particleDensity":1.0, "asteroidDensity":1.0, "asteroidRadius":0.0025,
                 "asteroidCell":0.035, "albedo":0.62, "radialDetail":1.0,
                 "sectors":[{"startDegrees":0,"spanDegrees":360}], "seed":0, "label":"" } ]
  },
  "model": {
    "type": "proceduralUvSphere", "schemaVersion": 1,
    "radiusM": 0.10, "segments": 64, "rings": 32,
    "poleAxis": "+Y", "uvMapping": "equirectangular",
    "albedoEntry": "albedo.png", "hasRingMesh": false
  },
  "bake": {
    "recipeVersion": 1,
    "albedoWidth": 1024, "albedoHeight": 512, "albedoHash": "<sha256>",
    "iconWidth": 512, "iconHash": "<sha256>"
  },
  "size": { "tier": 5, "source": "radiusKm" }
}
```

`size` 段只存**档位**与定档依据；直径由 `BodySizeTier.diameterMOf(tier)` 派生
（两处都存必然漂移）。缺 `size` 段 = 上一版档案，按 `identity.radiusKm` 现算，
结果与新建天体相同（见 §9.1.1）。`source` 只用于以后复核"这档怎么来的"，
取 `radiusKm`（天文资料）或 `seed`（无资料时随机分档）。

### 4.2 三条硬规则

1. **颜色存 0–1 线性值**，不存 sRGB 整数 —— 避免二次转换漂移；
2. **`recipeVersion` 是常量**：`PlanetSurfaceShader` / 云层 / 色板公式任一改动必须 +1。
   接收方版本相同 → 可按配方重烘焙更高分辨率；不同 → **只读内嵌 `albedo.png`**，不动配方；
3. **`rings` 本轮只存不画**（20 cm 球加环会引入透明排序成本），字段先留，需要时打开。

### 4.3 未知扩展

- `model.type` 遇到未知值（如将来的 `"glb"`）→ **不报错**，降级为贴图球，日志一行
  `MUSICBOX: 未知模型类型=<x>，按贴图球渲染`；
- JSON 未知字段一律忽略（向前兼容）；
- 缺 `rings` 等价于无环。

---

## 5. 天体唱片文件格式

### 5.1 为什么是 `.jpg` 多义容器

需求第 3 条要求"文件在文件管理器里自带图标，图标即天体图标"。

| 方案 | 文件管理器缩略图 | 结论 |
| --- | --- | --- |
| 自研扩展名 | ❌ 通用图标 | 不满足 |
| `.m4a` + 内嵌封面 | ❌ 显示音频图标 | 不满足 |
| `.zip` | ❌ 压缩包图标 | 不满足 |
| **`.jpg` 合法封面 + 尾部追加数据** | ✅ 原生按图片解码 | **采用** |

代价（明说）：第三方音乐播放器不会把尾部音频当歌曲，相册里它看起来就是一张图
—— 这正是需求要的"其中的音乐由本项目提供解码播放"。

### 5.2 布局

```text
[0, coverLen)                     合法 JPEG 封面（以 FF D9 结束）
[coverLen, payloadEnd)            body.json | albedo.png | playback.json | tracks/NN.ext
[payloadEnd, +MANIFEST_CAP)       manifest.json（UTF-8）+ 0x00 填充，MANIFEST_CAP = 32 KiB
[+MANIFEST_CAP, +64)              footer
```

footer 固定 64 字节（小端）：

| 偏移 | 长度 | 字段 |
| --- | --- | --- |
| 0 | 8 | magic `STMBREC1` |
| 8 | 2 | `formatVersion`（当前 1） |
| 10 | 4 | `manifestOffset` |
| 14 | 4 | `manifestLength` |
| 18 | 4 | `manifestCapacity` |
| 22 | 4 | `payloadEnd` |
| 26 | 16 | `recordId`（UUID v4 原始 16 字节） |
| 42 | 16 | `originRecordId` |
| 58 | 4 | CRC32（覆盖 footer 前 58 字节 + manifest 区） |
| 62 | 2 | 保留（0） |

> 32 字节的 `contentHash` 不放 footer，放 `manifest.json`（footer 只有 64 字节，且它属于"内容描述"）。

### 5.3 `manifest.json`

```json
{
  "formatVersion": 1,
  "recordId": "<uuid>",
  "originRecordId": "<uuid>",
  "contentHash": "<sha256 hex>",
  "displayName": "火星",
  "bodyFingerprint": "<sha256 hex>",
  "cover": { "offset": 0, "length": 123456 },
  "entries": [
    { "name": "body.json",        "offset": 123456, "length": 800 },
    { "name": "albedo.png",       "offset": 124256, "length": 320000 },
    { "name": "playback.json",    "offset": 444256, "length": 300 },
    { "name": "tracks/01.mp3",    "offset": 444556, "length": 8123456,
      "title": "曲名", "durationMs": 213000 }
  ],
  "trackCount": 1,
  "mode": "PING_PONG_ALL",
  "createdAtMs": 0,
  "lineage": [
    { "action": "CREATE", "playerId": "<uuid>", "playerDisplayName": "旅行者", "atMs": 0 }
  ]
}
```

- `contentHash` = 封面字节 + 各 entry 按清单顺序拼接后的 SHA-256；
  **不随复制 / 改名 / 赠予变化**，用于"是否已拥有"与传输完整性；
- `lineage` 上限 64 条，超出丢最旧，**首条 `CREATE` 永远保留**；
- 追加一次赠予 / 替换只重写 manifest 区 + footer（原地），不重写 payload。

### 5.4 约束

| 约束 | 判据 |
| --- | --- |
| 每张唱片 ≤ 10 首 | `trackCount ∈ 1..10`；添加第 11 首当场拒绝 |
| 总大小 ≤ 500 MB | 实际写入字节累计（含封面 / 档案 / 贴图 / 清单）；超限中止并删 pending 行 |
| 唱片 ID 全局唯一 | UUID v4；生成前查库去重 |
| 每天体 ≤ 1 张在册唱片 | 库内按 `bodyFingerprint` 唯一；赠予走替换（§6.3） |
| 生成后不可改曲目 | 曲目列表只读，UI 显示"删除唱片后可编辑" |

### 5.5 写入介质

- `MediaStore.Images`，`RELATIVE_PATH = Pictures/SpaceTraveler/Records`，
  `DISPLAY_NAME = "<名称>_<id前8位>.jpg"`，`MIME_TYPE = image/jpeg`；
- `IS_PENDING = 1` → 流式写入 → `IS_PENDING = 0`；
- 不写 `Android/data`（多数文件管理器看不到）；
- 启动时清理残留 pending 行。

---

## 6. 导入与赠予

### 6.1 流程

1. 拿外部 `.jpg`（文件选择器，将来可换成局域网）；
2. `RecordImportGuard` 校验（§6.2）；
3. 在 `cacheDir/musicbox/import/<新recordId>/` 组装：封面 + payload **原样字节复制**，
   只重写 manifest 与 footer；
4. 写入 MediaStore（与自产同一目录与命名规则）；
5. 按 `bodyFingerprint` 合并到库。

### 6.2 不信任外来文件（安全边界）

| 校验 | 规则 |
| --- | --- |
| 大小 | ≤ 500 MB |
| footer | magic 正确、`formatVersion` 主版本已知 |
| offset/length | 所有 entry 在 `[0, payloadEnd)` 内且不重叠越界 |
| 清单 | ≤ 32 KiB、entry 数 ≤ 32、`trackCount ∈ 1..10` |
| entry 名 | 匹配 `^[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$`，禁 `..`、禁绝对路径、禁反斜杠 |
| 解包路径 | **不使用清单里的名字建路径**，一律用 `cacheDir/musicbox/<recordId>/tracks/<序号>.<扩展名>` |
| 哈希 | `contentHash` 与实际 payload 一致 |
| 音频 | 每个 track `MediaExtractor` 能识别出音轨；任一失败 → 整份拒绝（提示"第 N 首不支持"） |
| 贴图 | `albedo.png` 可解码、尺寸 512–2048 且高 = 宽/2 |
| 数值 | `body.json` 可解析、枚举在范围内、色值 0–1、无 NaN/Inf |

拒绝时**不写 MediaStore**，只给类型化原因 + 一行日志。

### 6.3 合并与替换

| 接收方状态 | 结果 |
| --- | --- |
| 无该天体 | 新建收藏条目，`originAvailable = false`（本机飞不到，但模型可看可播） |
| 有同 `bodyFingerprint`、无唱片 | 直接导入 |
| 有同 `bodyFingerprint`、已有唱片 | **弹确认：替换 / 取消** |
| 有同 `contentHash` | 提示"已经拥有这张唱片"，不重复导入 |

替换的**不变式**：任何时刻 `recordsOf(fingerprint).size ≤ 1`。

替换执行顺序（先落新、再删旧，任何一步失败都停在可用状态）：

| # | 动作 | 失败时 |
| --- | --- | --- |
| 1 | 完整校验 | 拒绝，什么都不写 |
| 2 | cacheDir 组装新文件 | 删目录，拒绝 |
| 3 | 写 MediaStore（pending → 完成） | 删 pending 行，拒绝（旧唱片未动） |
| 4 | 旧唱片正在播放 → 淡出 50 ms 后 stop | 记日志继续 |
| 5 | 记录旧唱片的 `slotIndex` / 轨道法线 / 公转相位（**不释放槽位**） | — |
| 6 | 删除旧 MediaStore 行 + 旧解包缓存 | **半完成窗口**：新文件在、旧未删；UI 给"重试删除 / 放弃导入"，不注册新唱片 |
| 7 | 注册新唱片（内存，不会失败） | — |
| 8 | 改回规范文件名 | 失败只影响名字 |
| 9 | 新唱片放回同一 `slotIndex`，铃铛重置到北极，**不自动播放** | — |

身份规则：

| 字段 | 自产 | 导入 |
| --- | --- | --- |
| `recordId` | 新 UUID v4 | **新 UUID v4** |
| `originRecordId` | = `recordId` | 沿用文件里的值（同一谱系） |
| `contentHash` | 写入时算 | 不变 |
| `lineage` | `[CREATE]` | 追加 `[GIFT]`；替换时追加 `[REPLACED]`（note 记旧 id） |
| `owner.playerId` | 本机 UUID（偏好项，不含设备号 / 账号 / IP） | 改成接收方 |

---

## 7. 天体唱片（平板 app）

### 7.1 布局（760 × 520 dp）

```text
┌──────────────────────┬──────────────────────────────────────────────┐
│ 附近天体：火星  [收藏] │  [添加/编辑]              [播放模式：折返循环] │
├──────────────────────┼──────────────────────────────────────────────┤
│ [图标] 火星      ✎ 👁 │  01 曲名                     03:33           │
│ [图标] 月球      ✎ 👁 │  02 ...                                      │
│ ...                  │  ─────────────────────────────────           │
│                      │  唱片：已生成 <id8> · 3 首 · 42.1 MB          │
│                      │  [召唤天体唱片机]             [生成/删除唱片] │
└──────────────────────┴──────────────────────────────────────────────┘
```

> 左列顶行「附近天体：X · 离地 h · [收藏]」**2026-12-09 已实现**（O1，见 §3.1.1 与
> [`changes/2026-12-09-musicbox-nearby-collect-entry.md`](../changes/2026-12-09-musicbox-nearby-collect-entry.md)）：
> 只在该天体**可收藏**时出现，收藏后原地换成「已收藏」。
> 右下「召唤天体唱片机」仍未做（O2；当前玩家召唤入口在 hud-4）。

### 7.2 列表项状态

| 状态 | 眼睛图标 | 点眼睛 |
| --- | --- | --- |
| `IN_LIBRARY` | 闭 | 打开全息（若已有别的全息，旧的立即闭眼） |
| `HOLOGRAM` | 睁 | 关闭全息 |
| `TAKEN` | 闭 / 禁用 | 提示"在天体已拾取，放回平板后会重新出现" |
| `IN_PLAYER` | 禁用 | 提示"在天体唱片机中" |

> **现状（2026-12-08）**：四态由 `MusicBoxPreviewState` 表达，`MusicBoxPanelAdapter` 按
> "全息 > 已拾取 > 在天体唱片机上"的顺序算出每一行该画哪一种，界面据此把"必被拒"的两态
> 眼睛变灰；点了仍然给一行拒因（状态栏），不做成"点了没反应"。

### 7.3 全息（同一时间只允许 1 颗）

- 位置：平板屏幕中心 + 屏幕正面法线 × **0.40 m**（球心）；
- 尺寸：直径 **0.20 m**（需求"20 cm"）；
- 光束锥：锥尖在屏幕中心、锥底罩住球体近侧，半透明加色，锥尖高 alpha 锥底低；
- 打开：球体 0.2 → 1.0 缩放（0.35 s）+ 光束淡入；
- 关闭：反向，全息球归还库；
- 排除规则：`IN_PLAYER` 的天体不能开全息（同一颗不能同时在两个装置里）。

### 7.4 抓握与脱离

| 项 | 值 |
| --- | --- |
| 抓握模式 | `GrabMode.INSTANT`（握拳 + 与球重叠当帧抓住） |
| 脱离阈值 | 球心偏离原位 **≥ 0.05 m**（需求"5cm"）即当帧脱离 |
| 脱离后 | 光束关闭；材质从全息半透明切实体；成为独立 Stage 实体 |
| 松手 | 偏离 < 5 cm → 弹回原位；≥ 5 cm → 停在松手位置 |
| 放回 | app 正打开 + 松手位置在某个槽位 0.12 m 内且位于平板正面半球 → 重新吸附为全息 |
| 拿走 | 全息显示区显示 HUD 文本「天体已拾取」 |

> **现状（2026-12-08）**：以上五条全部落地在 `MusicBoxSystem.hologramHandGrab` /
> `hologramHandDrag` / `finishHologramGrab`；脱离时材质从`全息加色半透明`切到
> `实体不透明无光照`（`MusicBoxHologramRig.detachedMaterial`）。模拟器已验证（`cabin hand`）：
> 4 cm 不脱离、10 cm 脱离为 `TAKEN`、松手在槽位 0.12 m 内重新吸附、手在 1 m 外握拳不误抓。
> 真机手感（5 cm 阈值是否"一抖就掉"）待真机。

### 7.5 添加音乐文件

**必须走应用内列表，不许拉外部 Activity**（2026-12-08 实测，[BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md)）：
从 Stage 的平台桩 Activity（`SpatialStubActivity`）里 `startActivityForResult(ACTION_OPEN_DOCUMENT)`
会让桩 Activity `onPause → onStop`，平台随之销毁 Stage 的窗口面并把用户送回桌面
（`destroySurface … activityStopped` / `reason reuseOrNewTask returnToHome`）—— 整个空间场景被拆掉重装，
玩家看到的就是"app 闪退"。

现行流程：

1. 点「＋ 添加音乐」→ 判 `READ_MEDIA_AUDIO`（Android 12 及以下 `READ_EXTERNAL_STORAGE`）；
   没权限就弹运行时授权（与房间扫描的 `SPATIAL_DATA` 同一条路：系统弹窗只**暂停**、不停 Stage）；
2. 授权后在后台查询全部可读的非空音频（`IS_MUSIC != 0 OR DURATION > 0`），每次进入选歌页只查一次。
3. 由 `VOLUME_NAME` 和 `RELATIVE_PATH` 构建目录。点文件夹逐级进入，↑ 返回上级，/ 返回根目录。
   搜索只看本层文件名，忽略大小写，空格分隔的片段须全部命中。未被索引或没有可读音频的目录不显示。
4. 点一首 → `content://media/external/audio/media/<id>` 直接进草稿
   （与调试通道 `music addtrack <天体> <路径>` 汇入同一个 `TrackCandidate` 校验：
   `MediaMetadataRetriever` 取时长、`MediaExtractor` 校验音轨、上限 10 首 / 500 MB）。

失败分支：没权限 → 只显示授权按钮（**不**显示"本机没有音乐"，缺权限时查询会安静返回 0 行）；
授权了但库里为空 → 提示把音频放进 `Music` 目录或先下载。

### 7.6 设置项

| 项 | 键 | 默认 |
| --- | --- | --- |
| 中心乐器 | `musicbox.instrument` | `PIANO` |

取值只有 `piano` / `pipa`；归一化在 `MusicBoxInstrument.normalize`（大小写、空格、未知值一律回落钢琴）。
落盘由 `settings/MusicBoxSettings` 独占写入，`MusicBoxSystem.instrument` 只是它的只读代理。
设置页「天体唱片机」组（仅 `MusicBoxFeature.ENABLED` 时显示）两行单选项，切换即调
`MusicBoxSystem.setInstrument`：已召唤则立刻重建乐器实体，未召唤则下次召唤生效。

### 7.7 生成进度与贴图缓存

生成一张唱片由 `MusicBoxRecordStore.build(onStage)` 按
`PREPARING → BAKING_ALBEDO → BAKING_COVER → READING_SOURCE → WRITING → VERIFYING`
逐段回调；`MusicBoxSystem` 把阶段翻成 `lastBuildMessage`（"生成中…（烘焙星球表面，最慢的一步）"
等），并只在**该天体仍在生成**时更新，避免最后一段晚于"已生成"落地。

贴图缓存（`adapter/BodyBakeCache`）按
`SHA-256(缓存格式版本 | 产物种类 | 配方版本 | 宽 | 高 | 外观 JSON)` 存**编码后的字节**：

| 项 | 值 |
| --- | --- |
| 目录 | `filesDir/musicbox/bake/`（与唱片目录分开） |
| 文件 | `albedo-<key>.png` / `icon-<key>.jpg` |
| 命中 | 直接读字节嵌入容器，不解码、不重烘 |
| 未命中 | 烘焙 → 写 `.tmp` → rename；写失败只记警告，仍返回本次字节 |
| 坏缓存 | 空文件 / 读失败 → 删除并重烘 |
| 淘汰 | 按修改时间保留最新 **32** 个（反照率 + 封面共用预算，约 30–60 MB） |

缓存是加速手段，不是正确性前提：目录不可写、文件读坏都只会让这一张变慢。

---

## 8. 天体唱片机（舱内装置）

### 8.1 召唤

| 项 | 值 |
| --- | --- |
| 触发 | **玩家 hud-4「天体唱片机」**（2026-12-09，替换原「天文望远镜」一行）：点一下召唤，再点收起。天体唱片 app 右下按钮仍未做。调试指令 `music summon` / `music dismiss` 保留 |
| 位置（hud-4 / 调试） | 玩家脚下为原点，前方 **1.6 m**，中心高度 **1.2 m** |
| 位置（商城「取出」，2026-12-11 15:0x 起） | **平板旁边 `TURNTABLE` 格**：横向 +0.86 m、朝玩家 +0.06 m，球心高度 = 平板中心高度（`placement/StoreDeployAnchor`）；与花 / 栖杆一样"落在平板附近、与平板同高" |
| 房间夹取 | 有房间扫描 → 夹在可用地面范围内；无 → 用默认前方（商城路径不夹取：落点由平板帧算） |
| 碰撞 | 不做（全息装置），允许与舱壁 / 家具重叠 |
| 收起 | 停止音频、取消焦点、全部缩回**各自档位**（1–6 cm）、隐藏整套实体；**轨道分配保留** |

> 商城路径的存在形式：`StoreHost.deployTurntableSkin` → `PortholeEditorHost.deployRecordPlayer(true, anchor)` →
> `MusicBoxSystem.summonAt(pointM)`。`summonAt` 与 `summon(eye, forward)` 共用同一段"已在场则挪位置、
> 不在场则建实体"的逻辑 —— 两入口的差别只有落点，不是两套机器。

### 8.2 几何常量

```text
CORE_RADIUS_M        = 0.10   核心乐器装进直径 20 cm 球
ORBIT_BASE_RADIUS_M  = 0.20   最内轨道（与核心球相切）
ORBIT_RADIUS_STEP_M  = 0.11   相邻轨道半径差（需求）
ORBIT_SLOT_COUNT     = 12     最多 12 条（需求）
ORBIT_OUTER_R        = 0.20 + 11 × 0.11 = 1.41
BOUNDARY_RADIUS_M    = 1.41 + 0.11 = 1.52   逻辑边界球
ORBIT_PLANE_STEP_DEG = 1.0    轨道面量化步长（需求）
```

第 0 轨与核心球**相切**（0.10 + 0.10 = 0.20），核心 90% 是空气，相切不可见；
按需求"不碰撞"，不做修正。

### 8.3 放置（释放入轨）

**落哪一轨只看松手点到核心的距离**（2026-12-08 负责人定）：取最近的**空闲**轨道球面；
松手点先在原地出现，再用 ease-out 三次曲线 0.7 s 内缓入到那条轨道半径 ——
玩家看得见"自己飞过去"，不会瞬移。

```text
rel   = releasePoint − center
r     = |rel|
slot  = clamp(round((r − R0) / STEP), 0, 11)
        若该槽被占 → 从该槽向两侧交替找最近的空槽；全满 → 拒绝并提示"轨道已满"
        （不接受外部指定槽位：松手在 0.9 m 却插进内圈会让玩家以为吸附坏了）
n_raw = normalize(rel × v)                 // v = 松手速度
若 |rel × v| < 阈值：退化为"含 rel 与世界上方向"的平面；再退化则用前方向
规范 n.y ≥ 0（同一平面的两种法线等价）
θ = acos(clamp(n.y, −1, 1)) → θq = round(θ / 1°) × 1°
φ = atan2(n.z, n.x)         → φq = round(φ / 1°) × 1°
n = (sinθq·cosφq, cosθq, sinθq·sinφq)
tangent = normalize(n × rel)
方向 sign = dot(v, tangent) ≥ 0 ? +1 : −1
若 |dot(v, tangent)| 很小（完全静止 / 纯径向推）
  → 用 hash(recordId, bodyId) 定方向（同一张唱片同一位置可复现）
相位 φ0 = atan2(dot(rel, b2), dot(rel, b1))，b1/b2 为平面内正交基
```

半径过渡（`OrbitKinematics.placementTransitRadiusM`）：

```text
progress = clamp(t / 0.7 s, 0, 1)
eased    = 1 − (1 − progress)³
radius(t)= r + (slotRadius − r) × eased
```

#### 从平板手动上轨（2026-12-14）

制作完成、点击列表行、召唤唱片机都不会自动分配新轨道。用眼睛图标打开全息球，
手与球心距离在 6 cm 内且握拳就能抓取，也支持先握拳再靠近。仅做成唱片的天体可以取走。
距全息槽中心达到 5 cm 时实体脱离。放在边界外的独立实体可重新抓起，放回平板或移入轨道。

松手时使用握持期间最后的球心和推动速度。为覆盖松手去抖，重复相同位置最多保留 300 ms
的运动速度，停稳后按静止处理。上轨后平板全息位置显示「唱片已拿取」。

每次上轨和换轨按唱片 ID 保存半径、轨道法线、面内基向量、公转方向和相位。
关闭唱片机时更新相位。异常终止后恢复最近一次保存的相位。召唤时只恢复有有效轨道记录的唱片。
旧版本未保存玩家的放置记录，升级后已有唱片留在收藏库，需手动上轨。

**模拟器已验证（2026-12-14）**。用 `tablet music` 和 `music eye 灰原` 打开预览，
以 `cabin hand` 注入握拳和张开，走手势分类和产品抓握路径。用 `music pose`、`music info`、
`music orbits` 回读，槽位序号从 0 开始。

| 操作 | 模拟器读数 |
| --- | --- |
| 唱片机已召唤，生成 4 张演示唱片 | 收藏 4 张，轨道 0 条 |
| 先握拳再移入球心，横移约 3.7 cm、再到约 10.7 cm | 前者仍为全息，后者已拾取 |
| 放置灰原后关闭重召，再重启进程并召唤 | 仅恢复槽位 3，半径 0.53 m，法线 (0.18, 0.97, −0.16)，负向公转 |
| 选中后抓取换轨，再拿出边界收回，重启进程并召唤 | 换至槽位 5、半径 0.75 m，收回后 4 张收藏仍在，12 条环全部关闭 |
| 再从平板抓取，在核心左侧向上推动松手 | 速度 (0, 2.86, 0) m/s，槽位 3，法线 (0.02, 0, −1.00)，正向公转 |

未验证真机手感和实体手指点击平板眼睛图标。

#### 重新抓取已选中的唱片（2026-12-14）

握拳命中放大的球体时，若未命中铃铛，停播并抓取，保留手与球心的偏移。握持期间保留原槽，
丢失追踪时回原轨。以最后一帧握持时的球心和速度决定松手结果。

- 边界内重新选最近空槽，原槽也可用。沿用 1° 量化和半径缓入。
- 边界外收回平板，释放槽位，保留唱片文件。删除相应的轨道记录，重启也不会自动上轨。

### 8.4 轨道线（环）

| 项 | 值 | 说明 |
| --- | --- | --- |
| 几何 | 单位环网格按槽半径缩放 | 线宽恒定，不随半径变粗 |
| 线宽 | 1.6 mm（总宽） | 需求"更细"，原来 5 mm |
| 材质 | 灰白 `(0.84, 0.86, 0.90)`、`BlendingMode.TRANSPARENT`、不透明度 0.42 | 半透明细灰线；不用加色（重叠处会发白像在发光） |
| 朝向 | `quatFromTo(+Y, plane.normal)` | 环与天体的**实际轨迹共面**，不是 12 个水平环 |
| 可见性 | 只有**有唱片**的槽显示 | 空环会被误读成"那里有条能放的轨道" |

平台回读：`music orbits` 打印每槽的 `on / 半径 / 环法线`（法线由
`TransformComponent.quaternion` 把 `+Y` 转出来，不是本模块自己的期望值）。

### 8.5 运动

| 运动 | 角速度 |
| --- | --- |
| 公转 | 最内轨 `0.15 rad/s`（≈8.6°/s，约 42 s 一圈），随半径按 `r^0.75` 衰减（不做开普勒） |
| 空闲自转 | `20°/s`（`SPIN_RAD_PER_SECOND = 0.35 rad/s`） |
| 播放自转 | `360° / 当前曲目时长` |
| 铃铛被拿起 / HUD 带显示 | 自转暂停、**公转暂停** |
| `ARMED` / `SWITCHING`（起播前 2 s / 切歌 2 s） | 自转暂停、**公转继续** |
| **焦点冻结**（被选中放大、且不在播放） | **自转暂停**；公转不停（2026-12-12 改） |

> **2026-12-11 新增：焦点冻结**（用户 2026-12-11 反馈第 1 条「被掐捏选中的天体唱片暂停自转和公转，方便设置音乐」）
>
> - 判据只有一个纯函数：`recordId == 焦点唱片 && 状态 != PLAYING`（`SelectionFreeze.isFrozen`）。
> - `PLAYING` 不冻结：此时铃铛在带上、天体转动就是"播放进度"的视觉表达，停住会让播放看起来卡死。
> - 未被选中的缩略唱片仍按本表公转 —— 它们不是操作对象；冻结只针对"玩家正对着操作的那一颗"。
> - 为什么设计原来没写：§8.5 只覆盖了"铃铛被拿起"与"起播前"，没有覆盖"选中放大后玩家对着它设音乐"这个场景。

> **2026-12-12 修订（需求 6，用户原话）**：「公转停转，仅在铃铛被拿起时；自转停转，在铃铛被拿起时，
> 或者当前歌曲播放完毕自动切歌时；即铃铛被捏起时，自转公转皆暂停等待操作；音乐自动切歌时，
> 自转停止，等待铃铛位移到新歌条带上，但是公转不停」。
>
> 于是"焦点冻结"拆成两条**独立**判据（都在 `SelectionFreeze`）：
>
> | 判据 | 函数 | 口径 |
> | --- | --- | --- |
> | 自转 | `isFrozen(recordId, focused, state)` | 焦点唱片且 `state != PLAYING`（沿用 2026-12-11） |
> | 公转 | `freezesOrbit(recordId, focused, bellGrabbed)` | 焦点唱片且**铃铛在手里** |
>
> 公转不再复用 `isFrozen`：复用会把"选中即停公转"带回来，而自动切歌时公转必须继续
> （铃铛要沿轨道飞到新歌的带上）。`ARMED` 期间铃铛已放上带、等待 2 s 起播，公转同样继续。


> 2026-12-08：负责人反馈公转"过快"，定为原值（0.45 rad/s）的 **1/3**；外轨衰减沿用
> `r^0.75`，最外轨约 3 分钟一圈（真开普勒的 `r^1.5` 会让外圈像静止）。
>
> 2026-12-11 订正两处（原表写的是 `10°/s`）：
> ① 空闲自转口径改成 **20°/s** —— 这是 2026-12-08 起实现里实际落地的值（`0.35 rad/s`），
> 原表 10°/s 从未生效；3.5 cm 缩略球在 10°/s 下几乎看不出在转。
> ② 「播放自转」的前提补成**音频真的在响**（`AudioPlayerController.isPlaying()`）：
> 播放器建好但没出声时进度恒 0，若照旧按进度驱动会把天体**贴死在 0°**，
> 看起来就是"唱片不会转"（2026-12-11 用户报）。判据落成纯函数 `PlaybackSpin.nextSpinRad`，
> 见 [`changes/2026-12-11-musicbox-bell-and-record-spin.md`](../changes/2026-12-11-musicbox-bell-and-record-spin.md)。

### 8.6 中心乐器

| 项 | 钢琴（去琴凳） | 琵琶 |
| --- | --- | --- |
| 三角面 | 15,606（6 网格） | 19,534（1 网格） |
| 顶点级包围球球心（模型局部） | `(0.000, +0.9071, −0.2850)` | `(−0.0001, +0.0030, −0.0014)` |
| 包围球半径 | 1.3187 | 0.9572 |
| 缩放（装进 R=0.10） | **0.0758** | **0.1045** |
| 缩放后尺寸 | 0.115 × 0.137 × 0.138 m | 0.076 × 0.199 × 0.030 m |
| 锚点补偿 | `localPosition = (0, −0.9071, +0.2850)` | 可忽略（≤3 mm） |
| 琴凳 | `findEntity("grand-piano_bench").isEnabled = false` | 无 |
| 姿态 | 键盘 +Z 朝玩家 | 绕 X 轴 −12°（后仰，绕球心转，不改半径） |

**锚点必须是包围球球心**，因为它是公转圆心：直接用原点会让行星绕着"琴脚底下"转。

抓握：

| 项 | 值 |
| --- | --- |
| 模式 | `GrabMode.INSTANT` |
| 命中 | 掌心到锚点 ≤ `CORE_RADIUS_M + 0.03 = 0.13` |
| 平移 | 跟掌心 + 偏移；限制在召唤原点 **1.2 m** 内 |
| 旋转 | 跟手腕，**1° 步进量化**（复用 `GrabRotation`），**不进轨道计算** |
| 松手 | 停在当前位姿 |

> **现状（2026-12-08）**：以上全部落地在 `musicbox/grab/InstrumentGrab.kt`（纯状态机，9 条 JVM 单测），
> 姿态只写到 `corePivot`（`MusicBoxTurntableRig.setInstrumentRotation`），轨道根节点只平移 ——
> 这样抓着乐器转手腕时行星北极仍竖直。抓着乐器期间**绕过** 1 s 延迟跟随器（`CenterFollower`），
> 松手那帧 `follower.reset(centerM)`。模拟器已验证（`cabin hand` 读数，见任务表 C11）；
> 真人手部手感待真机。

### 8.7 跟随（1 s 延迟 + 加速-匀速-减速）

天体与轨道跟随一个"延迟锚点" `A`，不是直接跟中心模型：

```text
target = centerPosition(t − 1.0 s)
d      = target − A
v      = min(v + a_accel·dt, min(V_MAX, sqrt(2·a_decel·|d|)))
A     += normalize(d) · v · dt
```

- `V_MAX = 0.60 m/s`、`a_accel = 1.20 m/s²`、`a_decel = 0.90 m/s²`；
- 先加速、再匀速、再减速，**不过冲**（`sqrt(2·a·d)` 的制动曲线）；
- 中心模型旋转**不进入**该公式（需求第 8 条）。

### 8.8 边界球

只做逻辑范围，不画实体球；画一圈很淡的赤道提示环帮助玩家判断"推到哪算进"。

---

## 9. 播放（铃铛）

### 9.1 唱片在天体唱片机里的两种尺度

| 状态 | 直径 | 网格 |
| --- | --- | --- |
| 缩略 | **1–6 cm，按尺寸档位**（见 §9.1.1） | 24 × 12 段贴图球 + 一圈淡自发光环（半径 2 cm） |
| 放大 | **0.20 m**（与档位无关） | 64 × 32 段贴图球 |

缩略球按档位最大 6 cm，最小 1 cm；命中半径按**该档位的实际直径**放宽（≥ 2.5 cm 下限保证可点）。
选中 / 放大 / 播放时**一律 20 cm**（负责人 2026-12-08 复述：档位只管"收起"时的缩略大小）。

#### 9.1.1 尺寸档位（11 档，1 cm → 6 cm）

| 档 | 直径 | 代表天体（半径） |
| --- | --- | --- |
| 0 | 1.0 cm | 彗核 / 小行星（0.5 km） |
| 1 | 1.5 cm | 小卫星（5 km） |
| 2 | 2.0 cm | 大彗星核（50 km） |
| 3 | 2.5 cm | 谷神星级矮行星（300 km） |
| 4 | 3.0 cm | 月球 / 水星（1 500 km） |
| 5 | 3.5 cm | 地球 / 金星 / 火星（6 371 km） |
| 6 | 4.0 cm | 天王星 / 海王星（25 000 km） |
| 7 | 4.5 cm | 土星 / 木星（70 000 km） |
| 8 | 5.0 cm | 褐矮星（150 000 km） |
| 9 | 5.5 cm | 红矮星（350 000 km） |
| 10 | 6.0 cm | 太阳（700 000 km） |

- 公式：`D(tier) = 0.010 m + tier × 0.005 m`（`tier ∈ 0..10`）。
- 定档：`BodySizeTier.estimate(radiusKm, seed)`
  - 半径可用 → 与锚点在 `log10(radius)` 上取中点判档（等价于按体积的立方根）；
  - 半径非法 / 缺失 → 按 `seedOf(fingerprint)` 的 FNV-1a 64 哈希取模分档（同一颗天体永远同一档）。
- 持久化：`body.json` 的 `size { tier, source }` 段。只存档位（直径由档位派生），
  老档案缺该段时按半径现算，与新建天体同一条纯函数。
- 唯一判据：`BodySizeTier.displayDiameterM(focused, thumbnailDiameterM)` ——
  收起按档位、放大恒 20 cm，渲染层不写第二份 `if`。

### 9.2 焦点（全局唯一）

同一时间**最多一张**唱片处于 `SELECTED / ARMED / PLAYING / SWITCHING`；其余保持各自档位的缩略尺寸。

> **依据**：原话允许"多颗同时放大"，2026-12-08 开发人员拍板保留单焦点（单控制手仲裁下多焦点会互相抢手）。
> 凭证见 [`changes/2026-12-08-record-player-scope-decisions.md`](../changes/2026-12-08-record-player-scope-decisions.md) §2.2。

选中新唱片时旧唱片让位：

1. 若在播放 → 50 ms 淡出后 `stop()`（避免爆音）；
2. 铃铛先消失；
3. **立即**从 20 cm 缩回**自己的档位**（1–6 cm；0.1–0.15 s 动画），**不等 10 秒**；
4. 新唱片放大，铃铛出现在北极；
5. 新唱片计时 = 现在 + 10 s。

### 9.3 倒计时

| 状态 | 计时 |
| --- | --- |
| `SELECTED`（已放大、未播放、铃铛未被拿起） | 10 s 后缩回 |
| 铃铛被拿起 | 每帧刷新，不计时 |
| 铃铛松手但没放上有效带 | 从松手时刻重新计 10 s |
| `PLAYING` | **暂停计时，保持 20 cm** |
| 播放中拿起铃铛 | 停止播放，铃铛回北极，从此刻计 10 s |
| 播放中被新唱片顶掉 | 立即停止 + 立即缩回（不等 10 s） |
| 收起天体唱片机（关闭） | 停止 + 取消焦点 + 立即缩回 |

### 9.4 铃铛

| 项 | 值 |
| --- | --- |
| 资产 | `asset://props/bell/handbell_crystal_v1.glb`（6,000 面） |
| 铃口实测外径 | **0.1226 m**（底部 30 mm 内最大水平半径 0.0613 × 2） |
| 目标铃口外径 | **0.020 m**（需求"底部圆形直径 2 cm"） |
| 缩放 | **0.1631**（= 0.020 / 0.1226） |
| 缩放后尺寸 | 铃口 Ø 2.00 cm、总高 3.26 cm、铃体高 1.44 cm |
| 原点 | 资产已把底面圆心放在原点（y = 0、XZ 居中）→ 吸附零补偿 |
| 静止悬挂 | 铃底距表面 **5 mm**（视觉浮着，但低于拿起阈值） |
| 拿起阈值 | 铃底距表面 **> 10 mm** |
| 捏取命中球 | 半径 **0.020 m**，球心在铃底上方 **0.0072 m**（铃体中点） |
| 挂载层级 | 挂**未缩放**的父节点（缩放只来自 0.1631 这一处） |
| 消失/出现 | 缩放时先消失铃铛；放大时总从北极出现 |

判定顺序：**先判铃铛命中球**，未被吃掉的手势才交给天体点选/抓握（铃底离球面只 5 mm）。

> **现状（2026-12-08）**：`MusicBoxSystem.feedHand` 里「全息球 → 铃铛 → 中心乐器」的判定顺序已落地，
> 手捏半径 0.06 m（`HAND_PICK_RADIUS_M`，比视觉命中球大，补偿追踪抖动）。模拟器已验证
> 两条分支：落带 → `铃铛吸附 赤砂 带=1 纬度=53.5° 起点=7%` 并开始播放；落空 →
> `松手没吸到带 lat=14.6°` 且铃底回到北极（`music orbits` 读数复算）。真机手感待真机。
>
> **2026-12-11 补两条口径**（来源：用户报「没有看到铃铛 / 唱片无自转」，见
> [`bugs/BUG-0364`](../bugs/BUG-0364-musicbox-bell-hidden-and-record-no-spin.md)）：
>
> 1. **铃铛只出现在"放大"的唱片上**（§9.1），所以**必须先有"用手点选唱片"这条入口**，
>    否则玩家永远走不到铃铛这一步。判定在 `PickRecord` 之前、`feedHand` 的"还没选中任何唱片"分支：
>    捏合 / 握拳落在缩略唱片命中半径内即 `select()`（纯函数 `RecordPick.nearest`）。
> 2. **可见性与自转都要有平台回读**：`music orbits` 的焦点行打印 `铃=显示/隐藏`
>    （读 `Entity.enabled`）与 `自转=N°`（读 `TransformComponent.quaternion`）；
>    `music info` 额外打印 `hand=`（本帧判定用的掌心点）。
>    只读 `hasBell` / 记账的 `spinRad` 会把"实体在树里但没画"误判成"已显示"。

### 9.5 球面 HUD 带

天体半径 `R = 0.10`，赤道上下各 5 条，每条弧宽 **0.02 m**：

| 带序 | 距赤道弧长 | 纬度 |
| --- | --- | --- |
| 1 | 1 cm | 5.74° |
| 2 | 3 cm | 17.46° |
| 3 | 5 cm | 30.00° |
| 4 | 7 cm | 44.43° |
| 5 | 9 cm | 64.16° |

- 北半球 1–5，南半球 6–10；播放列表顺序从上到下；
- 每条带是一圈球面网格，UV 横向重复曲名，绕极轴缓慢旋转 = 文字沿纬线滚动；
- 无曲目的带显示暗色"—"，铃铛放上去无效；
- **2026-12-12 起可见性分三档**（需求 5：「音乐播放时，条带分界线隐藏，仅显示当前条带的播放进度颜色填充，
  以及当前条带上的音乐名称」）：

| 时刻 | 显示什么 |
| --- | --- |
| 铃铛在手里（挑带） | 十条带全显，含分界线（这是"选区"视图） |
| 铃铛放上带 / 播放中 / 等 2 s 起播 | **只显示当前那一条**（分界线消失）+ 该带的进度填色；其它带的曲名不显示 |
| 缩回 / 放回北极 | 全隐 |

> 实现：`MusicBoxTurntableRig.setBandsSolo(bandIndex)` / `setBandsVisible(false)`；
> 进度填色是独立的球面带弧实体（`setBandProgress`），材质为极淡半透明绿
> （`rgb(0.36, 0.95, 0.55)`、不透明度 0.18、`depthWrite = false`）。

> **2026-12-11 订正几何口径**（用户反馈第 2 条「音乐名称所在的环带面应该与天体球面相切」；
> 缺陷记录 [`BUG-0368`](../bugs/BUG-0368-musicbox-band-and-bell-occluded-by-body.md)）：
>
> 「球面网格」必须真的按球坐标生成，**不能用平面圆环摆高度拼出来**。
>
> | 项 | 旧实现（错） | 现行实现 |
> | --- | --- | --- |
> | 几何 | 水平平面圆环（法线 `+Y`），摆到 `y = R·cos polar`、径向缩放 `R·sin polar` | 球面带：两条边界纬线 `[polarCenter ± width/2]` 之间的一段球面，法线 = 球面方向 |
> | 极区后果 | 环面与球面斜交，内半宽切进球体 ⇒ 曲名看不见 | 任一顶点半径恒为 `SURFACE_LIFT`，永远在球外 |
> | 带宽 | 世界米制 2 cm，再除半径换成平面半宽 | 角宽 `widthRad = 0.02 / R`（`PlaybackBell.bandWidthRadians()`） |
> | 表面抬升 | 无（与球面共面 ⇒ 共面闪烁） | `SURFACE_LIFT = 1.004`（0.10 m 球上 0.4 mm） |
> | 位置 | `球心 + (0, 高度, 0)` | **只写球心**（极角已在顶点里，再叠高度就会离开球面） |
>
> 判据：`SphericalBandGeometryTest` 断言"任一顶点半径 = 1.004（> 1）"与"三角形朝外"。

### 9.6 放置、起点与搓唱片（2026-12-12 重写）

```text
latitude   = 带中心纬度（吸附判据：|铃底纬度 − 带纬| ≤ 带弧半宽 = 1 cm 弧长）
longitude  = 铃底圆心在天体本地（= 盘面）的经度（+X 为 0°，绕 +Y 增加）
```

松手以最后一帧持铃时的铃底为准，避免掐捏结束后改用掌心或另一只手。

**落点即播放位置**：铃铛放上某条带时，落点经度就是这首歌的**起点经度** `λ₀`，从 0 开始播。
这与旧口径（"铃铛固定吸到当前自转相位"）不同 —— 旧口径下玩家放到哪里都一样，
表现为"放置铃铛的位置是固定的，导致播放不顺利"（用户 2026-12-12 反馈第 4 条）。

| 落点 | 结果 |
| --- | --- |
| 第一次落到某条带 / 落到**别的**歌的带 | `λ₀ = 落点经度`，进度清零，从落点起播；旧歌的起点与进度作废 |
| 落到**同一条**带（同一首） | 按落点反算进度 `p = wrap(λ₀ − λ_drop) / 2π`，音频跳到该进度（搓唱片 / 快进） |
| 放回北极 / 没吸到带 | 起点与进度**清除**（`clearSongStart`），填色消失 |

纯函数：`PlayheadMath.progressAtDrop` / `needleLongitudeRad` / `fillStartLongitudeRad`
（JVM 用例 `PlayheadMathTest`）。环绕统一归一到 `[0, 2π)`，跨 0° 不得算出负进度。

### 9.7 自转、唱针与进度填色

```text
自转基准 θ₀    = 落带时自转角 − 2π · 落带进度
自转角 θ(t)   = θ₀ + 2π · p(t)                     p = 音频进度（1 圈 = 整首播完）
唱针本地经度  = λ₀ − 2π · p                   铃铛世界固定 ⇒ 相对盘面反向走
填色弧        = [唱针, λ₀]，扫角 = 2π · p
```

- 铃铛是**唱针**：放上带之后世界位置固定，天体自转，盘面从它下面走过去；
- 因为 `θ = 2πp`，唱针折到世界系恒等于 `λ₀` —— 观感是"填色从铃铛一侧沿带长出去"，
  而不是"铃铛沿着带爬"；
- 填色弧几何写在盘面本地经度里，转速取 `自转 + 带文字滚动`（`setPlayArcSpin`），
  所以调参不会让弧与铃铛错位；
- 铃铛随**公转**走（每帧 `trackBellWithBody`），不随自转；
- 音频结束时 `p` 到 1：单曲循环 → 归 0 继续；随机 / 折返 → `SWITCHING`（见 §9.8）。

### 9.8 三种播放模式

| 模式 | 到达 360° | 动画 |
| --- | --- | --- |
| 单曲循环 | 音频无缝 loop，天体继续转 | 无 |
| 随机 | 随机下一首（不立即重复当前） | 停转 2 s + 铃铛滑到新纬度 |
| 全部循环（折返） | `1→2→3→4→5→4→3→2→1→2…` | 同上 |

折返实现：

```text
index = 0, direction = +1
next: if (index + direction) 越界 → direction = −direction; index += direction
```

切歌动画：停止音频 → 天体停转 2 s（**公转不停**，2026-12-12 需求 6）→ 铃铛滑到目标带、
局部经度归 0（= 新歌起点）→ 新曲目从 0 开始 → 恢复自转。

### 9.9 状态机

```text
IDLE ──铃铛放上有效带──▶ ARMED(2s) ──▶ PLAYING
                                        ├─单曲循环：持续
                                        ├─随机/折返：到 360° ─▶ SWITCHING(2s) ─▶ PLAYING
                                        └─外部停止 ─▶ STOPPED(10s) ─▶ 缩回自己的档位
```

### 9.10 空间音频（需求第 9 条）

- 每个唱片天体实体挂 `ObjectAudioComponent`：
  `volume = 1.0`、全向 directivity、`distanceAttenuationMode = INVERSE_SQUARED`；
- `entity.playAudio(audioResource)` → 声源在天体中心（即天体内部）；
- 音频从唱片文件按 offset/length 解包到 `cacheDir/musicbox/<recordId>/tracks/NN.ext`，
  再 `AudioResource.load(name, path, FROM_STORAGE)`；
- 格式不支持 `AudioResource` 时降级：`MediaExtractor + MediaCodec` 解 PCM →
  `entity.playAudioStream(...)`，仍保持声源在天体内部；
- 全局同时只有一个 `AudioPlayerController` 在响（`PlaybackArbiter`）。

---

## 10. 材质：水晶三级降级

三件资产都是同一套水晶（`transmission 0.68` / `volume 0.15` / `ior 1.55` /
`clearcoat 1.0/0.03` / `iridescence 0.35`），设备端观感**未验证**。
按 `gpu-dual-path.mdc` 做三级，**只在组合根选**：

| 档 | 材质 | 何时用 |
| --- | --- | --- |
| A（默认） | 资产自带 | 设备实测能出画就用 |
| B | `UnlitMaterial`：淡青底 + `opacity 0.55` | A 变成"看不见 / 全黑 / 纯白噪音" |
| C | PBR 无透射：`rough 0.06` / `metallic 0` / 淡青 baseColor | B 的透明排序也出问题 |

覆盖方式：`model.getComponent<ModelComponent>()?.materials?.set(i, mat)`，逐槽覆盖，不重建实体。
调试指令 `music material auto|unlit|pbr`。

已知观感事实（接受，不改材质）：透明中心模型与缩略行星（1–6 cm）会有排序串色 —— 行星转到模型背后
会被水晶压暗，这是透明渲染的固有限制。

> **2026-12-11 补充约束：天体（唱片球）材质必须 `setDepthTest(true)`**
>
> 天体是**不透明**的，`depthWrite(true)` 之外还必须参与深度测试。平台在 `depthTest(false)`
> 时既不比较也不写深度，"球体 / 铃铛 / 曲名带"之间的覆盖关系会退化成交付顺序 ——
> 某些视角下球体会把贴在表面外 5 mm 的铃铛整块盖掉（用户反馈第 3 条）。
> 全息**预览**球另用加法半透明材质，按设计不测深度，两者不要混用。
> 详见 [`BUG-0368`](../bugs/BUG-0368-musicbox-band-and-bell-occluded-by-body.md)。

---

## 11. 依赖顺序

```text
收藏（§3）─▶ 档案（§4）─▶ 唱片文件（§5）─▶ 导入/赠予（§6）
                 │
                 ├─▶ 平板 app（§7）─▶ 全息（§7.3/7.4）
                 │
                 └─▶ 天体唱片机（§8）─▶ 铃铛播放（§9）─▶ 空间音频（§9.10）
```

### 11.1 调试后门（`music` 动词，受 `MusicBoxFeature.ENABLED` 守卫）

| 指令 | 作用 |
| --- | --- |
| `music summon` / `dismiss` | 召唤 / 收起天体唱片机（保留轨道分配） |
| `music demo` | 在平板生成 4 张演示唱片，供手动上轨测试 |
| `music play <id前缀>` / `stop` | 播放 / 停止指定唱片 |
| `music instrument piano\|pipa` | 切中心乐器 |
| `music visible on\|off` | 整机显隐（截图 A/B） |
| `music rings <0..1\|debug\|normal>` | 轨道线不透明度 / 洋红全亮（取证） / 恢复产品值 |
| `music orbits` | **平台回读**每槽环：`on` / 半径 / 环法线 |
| `music info` | 轨道清单：slot / 半径 / 相位 / 方向 / 是否在播 |

---

## 12. 实施阶段与验收判据

**状态列是 2026-12-08 收尾时的事实**（证据只认日志 / 读数 / 单测，不认"应该能跑"）；
逐条证据与开放项见 [`requirements/tasks-2026-12-08-record-player.md`](../requirements/tasks-2026-12-08-record-player.md)。

| 阶段 | 交付 | 验收（可执行） | 状态（2026-12-08） |
| --- | --- | --- | --- |
| **P0** | 六项外部风险探针 | 见 §13 | **部分**：风险 4 已否决并改方案（BUG-0319）；风险 1/2/5/6 只在模拟器摸过，未逐项留读数 |
| **P1** | 宏开关 + 模块骨架 + 领域层纯函数 + 单测 | `:app:testDebugUnitTest` 里 musicbox 全部通过 | **已完成**（`musicbox` 单测套件全绿） |
| **P2** | 收藏烘焙 + 库文件 | `music collect` 日志 + 贴图/图标落盘 + 截图能认出形体 | **烘焙与落盘已完成**（`music demo` 走完整链路）；**产品收藏入口 2026-12-09 已接**（平板「附近天体：X [收藏]」，模拟器 `land 5 1` 金星收藏成功，见 O1） |
| **P3** | 平板 app 界面（含改名 / 添加 / 生成 / 模式） | 模拟器点击全流程；中英文文案 | **已完成**：加曲 → 生成 → 上轨 → 播放全流程在模拟器走过；「添加音乐」已改应用内列表（BUG-0319）。中英文文案已改「天体唱片 / Celestial Records」（2026-12-11 起） |
| **P4** | 全息球 + 光束 + 抓握脱离 5 cm | 截图 + 日志（`MUSICBOX: HOLOGRAM`） | **已实现 + 模拟器已验证**：握拳抓取 / 4 cm 不脱离 / 10 cm 脱离为 `TAKEN` / 槽位 0.12 m 内放回 / 1 m 外不误抓；**人手感待真机** |
| **P5** | 唱片容器读写 + MediaStore + 限制 | 文件管理器看到天体图标；容器单测 | **已完成**（容器单测 + 生成落盘 + 字节数回读） |
| **P6** | 天体唱片机 + 轨道量化 + 缩略/放大 | `music summon` 后截图；`music orbits` 回读（环 `on/半径/法线` 与天体轨道一致） | **已完成**（平台回读三槽法线逐项一致，见 `changes/2026-12-08-musicbox-orbit-lines-speed-placement.md`） |
| **P7** | 铃铛 + 10 带 + 三模式播放 + 仲裁 + 音频 | 三模式演示 + 声源位置 | **已实现，部分验证**：状态机 / 仲裁 / 解包有日志与单测；**手捏铃铛 → 落带 → 起播**在模拟器走过（`铃铛吸附 带=1 纬度=53.5° 起点=7%`）、落空回北极也验过；**空间音频人耳未验**、三模式连播未逐段取证 |
| **P8** | 导入 / 赠予 / 替换 | 跨安装携带 | **未实现**（`RecordImportGuard` 目前只用于校验自产文件） |
| **P9** | 文档、变更报告、词汇表、索引 | `build_index.py --check` 退出码 0 | **已完成**（本轮 `--check` 通过；定名报告已写） |

---

## 13. P0 外部风险清单（不通过就改方案）

| # | 风险 | 判据 | 不通过的替代 |
| --- | --- | --- | --- |
| 1 | 文件管理器是否给"尾部追加数据的 JPEG"生成缩略图 | 写入后能读回缩略图且不报损坏 | 自定义 DocumentsProvider（PICO 不保证支持） |
| 2 | `AudioResource` 支持哪些格式 | mp3 / m4a / flac / wav 各测一首 | `MediaCodec` + `AudioStreamPlayerController` |
| 3 | `TextureResource.create(1024×512)` 耗时与球面 UV 方向 | 烘焙 < 200 ms、贴图不上下颠倒 | 1024×512 → 512×256 |
| 4 | `ACTION_OPEN_DOCUMENT` 在空间面板宿主里能否回传 | 选完能被 `onActivityResult` 收到 | **已否决 → 内置 `MediaStore.Audio` 列表**（2026-12-08 实测：从 Stage 拉起外部 Activity 会把整个 Stage 拆掉，见 [BUG-0319](../bugs/BUG-0319-musicbox-add-music-crashes-stage.md)） |
| 5 | 三件水晶 GLB 能否出画、transmission 呈现 | 截图能认出形体 | 材质降级 B / C（§10） |
| 6 | 铃铛缩放 0.1631 后铃口是否 2 cm、原点是否贴球面 | 截图 + 顶点级断言 | 调缩放常数 |

---

## 14. 测试清单

### 领域层（JVM）

| 测试 | 断言 |
| --- | --- |
| `BodyDescriptorCodecTest` | 外观全字段 + 星环 round-trip 逐值相等；未知字段忽略；缺 `rings` 等价无环 |
| `BodyFingerprintTest` | 同四元组同指纹；任一变化不同 |
| `RecordContainerLayoutTest` | footer 偏移 / magic / 解析 / 截断 / 非法版本 |
| `RecordLimitsTest` | 第 11 首拒绝；500 MB 边界；未知大小 |
| `RecordImportGuardTest` | 越界 offset / `..` 路径 / 清单超限 / 11 首 / magic 错 / 哈希不符 —— 各自返回对应原因 |
| `OrbitSlotsTest` | 11 cm 间距；12 槽；最近空槽；满槽拒绝；**按松手距离选最近空轨**（0.90 m → 6，被占 → 7） |
| `OrbitKinematicsTest` | 最内轨 0.15 rad/s；外轨更慢但看得见；**放置过渡单调缓入、不超调** |
| `OrbitQuantizerTest` | 1° 量化；`n.y ≥ 0` 规范化；静止方向可复现；边界拒绝 |
| `CenterFollowerTest` | 1 s 延迟；梯形速度；**不过冲** |
| `TrackSequencerTest` | `1→2→3→4→5→4→3→2→1→2`；单曲；随机不连续重复 |
| `PlaybackBellTest` | 经度 → seek 比例；纬度 → 曲目；无效带；铃口与带同宽 |
| `PlaybackSessionTest` | ARMED→PLAYING→SWITCHING；焦点顶替立即缩回；铃铛先消失 |
| `PlaybackArbiterTest` | 全局只有一个播放者 |
| `BodyBakeCoreModelFitTest` | 两件乐器全部顶点到锚点距离 ≤ 0.10 m |
| `BodyBakeKeyTest` | 同配方同尺寸同键；种子 / 配方版本 / 尺寸 / 产物种类任一变化即换键；64 位小写 hex |
| `BodyBakeCacheTest` | 未命中烘焙并落盘、第二次命中；封面与反照率互不顶掉；失败不落盘；空文件自愈；超 32 个按最旧淘汰 |
| `MusicBoxInstrumentTest` | `null` / 空串 / 未知值回落钢琴；琵琶接受大小写与空格 |
| `MusicBoxSettingsTest` | 默认钢琴；坏值回落；切换写穿并返回 true；同值不重复写；重构后保留 |
| `MusicBoxFeatureOffTest` | `ENABLED=false` 时库不产生任何条目（纯函数判据） |

### 模拟器

见 §13 与各阶段判据。

---

## 15. 未决与已知边界

| 项 | 状态 |
| --- | --- |
| **生成一张唱片首次仍要 ~63 s，重复生成近乎瞬时** | **已实施配方级缓存**（2026-12-09）：40 MB 音轨首张实测 `光栅=62149ms / 读源=32ms / 写盘=418ms / 校验=254ms`，98.8% 花在 `BodyBake` 逐纹素烘焙；同配方再生成时命中 `BodyBakeCache`（只读编码后的字节，不再烘焙 / 编码）。**模拟器复测（2026-12-09）**：干净基线第 1 张 51 443 ms（两项全未命中）→ 删唱片重做第 2 张 **75 ms**（两项全命中，`光栅=15ms`）；写盘仍随音轨大小线性增长。数字见 [`perf/2026-12-08-record-build-cost.md`](../perf/2026-12-08-record-build-cost.md) §4.1 |
| **产品收藏入口** | **已实现（2026-12-09）**：宿主每帧喂「离地最低的行星 / 卫星」，平板左列顶行出现「附近天体：X · 离地 h · [收藏]」；判据只有 `musicbox/CollectRules` 一份，档案装配在 `musicbox/adapter/NearbyCollectTarget`。**模拟器已验证**：`land 5 1` 金星下 `music nearby` 报 `可收藏=是`、`music collect` 后 `music bodies` 出现金星；横幅那一行的人眼观感未复核 |
| **召唤天体唱片机** | **hud-4 已接**（2026-12-09）。天体唱片 app 右下按钮仍未做；调试 `music summon` / `music dismiss` 保留 |
| **中心乐器设置** | **已落盘 + 有设置页**（2026-12-09）：偏好键 `musicbox.instrument`，设置页「天体唱片机」组两行单选项；`MusicBoxSystem.instrument` 只是 `MusicBoxSettings` 的只读代理。**模拟器已验证落盘与重启回读**（`pipa` 过 `force-stop` 仍是 `pipa`）；设置页那两行人眼可见性未复核、真机手感未验 |
| 导入 / 赠予 / 替换（P8） | **未实现**：`RecordImportGuard` 只用于校验自产文件 |
| 星环渲染 | 本轮**只存不画** |
| 空间 IME 在面板内弹出（改名对话框输入） | **未验证**；备选自绘键盘 |
| 水晶材质设备端观感 | **未验证**（P0 #5） |
| 铃铛 2 cm 与 10 条 HUD 带的真机观感 | **未验证**（模拟器未逐项截图） |
| 缩略唱片（1–6 cm）在舱内可辨识度 | 6 cm 顶档**模拟器已验证**（`music sizes` 回读 3.0 / 3.5 / 4.5 cm）；1 cm 底档加了光环，**未验证**真人可辨识 |
| 全息球 5 cm 脱离的抓握手感 | **未验证**（需要人眼 + 手） |
| 真机整体 | **未验证**（本项目该功能至今只在模拟器跑过） |
| 局域网联机 | 不在本轮范围；文件格式已可承载（自包含 + 谱系 + 哈希） |
