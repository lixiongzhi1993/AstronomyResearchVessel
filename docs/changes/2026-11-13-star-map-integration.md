# 修改报告：接入 pre_dev_sky_lab 的可观测宇宙星图与全息沙盘

- 日期：2026-11-13
- 触发：用户需求（5 条，原文见 §1「依据」列）
- 影响面：需求 · 设计 · 代码（新增 `com.spacetraveler.starmap` 包 20 个文件；`flight` 档位增加一档；
  `app/src/main/assets/starmap/` 新增 28.9 MB 数据；`assets/stars/` 换掉 14 MB 照片、新增 7.6 MB 程序化天球）
- 状态：**1–8 期全部落地**。JVM 已验证、模拟器已验证「沙盘与天球起得来」；
  **飞行手感、观感、真机帧率未验证**（见 §4 / §6）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 无全息星图 | 舱内圆柱桌 + 可观测宇宙 3D 星图沙盘，作为手动目标锁定的入口 | 用户 2026-11-13 需求 §2 |
| 2 | 需求新增 | 锁定只来自驾驶台/HUD | 星图锁定与导航球联动：黄圈 → 绿圈，导航球上出现目标光点 | 同上 |
| 3 | 需求变更 | 最高档"星系团跃迁"止步 1.8 Gly | 新增第 6 档"可观测宇宙跃迁"，定标 12.9 – 129 Mly/s | 用户选"放宽/新增一档" |
| 4 | 需求变更 | 全手动锁定（2026-11-08 决定）：没锁目标升不了跃迁档 | 恢复"无目标自动锁定"：没锁时推满油门自动锁定船头候选，**显式锁定优先** | 用户选"恢复" |
| 5 | 设计 | 宇宙 = 265 个 Abell 团 + 程序化成员 | 宇宙结构**按星表重构**：Cosmicflows-4 星系群为唯一锚点（38 053 群 → 抽样 800 群 → 8 000 个目标） | 用户答"根据现有星图重构当前项目宇宙结构" |
| 6 | 设计 | 窗外天球：母星系 ESO 照片 / 其他星系程序化 | 母星系档换成**子项目程序化天球**（三档分辨率全部换） | 用户选"全部替换" |
| 7 | 数据 | 无星表资产 | `assets/starmap/`：星系群表 1.78 MB + 类星体示踪 24.28 MB + CMB 贴图 1.54 MB | 用户选"全量类星体" |
| 8 | 设计 | 24 MB 示踪数据只入库、没有读者 | `ChartTracerVolume`：解析点云 + 统计延续密度，`includeFog` 可省 16 MB | 用户选"全量类星体" |
| 9 | 设计 | 沙盘是"声明" | 圆柱桌（r 0.34 m / h 0.88 m，桌面高 0.94 m，正前方 1.05 m）+ 6 个网格资源**逐帧建** | 需求 §2 |
| 10 | 设计 | 目标表由深空星表建（9 805 条） | 目标表由星图星表建（8 000 条，id = `chart:group/...`）；深空星表只做降级 | 需求 §3 |
| 11 | 设计 | 抵达后显示"团成员散布" | 抵达一律落在**边缘行星系**里，`GalacticSkyLayout` 降为将来的远景层 | `WarpLanding` 既有规则 |
| 12 | 修正 | 虚空档的团成员来自程序化生成 | 改为**目标表口径**（`WarpTargeting.childrenOf`），星图/窗外/目标表三处一致 | 本次自查 |

## 2. 每条变更的展开

### 2.1 星图坐标与两个边界必须分开

