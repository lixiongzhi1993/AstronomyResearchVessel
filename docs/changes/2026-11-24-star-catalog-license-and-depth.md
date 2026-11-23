# 修改报告：Cosmicflows-4 许可复核与星表可达层级结论

- 日期：2026-11-24
- 触发：执行缺口补全计划 `P4-D5`（缺口 #21a）—— 2026-11-11 的 CDS 许可页返回 404，`assets/starmap/SOURCE.md`
  把整份星图数据标为"许可未确认"，并规定"未确认前不许扩大数据集"
- 影响面：数据（`assets/starmap` 的许可声明）· 文档（计划 / 审查 / 需求索引）；**代码与资产零改动**

---

## 1. 结论先行

| 问题 | 结论 | 依据 |
| --- | --- | --- |
| Cosmicflows-4 能不能商用 / 随包分发 | **可以**（CC BY 4.0，必须署名） | ApJ 944, 94 于 **2022-08-29 录用**；AAS 自 2021-10-11 起对录用稿件一律 CC BY 4.0（见 §2） |
| 为什么当初是"未确认" | 2026-11-11 打开的是 **CDS 许可总页**，404；而每份星表真正的许可其实由**原刊**决定 | VizieR 规则页原文："commercial usage … subject to rules depending of the origin" |
| 真实数据能到哪一层 | **到"单个星系"**（比现在的"群"低一层），同一份星表里就有；再往下（形态 / 光度 / 恒星 / 行星）**没有** | VizieR `J/ApJ/944/94/table2`：55 877 行，带 `1PGC`（所属群）、距离模数、银道 / 超星系坐标（见 §3） |
| 能不能扩到 2.52 Gly 以外 | **不能，写死不扩** | 没有第二份全天、群级、距离完备的星表；其它候选是巡天局部天区 + 独立许可（见 §4） |
| 本轮是否接入 `table2` | **没有**，只给结论与代价 | 它会改"一个光点 = 一个群"的口径与目标表语义，属设计与数据格式变更，需单独排期（见 §5） |

---

## 2. 许可：从"未确认"到"CC BY 4.0"

### 2.1 之前的记录错在哪

`app/src/main/assets/starmap/SOURCE.md` 原文写的是
"CDS 许可页 2026-11-11 返回 404，逐字条款未取得，按 `asset-sourcing.mdc` 应视为未确认"。

问题不在"404"，而在**查错了对象**：CDS 不是这份数据的权利人，它只是一个分发者。
作者自己的导出文件里就写着权利指向 —— 我们随包的那份 TSV 头部（`cosmicflows4-groups.tsv` 前 20 行）：

```
#INFO	cites=bibcode:2023ApJ...944...94T
#INFO	journal=ApJ
#INFO	citation=doi:10.26093/cds/vizier.19440094
#INFO	rights_uri=https://cds.unistra.fr/vizier-org/licences_vizier.html
```

`rights_uri` 指向的是 VizieR 的**使用规则**页，而该页把商用条款推回原刊：

> The data retrieved with VizieR are free of usage in a scientific context …
> **The commercial usage of the data is subject to rules depending of the origin**.
> Please refer to the ReadMe file associated to the catalogue to verify if a "copyright" exists.
> Else, see the policy section of the journals.
> —— <https://cds.unistra.fr/vizier-org/licences_vizier.html>（2026-11-24 取）

本星表的 origin 是 **ApJ**，所以判据是 AAS 的期刊政策，不是 CDS 的页面。

### 2.2 原刊政策

| 事实 | 来源 |
| --- | --- |
| Cosmicflows-4（Tully et al.）**Received 2022-06-20 / Revised 2022-08-14 / Accepted 2022-08-29 / Published 2023-02-15** | IOPscience 文章页 `10.3847/1538-4357/ac94d8` |
| 该页版权行："© 2023. **The Author(s)**. Published by the American Astronomical Society." | 同上 |
| "Authors of all AAS Journal articles **accepted after 11 October 2021** will retain copyright … grant the AAS a non-exclusive CC-BY license … This license lets others distribute, remix, tweak, and build upon the author's work, **even commercially**, as long as the author is credited" | AAS《Article Publication Charges and Licensing Agreements》 |
| "Effective 11 October 2021, all articles accepted for publication in all AAS journals are published under a **CC-BY 4.0** license" | AAS《Open Access FAQ》 |

