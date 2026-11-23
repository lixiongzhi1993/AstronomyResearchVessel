# 修改报告：地表几何改用 `pre_dev_celestial_lab` 的高度场（阶段 E，直接替换）

- 日期：2026-11-16
- 触发：用户 2026-11-16 17:23 —「子项目集成，是直接替换当前项目的天体生成（天体表面世界生成），不需要保留当前项目的旧天体生成」；
  17:45 在选项里选 `replace_terrain_now`（连地形几何一起换）与 `write_patch_note`（写子项目上游补丁说明）
- 影响面：需求 · 设计 · 代码（`celestial/terrain`、`surface`）
- 前置报告：[阶段 B 外观替换](2026-11-16-celestial-lab-phase-b-replacement.md)、[阶段 A 纯函数并入](2026-11-16-celestial-lab-phase-a.md)

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 高度 = `amp × (0.55·continent + 0.30·base + 0.15·(2·ridge−1))`，三层 `SeededNoise` | 高度形状全部来自 `celestial.terrain.SurfaceTerrain`（15 段自仿射频带，绝对米量纲），旧公式整体删除 | 用户「直接替换、不保留旧天体生成」 |
| 2 | 设计修正 | 海平面 = 平均球面（高度 > 0 即陆地，约 50%） | 海平面 = 零点下方 `0.55σ`（`σ = sqrt(ΣA²)`），陆地约 29% | 迁入公式；与 `universe-generation.md` §「海平面取 70% 分位」一致 |
| 3 | 设计修正 | 细节层按 `detailWeightForTexel` 连续加权，门槛随**天体半径**缩放（地球最细 2.5 km） | 细节按 `bandWeightFor(λ, footprint)` 逐频带淡出；门槛是**绝对米**（最细几何波长 1.8 m） | 迁入频带表以绝对米定义 |
| 4 | 设计修正 | T1 代理顶点色用 `continentHeightM / (amp × 0.55)` 归一化 | 改为 `continentHeightM / amp`（迁入后大陆层本身就以 ±amp 为量纲） | 同上，避免代理球色阶饱和 |
| 5 | 接口变更 | `normalAtInto(..., detailWeight)` | `normalAtInto(..., texelGroundM)`；`normalAt` 改为委托它（同一段数学） | 权重已揉进频带淡出，再乘一次会重复衰减 |
| 6 | 新文件 | — | `celestial/terrain/SurfaceTerrain.kt`（含标量重载 `heightMeters(x,y,z,footprint)`、`moisture(x,y,z,footprint)`） | 迁入需要，见文件头来源 |

## 2. 每条变更的展开

### 2.1 高度形状换成迁入的频带表

- **原来的设计**（`landing-and-terrain.md` §5.2，2026-11-02 版）：
  大陆 2 层 / 基础 4 层 / 山脊 3 层，权重 0.55 / 0.30 / 0.15，频率 `3.0` 与 `318`。
- **新的设计**：`SurfaceTerrain` 的 15 段频带（2,800 km 大陆 → 0.035 m 草叶），
  每段振幅是该段的 **1σ**（噪声已归一到单位标准差），形状与振幅表逐字来自子项目。
  `TerrainHeightField` 只做两件事：把 `±3σ` 映到天体振幅 `amplitudeM`（并硬夹紧），
  以及把"纹素地距"换成采样足迹。
- **为什么改**：用户明确要求直接替换；迁入的表比旧三层多出**按坡度标定过**的亚米级频带
  （BUG-0004 的 12° 上界）与湿度 / 斑驳度场，近景不再是一块色板。
- **影响**：`TerrainHeightFieldTest` / `TerrainBandLimitTest` / `SphereProxyTest` 的
  常量与判据改为新口径；`docs/design/landing-and-terrain.md` §5.2 重写。
- **没覆盖的**：子项目的平面 4 km 世界（`surface/SurfaceWorld.kt`）与 `descent/` 渲染器
  **不迁**——前者是方形地图（`WORLD_SIZE_METERS = 4_000`、`MAX_RELIEF_METERS = 620`），
  放到球面上会露接缝；后者是整条下降镜头管线，超出"换地表公式"的范围。

### 2.2 海平面从"平均球面"改成"0.55σ 水位"

- **原来的设计**：`h` 的符号就是海陆，海上与陆上各约一半。
- **新的设计**：`h_meters = h_raw − 0.55σ`；`landFraction()` 实测 0.13–0.35（取决于种子）。
- **为什么改**：子项目按 `P(h > 0) ≈ 29%` 校准过（地球陆地占比），
  且 `universe-generation.md` 的口径本来就是"海平面取 70% 分位"。
  旧公式的 50% 是没做海陆比的副作用，不是设计。
- **影响**：近域画面里"全是海"的概率从 50% 升到 71%。这是设计口径，不是缺陷；
  但**降落在水面上的观感**（是否要禁止/提示）没有设计条款，留给下一次拍板。