- **原来的设计**：项目里没有"宇宙坐标"这一层。宇宙由方向 + 距离表示（`WarpTarget.direction` / `distanceLightYears`），没有任何位置向量。
- **新的设计**：引入 **超星系直角坐标（Mpc，原点在银河系）** 作为星图与船位的唯一坐标：
  `X = SGX, Y = SGZ, Z = −SGY`（右手系，`Z = −SGY` 是子项目 `CosmicflowsCatalog` 的约定）。
  两个边界**分开定义、分开使用**：

  | 边界 | 半径 | 用途 |
  | --- | --- | --- |
  | 可观测宇宙边界 | `StarMapView.SHELL_RADIUS_MPC` = 13930 Mpc（≈ 454 亿 ly） | 物理的最后散射面（CMB 壳）。壳装不下就不画 |
  | 星图模型边界 | 壳 × `MODEL_BOUNDARY_FRACTION`(1.10) ≈ 15323 Mpc | 沙盘的几何边界。**所有**实体先过这一条才画 |

  沙盘变换：`P_sandbox = (P_world − focus) × mapZoom + anchorFocus`，`mapZoom = HOME_VIEW_RADIUS / viewRadius`（≥ 1）。
- **为什么改**：需求原文要求"区分子项目内 3D 宇宙星图模型边界和可观测宇宙边界"。混用会让"放大到行星系后壳消失"被误读成"宇宙变小"。
- **影响**：`starmap/StarMapScale.kt`、`StarMapView.kt`（唯一的视角状态）。
- **没覆盖的**：`StarMapScale` 的"点在球外不画"判据只在建点时生效，缩放后的动态裁切没有做。

### 2.2 目标 id：三层路径编码

- **原来的设计**：`cluster:Abell 1656` → `-G3` → `-S2`，`parentId` 串成链。
- **新的设计**：星图目标统一前缀 `chart:group/<PGC>`：
  `chart:group/<PGC>`（星系群区域）→ `/g0`（群中心星系）→ `/g0/s<序号>`（行星系，8 个）。
- **为什么改**：`WarpTargeting.priorityOf` / `locationAfterArrival` 依赖 `parentId` 走三级链条，
  id 必须能从字符串反查出星图位置（"定位飞船"与飞船标记都要它）。
  用 PGC 而不是行下标：星表重新导出后行序会变。
- **影响**：`starmap/StarMapTargets.kt`（映射 + 反查，唯一一处）。
- **没覆盖的**：Abell 目标**没有删除**（见 §5 第 6 条），两套目标并存期间 Abell 目标在星图上没有位置（标记隐藏）。

### 2.3 最高档放宽到可观测宇宙

- **原来的设计**：`ThrottleTier.JUMP_CLUSTER` 是最高档，"再远就是超星系团层级，本项目明确不做"。
- **新的设计**：新增 `JUMP_OBSERVABLE`（可观测宇宙跃迁），**12.9 – 129 Mly/s**：
  下限 = 454 亿 ly ÷ 3600 s（与团跃迁同一套"最慢 1 小时"标定），上限 = 下限 × 10。
  `jumpTargetKind` 仍是 `GALAXY_CLUSTER`（可观测宇宙里没有"超星系团"这一级结构）。
- **为什么改**：星表最远的群约 773 Mpc，沿用 3.6 Mly/s 要飞 3.5 小时；两段尺度差 25 倍只能分层。
- **影响**：`ThrottleTier`、`TierController`、`SpeedReading` / `HudSnapshot` / `StarDustLengthTable` /
  `FlightSession.crossingLevelOf`。单测 `最高档不再升档（规则五）` 改用新最高档。
- **没覆盖的**：HUD 档位短名"宇宙跃迁"没有做宽度实测；`StarDustLengthTable` 第 6 阶长度只是按序加了一档。

### 2.4 天球方向必须走三层固定旋转

- **原来的设计**：`WarpTarget.direction` 来自赤经赤纬（`celestialUnitDirection`）。
- **新的设计**：星图位置 → 超星系 → 银道 → 赤道 J2000 → Stage
  （RA 0h → +X，Dec +90° → +Y，RA 6h → −Z）。常数：超星系北极 (l, b) = (47.37°, +6.32°)、
  超星系零点 (137.37°, 0°)；银河北极 RA 192.85948° / Dec +27.12825°、银心 RA 266.40500° / Dec −28.93617°。