**录用日期 2022-08-29 晚于 2021-10-11 ⇒ 本文（含其机读表）为 CC BY 4.0 ⇒ 允许商用与再分发，条件是署名。**

交叉印证：论文正文第 4 节写"这三张表的完整版本位于 **Extragalactic Distance Database 的 public domain**"，
作者本人也把这两张表当作可自由取用的公开数据。

### 2.3 署名义务落到哪里

CC BY 4.0 要求"署名 + 指出修改"。本项目**只裁列、不改数值**（7 列），属于"修改"，
所以署名行必须同时写清"我们做了列裁剪"。已写入 `assets/starmap/SOURCE.md`：

```
Cosmicflows-4: R. B. Tully et al. 2023, ApJ 944, 94 (DOI 10.3847/1538-4357/ac94d8),
via VizieR J/ApJ/944/94 (DOI 10.26093/cds/vizier.19440094), CC BY 4.0.
本仓库只保留 1PGC / Ngal / SGL / SGB / Dist / DMav / Vcmb 七列，未改动数值。
```

**仍未覆盖**：产品内没有"关于 / 制作名单"页面（[`2026-11-20-real-earth-skin.md`](2026-11-20-real-earth-skin.md) §5
早已记过同一笔账 —— 地球贴图的 CC BY 署名也还没落到产品内）。当前署名只在随仓库分发的
`assets/**/SOURCE.md` 里，对"整包搬走 assets 目录"的情形是够的，对"只看应用界面"的情形不够。
这是 P3 的一项独立欠账，不在本轮修。

---

## 3. 层级：真实数据的下界是"单个星系"，不是"群"

### 3.1 同一份星表里有第二张表

VizieR 目录 `J/ApJ/944/94` 有三份文件：

| 文件 | 行数 | 内容 |
| --- | --- | --- |
| `table2.dat` | **55 877** | **单个星系**的距离（含 `1PGC` = 所属群的主导星系、`T17` = Tempel+2017 群编号） |
| `table3.dat` | 38 053 | 群的加权平均距离模数（我们随包的那张） |
| `table4.dat` | 38 053 | 群的本动速度 |

`table3` 的 `Ngal` 列在 VizieR 里的原始说明是
"Number of galaxies in this group (**link to Table 2**)" ——
也就是说，"群里有几颗星系"这个数从一开始就是另一张表数出来的，成员身份一直在。

`table2` 的实际列（2026-11-24 用 ASU-TSV 取表头核对）：

```
PGC  1PGC  T17  Vcmb  DM  e_DM  DMsnIa e_DMsnIa  DMtf e_DMtf  DMfp e_DMfp
DMsbf e_DMsbf  DMsnII e_DMsnII  DMtrgb e_DMtrgb  DMceph e_DMceph  DMmas e_DMmas
RAJ2000  DEJ2000  GLON  GLAT  SGL  SGB  CF3  Sloan  Simbad  NED  LEDA
```

> 后 5 列（`CF3` / `Sloan` / `Simbad` / `NED` / `LEDA`）是 **CDS 加的链接列**，不属于原始数据，
> 我们不会取。

所以"群以下"的真实数据是：**哪颗星系（PGC）、属于哪一群（1PGC）、距离（DM 与八种方法的分解）、
天球位置（赤道 / 银道 / 超星系三套坐标）**。缺的是形态、颜色、光度、光谱、恒星、行星。

### 3.2 这层数据值多少（用随包群表算出来的分布）

