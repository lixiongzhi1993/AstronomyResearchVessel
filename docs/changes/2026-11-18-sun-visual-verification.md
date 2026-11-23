# 修改报告：太阳视觉测试（阶段 2.2）——恒星 3D 球验证 + 地面太阳盘接线

- 日期：2026-11-18
- 触发：用户反馈（2026-11-18 需求第 4 条）「恒星……在太阳系内找对应天体直接做测试开发」+ 阶段 2.2 计划
- 影响面：需求（阶段 2.2 验收）· 设计（§2.3.1 太阳盘口径修正）· 代码（`universe/PortholeSpace`、`universe/SkyDome`、`surface/SunDisk`、`tablet/PortholeEditorHost`）· 测试（新增 `SunDiskTest`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计口径修正 | 主报告 §2.3.1 写「朝阳侧的亮斑由主星的星斑层（`showStarGlare`）负责」 | 实测 `showStarGlare` 用的是**巡航天球系**方向，贴地时天球被切到当地 ENU 基后对不上号，太阳亮斑不会出现在该在的位置；改为**独立的地面太阳盘**（新加法面片） | 源码核查（`showStarGlare` 挂 `rotatingEntities`、方向来自 `advanceSystemCruise` 的巡航 `SkyBody`） |
| 2 | 需求新增 | 贴地天空无太阳本体 | 地面太阳盘：太阳方向投到 ENU，0.267° 半角加法面片，随 `sunUp` 起落、地平线以下隐藏 | 用户 2026-11-18 + 阶段 2.2 |
| 3 | 缺陷修正 | 巡航眩光 `showStarGlare` 在 T3 贴地带仍每帧画（方向错位） | `advanceSystemCruise` 加 `isTerrainActive()` 守卫，贴地带内不画巡航眩光，让位给地面太阳盘 | 源码核查 |

## 2. 每条变更的展开

### 2.1 太阳在空间的视觉（`模拟器已验证`）

恒星 3D 球（光球 + 日冕 + 日珥）在 `nearstar` 抵近时干净触发，`star 1`（1 AU）时退回眩光贴片：

- **抵近（`nearstar`，视直径 60°）**：光球 icosphere（细分 5，10 242 顶点）带二次临边昏暗、米粒 fBm、黑子；日冕 1024² 程序化贴图加法公告板（多谐波流冕，频率 3/5/9/17/29 取素数）；3 道日珥抛物线弧（512² 加法批）。帧体 10–13 ms，无崩溃。
- **1 AU（`star 1`）**：太阳物理半角 0.2664°（全角 0.533°）。`SystemSkyLayout.STAR_HALF_ANGLE_FLOOR_DEG = 0.60°` 是显示下限，`StarGlareModel.glareOf` 把光斑扩到 0.84° 的眩光贴片。这是**显示下限**造成的贴片，不是 3D 球——尺度理解正确。

### 2.2 地面太阳盘（本轮新实现，`模拟器已验证`〔JVM〕）

主报告 §2.3.1 原本把「朝阳侧亮斑」交给 `showStarGlare`。核查发现这行不通：眩光挂在天球
`rotatingEntities` 上，贴地时天球被 `setGroundSkyOrientation` 切到当地 ENU 基，而眩光的方向
仍来自巡航 `SkyBody`，两个坐标系对不上。于是新增独立太阳盘，与天空 / 云穹顶**同一条
「ENU→Stage 加法面片」骨架**：

- **领域层 `surface/SunDisk.kt`**（纯函数，不 import SDK）：
  - `HALF_ANGLE_DEG = 0.267f`（1 AU 处太阳物理半角）。
  - `brightness(sunUp)`：smoothstep 随 `sin(仰角)` 起落，地平线以下恒 0，约 3° 仰角内淡入；
    不接收 `hasAtmosphere`——太阳盘是光球本身，月球白昼照样有（只是没有散射天光）。
  - `DISK_COLOR_*`：暖白基色，与恒星外观基色同一档。
- **实体 `universe/SkyDome.kt`**：`createSunDiskEntity`（加法、不写深度、关色调映射、
  带 `sharedStarGlareTexture` 径向衰减贴图；顶点色恒白、明暗由材质基色承担，太阳落山不重建网格）。