- **为什么改**：微波背景贴图是**银道**等距圆柱；星图上的银河位置必须与窗外、导航球一致。
- **影响**：`starmap/ChartDirection.kt`；单测用"银心 / 北银极"两条独立天文事实反解，误差 ≤ 0.02°。
- **没覆盖的**：星图方向与窗外天球的**逐点**一致性没有做画面级比对（只做了坐标系级单测）。

### 2.5 沙盘：桌子 + 光点云 + 壳 + 瞄准圈 + 飞船标记

- **原来的设计**：无。
- **新的设计**（`starmap/adapter/StarMapRig.kt`）：
  - 圆柱桌 `r = 0.34 m`、`h = 0.88 m`，桌面（顶盖）在 `y = 0.94 m`，摆位正前方 1.05 m；
  - 星系群点云 + 类星体点云合成**一个** `MeshModel`（单 `MeshResource`），
    超过模型边界的点在建点时裁掉；缩放靠**实体缩放**而不是重建顶点；
  - 微波背景壳：球 + 银道 UV，贴 `starmap/cmb-planck2013.jpg`；
  - 瞄准圈：黄（未锁）/ 绿（已锁）；飞船标记：`DOCKED_OUTLINE` 绿线框 / `TRANSIT_SOLID` 红半透明剪影。
- **为什么逐帧建网格**：`MeshResource.createWithMeshModel` 实测 0.5–1 s / 次，且成本主要由**资源个数**
  决定；6 个资源一口气建完是 3–5 s 卡死，会撞上 5 s 输入分发超时（BUG-0049）。
- **影响**：`StarMapRig`、`StarMapSandbox`、`StarMapSandboxMesh`、`StarMapPointCloud`、`StarMapCamera`。
- **没覆盖的**：沙盘在**真机**上的帧开销未量；点云总数与顶点的具体预算只在模拟器上跑过。

### 2.6 触摸面板与挂载

- **新的设计**：`StarMapTabletPanel`（Compose，`AttachmentPanel`）+ `StarMapControls`（缩放 / 触摸盘两模式 /
  锁定 / 定位飞船 / 复位；锁定后禁用缩放），经 `StarMapPanelRegistration` 挂到 Stage 的后背板实体上。
- **为什么单独一层**：面板是**输入**，沙盘是**状态**。面板只发命令，`StarMapView` 是唯一写者。
- **影响**：`StarMapTabletPanel`、`StarMapControls`、`adapter/StarMapPanelRegistration`、`UniverseStage`。
- **没覆盖的**：**模拟器拖不动滑杆**（KB C13），所以缩放 / 旋转的连续手感**未验证**。

### 2.7 锁定链路：星图 → 会话 → 导航球

- **新的设计**：星图手动锁定 → `FlightSession.lockTarget()`；`StarMapLock` 读会话状态回到沙盘（绿圈）；
  导航球显示目标光点。
- **为什么这样接**：锁定状态只有一个所有者（`FlightSession`）。星图只读，不自己存一份，
  否则"星图上锁了 A、驾驶台锁着 B"必然出现。
- **影响**：`StarMapLock`、`PortholeEditorHost`（`lockFromStarMap`）、`NavSphere`。
- **没覆盖的**：导航球上目标光点的**位置精度**只按方向算过，没有逐目标对图。

### 2.8 目标表从星图星表建（并修掉一个真实的竞态）

- **原来的设计**：`buildWarpTargeting` 用深空星表建 9 805 条目标。
- **新的设计**：用 `ChartUniverse.expand(catalog)`：38 053 群中**按距离分层抽样 800 群**，
  每群 1 星系 × 8 行星系 ≈ **8 000 个目标**（`CLUSTER_BUDGET = 800`、`SYSTEMS_PER_GROUP = 8`）。
