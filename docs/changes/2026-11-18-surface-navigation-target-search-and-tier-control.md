# 修改报告：天体表面导航读数 · 目标查找 / 锁定 / 角度解算 · 档位锁死与保持 · 录像技能

- 日期：2026-11-18
- 触发：开发人员新需求（导航系统 2 条 + 扩展测试模块 5 条 + 录像技能 1 条）
- 影响面：需求 · 设计（调试通道指令表、词汇表）· 代码（`navigation` / `flight` / `debug` / `tablet`）·
  工具（`tools/emulator/record.py`）· 技能（`.cursor/skills/emulator-video`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新需求 | 没有"天体表面经纬度"这个读数 | `SurfaceGeo`：叙述性表面地理系（极轴 +Y、本初子午线 +Z），纬度 `asin(d·POLE)`、经度 `atan2(d·East₀, d·Prime)` ∈ [0°, 360°) | 用户原话「增加天体表面世界的经纬度坐标数据」 |
| 2 | 新需求 | 没有表面姿态读数 | `SurfaceAttitude`：当地 ENU 基 + 航向 / 俯仰 / 翻滚三元组，且**可逆**（`basisOf` 能从三元组重建姿态） | 用户原话「增加天体表面的飞船朝向/水平俯仰角/左右翻滚角等数据」 |
| 3 | 新需求 | 锁定目标只能靠平板点击或 `warp lock <id>` | `target find` / `target lock` / `target angle` 三条指令；名称 / id 双匹配，同强度多候选不猜 | 用户原话「天文目标按名称/id查找」「目标锁定指令」「目标与当前飞船朝向角度解算」 |
| 4 | 新需求 | 表面数据只能看，不能改 | `surface where` / `surface attitude <航向°> <俯仰°> [翻滚°]`：解算 → 执行 → 回读实际值 | 用户原话「读取上述导航系统新增数据的指令，以及……姿态的控制指令解算功能，并执行的指令」 |
| 5 | 新需求 | 档位只受杆位与状态机支配 | `TierControlMode` 三态：`AUTO` / `HOLD`（2 类，可被系统覆盖）/ `LOCKED`（1 类，只有指令能改；安全出口仍生效） | 用户原话「分两类，1类锁死速度档位仅由控制指令改变；2类……允许覆盖」 |
| 6 | 新需求 | 只有截图技能，没有录像 | `tools/emulator/record.py` + `emulator-video` 技能：先收 panel / tablet / hud / 星图五层，录完恢复；**AI 不解析视频帧** | 用户原话「增加视频录制skill……视频文件在无开发人员明确要求时，不由AI直接分析画面」 |
| 7 | 修正（自查） | `target angle` 换行打成了字面 `\n`、本系天体距离读成 `0 ly` | 换行修正；距离优先用本系几何距离，远离时不显示无意义的「离地」 | 本轮模拟器自测 |
| 8 | 修正（自查） | `target lock <星图 id>` 对抽样外的目标一律失败 | 目标表没有命中时按 id 走星表解析（与 `warp lock` 同一条入口） | 本轮模拟器自测 |

## 2. 每条变更的展开

### 2.1 天体表面经纬度（`navigation/SurfaceGeography.kt`）

- **坐标系**：叙述性表面地理系，极轴 `POLE_AXIS = (0, 1, 0)`、本初子午线 `PRIME_MERIDIAN = (0, 0, 1)`，
  与渲染用的天球坐标系同一套；**不是**真实地球坐标（不追求黄赤交角 / 自转轴倾角）。
- **读数**：`lat = asin(d̂·POLE)` ∈ [−90°, +90°]；`lon = atan2(d̂·East₀, d̂·Prime)` ∈ [0°, 360°)。
- **当地 ENU**（`SurfaceEnu`）：`Up = d̂`、`East = normalize(RefAxis × Up)`、`North = normalize(Up × East)`；
  极点附近（`|d̂·POLE|` 接近 1）有 `cos 1.8° ≈ 0.9995` 的兜底参考轴，避免基退化。
- **为什么需要它**：以前"在哪里"只能靠离主星 AU 数，表面世界没有任何可复述的坐标；
  现在日志 / 指令 / 截图能对上同一个点（经纬度是位置的纯函数）。

### 2.2 表面姿态（`navigation/SurfaceAttitude.kt`）

- **量**：`heading`（相对当地北的方位角，东为正）、`pitch`（相对当地地平线的俯仰，抬头为正）、
  `roll`（右翼相对地平线的翻滚，右压为正）。
