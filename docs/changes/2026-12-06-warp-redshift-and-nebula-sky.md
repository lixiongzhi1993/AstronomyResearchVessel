# 修改报告：跃迁红移按相对论多普勒重做 + 天空背景球星云 / 立体星图体积雾

- 日期：2026-12-06
- 触发：负责人 2026-12-06 需求 3a / 3b（口述，见本轮对话）
- 影响面：需求 · 设计 · 代码（`warp` / `universe` / `starmap` / `tablet` 组合根）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求重做 | 跃迁前后各一片**手调单色**水幕（`WarpShearVision.FRONT_RGB` / `REAR_RGB`），档与档之间是拍脑袋色相，同一片里方向不同无差别，只有 ≥ `JUMP_SECTOR` 才出现 | 按**相对论多普勒**逐方向算色：速度档 → `β` → 多普勒因子 `D` → 光谱位移后的 sRGB；最低跃迁档 `β = 0.12`、顶档 `β = 0.9999`、巡航 `β = 0`；最低档 `JUMP_STELLAR` 就出现红移 | 负责人 3a 原文；`Relativity Park` 的「The computation」一节 |
| 2 | 新增 | 无 | 窗外光线补偿 `WarpExteriorLight`：按 `β²` 把深空层亮度从 1.0 提到最多 1.5 倍 | 负责人 3a 末句「窗外光线不足…可以酌情增加外部光照」 |
| 3 | 新增 | 母星系全景几乎没有彩色星云；程序化天图没有"一颗颗分开的星" | `SkyNebula`（域扭曲分形噪声 → 密度 → 发射线色度）、`SkyNebulaOverlay`（加法叠到两张天图，网格缓存 + 盘面偏置）、`SkyStarSpeckle`（往程序化天图烘星点） | 负责人 3b 原文；`BinaryConstruct/skyboxeditor` 的运行时 FBM 思路（未直接移植代码） |
| 4 | 新增 | 无 | 立体星图：`StarMapFogSprite.argbNebula`（同一套星云分形切成的加法雾片）+ `StarMapStarGlareSprite`（亮星四道衍射芒 + 光晕），接进沉浸星图 | 负责人 3b「星云拓展成体积雾，星光贴图用在立体空间」 |

## 2. 每条变更的展开

### 2.1 跃迁红移：从手调色表换成相对论多普勒

- **原来的设计**：`WarpShearVision` 给前后各一张固定色表（`frontRgb(tier)` / `rearRgb(tier)`），整片遮罩同色；生效判据是疾驰档（≥ `JUMP_SECTOR`）。
- **新的设计**：
  - 映射：`β` 只在「巡航 0 → 最低跃迁档 0.12 → 顶档 0.9999」之间取值，中间六档按**快度 `η = artanh β` 等分**（`log D ∝ η`，等价于"每升一档画面变化量相同"）。
  - `D = 1 / (γ(1 − β cosθ))`，`θ` 是视线与船头的夹角；遮罩**逐顶点**取色（`RelativisticDoppler.directionChromatic`），所以侧视也有色，不再"前一片蓝、后一片红"。
  - 光谱管线：把天光看成 5800 K 黑体照下的反射率 → 按 `D` 做波长位移 → 对 CIE 1931 配色函数（Wyman–Sloan–Shirley 解析拟合）重新积分 → 线性 sRGB。整条链对 `D` 光滑，不需要"档 → 色"对照表。
  - 加法层限制：窗外前景层全是加法（只能加亮、不能变暗），所以对外给两条取色——`shiftRgb`（含亮度、物理正确，给将来着色器路径）与 `chromaticRgb`（只保色相、极端红移退回饱和深红 `0x800000`，给现在的加法遮罩）。
  - 生效判据：`WarpRedshiftCurtain.isActive = 在跃迁途中 && 非逼近 && tier.isJump`，比疾驰档**低一档**（最低档 `JUMP_STELLAR` 就要有色）。