- **为什么抽样**：38 053 × 10 = 38 万个目标会让目标表、导航列表与 `acquire()` 全部失控。
- **为什么必须在建会话之前换表**：星表解析实测 4.4–8.9 s，会话 1.88 s 就建好了 ——
  会话快照了当时的**降级表**，之后重建的表没人交给它。表现是"星图上锁了目标、驾驶台显示 `-`、
  飞过去落不到行星系"。这是本轮**实测发现并修掉的缺陷**，记录见
  [BUG-0074](../../bugs/BUG-0074-chart-targets-not-in-session-table.md)。
- **影响**：`universe/ChartUniverse.kt`、`PortholeEditorHost.buildWarpTargeting` / `ensureChartTargeting`、
  `StarMapSandboxHost.catalogUnavailable`。
- **没覆盖的**：抽样 800 群之后，"星图上看得见但锁不上"的群仍是绝大多数（星图画全部 38 053 群）。

### 2.9 恢复"无目标自动锁定"（手动优先）

- **原来的设计**（2026-11-08）：全手动 —— 没锁目标时推满油门升不了跃迁档。
- **新的设计**：`advanceTier` 在"要充能且当前没目标"时调一次 `lockHeadingCandidate()`。
  判据与平板"锁定"按钮**完全同一份**（8° 瞄准锥 → 60° 兜底锥），所以"自动锁到谁"与"按钮会锁到谁"一致。
  只在 `IDLE` 相位可见地生效：对齐 / 充能 / 跃迁途中再推杆不会换目标，手动锁过的不会被覆盖。
- **为什么改**：全手动之后"推满油门没反应"，玩家分不清是自己没锁上还是引擎不认。
- **影响**：`FlightSession.advanceTier`。
- **没覆盖的**：自动锁定发生时的 HUD 提示文案没有做实测（是否会被玩家看见）。

### 2.10 抵达链路对 `chart:group/...` 的支持

- **新的设计**：`WarpLanding` 用 id 链条找出"这片结构里有哪些成员"，`chart:group/<PGC>` 的成员是 `/g0`
  与 `/g0/s<n>`；抵达一律落在**边缘行星系**（速度太高，结构中心跳不出去），`PortholeEditorHost.showArrivalOf`
  读 `ArrivalRecord.landing` 而不是锁定目标。
- **为什么不动 `GalacticSkyLayout`**：落点规则已经把"抵达团"变成"抵达团边缘的行星系"，
  团层视图不再是抵达后的第一眼。它保留为将来的远景层（站在边缘行星系里回望星系核球）。
- **影响**：`WarpLanding`、`showArrivalOf`。
- **没覆盖的**：星表群"没有成员"时的兜底路径（`结构里没有可落的天体`）只在单测里跑过。

### 2.11 母星系天球：照片 → 程序化（含朝向对齐）

- **原来的设计**：`SkyProfile.PHOTO`（"照片档"）加载 ESO 银河全景 `milkyway_equirect_*.jpg`。
- **新的设计**：`SkyProfile.HOME`（"母星系档"）加载 `home_galaxy_equirect_{2048,4096,8192}.jpg`，
  由 `pre_dev_sky_lab` 渲染 + `tools/sky/bake_home_sky.py` **朝向对齐**后重投影导出。
  枚举值 `PHOTO → HOME`、字段 `usesPhotoBackdrop → usesBakedPanorama`、
  变量/函数 `loadMilkyWayPanorama → loadHomeGalaxyPanorama`（不留旧名，见 `glossary.mdc`）。
- **为什么必须对齐**：渲染器的经度零点与照片无关，直接替换会让整条银河带**整体转一个说不清的角度** ——
  画面里没有任何东西对不上，日志也不报错。脚本用"最亮 3% 像素的 PCA 带平面法向 + 平滑后最亮方向"
  求旋转，三档残差 ≤ 4°（带平面 ≈ 2.3°）。