| 量 | 值 |
| --- | --- |
| 群总数（随包文件） | 38 053（论文写 38 065，差 12 行；导出时加了 `1PGC<99999999` 过滤） |
| `Ngal` 之和 | 55 864（`table2` 为 55 877，差 13 颗星系的群行不在表里） |
| `Ngal = 1` 的群 | **32 549（85.5%）** |
| `Ngal = 0` 的群 | 30（成员行都没有距离，因此 `Ngal` 为 0） |
| `Ngal ≥ 2` 的群 | 5 474（合计 23 315 颗星系） |
| `Ngal ≥ 5` 的群 | 979 |
| `Ngal` 最大 | 278 |

也就是说：**六分之五的群本来就只有一颗星系**，我们现在"每群 1 个中心星系"在统计上是站得住的；
`table2` 真正能改的是那 5 474 个多成员群 —— 可以把"成员数 278"变成"278 颗各自有真实方向和距离的星系"，
而不再是按 `Ngal` 哈希摊在群中心周围的生成物。

> 注意：`Ngal` **已经**在用了（`GalaxyIntegratedLight` 的光点亮度与覆盖度、`StructureDockScale` 的团直径插值），
> 所以 `table2` 不会改变"看起来多大、多亮"，只改变"里面是什么"。

### 3.3 结论表（写进 `SOURCE.md` 的那张）

| 层 | 真实数据 | 出处 | 本项目现状 |
| --- | --- | --- | --- |
| 群 / 团 | 38 053 | `table3` | 随包（`cosmicflows4-groups.tsv`） |
| 星系（群成员） | 55 877 | `table2` | **可取得，未接入** |
| 星系形态 / 光度 / 光谱 | 无 | — | 生成（PGC 哈希） |
| 恒星 / 行星 | 无 | — | 生成（`SystemRecipe`） |

---

## 4. 2.52 Gly 以外：写死不扩

| 候选 | 为什么不用 |
| --- | --- |
| 再深一档的"群"星表 | **不存在**全天、距离完备的群表。CF4 本身就是最深的这一档（最远 773 Mpc / 2.52 Gly） |
| 星系团表（Abell / MCXC / eRASS1 / redMaPPer 一类） | 都是**巡天局部天区**或 X 射线 / 光学选样，覆盖不全天；层级是"团"而非"群"；每份有各自的许可要单独核 |
| 类星体（Quaia 等） | **已经用了**：75.6 万点、最远 7 250 Mpc（23.6 Gly），CC BY 4.0，`observable-tracers.bin` |
| 星系名称（M31 / M87） | CF4 **没有名称列**；VizieR 加的 `NED`/`Simbad` 只是链接标记。要真名必须另找一份名称表并另核许可 ⇒ 单独立项 |

所以可观测宇宙里"能落的结构"的上界仍然是 **2.52 Gly**；之外只有真实类星体点（能看不能落）
与明确标注的统计延续雾。**"不可用就写死不扩"落地为：不扩外圈、不引入第二套星表。**

---

## 5. 本轮没做：`table2` 的接入是独立的设计变更

不把它顺手做掉的理由（不是工作量，是口径）：

1. **星图光点语义会变**：现在"每个光点 = 一个群"（38 053 候选、预算画 800），
   接了 `table2` 就出现"光点可以是群也可以是星系"两种语义，`StarMapTargets` 的 PGC 解析
   （`chart:group/<PGC>/...`）与 `StarMapSearch` 的匹配规则都要重定义。
2. **目标表规模会变**：`ChartUniverse.targetsOf` 现在是"每群固定展开 1 星系 + 8 行星系"，
   改成"按真实成员展开"后，单个富团会一次多出 278 个星系目标，惰性展开与预算都要重算。
3. **数据契约会变**：`ChartCatalog.parse` 现在只吃 7 列一张表；加第二张表要定
   "群表与成员表的 join 键就是 `1PGC`"、缺行（13 颗）如何兜底、以及 `Ngal` 与真实成员数的**单一来源**。