- **为什么改**：旧实现没有物理依据，而且侧视（最常见的看出去方向）什么都看不出。负责人要求以固定端点（12% / 99.99%）和"巡航无红移"重做。
- **影响**：`warp/WarpRedshiftCurtain.kt` 改为逐顶点取色；新增 `warp/RelativisticDoppler.kt`；`tablet/PortholeEditorHost.kt` 接线。
- **没覆盖的**：真机 GPU 版可以换回 `shiftRgb`（物理变暗），本轮仍走加法模拟器版。

### 2.2 窗外光线补偿

- **原来的设计**：深空层亮度 = 剖面自带倍数（`SkyProfile.deepSkyBrightnessScale`）。
- **新的设计**：最终倍数 = 剖面倍数 × `RelativisticDoppler.exteriorLightGain(β)`，`1 + 0.5·β²`，上限 1.5。只接深空层（它已有"倍数 → 重建顶点色"的成熟入口与防抖阈值）。
- **为什么改**：`β → 1` 时侧后方被 `D⁴` 压暗，窗外越来越黑；红移色相靠加法自己可见，但背景内容需要补偿。
- **影响**：新增 `warp/WarpExteriorLight.kt`；`PortholeEditorHost.applySkyProfileNow` 里 `setDeepSkyBrightness` 的入参改由它算。
- **没覆盖的**：星点 / 星尘 / 星系后掠的亮度仍按原曲线，不与红移补偿联动。

### 2.3 天空背景球的星云与星点

- **原来的设计**：程序化天图只有积分器出的银河带；母星系全景是离线烘的照片，几乎没有彩色星云。
- **新的设计**：
  - `SkyNebula`：域扭曲 + 多倍频分形噪声得到密度场，再按 **Hα / [O III] / [S II] 发射线** 给色度（与项目已有的星云配色口径一致）。纯函数，只吃 `(u, v, seed)`。
  - `SkyNebulaOverlay`：把星云**加法**叠到天图上。两个烘焙入口（程序化天图 / 母星系全景）共用同一份实现；192×96 网格缓存（低频结构，成本从"每像素"降到"每张图一万七千次"）；盘面偏置（`v ≈ 0.5` 附近浓、两极保留 18%）；种子 = 星系稳定 id，**同一种子逐像素不变**。
  - `SkyStarSpeckle`：往程序化天图里烘"一颗颗分开的星"（球面均匀 + 幂律亮度），补上程序化档缺亮星层的缺口。
    > 2026-12-06 晚已被 [`2026-12-06-star-band-placement-and-opaque-core.md`](2026-12-06-star-band-placement-and-opaque-core.md) 取代：
    > 星点位置改由星系模型的视线积分亮度决定（`SkyStarPlacement`），星心纹素改为不透明。
- **为什么改**：负责人 3b；母星系图实测饱和度 > 0.35 的像素只占 0.03%，不补就是一片灰带。
- **影响**：`universe/GalaxySkyTexture.kt`、`universe/HomeGalaxyPanorama.kt` 接入；新增 `universe/SkyNebula.kt`、`SkyNebulaOverlay.kt`、`SkyStarSpeckle.kt`。
- **没覆盖的**：星云形态 / 配色是否"好看"属专门分支的观感目标，本项目只判"画出来了、同一星系逐像素稳定"。

### 2.4 高速飞行时星云如何同步渐变（需求 3b 的研究结论）

- **结论**：星云**不随飞行位移渐变，只随"在哪颗星系"换一次，换的那一帧被白闪盖住**。
- **依据**：
  1. 星云是天球上的远景（盘内 HII 区，几十到几千光年），玩家位移相对它几乎为零 ⇒ 平移不改变角位置。`SkyNebulaOverlay` 的签名里**根本没有观察点参数**，这不是约定而是签名本身。
  2. 天图会随盘内位置重烘（0.30 kpc 阈值），重烘变的是银河带（视线穿过盘面的角度变了），星云因为同种子而**逐像素不变**。
  3. 换星系时整张天图一起换（母星系 / 程序化 / 虚空黑底三者互斥），走 `SkyBackdropTransition` 的"抬盖 → 换 → 揭盖"闪光；不给星云单独做淡入淡出，避免"云先消失、带子后消失"。
  4. 速度本身不改星云：跃迁窗外的色是 `RelativisticDoppler` 驱动的加法色幕，叠在天图之上；疾驰档直接撤掉天图，星云随之离场。
