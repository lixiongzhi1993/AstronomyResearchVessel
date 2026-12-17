# 合并资料包 · 来源与许可

本包由三个可独立编译的分片组成。各批的逐条来源、字段说明与筛选口径见：

- `A/release/SOURCES.md`
- `B/release/SOURCES.md`
- `C/release/SOURCES.md`
- `D/mappings/SOURCES.md`
- `E/NOTES.md`、`F/NOTES.md`（本版未纳入）

## 来源总表

| 批次 | 来源 | 版本/快照 | 许可 | 条目数 |
| --- | --- | --- | --- | ---: |
| A | NASA Science（太阳系 / 宇宙 / 太阳 / 行星事实页） | 2026-12-14 抓取 | 公共领域（NASA Media Usage Guidelines） | 56 |
| A | NASA NSSDC Planetary Fact Sheets | 2026-12-14 抓取 | 公共领域 | 16 |
| A | NASA/WMAP Science Team | 2026-12-14 抓取 | 公共领域 | 1 |
| A | ESA/Hubble Word Bank | 2026-12-14 抓取 | CC BY 4.0 | 5 |
| B | HYG Database v4.1 | 2026-12-14 下载 | CC BY-SA 4.0 | 464 |
| B | OpenNGC（NGC/IC） | 2026-12-14 下载 | CC BY-SA 4.0 | 1803 |
| B | HEASARC Abell Catalog | 2026-12-14 下载 | 公共领域 | 265 |
| B | Cosmicflows-4（VizieR J/ApJ/944/94） | 2026-12-14 | CC BY 4.0 | 200 |
| C | NASA Exoplanet Archive PSCompPars | 2026-12-14 快照 | 公共领域 | 11344 |
| D | Wikidata（经 QLever 查询） | 2026-12-14 | CC0 1.0 | 402 映射 |

## 衍生与共享许可

- B 批是 HYG 与 OpenNGC 的衍生数据库，按 **CC BY-SA 4.0** 发布；再分发时须保留
  `B/release/ATTRIBUTION.txt` 的署名与许可链接。
- A 批与 C 批按各自卡片 `license` 字段执行；NASA 数据为公共领域，ESA/Hubble 文本为 CC BY 4.0。
- D 映射表基于 Wikidata（CC0 1.0），匹配结果由本项目生成。
- 本包不含图片、音频、视频、模型或 Base64 媒体。

## 导航位置索引

`positions.tsv` 由 `tools/astronomy/build_positions.py` 根据上述 B、C 批原始快照和本包
`knowledge.db` 的 UID 生成，沿用 HYG 与 OpenNGC 的署名及 CC BY-SA 4.0 条件。
在仓库根目录运行 `python tools/astronomy/build_positions.py <快照目录>`。目录包含
`NGC.csv`、`addendum.csv`、`abell.tdat.gz`、`hygdata_v41.csv` 以及 `pscomppars.csv`。

- 每行以制表符分隔，依次为资料 UID、导航级别（C 团、G 星系、S 行星系入口）、赤经（时）、
  赤纬（度）、距离（光年）、估算标记、显示名。两列行将行星 UID 关联到宿主 UID。
- 13,877 条资料关联到 7,401 个位置。太阳系天体沿用飞控轨道，PGC 群沿用 Cosmicflows-4。
- 方向取目录坐标。室女座星系团以 M87 为方向参考。HYG 与 PSCompPars 有可用距离时直接换算。
  缺距离以及深空目录的距离只供游戏使用。红移达到 0.01 时按线性哈勃关系近似，
  其余按角直径、典型尺寸与 UID 生成可复现的距离。估算标记为 1 的距离不作观测值使用。
- 未独立建模的系外行星与宿主共享跃迁入口，星云、星团等使用近似的局部入口。

## 重要数据说明

- 距离单位统一为光年；秒差距/兆秒差距换算系数 1 pc = 3.26156 ly，1 Mpc = 3.26156×10⁶ ly。
- 红移不强行换算为距离；近邻星系本动速度会主导哈勃流。
- 系外行星质量区分测量值、`Msini` 下限和半径-质量关系估算；平衡温度是模型估计。
- Abell 的 richness 是分级指标，不是精确成员数；星表未给距离，卡片不写距离。
- Cosmicflows-4 的星系群名使用“星系群 PGC 编号”形式，PGC 编号不是传统专名。

## 未采用的来源及原因

| 来源 | 原因 | 替代做法 |
| --- | --- | --- |
| 北京天文馆、中科院天文科普网页 | 页面正文的再分发授权不明确，不能确认可商用 | 不复制正文；中文说明由本项目依据 NASA/ESA 事实自行撰写 |
| 中国国家天文台等国内数据服务 | 缺少稳定公开 API 或明确开放许可 | 本版不纳入；后续确认许可后再补 |
| 维基百科正文 | CC BY-SA 要求逐条署名，规模化引用会污染卡片 | 只用 Wikidata 的结构化标签（CC0）做名称映射 |
| SIMBAD / NED 富文本 | 引用条款复杂，且与本包星表字段重复 | 只用其公开入口核对编号，不复制文本 |

中文名称优先采用 Wikidata `zh` 标签并转简体；没有中文标签的条目保留英文专名或目录编号，
不自行音译生造。亮星另补常用俗名（如 Vega → 织女星、Rigil Kentaurus → 南门二），
两套名称都作为别名保留。