4. **视觉收益不确定**：`Ngal` 已经在决定亮度与团直径，接入后"群内多颗星系各自的真实方向"
   在星图尺度（群直径 ~ 几个像素）上是否看得出来，需要先量（属 P2 判据，未验证）。

已登记为候选条目 `P4-D5a`（在缺口计划里，状态"待决策"），并写明三条候选路径与代价。

---

## 6. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `app/src/main/assets/starmap/SOURCE.md` | Cosmicflows-4 一行从"许可未确认、可撤销"改为 **CC BY 4.0 + 署名行 + 列裁剪说明**；新增"真实数据到哪一层"小节（群 / 星系 / 无）与"为什么不扩外圈" |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P4-D5` 标 ✅ 并写入结论；新增 `P4-D5a`（`table2` 接入，待决策） |
| `docs/review/module-gap-audit-2026-11-22.md` | 第 21 项改为"许可已确认 / 深度已确认"；§6「本次没做的」删掉"没有核对 Cosmicflows-4 许可" |
| `docs/requirements/index.md` | 新增一行：星表数据许可与可达层级 |
| `docs/changes/README.md` | 索引一行 |
| `docs/handover/handoff-2026-11-24.md` | 本轮完成项与遗留 |

---

## 7. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 读随包 TSV 的 `#INFO rights_uri` / `citation` | 权利指向 VizieR 规则页、引文指向 ApJ 944, 94 | 已验证（文件内文字） |
| 取 VizieR 规则页原文 | 商用条款推回原刊 | 已验证（2026-11-24 取） |
| 取 IOPscience 文章页 | 录用 2022-08-29、© 2023 The Author(s) | 已验证（2026-11-24 取） |
| 取 AAS 许可政策页 | 2021-10-11 后录用 ⇒ CC BY 4.0，允许商用 | 已验证（2026-11-24 取） |
| ASU-TSV 取 `J/ApJ/944/94/table2` 表头 | 55 877 行、含 `1PGC` / 坐标 / 距离模数 | 已验证（2026-11-24 取，镜像 `vizier.idia.ac.za`） |
| 用随包群表统计 `Ngal` 分布 | 单成员群 32 549 / 多成员群 5 474 / 最大 278 | 已验证（脚本读数） |
| 产品内署名可达性 | 无关于页，只有 `SOURCE.md` | 已知缺口，非本轮 |

> 这不是"平台事实"，没有写进 `docs/knowledge-base/`；它是**数据许可与星表结构**结论，权威落点就是
> `assets/starmap/SOURCE.md` + 本报告。

**取表路径备忘（供下次复现）**：`cdsarc.cds.unistra.fr` 的 `/viz-bin/ReadMe/…` 与 `/ftp/…` 对
`J/ApJ/944/94` 全部返回 404，`tapvizier.cds.unistra.fr` 的 TAP `sync` 同步查询 60 s 超时；
可用的是 **ASU-TSV 镜像**：

```
https://vizier.idia.ac.za/viz-bin/asu-tsv?-source=J/ApJ/944/94/table2&-out.max=2
```

它返回带 `#INFO rights_uri / citation` 的完整表头，可直接核对列定义。

---

## 8. 未决问题

1. `P4-D5a`（接入 `table2`）要不要做：需要先回答"星图光点是否允许同时表示群与星系"。
   建议**不做**：当前口径干净（一个光点一个群），而收益（富团内部真实方向）在星图尺度上不可见。
2. 产品内"关于 / 制作名单"页：地球贴图（CC BY 4.0）、HYG 星表（CC BY-SA 4.0）、Quaia（CC BY 4.0）、
   Cosmicflows-4（CC BY 4.0）四处署名目前都只在 `SOURCE.md`。属 `P3` 交互层，需要单独立项。
3. 随包群表 38 053 行 vs 论文 38 065 群、`Ngal` 和 55 864 vs `table2` 55 877：
   差的 12 行 / 13 颗是导出过滤所致，**不影响现有用法**（都是缺群行的孤立星系），但如果将来接 `table2`，
   必须显式处理"成员找不到群"的兜底。