- **解算**：`pitch = asin(f·Up)`；`heading = atan2(f_h·East, f_h·North)`；
  `roll = atan2(−r⊥·u_level, r⊥·r_level)`，其中 `u_level = normalize(r_level × f)`。
- **踩过的坑**：`roll` 最初拿 `enu.up` 做投影，高俯仰时把 pitch 混进 roll
  （`h=0 p=−60 r=−75` 读出 −61.81°）。改成**垂直于机头轴的地平线基**之后 `measure` 与 `basisOf` 严格互逆。
- **执行**：`surface attitude` 走 `basisOf(航向, 俯仰, 翻滚)` → 姿态四元数 → `resetShipAttitude`，
  回执里打印执行后的**实际读数**（不是请求值），这样"指令没生效"一眼能看出来。

### 2.3 目标查找 / 锁定 / 角度（`target find` / `target lock` / `target angle`）

- **搜索范围**：本系天体（`FlightSession.systemBodyList()`，与平板导航页同一张表）+ 星图目标
  （`warpTargetingOrBuild().targets`，与 `warp lock` / 星图点击同一张表），按 id 去重。
- **排名**：id 精确(0) → 名称精确(1) → 名称前缀(2) → 名称子串(3) → id 子串(4)；同强度按名称排序，最多 10 条。
- **不猜**：`target lock` 遇到同强度多候选时列出候选并要求更精确的查询 —— 锁错天体在画面上差异极小，
  猜错的代价是"以为锁的是 A，其实飞到 B"。
- **兜底**：目标表里没有的完整星图 id（`chart:group/<pgc>/g0/s0`）按 id 走星表解析，
  先 `registerChartGroupForLock` 补表再锁定（与 `warp lock` 同一条路径）。
- **角度**：船头与目标方向的三维夹角 + 投到船体系的方位 / 俯仰 + 距离。
  "夹角"只说偏了多少，"方位 / 俯仰"才说该往哪边转 —— 两个都要有。

### 2.4 档位锁死与保持（`flight/TierControlMode.kt` + `FlightSession`）

| 模式 | 指令 | 谁可以改档 | 安全出口 |
| --- | --- | --- | --- |
| `AUTO` | `tier auto` | 杆位 / 速度 / 接近状态机 | 全部照常 |
| `HOLD` | `tier hold <档位>` | 先按指令生效，随后系统控制器可覆盖（接近减速、边界降档） | 全部照常 |
| `LOCKED` | `tier lock <档位>` | **只有指令** | 贴地强制亚光速、跃迁到站退出、逃逸锥起飞锁仍生效 |

- 实现点在 `FlightSession.advanceTier` / `advanceApproach` / `advanceDistanceDescent` /
  `downshiftWarpIfLeverPulledBack`：`automaticTierChangeBlocked` 为真时**只跳过自动换档**，
  安全出口是另外的分支，不经过这条判据。
- 锁死时**速度仍随杆位在本档区间内变化**（锁的是档，不是速度）——
  实测 `tier lock super` + `lever 0.10` 时档位保持 `SUPERCRUISE`、速度落到 5.98×10⁶ km/s。

### 2.5 录像（`tools/emulator/record.py` + `emulator-video` 技能）

- 录制前依次发 `panel hide` / `tablet hide` / `hud hide` / `starmap layer <table|ring|dots|shell|ship> off`，
  录完按相反顺序恢复；`--keep-panels` 可录对照。