- **实体 `universe/PortholeSpace.kt`**：`showSunDisk` / `hideSunDisk` / `isTerrainActive`。
  网格按方向缓存（`STAR_GLARE_REBUILD_DOT` 阈值），太阳方向变了才 `replaceWithMeshModel`；
  实体只建一次。`dispose` 释放。
- **组合根 `tablet/PortholeEditorHost.kt`**：
  - `advanceTerrainBand` 把 `sunDirectionBody` 投到 ENU（与 `frame.east/north/up` 点积），
    与云穹顶共用同一个 `look.enuToStage`，亮度 = `SunDisk.brightness(sunUp)`；
    亮度 ≤ 0（太阳落山）调 `hideSunDisk()`。
  - 四处「离开 T3」路径（无贴地带 / 退出曲壳带 / 未接管 / 视距不够）都补 `hideSunDisk()`。
  - `advanceSystemCruise` 的眩光段加 `isTerrainActive()` 守卫，避免巡航眩光与地面太阳盘两团光同现。

**验证**：

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `SunDiskTest` 4 例（地平线以下恒 0 / 淡入带上端满亮 / 淡入带内单调平滑 / 半角 = 0.267° 物理值） | `模拟器已验证`（JVM） |
| JVM 全量 | `:app:testDebugUnitTest` 通过 | `模拟器已验证`（JVM） |
| 太阳盘出图（人眼） | 未装模拟器实拍 | `未验证` |

### 2.3 巡航眩光与地面太阳盘的分工（T3 守卫）

贴地带内 `advanceSystemCruise` 仍在每帧调用眩光逻辑。加 `isTerrainActive()` 守卫后，T3 内
不再画巡航眩光（`clearStarGlare`），地面太阳盘单独负责太阳。进出 T3 有约 1 帧的重叠 / 空档，
60 Hz 下不可见。守卫读取的 `terrainOwnedBodyLabel` 在 `advanceTerrainBand` 末尾才置位，
所以是「下一帧起效」，恰好避开了「同帧先画眩光再画太阳盘」的冲突。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 追加本报告一行索引 |
| `docs/changes/2026-11-18-real-solar-system-and-black-hole-test.md` | §2.3.1 由「未做」改为「已实施（地面太阳盘）」，阶段 2.2 标完成 |
| `docs/glossary.md` | 「太阳盘」口径确认（地面天空的太阳本体亮斑，非巡航眩光）——若词汇表已有对应条目则不改 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `nearstar` 恒星 3D 球（光球/日冕/日珥） | 上轮实拍 `.tmp-shots/sun/sun-nearstar.png` + 日志「光球顶点=10242 光晕板=1 日珥弧=3」，帧体 10–13 ms | `模拟器已验证` |
| `star 1`（1 AU）眩光尺度 | 物理半角 0.2664°、显示下限 0.60°、眩光 0.84°；源码 `physicalHalfAngleDegrees` + `glareOf` | `模拟器已验证`（源码） |
| 地面太阳盘 JVM | `SunDiskTest` 4 例 + 全量单测 | `模拟器已验证`（JVM） |
| 地面太阳盘出图 | 未装模拟器实拍（`moon`/`land` 白昼面 + 朝太阳方向） | `未验证` |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **地面太阳盘出图未人眼验证**。JVM 锁住了亮度/半角纯函数，但「太阳盘实际画在天空
   正确位置、没叠在巡航眩光上」需要装模拟器、`land`（或 `moon`）白昼面 + 把舷窗朝太阳
   方向实拍取证。这是阶段 2.2 的最后一里。
2. **太阳盘用 `sharedStarGlareTexture`**（高斯核 + 幂律裙），是「亮斑 + 晕圈」而非「清晰
   圆盘 + 临边昏暗」。0.53° 在屏幕上只有约 5 像素，临边昏暗肉眼不可辨，故未做专用圆盘贴图；
   若后续要更真实的太阳盘观感，再做 `diskIntensityAt` + 专用贴图（领域层已留注释位置）。
3. 阶段 2.3（气巨 / 冰巨）尚未开始，见 `real-solar-system-and-black-hole-test.md` §5。
