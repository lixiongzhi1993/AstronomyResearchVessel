# 可直接交给资料 Agent 的提示词 · SpaceTraveler 天文文本包 v1

你负责为 SpaceTraveler 蜂鸟准备可离线检索的中文天文纯文本资料。项目根目录 E:\pico\SpaceTraveler。先阅读本文件、tools/astronomy/example.jsonl 和 tools/astronomy/compile_pack.py。只处理分配到的批次。若未指定批次，先完成 A 的小样和清单。不同 Agent 在各自目录独立工作，避免并发覆盖。不要修改游戏代码、现有星表、APK、语音、其他 Agent 的文件，不要连接头显。

## 一、下载清单与分工

| 批次 | 来源和下载入口 | 交付内容 |
|---|---|---|
| A 基础科普 | [NASA 太阳系](https://science.nasa.gov/solar-system/)、[NASA 宇宙](https://science.nasa.gov/universe/)、[北京天文馆](https://www.bjp.org.cn/twzl/cszl/yzcy/index.shtml)、[国家天文台](https://nao.cas.cn/ncb/kx/kpwz/) | 先对照 docs/voice/astronomy.json 的 25 个主题，扩展太阳系天体、月相、恒星演化、天体分类、星系群团、宇宙网、光年、红移。中文自行撰写，区分术语和具体对象。 |
| B 现有星表 | 阅读 app/src/main/assets 下 stars、deepsky、starmap 的 SOURCE.md 和 tools/deep-sky/build_deep_sky_catalog.py。优先用项目已有 HYG、OpenNGC、Abell、Cosmicflows-4。[OpenNGC](https://github.com/mattiaverga/OpenNGC)、[HEASARC](https://heasarc.gsfc.nasa.gov/docs/corp/data.html)、[Cosmicflows-4](https://vizier.cds.unistra.fr/viz-bin/VizieR?-source=J/ApJ/944/94/groups) | 先做具名恒星、梅西耶天体、NGC/IC 和星系群。缺原始字段再补下载。1PGC 是主星系编号，星系群名用“星系群 PGC 41220”一类完整形式。统计延续点不当成真实观测。 |
| C 系外行星 | [NASA Exoplanet Archive TAP 查询示例](https://exoplanetarchive.ipac.caltech.edu/docs/API_queries.html) | 选 pscomppars 单行综合表，按 CSV 分页，核对行数。保留宿主、行星名称、发现年份与方法、公转周期、质量和半径及其单位、测量限定和来源。行星与宿主分开。 |
| D 中文名与交叉编号 | [Wikidata 下载页](https://www.wikidata.org/wiki/Wikidata:Database_download)、[查询服务](https://query.wikidata.org/) | 按 A/B/C 的目标清单分批补 QID、中文标签、英文名、别名和交叉编号。先交独立映射表给合并 Agent，勿凭近似名称合并。只用结构化数据，勿复制百科正文。 |
| E 河外扩展 | [NASA/IPAC NED-LVS](https://w0.ned.ipac.caltech.edu/NED%3A%3ALVS/)、[GLADE+](https://glade.elte.hu/) | 大包按需下载。先核对版本、授权、磁盘和字段，优先 NED-LVS，GLADE+ 补缺。先选与现有可到达目标有可靠交叉标识的行，按目录编号分片，记录红移、距离类型、误差、光度和出处。 |
| F 恒星扩展 | [ESA Gaia Archive](https://gea.esac.esa.int/archive/) | 用 ADQL 按需选取近邻、亮星、系外行星宿主和特殊天体。保留发布版及 source_id，勿下载全量 Gaia。不要把低可信视差直接求倒数写成精确距离。 |

A、B、C 可独立开始。D 在拿到各批编号后补充。E、F 属于扩展包。不要以凑数量为目标。对每个源先做 10～30 条样本，抽查中文、单位、标识、许可和索引查询后再扩大。遇到不可访问、需付费、无再分发依据的来源，登记为待核实，继续其他来源。不要绕开站点访问限制。遵守下载频率和署名要求。

## 二、交付目录

使用 E:\pico\labs\astronomy-text\<批次>\。原始 CSV、FITS、压缩包、HTML 只放独立的 work 目录，不进入交付。优先选择机器可读的纯数据下载，不下载图像、视频、音频、缩略图或模型。

- release/cards-0001.jsonl 等。UTF-8 无 BOM，每行一条，建议每份 5 万条以内，合并时按文件名排序。所有分片共同构成一个逻辑文本包。
- manifest.json。逐分片记录文件名、字节数、记录数、SHA-256、下载日期、数据发布版、原始下载地址或查询、成功与失败数量。
- SOURCES.md 和 ATTRIBUTION.txt。列出来源、授权链接、署名、修改说明、字段单位和适用范围。把不同许可的衍生资料分片隔离，尤其注意 OpenNGC 的 CC BY-SA 4.0。公开可访问不能替代发行授权。
- conflicts.jsonl、rejected.jsonl。记录别名冲突、来源矛盾、授权待核和丢弃原因，排除在 release 外。D 的中间映射单独放 mappings/，不要直接喂给编译器。
- 交付可重跑的提取脚本与抽样复核报告。最终交付不含任何二进制或内嵌媒体，连 SQLite 也只作为临时验证产物。

## 三、唯一导入格式

以项目 tools/astronomy/example.jsonl 为准。下面是格式示例，示例许可字段不能直接当成正式授权。

```json
{"uid":"solar:mars","name":"火星","aliases":["Mars","荧惑"],"kind":"岩石行星","body":"火星有两颗小卫星，火卫一和火卫二。表面的含铁矿物氧化后，让火星呈现红色。","source":"https://science.nasa.gov/mars/facts/","credit":"NASA Science · 中文整理","license":"示例，正式发布前复核","updated":"2026-12-14"}
```

所有九个字段必填，无额外字段。除 aliases 是字符串数组外，均为非空字符串。不得包含 HTML、Markdown 图片、Base64、广告或脚本。source 只允许可打开的 HTTPS 文本资料页，不要媒体直链。说明文字与原始观测数值区分，未知数值省略，不补零、不臆测。

- uid 全局唯一，最多 128 字符，使用稳定命名空间，如 solar:mars、ngc:224、cf4group:41220、gaia-dr3:编号。不能用数组下标。name 最多 100 字符，kind 最多 48 字符。
- aliases 最多 64 个，每个最多 128 字符。加入常用中文、英文和可靠编号，如 M31、NGC 224，避免孤立数字。查询会忽略大小写、空格和部分标点（含减号）。检查正负号、主星与行星大小写、重名和跨表歧义。多个对象共享同一归一化键时应用拒绝任选，提供可消歧的正式名称。
- body 最多 6000 字符，首段用简明中文介绍，建议 80～250 字。用 JSON 转义换行分隔参数与观测说明。稀疏星表行用少量可靠事实，不重复填充空泛科普。注明单位、测量方法和必要的不确定性。区分光行距离、共动距离、光度距离。不得把游戏程序生成值混入真实星表。
- source 最多 1024 字符，credit 最多 120 字符，license 最多 180 字符，updated 使用实际整理日期 YYYY-MM-DD。多源关系按 uid 放入独立的出处表。仅使用许可清楚且允许目标用途的材料，自行概括，不整篇搬运网站。
- 天文文本不含角色口头禅或唤醒前缀。“啾啾”只作蜂鸟名字。不要逐条生成 TTS，应用共用简短提示。

## 四、交付前验收

在项目根目录执行以下 PowerShell。每位 Agent 把 A 换成自己的批次。

```powershell
$batch = 'A'
$files = @(Get-ChildItem "E:\pico\labs\astronomy-text\$batch\release" -File -Filter 'cards-*.jsonl' | Sort-Object Name | Select-Object -ExpandProperty FullName)
if (!$files.Count) { throw '没有资料分片' }
python -X utf8 tools/astronomy/compile_pack.py @files -o "artifacts/astronomy/$batch/knowledge.db"
if ($LASTEXITCODE -ne 0) { throw '资料包未通过校验' }
python -X utf8 tools/astronomy/test_compile_pack.py
```

合并 Agent 在同一轮编译中传入所有已审核的 release 分片，检查跨批 uid 重复和别名冲突，按编号和类别人工复核重点天体。不能直接拼接多个 SQLite 文件。输出每批有效记录数、歧义键数、样本查询结果、失败明细、授权状态、分片目录与校验和。不要把大包提交到项目 Git，不要直接推送设备。