- `adb shell screenrecord --time-limit <秒> --bit-rate 8M`，原生 2064×2208、约 12 fps。
- **纪律**：脚本不 import PIL / numpy、不提供 `--analyze`；AI 不得读视频帧下结论。
  需要单帧判据走 `tools/emulator/shot.py`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/debug-command-channel.md`](../architecture/debug-command-channel.md) | §3.1 指令表补 8 行（三条 `tier` 控制、三条 `target`、两条 `surface`） |
| [`glossary.md`](../glossary.md) | §8 补表面导航读数（表面经纬度 / 航向 / 俯仰 / 翻滚 / 表面带），§9 补档位锁死 / 档位保持 |
| [`requirements/notes-2026-11-18.md`](../requirements/notes-2026-11-18.md) | 新增**第六段**（本会话需求：导航 2 条 / 测试模块 5 条 / 录像技能 / 三段验证录像） |
| [`requirements/index.md`](../requirements/index.md) | 「已定」表补三行（表面导航读数与指令、录像取证纪律、词汇表 §8.2 / §9 补充） |
| [`knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 **C74**（`screenrecord` 可用、2064×2208 / 约 12 fps、码率是上限、AI 不读帧纪律）；`CHANGELOG.md` 追加一行 |
| [`bugs/BUG-0131`](../bugs/BUG-0131-target-angle-distance-and-id-lock.md) | 本轮自查的两条调试输出缺陷 |
| [`design/throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) | 未改：档位区间与升档门槛没有变化，新增的只是"谁能改档"的一层开关 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 `:app:testDebugUnitTest` | 2 501 例 0 失败（含新增 `SurfaceGeoTest` / `SurfaceAttitudeTest` / `TierControlModeTest` / `DebugCommandNavigationParseTest`） | `模拟器已验证`（JVM） |
| 模拟器 · 目标查找 | `target find 地球` → 1 条；`target find 1` → 10 条（子串命中星图目标），排序稳定 | `模拟器已验证` |
| 模拟器 · 锁定与角度 | `target lock 地球` → 已锁定；`target angle` → 夹角 0.46°、方位 −0.31°、俯仰 0.34°、距离 99.59 AU | `模拟器已验证` |
| 模拟器 · 按星图 id 锁定 | `target lock chart:group/5064336/g0/s0` → 已锁定「(虚拟)未知行星系-III-…（恒星系）」；`target angle` → 夹角 105.08°、距离 330 千 ly | `模拟器已验证` |
| 模拟器 · 表面读数 | `surface where` 在火星贴地：纬度 +0.0000°、经度 180.0000°、着陆=已着陆 | `模拟器已验证` |
| 模拟器 · 表面姿态往返 | `surface attitude 90 10` → 回读 `航向=90.00° 俯仰=10.00° 翻滚=−0.00°`；`surface attitude 0 0 30` → 回读 30.00° | `模拟器已验证` |
| 模拟器 · 档位控制 | `tier lock super` + `lever 0.10`：档位保持 `SUPERCRUISE`；`tier auto` 后回到自动判档 | `模拟器已验证` |
| 模拟器 · 表面飞行 | 火星起飞（`surface attitude 90 72` + `lever 0.7`）→ 改平 → `surface where` 纬度 0 → +1.8832°、经度 180 → 185.0664°、离地 695 km | `模拟器已验证` |
| 模拟器 · 录像 | `.tmp-record/v1-jump-take2.mp4`（38.9 MB / 150 s）、`v2-landing.mp4`（16.6 MB / 60 s）、`v3-surface-flight.mp4`（10.7 MB / 55 s）；时间轴以 logcat 核对（跃迁 12:38:59 对准 → 12:40:50 到站；着陆 12:32:35 推杆 → 12:33:13 触地） | `模拟器已验证`（文件产出与时间轴）；**画面观感由开发人员看视频判断** |
| 模拟器 · 收尾复测（2026-11-18 11:5x，落点 = 目标恒星表面） | `surface attitude 200 12` → 回执「指令 航向=200.00° 俯仰=12.00° 翻滚=0.00° → 读数 航向=200.00° 俯仰=12.00° **翻滚=−0.00°**」；随后 `surface where` 同一读数；`target angle`（当前锁定）→ 夹角 107.33°、船体系方位 159.68°、俯仰 71.48°、`距离=264967.5 km（离地 264702.8 m）` | `模拟器已验证` |
| 真机 | 未做 | `未验证` |

## 5. 未决问题

1. **L1「行星系跃迁」没有合适的演示目标**：星图 8 000 个目标全部来自 Cosmicflows-4 星系群
   （最近也 ≥ 330 kly），HYG 恒星有方向但**距离没进二进制**，所以 `target find` 里没有
   4 ly–2 kly 量级的恒星目标。本次跃迁演示锁的是 330 kly 的虚拟行星系，档位被自动升到
   `JUMP_INTERGALACTIC`。**要不要把 HYG 距离补进星表 / 或给邻近恒星造目标，需要拍板。**
2. **`target angle` 的距离只对当前系内的天体用几何距离**：跨系目标仍用星表光年
   （星表里没有别的系的实时几何）。
3. **`tier hold` 的"系统覆盖"没有单独取证**：本次只验证了"指令生效"，
   "接近时自动降档覆盖保持档位"需要一次专门的长距离接近。
4. **录像的拖动 / 手柄交互仍不可自动化**（KB 03 §3）：视频里的手动操作只能人工完成。
