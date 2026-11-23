# 修改报告：T0 圆面图集扩到六槽，四类行星各有底色

- 日期：2026-11-22
- 触发：执行缺口补全计划 `P2-B1`（缺口 #18「T0 灰面 / 气巨无条带 / `ICE` 不可达」）
- 影响面：需求（视觉口径）· 设计（`BodyDiscSkin` 六槽 + 矮行星冰质判据）· 代码（`universe/` · `navigation/` · `porthole/` · `debug/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | T0 圆面图集 **2 槽**（`GENERIC` 左 / `EARTH` 右），宽度 512×256 | **6 槽**（`GENERIC` / `EARTH` / `GAS_GIANT` / `ICE_GIANT` / `DESERT` / `ICE`），宽度 1536×256 | 计划 `P2-B1` |
| 2 | 行为（画面） | 除地球外一律画成"径向渐变 + 顶点色 tint"的灰球，木星 / 海王星 / 火星 / 冥王星在远处长得一样 | 四类各有**烘进图集的底色**：气巨暖棕细条带、冰巨青蓝条带、荒漠沙色矿斑、冰质霜白 + 深盆 | 同上 |
| 3 | 设计 | 槽位判定散在 `SystemSkyFromCruise` / `SystemSkyLayout` 两处（各写一遍 `EarthIdentity.isEarth`） | 收敛到 `BodyDiscSkinRules`（唯一入口），两条生产者只调它 | 解耦规则：单一所有者 |
| 4 | 设计 | 矮行星一律按荒漠画（`PlanetPreset.ICE` **无产品路径**） | 矮行星按**平衡温度**分：≤ `DWARF_ICE_MAX_TEMPERATURE_K = 120 K` 走冰质，否则荒漠 | 第一性原理 P1：冥王星是冰的、谷神星是岩石的 |
| 5 | 设计（新增判据） | 圆面观感只能靠人眼看（KB C20 / C81） | 「天体层重建」日志追加 `槽位=木星:GAS_GIANT …`（半角最大的 3 颗），槽位走错时直接读日志 | 本轮取证需要一条不依赖截图的判据 |
| 6 | 性能 | 每次重建都重烘全部槽 | 静态槽（0/2/3/4/5）跨次缓存，地球观察者重烘只重画槽 1 + `System.arraycopy` | 实测：全烘 298 ms / 37 ms（静态槽缓存命中） |

## 2. 每条变更的展开

### 2.1 图集从 2 槽扩到 6 槽

- **原来的设计**：`BodyImpostorTexture.kt` 的 `BODY_DISC_ATLAS_WIDTH_PX = BODY_DISC_TEXTURE_SIZE_PX * 2`，
  左槽 `GENERIC`（纯强度渐变，颜色靠 `SkyBody.red/green/blue` 顶点色），右槽 `EARTH`
  （`EarthDiscBake` 的真实反照率，顶点色置白）。
- **新的设计**：`BODY_DISC_SLOT_COUNT = 6`，`BODY_DISC_ATLAS_WIDTH_PX = 256 × 6 = 1536`。
  枚举顺序即 UV 顺序（**新增项只能加在末尾**，否则既有槽的 UV 全漂）：

  | 序号 | 槽 | 烘什么 | 顶点色 |
  | --- | --- | --- | --- |
  | 0 | `GENERIC` | 纯径向强度（无颜色） | 保留生成侧 tint |
  | 1 | `EARTH` | 真实反照率（逐观察者重烘） | 白 × 相位亮度 |
  | 2 | `GAS_GIANT` | `PlanetPreset.GAS_GIANT`：暖棕纬向条带 + 湍流 | 白 × 相位亮度 |
  | 3 | `ICE_GIANT` | `PlanetPreset.ICE_GIANT`：青蓝纬向条带 | 同上 |
  | 4 | `DESERT` | `PlanetPreset.DESERT`：沙色矿物地表，**没有蓝色海洋** | 同上 |
  | 5 | `ICE` | `PlanetPreset.ICE`：冰原 + 深盆 + 脊线 | 同上 |

  2–5 由 `fillPlanetDiscSlot` 用 `PlanetSurfaceShader.sample(...)` 烘：把四边形坐标按
  正交半球投影换成球面法线（`east = quadX / DISC_EDGE_RATIO`、`north = -quadY / …`、
  `nz = sqrt(1 - east² - north²)`），种子 = `DISC_SLOT_BAKE_SEED + slotIndex`（逐位可复现）。
- **为什么改**：缺口 #18 的可见症状是"远处所有行星都是同一颗灰球"，玩家在星图上分不出
  气巨 / 冰巨 / 荒漠 / 冰质。这属于原则 2（画面表现）在**模拟已经算对之后**的欠账。
- **影响**：`BodyImpostorMesh` 的 UV 按 `atlasUOrigin / atlasWidthShare` 平移；
  `bakeCarriesAlbedo = discAtlas && discSkin != GENERIC` 决定顶点色是否置白
  （否则给反照率叠两层滤色 —— BUG-0149 的老坑）。
- **没覆盖的**：`PlanetProfile` 里的云 / 大气 / 环仍由圆面着色器负责，图集不画这些。

### 2.2 槽位判定收敛到 `BodyDiscSkinRules`

- **原来的设计**：`SystemSkyFromCruise.bodiesOf` 与 `SystemSkyLayout.bodiesOf` 各写一遍
  `if (EarthIdentity.isEarth(planet.name)) BodyDiscSkin.EARTH else BodyDiscSkin.GENERIC`。
- **新的设计**：新增 `universe/BodyDiscSkinRules.kt`，判据只有一处：

  | 输入 | 槽 |
  | --- | --- |
  | 真实地球（`EarthIdentity`） | `EARTH` |
  | `PlanetKind.GAS_GIANT` | `GAS_GIANT` |
  | `PlanetKind.ICE_GIANT` | `ICE_GIANT` |
  | `PlanetKind.DWARF_PLANET` 且 `T_eq ≤ 120 K` | `ICE` |
  | `PlanetKind.DWARF_PLANET` 且 `T_eq > 120 K` | `DESERT` |
  | `TERRESTRIAL` / `SUPER_EARTH`：`SurfaceClimate.TEMPERATE` | `GENERIC` |
  | `TERRESTRIAL` / `SUPER_EARTH`：`ARID` / `CLOUDED` / `AIRLESS` | `DESERT` |
  | 卫星（`ofMoon()`） | `DESERT` |

- **为什么改**：两条生产者各写一遍 ⇒ 同一颗天体"巡航中"与"到站后"会换一张脸，
  而且不报错、只能靠人眼发现（KB C20）。收敛到一处后，这条一致性由单测锁。
- **影响**：`SystemSkyFromCruise` / `SystemSkyLayout` 的 `discSkin` 赋值各改一处。
- **没覆盖的**：温带类地行星（有海洋的那种）仍走 `GENERIC` —— 真实反照率目前只有地球一份皮肤。

### 2.3 矮行星按平衡温度分"冰质 / 荒漠"（让 `PlanetPreset.ICE` 可达）

- **原来的设计**：`PlanetKind.DWARF_PLANET` 一律 `DESERT`；`BodyDiscSkin.ICE` 有枚举、有烘焙、
  但**产品路径上没有消费者**，B1 的验收项「`ICE` 有可达路径」一直挂着。
- **新的设计**：`DWARF_ICE_MAX_TEMPERATURE_K = 120.0`，判据用 `Planet.equilibriumTemperatureK`。
  真实数据的两簇隔得很开，分界落在空档中间：

  | 天体 | 平衡温度 | 槽 |
  | --- | --- | --- |
  | 谷神星（2.77 AU） | ≈164 K | `DESERT` |
  | 冥王星（39.5 AU） | ≈37 K | `ICE` |
  | 妊神星 / 鸟神星 / 阋神星 | ≈28–31 K | `ICE` |

- **为什么改**：三种候选路径（新增 `PlanetKind.ICE_DWARF` / 冷矮行星判冰质 / 只做前三类、冰质另议）
  里，这条**不需要扩数据模型**、判据来自本项目已有的物理量（`PlanetModel` 的温度公式），
  并且"冥王星是冰的、谷神星是岩石的"本身就是模拟正确性问题（原则 1），不是美术偏好。
- **影响**：`BodyDiscSkinRules.of()` 的 `DWARF_PLANET` 分支；新增单测
  `BodyDiscSkinRulesTest`（真实太阳系天体 + 分界两侧余量 ≥ 20 K）。
- **没覆盖的**：`PlanetKind` 没有"冰矮行星"这个类型，地表 / 大气的物理口径仍按矮行星处理；
  若将来要把"冰质"提升成物理类型（影响地形、反照率、着陆），要另开一条需求。

### 2.4 新增日志判据 `槽位=`

- **原来的设计**：`PORTHOLE-SPACE: 天体层重建 …` 只报地球那一颗（`地球槽` / `地球顶点色`）。
- **新的设计**：追加 `槽位=<名>:<槽> …`（按半角降序取前 3）。理由写在常量注释里：
  一个系统 14–15 颗天体全列会淹没日志，而角径小的天体在窗面上只有几个像素，
  本来就分不出槽位。
- **为什么改**：本轮验收需要一条**不依赖截图**的判据（KB C81：T0 圆面上 1° 半角只有 ≈45 px）。
- **影响**：`PortholeSpace.bodyDiscSlotSummary()` + `DISC_SLOT_SUMMARY_BODY_COUNT = 3`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P2-B1` 的「进度」写成完成 + 证据 + 明确未验证项 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | 新增 **C81**（T0 图集的可视域 / `planet` 不漂 / C72 矩形不稳定 / 日志判据） |
| `docs/knowledge-base/CHANGELOG.md` | 追加 C81 一行 |
| `app/src/main/java/.../universe/SkyBody.kt` | `discSkin` 的文档从"只有地球用 EARTH"改成六槽 + 规则入口 |
| `app/src/main/java/.../universe/BodyImpostorTexture.kt` | `ICE` 槽的文档补上可达路径 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `disc atlas`（模拟器，运行时） | 6 槽全部有像素：`GENERIC 45353/7177 218,218,218 c1` / `EARTH 45340/7208 121,136,161 c8` / `GAS_GIANT … 174,141,107 c17` / `ICE_GIANT … 78,135,168 c17` / `DESERT … 185,147,108 c4` / `ICE … 114,147,167 c5`（像素/实体像素 + 均色 + 相邻行对比） | `模拟器已验证` |
| 上传与缓存耗时（模拟器） | 首次 `全部填充=298 ms 上传=797 ms 尺寸=1536×256`；地球重烘 `静态槽=0 ms 全部填充=37 ms 上传=453 ms` | `模拟器已验证` |
| 槽位路由（模拟器，`槽位=` 日志） | `木星:GAS_GIANT` · `土星:GAS_GIANT` · `天王星:ICE_GIANT` · `海王星:ICE_GIANT` · `火星:DESERT` · `金星:DESERT` · `地球:EARTH`（`地球槽=1`、`地球顶点色=0.85/0.85/0.85` = 白 × 相位亮度）· `月球:DESERT` · `谷神星:DESERT` · `冥王星:ICE` · `妊神星:ICE` | `模拟器已验证` |
| `:app:testDebugUnitTest` | **3003 例 / 0 失败 / 1 skipped**；新增 `BodyDiscSkinRulesTest` 9 例、`PlanetDiscAtlasSlotsTest` 5 例（含"条带类行对比 ≥ 斑块类 + 8"与"两两可分"） | JVM 已验证 |
| 截图取证 | `.tmp-shots/b1win-{gas,icegiant,desert,earth,dwarf}.png`（1.0° 半角 + `face window body <i>`，5 张 MD5 互不相同） | **未验证**：T0 档 1° 只有 ≈45 px，肉眼判据受 KB C20 / C81 限制，需开发人员看原图 |

