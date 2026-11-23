# 修改报告：星图三层形态标记 + T1/T2 底色同源

- 日期：2026-11-23
- 触发：执行缺口补全计划 `P2-B2`（缺口 #21b、#10 画面侧、#18 延伸）
- 影响面：需求 · 设计 · 代码（`starmap` / `starmap/adapter` / `surface` / `debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计新增 | 星图三层（星系团 / 星系 / 行星系）没有形态标记，最远档只能靠光点大小与文字区分 | 三种**互不相同的几何**钉在瞄准圈外：四角折角括号（8 段）/ 六边形环（6 段）/ 三角环（3 段） | 缺口补全计划 `P2-B2`；[`design/navigation.md` §2.5](../design/navigation.md) 的"远带可区分"判据 |
| 2 | 设计新增 | 判定"该画哪个形状"没有单一入口 | `StarMapTierMarks.shapeOf(lockedKind, level)`：锁到三层结构就跟着**目标**，否则表示"正在看哪一层" | 同上；避免适配层与面板各写一份 |
| 3 | 设计新增 | 调试只能显隐 `table / ring / dots / shell / ship` | 新增 `starmap layer tier on\|off`（`tier` 层每帧走 `applyLayerVisibility`） | 截图 A/B 取证需要 |
| 4 | 结构收敛 | T1 的底色在 `SphereProxy` 私有函数里现算，T2 的底色与法线细节 / 纹理 / 体积云混在 `colorInto` 里 | 两带各开放一个"只算底色"的生产入口：`SphereProxy.baseColorAt` / `TerrainSurfacePainter.baseColorInto`；`colorInto` 改为调用后者 | 让"同一 `(φ,λ)` 两带色差"成为可独立断言的性质 |
| 5 | 口径明确 | 两带底色"看起来是同源"但没有量化判据 | 纹素地距 = `CONTINENT_FOOTPRINT_M`（30 km）时，两带高度比与色板逐位相同；通道差 ≤ **1e-4**（设计阈值 0.02 的 1/200） | 新 `BandPaletteHomologyTest` |
| 6 | 几何修正 | 括号角点 `(±0.80, ±0.80)` 半径 1.13，超出单位半径、也超出固定包围盒 1.05 | 角点 `(±0.70, ±0.70)` 半径 0.99、臂长 0.30，全部端点 ≤ 1.0 | 标记按 `1.26 × 瞄准圈半径` 缩放，端点越界会让读数与截图对不上 |

## 2. 每条变更的展开

### 2.1 三层形态标记

- **原来的设计**：`docs/design/star-map.md` 只要求"最远档三层可区分"，没有规定区分手段；实现里三层共用同一套光点/壳，最远档的群光点被抽稀到 1–2 px，文字标签放不下。
- **新的设计**：
  - `StarMapTierShape`：`CLUSTER_BRACKETS` / `GALAXY_HEXAGON` / `SYSTEM_TRIANGLE`；
  - 笔画数 **8 / 6 / 3** 两两不同 ⇒ "形状不同"可以写成断言，不需要人眼；
  - 标记半径 = `StarMapSandbox.RETICLE_RADIUS_M × 1.26`，线半宽 = 半径 × 0.03；
  - 判定唯一入口 `StarMapTierMarks.shapeOf`：锁定目标种类优先（只认三个跃迁层级），星体 / 未锁定退回缩放层级；
  - 适配层只在**形状变化**时 `replaceWithMeshModel`（12–32 顶点），不随缩放逐帧重建。
- **为什么这样分**：`星图 → 飞行会话` 是单向镜像（锁定真值在会话），星图不该自己猜"锁到哪一层"；形状判定收成纯函数后，JVM 可测、适配层只做"换网格 + 摆位"。
- **影响**：`StarMapTierMarks.kt`（新）、`StarMapSandboxMesh.kt`、`StarMapRig.kt`、`StarMapSandboxHost.kt`、`DebugCommandParser.kt`；`starmap status` 新增 `层级=` 读数；`starmap layer` 多认一个 `tier`。

### 2.2 T1/T2 底色同源

- **原来的设计**：两带都调用 `SurfaceColorizer.biomeColorInto`，但 T1 用 `continentHeightM / amplitudeM`、T2 用 `heightForTexelM(texel) / amplitudeM`，且 T2 的底色和近景纹理、光照、云混在 `colorInto` 一个函数里 ⇒ "同源"只能靠读代码相信。
- **新的设计**：
  - `SphereProxy.baseColorAt(field, body, direction)`：T1 的底色（不含光照 / 云）；
  - `TerrainSurfacePainter.baseColorInto(x, y, z, heightM, texelGroundM, out)`：T2 的底色（真实反照率优先，否则同一色板）；
  - 当 T2 的纹素地距 = `CONTINENT_FOOTPRINT_M` 时，`heightForTexelM` 与 `continentHeightM` 是同一个采样足迹 ⇒ 两带底色**逐位相同**。
- **为什么只锁"同一采样尺度"**：T2 更近的纹素会加上山脉层（带限足迹变小），颜色**合理地**更细；锁死会让 T2 不能画山。
- **影响**：`SphereProxy.kt`、`TerrainSurfacePainter.kt`；无行为变化（`colorInto` 的调用关系不变）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/navigation.md` §2.5 | 新增「层级形态标记（2026-11-23）」表行 + 「为什么是段数 8 / 6 / 3」段与已知限制（行星系缩放层级不可达、人眼判据未验证） |
| `docs/design/landing-and-terrain.md` §5.2.1 | 新增「程序化底色在 T1 与 T2 同源（2026-11-23）」段：两个只算底色的入口、30 km 共同足迹、≤ 1e-4 判据、云量不在判据内 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P2-B2` 行补实测读数与档位；§9 状态表 W2 行改为「B2 已完成（2026-11-23）」 |
| `docs/changes/README.md` | 新增本报告一行 |
| `docs/requirements/index.md` | W2 状态改为「进行中（B1 / B3 / B2 完成）」，下一步 `P2-B4` |
| `docs/index/` | 本轮新增文件 / 符号的探针（`maintain-index` 技能结账） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `StarMapTierMarksTest`（13 例） | 段数 8/6/3 两两不同；闭合形态首尾相接；括号四角各由两条臂共用；端点全部 ≤ 1.0；跃迁层级映射一一对应、星体不占第四种形状 | JVM 已验证 |
| JVM `BandPaletteHomologyTest`（5 例） | 类地 / 荒漠 / 三个种子：两带底色最大通道差 ≤ 1e-4；`shade` 与 `shadeInto` 同实现；两带读同一外观配方 | JVM 已验证 |
| JVM 全量 `:app:testDebugUnitTest` | 0 失败（含 `SphereProxyTest` / `SurfaceViewPreviewTest` 等旧锁） | JVM 已验证 |
| 模拟器 · `starmap status` | 开局 `层级=… 星系团 四角括号 8 段`；`starmap view 0.2` → `星系 六边形环 6 段`；`warp lock chart:group/95594/g0/s0` → `行星系 三角环 3 段`；缩放均为 0.0101 m = 8 mm × 1.26 | 模拟器已验证 |
| 模拟器 · `starmap layer tier off/on` | 读数 `可见=false` / `可见=true` 跟随，形状与段数不变 | 模拟器已验证 |
| 截图 · 表上标记形状 | 标记直径约 2 cm、视距 1.16 m；截图与 ASCII 在表区无法可靠判读形状（`.tmp-shots/tier-triangle.png` 留档） | 未验证（人眼） |

## 5. 未决问题

1. **人眼判据**：三种形状在"1.16 m 视距 + 2 cm 标记"下是否真的能一眼分辨，需要人眼看 `.tmp-shots/tier-triangle.png`；本轮只证明了"段数 / 换形状 / 显隐"三件事。
2. **PLANETARY_SYSTEM 缩放层级可达性**：本轮实测 `starmap view` 的最低下限是该行星系的取景半径（约 103 AU），大于 `SYSTEM_VIEW_MPC`（80 AU），所以"靠缩放进入行星系层"在这个落点进不去；三角环目前靠**锁定**行星系目标到达。是否为取景半径加"至少压到 80 AU 以下"的规则属产品取舍。
3. **T1 顶点色 vs T2 底色的完整链路**：本轮锁的是"底色层"；T1 的云合成（`proxyDensity` 面积平均）与 T2 的体积步进是两条不同积分器，跨带云量的连续性不在本次判据内（旧结论见 BUG-0156）。