- **没覆盖的**：星系内 0.30 kpc 重烘的星云"逐像素不变"目前是纯函数层保证（同种子），模拟器未做两次重烘的像素 A/B。

### 2.5 立体星图的体积雾与星光贴图

- **原来的设计**：星图体积雾是各向同性雾片；亮星用实心核 + 软边的点精灵。
- **新的设计**：
  - `StarMapFogSprite.argbNebula`：把 `SkyNebula.densityAt` 的噪声切成加法雾片，让星图的雾与窗外星云同一种形态。
  - `StarMapStarGlareSprite`：64×64 的亮星贴图 = 核心高斯 + 光晕高斯 + **四道正交衍射芒**（艾里斑第一环外侧的芒来自圆形光圈支撑，只有四道）。
  - 两者在 `starmap/immersive/adapter/ImmersiveChartTextures` 里建贴图，失败时雾退化成纯色半透明片。
- **没覆盖的**：真机星芒的观感、雾片密度是否够"立体"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/warp-vision-filter.md` | §3.1 取色改为相对论多普勒（`β` 表替换手调色相表、加法层两个颜色出口、生效判据降到 `tier.isJump`、窗外亮度补偿）；§4 实现落点补两个新文件；§5 加第 8 条 JVM 判据 |
| `docs/design/sky-backdrop-and-approach.md` | 新增 §1.5.1「星云与天图的同步口径」：签名无观察点、同种子逐像素不变、只随星系在白闪峰值换一次 |
| `docs/design/immersive-star-map.md` | §7 体积雾补两条：雾片切星云噪声（结构归噪声、颜色归光谱）、焦点星四道衍射芒 |
| `docs/index/modules.md` | 新增一行「跃迁红移重做 + 星云天图（2026-12-06 需求 3a/3b）」 |
| `docs/index/files.md` | 新增 6 个源码文件 + 6 个测试文件的行 |
| `docs/index/symbols.*` | 脚本重生成 |
| 本报告 | 新建 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --rerun-tasks`（全量） | 592 套 / 5 550 例 / 0 失败 / 1 跳过 | 模拟器已验证（JVM 单测） |
| `RelativisticDopplerTest` / `WarpExteriorLightTest` / `SkyNebulaTest` / `SkyNebulaOverlayTest` / `SkyStarSpeckleTest` / `StarMapSpriteTest` | 端点 β、快度等分、逐方向取色、色相单调、同种子不变、加法只增不减、同种子网格一致等口径锁全绿 | 模拟器已验证（JVM 单测） |
| 程序化天图导出 PNG（`DEBUG_PROCEDURAL_SKY_DEMO` 临时打开 + `sky procedural`） | 天图含银河带 + 彩色发射区（`red_excess>25` 占 0.45%、饱和度 > 20 占 4.8%），星云确实烘进了贴图 | 模拟器已验证（像素统计） |
| 模拟器启动 / `status` / `sky procedural` / `scene objects` | 无崩溃、星空剖面切换正常、新的天空通路不破画面 | 模拟器已验证（冒烟） |
| 舷窗红移画面的人眼判据 | **未验证**：调试 `tier` 只改档位、不改 `WarpTransit.phase`，疾驰档需要一次真实跃迁才点亮；固定相机下舷窗也只占屏幕一角 | 未验证 |
| 星云"好不好看" / 星芒观感 | 属专门分支的观感目标，本项目不判 | 未验证 |

## 5. 未决问题

- 真实跃迁（`WarpTransit.phase == TRANSIT`）下的舷窗红移**没有模拟器取证**：需要一个"把 phase 推到 TRANSIT"的调试入口，或走完整跃迁流程。本轮没有新增这个后门——它会让 `inTransit` 变成可伪造状态，与第一性原理 §四「不绕过过程」冲突，留待真机 / 完整跃迁流程验证。
- 星系内 0.30 kpc 重烘的"星云逐像素不变"只有纯函数层保证，缺一次同星系两次重烘的像素 A/B。
- `shiftRgb`（物理变暗）目前没有消费者，真机 GPU 通道接上后再启用。