## 5. 未决问题

1. **"肉眼可分"到底看哪一档** —— **开发人员 2026-11-23 决定：先记账不动，与 B6（大气 / 云壳）一起定。**
   T0 图集（<1.2°，≈45 px）按 KB C81 只能分底色；要分条带必须 ≥1.2°，而那里是着色器圆面（ADR-0026）。
   在判据定下来之前，B1 的临时验收口径是"底色可分 + 各槽有像素 + 路由正确"（见 §4 表），
   **不据此关闭"条带肉眼可分"这条需求**，也不把着色器圆面那段的条带算作已验收。
2. ~~**`face window body` 后圆面是否在窗心**：本轮 `planet 20 2` + `face window body 2` 后
   `surface gpu status` 报 `圆面地球 … 应在=(0.00, 1.65, -900.00)`（居中），
   但 `land 66700000 2` + 同一指令报 `应在=(70.45, 447.32, -778.73)`（离轴 ≈30°）。
   两条路径给不同结果，未判"预期差异"还是"缺陷"。~~
   **2026-11-23 已定性并修复：见 [BUG-0174](../bugs/BUG-0174-face-window-body-index-base.md)。**
   不是对齐缺陷：`face window` 的 `body N` 是**天球表下标**（0 = 中心天体），`body 2` 是金星，
   而 `planet` / `land` 的「行星下标」2 是地球 —— 是"对齐金星、量地球"。
   修法：回执印天体名、`help` 写明两套基准、新增下一帧实测的 `FACE-CHECK`（实测 `body 3` = 地球 → 0.01°）。
   同时发现 `surface gpu status` 的 `位置 / 应在 / 前轴` 在圆面离开注视锥后会定格，
   已补 `现夹角 / 天向 / R` 三件现算读数。
3. 类地温带行星（有海洋的那种）的圆面仍借用地球皮肤之外的通用色，等 B6（大气 / 云壳）一并做。
