# 天体生成算法调研（2026-11-01）

- 状态：**调研完成，方案已实现**（2026-11-01）。代码：`universe/StellarModel.kt` /
  `universe/PlanetModel.kt` / `universe/PlanetOccurrence.kt`；
  参数与测试见 [`celestial-generation-params.md`](celestial-generation-params.md)
- 目的：为「M4 行星系接进跃迁目标链 / 天体几何实体」与后续「地表层」选定算法与来源
- 上位约束：[`ADR-0002`](../architecture/ADR-0002-universe-generation.md)（来源与许可）、
  [`ADR-0003`](../architecture/ADR-0003-space-scale-and-coordinates.md)（坐标分层）、
  [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc)
- 现行方案：[`universe-generation.md`](universe-generation.md)（本文不改它的结论，只补"拿什么资料去实现"）

> 本文每条结论都标档位：**已核实**（读了源码 / 许可原文）· **文献**（公开论文或官方文档，
> 本项目未实测）· **推算**（按公式算出来的数，可复算）· **未验证**（没查过或没有证据）。

---

## 0. 三句话结论

1. **`docs/example` 对本议题没有可用内容，且不该再投入。** 它是 SpaceEngine 安装目录，
   与生成算法有关的东西（shader / 星表 / 模型）全部在合规红线内，而允许读的 `.cfg`
   上一轮已经确认"没有生成参数"（§1）。
2. **现在缺的不是"更炫的算法"，而是断掉的物理链与统计形状。** 恒星只有 7 档常数（没有光度），
   雪线是固定 2.7 AU（没按光度缩放），行星数是 1–8 均匀分布 —— 所以"温度 / 宜居 / 大气"这一整层
   根本无从算起（§2、§3）。
3. **「天体几何实体」按 ADR-0003 应该是 impostor，不是 mesh。** 行星在 1 AU 外的角直径是
   0.005° 量级，比舷窗一个像素还小 20 倍；造球是白费面数（§7）。

---

## 1. `docs/example`：为什么这条路收益为 0

### 1.1 它是什么（已核实）