- **曝光为什么是 8.0**：程序化渲染的原始亮度低（照片有一层大气/黄道光造成的弥散底噪）。
  实测 `--exposure-mul 8.0` 让银河带脊（最亮 3%）落在 0.34，与换天前照片的 0.38 基本持平，
  饱和像素 0%；更高会把尘埃带压成灰雾，更低在穹顶上几乎看不出带。
  **已知差异**：照片那种 ±30° 的宽弥散晕没有复现（它是曝光与拼接产物），
  所以整图均值只有照片的 0.45 倍、但带对背景的对比度反而更高（9.0 vs 6.2）。
- **影响**：`SkyProfile`、`HomeGalaxyPanorama`、`SkyPanoramaQuality`、`UniverseStage`、
  `PortholeEditorHost`、`VoidSkyBackdrop`、`HomeGalaxy`、`SkyProfileTest`；
  新增 `tools/sky/bake_home_sky.py` / `README.md` / `reference/`；
  `assets/stars/` 删掉 3 张照片（工程里已无加载方，留着白占 14 MB 还会让人以为窗外仍是照片）。
- **没覆盖的**：**观感未验证**（人眼）。见 §4 与 §6。

### 2.12 虚空档的团成员改按目标表口径（本次自查）

- **原来的设计**：`voidGalaxiesOf` / 虚空档演示都调 `ProceduralUniverse.galaxiesOf(cluster)`。
- **问题**：星图宇宙每个群只有一颗中心星系（`/g0`），程序化宇宙每个团给 6 个（`-G1..-G6`），
  两套 id 规则不同。沿用程序化那份去画虚空档，会出现"窗外有 6 团光、星图上只有 1 个点、
  目标表里 6 个都查不到"。
- **新的设计**：`WarpTargeting.childrenOf(parentId)`（`lazy` 建 `parentId → 子目标` 表）；
  虚空档优先用目标表口径，目标表缺失时才退回程序化生成（那条降级路径本来与程序化目标表一致）。
- **影响**：`WarpTargeting`（新增 API）、`PortholeEditorHost.voidGalaxiesOf` / `membersOfCluster` /
  `runVoidSkyDemo`；新增 2 例单测（顺序与目标表一致；没有下级时返回空而不是"最近的一级"）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0019-star-map-as-universe.md` | 新增：星表作为宇宙结构、两个边界、id 方案、射程放宽的决策与代价 |
| `docs/bugs/BUG-0074-chart-targets-not-in-session-table.md` | 新增：目标表竞态（现象 / 根因 / 修复 / 复测清单） |
| `docs/bugs/README.md` | 症状表 + 索引表各一行（BUG-0074） |
| `app/src/main/assets/starmap/SOURCE.md` | 新增：三个数据文件的来源 / 许可 / 复现命令 |
| `app/src/main/assets/stars/SOURCE.md` | 改写：母星系天球改为自研（无署名义务）；删掉的三张照片记入历史 |
| `tools/sky/README.md` | 新增：渲染 → 对齐 → 三档导出的完整链路与曝光依据 |
| `tools/sky/reference/SOURCE.md` | 新增：参考图（CC BY 4.0 / ESO / S. Brunier）只作对齐用、不随包发布 |
| `docs/design/universe-visuals.md`、`flight-controls.md`、`docs/astronomy/deep-sky-catalog.md` | 资产路径与"银河带是照片"的旧结论改成新结论 |
| `docs/index/files.md` / `symbols.md` / `modules.md` | `starmap` 包与新增文件的探针行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 0 error（1 条 `UniverseStage.kt:212 Condition is always 'false'` 是既有死分支，与本轮改动无关） | — |
| `:app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"` | 42 例全绿（坐标旋转、边界、锁定、id 反查、真表解析 38 053 行、25 MB 样本字节序与量级） | JVM 已验证 |
| `:app:testDebugUnitTest`（全量） | **1 612 例 0 失败 0 跳过**（关掉模拟器后）。首次运行时 `SurfaceViewPreviewTest.单帧光栅化成本在可接受量级` 报 59.3 ms > 50 ms 粗筛 —— 当时模拟器 qemu 正跑满 22 核；停掉模拟器后同一份代码通过。该测试只碰 `TerrainHeightField` / `SurfaceViewRasterizer`，与本轮改动的代码路径无关 | JVM 已验证 |
| `:app:installDebug` + `OPEN_STAGE` 启动 | Stage 起来，进程不退出 | 模拟器已验证 |
| 启动日志 | `HOME-SKY: 已加载母星系天球 stars/home_galaxy_equirect_2048.jpg 2048x1024` | 模拟器已验证 |
| 启动日志 | `STARMAP: 星表就绪 38053 群 · 连线 24917 条 · 最远 772.7 Mpc · 解析耗时 8939 ms` | 模拟器已验证 |
| 启动日志 | `STARMAP: 沙盘构造开始` / `控制面板已挂上` / `微波背景壳已就绪（starmap/cmb-planck2013.jpg）` | 模拟器已验证 |
| 截图取证（`shot.py --burst 8`） | 画面可用（均值 34–75、方差 63–70），舷窗与沙盘区域有内容 | 模拟器已验证（画出来没有） |
| 银河带**观感** | **未验证**：截图只有 2064×2208 的合成图，人眼判据需要真机或手动看一眼 | 未验证 |
| 缩放 / 旋转 / 触摸盘手感 | **未验证**：模拟器拖不动滑杆（KB C13） | 未验证 |
| 跃迁手感（第 6 档 12.9–129 Mly/s） | **未验证** | 未验证 |
| 真机帧率 / 内存（8K 天球 134 MB、25 MB 示踪） | **未验证** | 未验证 |