- **没覆盖的**：水面渲染（镜面、波纹）仍按色板处理，没有新增水面材质。

### 2.3 LOD 与"纯函数"的边界重新划线

- **原来的设计**：几何与碰撞用 `heightM`（全部 9 层），T2 画色用 `heightForTexelM`（带限），
  两者在"权重 = 1"处逐位相同。
- **新的设计**：几何 / 碰撞固定用 `GEOMETRY_FOOTPRINT_M = 1.0 m` 采样 ⇒ 仍是**方向的纯函数**；
  `heightForTexelM(direction, texelGroundM)` 用真实纹素地距，在 `texel = 1.0 m` 处与 `heightM` 逐位相同。
- **为什么改**：迁入的高度场随足迹淡出频带（这是它的 LOD 机制）。若几何也跟着变，
  §5.1 的三条性质（不同 LOD 对得上 / 碰撞与渲染一致 / 卸载重算不变）会立刻失效。
- **影响**：`TerrainBandLimitTest` 的"逐位相同"改为"在几何足迹处逐位相同"；
  `detailWeightForTexel` 的门槛不再随半径缩放。
- **没覆盖的**：**没有实测** `heightM` 的每次采样成本（12 个频带 × 3–6 octaves ≈ 45 次噪声），
  旧公式是 9 层。地形块建件耗时与 T2 法线成本必须在真机/模拟器上量一次。

### 2.4 `landFraction` 的一处有意修正（与子项目不同）

子项目原签名 `landFraction(seaLevelMeters)` 与 `heightMeters` 内部已减海平面的事实冲突，
等于把水位减两次（实测陆地 13.5%，设计是 29%）。这里改成
`landFraction(extraSeaLevelOffsetMeters = 0.0)`，默认即基准海平面。已写进上游补丁说明。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §5.2 | 旧三层公式整段替换为迁入频带表 + 海平面 + LOD 口径；旧设计保留为"历史"说明 |
| `docs/architecture/ADR-0021-celestial-lab-integration.md` | 阶段 E 标记为已落地，写明几何替换口径 |
| `docs/changes/2026-11-16-celestial-lab-upstream-patch-note.md` | 新增：要回灌子项目的三处改动 + 一处 bug 修正 |
| `docs/changes/README.md` | 新增本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` | **2 149 例 0 失败**（新增 `SurfaceTerrainTest` 9 例；改写 `TerrainHeightFieldTest` / `TerrainBandLimitTest` / `SphereProxyTest` 的旧判据） | JVM 已验证 |
| 海陆比 | `SurfaceTerrain.landFraction()` 在 0.19–0.39（种子 2026），与 29% 设计一致 | JVM 已验证 |
| 亚米级坡度 | `maxTypicalSlopeDegrees(2.0) ≤ 12.5°`（BUG-0004 的结构性锁） | JVM 已验证 |
| 离线 T2 预览 | `artifacts/t2/terrestrial-{5m,50m,3km,30km,300km,3Mm}.png` 重新烘出；近域整窗为海（该采样点落在水域），3 Mm 起出现陆地色；无全黑/全白/NaN | JVM 已验证（图像） |
| T2 单次光栅成本（探针，临时用例已删） | 5 m 高度、144×108 = 15,552 纹素：**150 ms**（旧公式按同形态复刻推算约 47 ms）；运行时 7,552 纹素折算约 83 ms，**4× 超 15–20 ms 预算** ⇒ 另立 [BUG-0116](../bugs/BUG-0116-terrain-field-replacement-quadruples-t2-raster-cost.md) | JVM 已验证（成本） |
| 单次 `heightM` / 法线 | 738 → **1,709 ns**（2.3×） / 2,304 → **9,343 ns**（4.1×） | JVM 已验证 |
| 模拟器实跑 | APK 已安装到 `emulator-5554` 并启动；空间层像素采集受 KB C20 限制，地形观感**未验证** | 未验证 |
| 地形块建件成本 | 未测（旧公式 9 层噪声，新公式约 45 层/采样） | 未验证 |

## 5. 未决问题

1. **性能**：`heightM` 单次 1,709 ns（旧 738 ns），法线 4 次采样 9,343 ns（旧 2,304 ns）
   ⇒ T2 单次光栅涨到约 4 倍（7,552 纹素约 83 ms，预算 15–20 ms）。
   已记为 [BUG-0116](../bugs/BUG-0116-terrain-field-replacement-quadruples-t2-raster-cost.md)，
   候选修法 A/B/C 在该记录的 §4。**未修**，需要拍板。
2. **海面**：71% 的水面意味着靠港/降落经常落在水上。是否需要"禁止落在水面"或"水面行走"，
   属需求问题，未在本轮决定。
3. **T1 代理归一化**：`/amp` 之后高地是否会在代理球上过曝（色阶饱和）只有图像能判断，
   离线预览已看，但 12°–60° 的真实张角未验证。