`E:\SpaceTraveler\docs\example\` 共 **305 个文件 / 4.11 GB**，结构为
`addons / config / data / save / system`，内含：

| 内容 | 例子 | 与"天体生成算法"的关系 |
| --- | --- | --- |
| `.pak` 星表与星历 | `data/catalogs/Catalogs.pak`（5.9 MB）、`data/ephemerides/DE436.pak`（100 MB） | **不能读**（打包资产 + 商业软件数据） |
| shader | `data/shaders/` | **不能读**（源码，EULA 标为 trade secret） |
| 模型 / 贴图 | `data/models/`、`data/textures/`（行星、地形、星系） | **不能读**（资产，EULA 禁止提取） |
| 语言与图形配置 | `data/locale/*.cfg`、`config/preset-*.cfg`、`config/main-def.cfg` | **允许读**（纯配置，§1.2） |
| 脚本 | `data/scripts/` | **不能读**（属于软件实现） |

该目录已在 `.gitignore` 第 60 行排除，`git ls-files docs/example` 为空 → **从未入库**（已核实）。

### 1.2 允许的边界（沿用已拍板的结论）

[`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md) §12 第 4 条：

> 允许读其中的 `.cfg` 纯配置文件……**绝不碰 `.pak`、`.exe`、`.dll`、shader 与 script**

上一轮读 `.cfg` 的结论也写在同一节 §12.1：**"没有任何生成算法或宇宙尺度参数"**
（全是渲染质量、缓存、后处理、路径）。只捞到两条 VR 手感参数（立体基线收缩、大气有效距离），
与生成算法无关。

### 1.3 结论

| 问题 | 回答 |
| --- | --- |
| 能从 `docs/example` 借鉴生成算法吗 | **不能**。有用的部分不可读，可读的部分没有 |
| 需要再翻一遍吗 | **不需要**。§1.2 已有明确结论，再翻只是重复合规风险 |
| 那参考什么 | 公开论文 + 白名单开源实现（§4、§5） |

**这与 [`deep-sky-catalog.md`](../astronomy/deep-sky-catalog.md) §1 的处理一致**：
星表用的是 OpenNGC / Abell，不是从安装目录解析出来的。

---

## 2. 现状盘点（代码事实，已核实）

| 层 | 现有实现 | 有什么 | 缺什么 |
| --- | --- | --- | --- |
| 星系团 | `ProceduralUniverse.clusterTargets` | 真实 Abell 方向 + 红移距离 | 只有"目标点"，无几何（M4 未做） |
| 星系 | `galaxiesOf` | 每团 6 个，角半径 0.8° 圆锥内散开 | 距离只按团距离 ±2% 抖动；无盘面/旋臂结构 |
| 行星系 | `systemsOf` + `PlanetarySystemGenerator` | 确定性主星 + 1–8 颗行星 | **不返回 `PlanetarySystem`**（M4 卡点） |
| 恒星 | `StarClass` 枚举（7 档） | 温度 / 质量 / 半径 / 权重 | **没有光度 L**；质量是档内常数，不是连续抽样 |
| 行星 | `Planet` 数据类 | 名称、类型、半长轴、半径、周期 | **没有质量 / 表面重力 / 平衡温度 / 自转 / 卫星 / 环 / 倾角** |

### 2.1 具体读数（`PlanetarySystem.kt`）

| 项 | 现值 | 位置 |
| --- | --- | --- |
| 恒星光谱型权重 | M 0.45 / K 0.20 / G 0.15 / F 0.10 / A 0.06 / B 0.03 / O 0.01 | `StarClass` 枚举 |
| 行星数 | `1..8` 均匀 | `MIN_PLANETS` / `MAX_PLANETS` |
| 最内轨道 | 0.03–0.6 AU 均匀 | `INNERMOST_MIN_AU` / `MAX` |
| 相邻倍率 | 1.4–2.0 均匀 | `ORBIT_SPACING_MIN` / `MAX` |
| 类型判定 | 只在 2.7 / 1.0 / 12.0 AU 三个固定阈值上按 `roll` 分档 | `pickKind` |
| 半径区间 | 0.4–1.6 / 1.6–2.4 / 8–13 / 3–5 R⊕ | `pickRadius` |
| 公转周期 | `P = √(a³/M)` | `orbitalPeriodYears` |

---

## 3. 五个真实缺陷（每条都给出可观察后果）

### 3.1 恒星没有光度 → 下游全线算不出来

`StarClass` 只给 `temperatureK / massSolar / radiusSolar`，**没有 `luminositySolar`**。
而雪线、宜居带、行星平衡温度三者都只依赖 L。后果：

- 现在**根本没有**行星温度（`Planet` 里没有这个字段）；
- 「熔岩 / 冰质 / 宜居」这些标签在 `PlanetKind` 里只按轨道半径猜，与主星无关。

### 3.2 雪线是固定的 2.7 AU，没有按光度缩放

`pickKind` 写死 `semiMajorAxisAu < 2.7`。物理上雪线约为 `2.7 AU × √(L/L☉)`
（0.0 节标为文献值，见 §4）。于是：

| 主星 | 真实雪线（推算） | 代码现在的判据 | 后果 |
| --- | --- | --- | --- |
| O 型（20 M☉，L ≈ 2.5×10⁴） | ≈ 430 AU | 2.7 AU | 星旁被塞满了"岩石行星"，而实际那里连尘埃都留不住 |
| M 型（0.35 M☉，L ≈ 0.025） | ≈ 0.43 AU | 2.7 AU | 0.5–2.7 AU 全被判成"内侧岩石行星"，气巨被判成岩石 |

**这一条是当前生成器最容易看出破绽的地方**：不需要任何天文知识，
摆两颗不同颜色的恒星在旁边，玩家就会觉得"这两套系统长得一样"。

### 3.3 行星数均匀 1–8，且不允许 0 颗

真实分布是"多数恒星只有 0–2 颗可探测行星"。均匀抽样让**每一次跃迁都热闹**。
这是**产品取舍而不是缺陷**（空系统扫兴），但必须显式记下来，否则以后调参数会来回摇摆。

### 3.4 行星缺少"能被看见"的属性

渲染远域天体至少需要四个量：**角直径、颜色（反照率或自发光）、亮度、是否有环**。
现在一个都没有。`Planet.describe()` 只能吐一行文字给 HUD。

### 3.5 系统到目标的链路断了（M4 的实质卡点）

`systemsOf(galaxy)` 只返回 `List<WarpTarget>`，`planetarySystemOf(systemId)` 是**另一次独立调用**。
所以"抵达某个行星系"时，调用方手上只有一个 id 和名字，拿不到那几颗行星。

---

## 4. 公开文献：该抄哪几条关系（全部标档位）

| # | 关系 | 公式 / 内容 | 来源 | 档位 | 用途 |
| --- | --- | --- | --- | --- | --- |
| L1 | 初始质量函数 IMF | `ξ(m) ∝ m^(−α)`，分段 α = 1.3 / 2.3 | Kroupa (2001), MNRAS 322, 231 | 文献（已在 `universe-generation.md` §1.3） | 恒星质量抽样 |
| L2 | 质量 → 光度 | `L/L☉ = (M/M☉)^3.5`（主序中段）；低质量段指数约 2.3 | Eker et al. (2018) 分段式更准；本文先按两段近似 | 文献 + **推算**（分段点未核实到原表） | 雪线 / 宜居带 / 温度 |
| L3 | 质量 → 半径 | `R/R☉ ≈ (M/M☉)^0.8` | 常用主序近似 | 文献 | 角直径与颜色 |
| L4 | 有效温度 | `Teff = 5772 K · (L/L☉)^0.25 · (R/R☉)^(−0.5)` | Stefan–Boltzmann 反解 | 文献 | 颜色 |
| L5 | 半径 → 质量（行星） | `log₁₀(R/R⊕) = C + S·log₁₀(M/M⊕)`，四段常数见下表 | Chen & Kipping (2017), ApJ 834, 17，Table 2 | **已核实**（NASA Exoplanet Archive 转引原表常数） | 质量 / 表面重力 |
| L6 | 行星出现率 | 半径 0.5–16 R⊕ × 周期 0.5–500 d 的 130 个分箱出现率 | Hsu et al. (2019), AJ 158, 109，Table 2（VizieR `J/AJ/158/109`） | 文献（表值需下载后核对） | 行星数量与轨道 |
| L7 | M 矮星出现率 | M 矮星的行星出现率与 FGK **不同**（小行星更多） | Dressing & Charbonneau (2015) | 文献（**表值未核实**） | 本项目 45% 是 M 型，不能套 L6 |
| L8 | 宜居带 | `0.95·√(L/L☉) < a/AU < 1.37·√(L/L☉)` | Kasting et al. (1993) 保守式 | 文献（已在 `universe-generation.md` §3.3） | 宜居标记 |
| L9 | 雪线 | `2.7 AU × √(L/L☉)` | 太阳系标定值 + 平方根缩放 | 文献 + **推算** | 行星类型分档 |
| L10 | 平衡温度 | `Teq = Teff·√(R*/(2a))·(1−A)^0.25`，A 默认 0.3 | 标准式 | 文献（已在 §3.3） | 表面温度 / 群系 |

### 4.1 L5 的常数（已核实，可直接写进代码）

`R = log₁₀(Rp/R⊕)`，`M = log₁₀(Mp/M⊕)`，`R = C + S·M`：

| 质量区间（M⊕） | C | S |
| --- | --- | --- |
| < 2.04 | 0.00346 | 0.2790 |
| 2.04 – 132 | −0.0925 | 0.589 |
| 132 – 26600 | 1.25 | −0.044 |
| ≥ 26600 | −2.85 | 0.881 |

**反查（半径 → 质量）只在 `1.23 ≤ Rp/R⊕ ≤ 11.1` 有效**。`11.1–14.3 R⊕` 是**退化的**
（第三段斜率为负，一个半径对应多个质量，官方文档明确说不要反查）。
本项目遇到 `Rp ≥ 11.1 R⊕`（气巨）时的处理建议见 §6.3。

### 4.2 一个必须提前说清的边界

L1–L10 全是**观测统计与拟合式**，不是"物理模拟"。它们能保证"量级说得通、
不同恒星旁的系统明显不同"，但**不保证任何一颗生成的行星真实存在**。
UI 文案不能把生成结果说成观测结果（这条已写在 `ProceduralUniverse` 头部注释里）。

### 4.3 数据可得性：L6 的原表目前**拿不全**（已核实，2026-11-01）

实际去取过，两条路都堵着：

| 路径 | 结果 |
| --- | --- |
| VizieR `J/AJ/158/109/table2`（`asu-tsv` 与 `nph-Cat/txt.gz` 各试一次） | **HTTP 504**，两次都是 |
| IOP 论文 HTML 里的 Table 2（已抓全文 584 行） | 表格里**中位数整列丢失**，只剩带 `<` 的上限单元格（例如 `0.50–1.00 d / 2.00–2.50 R⊕ → <5.3×10⁻⁴`）。典型 bin（0.5–2 R⊕、2–32 d）全是空格 |

**结论：不能承诺"照论文原表实现"。** 三条可用替代，按代价排序：

| 方案 | 做法 | 代价 / 风险 |
| --- | --- | --- |
| D1 | 再找可机读来源（arXiv 源码包 / 作者 GitHub / VizieR 稍后重试） | 时间不定，可能白跑 |
| D2 | 用**显式近似的出现率模型**：`dN/dlogP ≈ 常数`（每个 dex 约 1–2 颗）+ 半径分布偏小（小行星远多于巨行星）+ 论文 Table 3 的宜居带汇总值定标 | 拿不到逐 bin 真值；**必须在代码常量注释里写明"近似，不是 Hsu 2019 原表"** |
| D3 | 沿用 `universe-generation.md` §3.1 已写的 Fressin (2013) 分箱 | 更旧，且同样需要原表值 |

**建议 D2 + 留一条 TODO 指向 D1**。理由：本轮要的是"统计形状对"，逐 bin 真值对观感没有可感知差别，
而"把近似说成原表"是合规问题；标明档位之后两者可以同时成立。

---

## 5. 开源项目盘点（许可已逐条读到原文）

> 判定标准按 [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) 第二节：
> MIT / Apache-2.0 / BSD / CC0 可商用；MPL 是文件级 copyleft；GPL 传染；无许可一律不用。

### 5.1 可直接借鉴 / 移植（白名单）

| 项目 | 语言 | 许可（原文核对） | 能拿什么 | 建议用法 |
| --- | --- | --- | --- | --- |
| [calef/ymir](https://github.com/calef/ymir) | Rust | **MIT OR Apache-2.0**（`LICENSE-MIT` 原文已读） | **因果链分层**：`core → catalog → system → atmosphere → surface → climate → biome → detail`，下层不许依赖上层 | **架构蓝本**。与 `modular-decoupling.mdc` 的"只能向下依赖"同构，可直接照搬分层，不拷代码 |
| [irskep/stellardream](https://github.com/irskep/stellardream) | TypeScript | **MIT**（`LICENSE` 原文已读） | 最小的"出现率驱动"实现：`StarSystem{seed, stars, planets, habitableZoneMin/Max}`、`Star{starType, luminosity, mass, radius, color, metallicity}`、`Planet{distance, mass, radius, planetType}` | **Kotlin 蓝本的形状**。它的数据模型就是我们缺的那几个字段，照这个形状补即可。⚠ 许可原文的版权人写的是模板默认值 `azu`（不是仓库作者），若直接拷代码需在 NOTICE 里注明来源仓库 |
| [OpenSpace/OpenSpace](https://github.com/OpenSpace/OpenSpace) | C++ / OpenGL | **MIT**（README 明示 "permissive MIT license"） | 天文可视化架构：renderable 分层、impostor、按距离淡入淡出、时间与尺度分离 | 只读思路。**不拷代码**（C++/OpenGL 与 Spatial SDK 不通用） |
| [eobermuhlner/planet-generator](https://github.com/eobermuhlner/planet-generator) | Java | **MIT**（`LICENSE` 原文已读，Eric Obermühlner 2018） | 纯 Java 无依赖：地形网格、气候（温 / 降水 / 云 / 冰）、生物群系、陨击坑、任意点物理查询 | **地表层（M6+）候选**：语言与目标平台一致，可整库引入。**本轮不引入** |
| [Auburn/FastNoiseLite](https://github.com/Auburn/FastNoiseLite) | 单文件 Java | **MIT**（`LICENSE` 与 Java 源文件头都已读） | OpenSimplex2 / Perlin 等噪声，一个 `.java` 文件，含 Java 移植 | **噪声底座（地表层）候选**。若引入，保留文件头 MIT 声明即可 |

### 5.2 只读思路，不拷代码

| 项目 | 许可 | 为什么不拷 |
| --- | --- | --- |
| [CelestiaProject/Celestia](https://github.com/celestiaproject/celestia) | **GPL-2.0**（`COPYING` 原文已读） | 强传染。引用其公开说明的思路可以，**代码一拷就得整体 GPL**，与参赛/商业化冲突 |
| [gaiasky](https://gaiasky.space/licenses/) | **MPL-2.0**（官方许可页已读） | 文件级 copyleft：改动过的**文件**必须以 MPL 释出。只在"完全不拷文件"时安全 |
| [leonidgrr/accrete](https://github.com/leonidgrr/accrete)、[MOARdV/qcSystemGenerator](https://github.com/MOARdV/qcSystemGenerator)、[Sphinkie/StarGen-II](https://github.com/Sphinkie/StarGen-II) | 各自宣称 **MIT** | **谱系有问题，按"拿不准"处理。** Accrete 算法源自 Dole (1970) 论文，但真正被广泛传播的 1988 年 Matt Burdick 实现**发布时没有任何许可**（默认保留所有权利），后续所有分支的许可都无法回溯覆盖原代码；据论坛转述，原作者只口头同意过"非商业可用"。→ **不拷任何一行代码，只读 Dole 1970 的公开算法描述**（这属于"公开文献"档，可以自己实现） |

### 5.3 不可用

| 项目 | 原因 |
| --- | --- |
| Tholin's Procedural Planet（tholin.dev） | 站点与 GitHub 均**未找到许可证声明** → 按 [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) 第二节"无许可证声明一律不用"处理 |

### 5.4 这一节的净结论

**没有任何一个项目可以"整库搬过来当天体生成器"。** 可行的组合是：

```
分层与数据模型  ← ymir（MIT，架构）/ stellardream（MIT，字段形状）
天文关系        ← 论文（L1–L10）
噪声与地表      ← FastNoiseLite / planet-generator（MIT，留到地表层）
```

---

## 6. 三种方案与建议

### 6.1 方案 A：统计式自研（**推荐**）

按 §4 的关系链重写生成器，保持现有 SplitMix64 + FNV-1a 的确定性骨架。

```
seed → 恒星质量（IMF 抽样）
     → L（L2）→ Teff（L4）→ 颜色（已有 CIE 方案，universe-generation.md §2.3）
     → 雪线（L9）→ 行星数与轨道（L6/L7 出现率）
     → 半径 → 质量（L5）→ 表面重力
     → Teq（L10）→ 类型 / 大气 / 宜居（L8）