## 5. 未覆盖 / 下一步（按依赖排序）

1. **观感验收**：银河带在穹顶上的亮度（均值 0.035 / 带脊 0.14）与"带边缘是否有硬切"需要人眼判断；
   不达标就重跑 `bake_home_sky.py` 调 `--exposure-mul`（当前 8.0）。
2. **真机数字**：8K 天球（134 MB 显存）+ 25 MB 示踪 + 沙盘点云同场景的帧率与峰值内存。
3. **星场精度**：`ChartStarField` 目前是解析模型（指数盘 + 对数旋臂 + 核球），
   与子项目 `GalaxySampler` 的基因串采样不同；换实现只改这一个文件。
4. **飞船线框轮廓**：需要从 `shipfly.glb` 抽外轮廓（离线脚本 + 运行时一个 mesh 资源）。
5. **`GalacticSkyLayout` 远景层**：站在边缘行星系里回望星系核球，目前没有调用方。
6. **Abell 目标去留**：`ProceduralUniverse` 仍作为星表读不到时的降级来源保留。
   **探索记录迁移实际不存在**：全仓库没有任何持久化的"已去过"记录
   （只有 `ProceduralUniverse.kt:262` 与 `StarMapTargets.kt:21` 两处注释提到"不要让已探索的团变成另一个"），
   所以这一项是空操作，等真的做探索记录时再按 id 规则设计。
7. **沙盘"点在球外不画"的动态裁切**：目前只在建点时过滤。

## 6. 未决问题

- Cosmicflows-4 的 CDS 许可页 2026-11-11 返回 404，**逐字条款仍未取得**。公开参赛前必须重新核对。
- 类星体 24.28 MB 进 APK：包体增长已获用户同意，但**加载耗时与峰值内存没有在真机上量过**。
- `JUMP_OBSERVABLE` 的 12.9–129 Mly/s 是纸面标定，**模拟器与真机手感均未验证**。
- `SurfaceViewPreviewTest.单帧光栅化成本在可接受量级`（50 ms 上限）在整机满载时会被挤爆，
  2026-11-13 观察到三次。它是性能门槛而不是逻辑错误，但**门槛本身需要用真机/模拟器数字重定**，
  否则"红了再单跑"会掩盖真的性能回归。
- 母星系天球的"照片弥散晕"没有复现，是否要在渲染器侧补一层低频辉光，属于**美术判断**，留给用户看画面后决定。