```

| 代价 | 说明 |
| --- | --- |
| 生成结果**全变** | 现有所有系统的行星序列都会不同。项目尚未发布，可接受，但要在文档里记一笔"这是破坏性变更" |
| 需要新增一份出现率参数表 | L6/L7 的表值要下载并落到代码常量里（带来源注释） |
| 仍是"统计像"而非"物理像" | 玩家看不到差别；要真物理就得走方案 B，代价见下 |

### 6.2 方案 B：移植吸积模拟（Accrete 类）

| 优点 | 代价 |
| --- | --- |
| 行星序列"长出来"的，有质量 / 密度 / 轨道演化的自洽性 | ① 谱系许可不明（§5.2）→ 只能照 Dole 1970 论文自己重写，等于重做一遍；② 计算量是方案 A 的百倍量级，一体机不能实时生成；③ 我们需要的只是"看起来有道理"，它的额外保真度在画面上体现不出来 |

**建议不做。** 唯一值得借的一点是"轨道间距不能任意"（已经有 `ORBIT_SPACING` 约束了）。

### 6.3 方案 C：直接引入 Java 库外包地表层

| 适合 | 不适合 |
| --- | --- |
| M6+ 的地表层（`planet-generator`，MIT、纯 Java） | 现在的天体层：它只做"一颗行星的地表"，不负责恒星、星系、跃迁目标 |

**建议：本轮不引入，留作地表层的候选，届时单独评估质量与性能。**

### 6.4 气巨的质量怎么定（L5 的补丁）

`Rp ≥ 11.1 R⊕` 无法反查质量。建议：**质量单独抽样（0.3–13 M_J 对数均匀），
半径取近似常数并按质量微调**。理由是气巨半径对质量几乎不敏感
（这正是 Chen & Kipping 第三段斜率为负的来源），视觉上完全够用。
13 M_J 是褐矮星边界，超过就不是"行星"了。

---

## 7. 视觉：天体几何实体 = impostor，不是 mesh

### 7.1 角直径（**推算**，公式 `θ = 2R/d`）

| 天体 | 距离 | 角直径 | 26 px/° 下 |
| --- | --- | --- | --- |
| 类太阳恒星（1 R☉） | 1 AU | **0.533°** | 13.9 px |
| 类太阳恒星 | 10 AU | 0.053° | 1.4 px |
| 地球（1 R⊕） | 0.05 AU | **0.098°** | 2.5 px |
| 地球 | 1 AU | 0.0049° | **0.13 px** |
| 木星（11.2 R⊕） | 5.2 AU | 0.0105° | 0.27 px |

> 26 px/° 取自 [`deep-sky-catalog.md`](../astronomy/deep-sky-catalog.md) §2.3。

**结论**：行星在轨道距离上**根本不是一个盘**。要在舷窗里看见它，必须给一个
**角直径下限**（显示约定），否则玩家永远只能看到恒星。

### 7.2 建议的显示下限

| 项 | 建议值 | 依据 |
| --- | --- | --- |
| 天体 impostor 半角下限 | **0.11°**（与 `DeepSkyMesh.MIN_HALF_ANGLE_DEG` 一致） | 统一"远域最小可见尺寸"这一个约定，避免两类天体两套规则 |
| 天体 impostor 半角上限 | 12°（同深空层） | 防止贴脸时糊满画面 |
| 成盘距离（地球，θ ≥ 0.11°） | ≈ **0.045 AU** | `2R/θ` 反算 |
| 成盘距离（木星，θ ≥ 0.11°） | ≈ **0.5 AU** | 同上 |

> ⚠️ **2026-11-01 落地时改了这两个下限**：上表的 0.11° 是按"舷窗 26 px/°、视场 12°"
> 算的，而现在的默认舷窗是**整墙标点几何**，视场约 **90°**（`star-dust-tuning.md` 实测），
> 0.11° 只有约 1.6 像素。实际取值：主星 **0.6°**、行星 **0.35°**
> （见 [`universe-visuals.md`](universe-visuals.md) §6.7）。深空层不变 —— 它画的是"面"。
> 角位置也**不是**物理轨道位置，而是按半长轴排序的显示约定（`SystemSkyLayout` 类注释）。

**这组数与 ADR-0003 §2.3 的"近域 20 km / 远域 impostor"是两层不同的判据**：
20 km 决定"能不能降落"，角直径下限决定"看不看得见"。二者不要混。

### 7.3 为什么不是 mesh

| 若造球 | 代价 |
| --- | --- |
| 每颗行星至少 5,120 面（icosphere 4 级） | 一个系统 8 颗 = 4 万面，还不含恒星与卫星 |
| 远看只有 0.13 px | **面数换 0.13 px**，纯浪费 |
| 与 `DeepSkyMesh` 是两套写法 | 深空层已经证明"朝向球心的四边形 + 径向衰减贴图"够用 |

---

## 8. 与 M4 的衔接（只列接口，不改代码）

| # | 要补的东西 | 形状 | 备注 |
| --- | --- | --- | --- |
| 1 | 系统展开带上行星系 | `systemsOf(galaxy)` 之外加 `systemDetailsOf(target): PlanetarySystem`，或让 `WarpTarget` 携带 `PlanetarySystem` | 二选一，取决于"是否允许目标对象持有大对象" |
| 2 | 恒星补光度 | `StarClass` 加 `luminositySolar`，或改成"质量连续抽样 + 派生量" | 见 §6.1 |
| 3 | 行星补质量 / 重力 / 温度 | `Planet` 加 `massEarth`、`surfaceGravityG`、`equilibriumTemperatureK`、`albedo` | 字段单位写进 KDoc |
| 4 | 天体 impostor | 新数据类 `BodyImpostor(direction, angularRadiusDeg, color, brightness)` | **不碰 SDK 类型**，与 `DeepSkyMesh` 同构 |
| 5 | 名称 | 复用 `ADR-0003` §2.4 的三音节方案 | 现在的 `"cluster:Abell 1656-G2-S3 b"` 太长，不适合 HUD |

**落地情况（2026-11-01 晚）**：#1 用 `ProceduralUniverse.planetarySystemOf(target)` 实现（目标不持有大对象）；
#2/#3 已实现；#4 落成 `SkyBody` + `SystemSkyLayout.bodiesOf` + `BodyImpostorMesh`，
并在抵达时挂到窗外（[`universe-visuals.md`](universe-visuals.md) §6.7）；#5 **未做**，HUD 行星行用 `b/c/d` 序号。

---

## 9. 已拍板（2026-11-01，负责人）

| # | 问题 | 决定 | 影响 |
| --- | --- | --- | --- |
| 1 | 生成器路线 | **A 统计式自研** | 按 §4 的关系链重写 `PlanetarySystemGenerator`；不移植吸积模拟、不引库 |
| 2 | 恒星模型 | **连续质量抽样**，派生 `L / Teff / 半径 / 颜色` | `StarClass` 从"生成输入"降级为"派生出来的分类标签"，不再决定质量 |
| 3 | 0 行星的系统 | **保底 1 颗** | 按出现率抽样，但结果 clamp 到 `≥ 1`；这个偏差必须在参数注释里写清 |
| 4 | M4 顺序 | **先接数据链**（目标里能拿到 `PlanetarySystem` 与行星），再做 impostor | 数据链是 impostor 的输入，顺序不可反 |

### 9.1 由此产生的破坏性变更

第 1、2 项会改变**每一个已有系统的生成结果**（恒星类型来自连续抽样而不是档位枚举，
行星序列随之全变）。项目尚未发布，可以接受；但要在实现时明确：

- 旧的 `StarClass` 权重表**不再是随机源**，删掉它的 `weight` 字段等于改所有系统；
- 任何"某系统长得是 G 型"的截图、日志、文档示例都会过期，不要拿去当回归基线。

### 9.2 仍未定（不阻塞 M4 数据链）

| 项 | 卡在哪 |
| --- | --- |
| M6 地表层是否引入 `planet-generator`（MIT） | 需要先量它的生成耗时与内存（一体机预算未测） |
| 出现率表用 Hsu 2019 + Dressing & Charbonneau 2015 两张，还是只用一张 | 需要下载表值核对后才知道重叠区怎么处理 |
| 名称方案是否改用 ADR-0003 §2.4 的三音节 | 与本次无关，属 HUD 文案 |

---

## 10. 不做什么

- ❌ 再花时间翻 `docs/example` 找生成算法（§1 已结论）
- ❌ 读它的 shader / `.pak` / 模型 / 贴图 / 脚本（EULA + `algorithm-provenance.mdc`）
- ❌ 拷 Accrete 谱系的任何代码（§5.2，谱系无许可）
- ❌ 引入 GPL 项目（Celestia）
- ❌ 把出现率表 / 论文常数当成"实测"写进性能预算或参赛材料
- ❌ 为了"真实"牺牲可玩性（空系统会让"跃迁过去看什么"失去意义）
- ❌ 造球来解决"看不见行星"（§7.3）
