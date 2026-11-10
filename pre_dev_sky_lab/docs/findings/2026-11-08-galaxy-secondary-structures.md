# 星系不只有主旋臂：二级宏观结构的观测依据、随机生成与 seed 归属

- 日期：2026-11-08
- 模式：`galaxy-scene`（飞出星系后回望）+ `render galaxy` / `flight-demo`（天球与走廊）
- 触发：用户要求「查阅天文资料，了解除主旋臂外的宏观结构；资料不全的星系按观测频率随机、同一种结构抽不同科学构造；每个星系有唯一 seed；有资料的星系按实测结构生成」
- 复现：

```powershell
# 银河系（实测结构）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 2560 --height 1440 --seed 7"
# 有实测结构的星系（M51）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 1920 --height 1080 --seed 7 --catalogue m51 --inclination 22"
# 资料不全、按形态 + seed 随机（seed 10：内环 + 外环 + 臂刺 + 花生核球）
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 1920 --height 1080 --seed 10 --shape barred_spiral --inclination 42 --azimuth 140 --tag macro"
# 同一 seed、同一机位，关掉二级结构的对照
.\gradlew.bat -p pre_dev_sky_lab run --args="galaxy-scene --width 1920 --height 1080 --seed 10 --shape barred_spiral --inclination 42 --azimuth 140 --no-features --tag baseline"
.\gradlew.bat -p pre_dev_sky_lab test
```

## 1. 先查文献：主旋臂之外还有什么

只保留**能被画出来、且换了 seed 会变**的结构；纯动力学量（如模式速度）不进入渲染。

| 结构 | 观测事实（用于本项目的先验） | 主要来源 |
| --- | --- | --- |
| 内环 / 内伪环 | RC3 样本：内环 19%、内伪环 39%（合计约 45–47% 的盘星系）；S4G 约 35% | Buta & Combes 1996；Comerón et al. 2014 |
| 外环 / 外伪环 | 约 10%（RC3，暗环易漏检）；S4G 约 16%；棒星系里出现率约为无棒星系的 1.7 倍 | Buta & Combes 1996；Comerón et al. 2014 |
| 核环 | 约 20% 的盘星系（Hubble stage −3…7） | Comerón et al. 2010 |
| 环的四种构造 | R（闭合）、R′（断裂）、R1（长轴垂直棒）、R2′（长轴平行棒）、R1R2′（复合） | Buta 2013；Buta & Combes 1996 |
| 臂刺 / 羽毛 / 分叉 | HST 223 个旋涡中 20% 有清晰羽毛；**有清晰尘埃主带的星系里 83%**；与主臂成 30–50° | La Vigne, Vogel & Ostriker 2006 |
| m=1 不对称 | 约 30% 的旋涡在 1.5–2.5 R_d 处 A₁ ≥ 0.1；M101 可达 0.3；随半径增强 | Jog & Combes 2009；Rix & Zaritsky 1995 |
| 外盘增厚（flare） | HI 标高从中心几百 pc 线性增到外缘约 1–2 kpc | Patra 2020, MNRAS 493 |
| 盒状 / 花生状（X 形）核球 | 银河系核球是棒的内禀三维部分；离银面 400 pc 以上出现明显 X 结构 | Wegg & Gerhard 2013 |
| 棒端亮结（ansae） | 早型棒旋约 40%（SB0 最常见），Sb 及更晚型几乎消失；有圆形 / 线状 / 弧形 / 蓝色星暴四种外观 | Martínez-Valpuesta et al. 2007；Buta 2013 |
| 核星团 / AGN | 大星系中心普遍有致密核星团；部分为活动核 | 形态学综述（定性） |
| 巨 HII 区链 | 沿臂 / 臂刺成串，30 Dor、NGC 604、M51 的 HII 区链是典型 | La Vigne et al. 2006 等 |
| 潮汐尾 / 桥 / 壳层 | 场椭圆约 17% 有壳层（不同样本可达 44%）；并合系统有长尾 / 桥 | Malin & Carter 1983；Schweizer & Ford 1985 |

### 1.1 副旋臂、臂刺、羽毛不是一回事

用户举例的"副旋臂"在本项目里对应 `secondaryArmCount`：与主臂**同量级、同旋向**的第二组旋臂
（银河系是 2 主 + 2 次：人马-船底臂、盾牌-半人马臂为主，矩尺臂、英仙臂为次）。
它在本轮之前就由 `GalaxyArmLayout` 建模，本轮没有把它并进 `GalaxyFeature`，因为：

| 名称 | 几何 | 谁决定 |
| --- | --- | --- |
| 主旋臂 / 副旋臂 | 同一套对数螺线，条数 0–6，主次只有对比度差异 | `GalaxyArmLayout`：星表给实测条数，随机形态抽 0–6 |
| 臂刺（spur） | 从主臂甩出的短支，30–50°，径向窗口有限 | `ArmBranchFeature` |
| 羽毛（feather） | 更贴臂的拖尾 / 尘埃细丝，15–25°，常串 HII 区 | `ArmBranchFeature` 的 `feather` 变体 |

把副旋臂拆成独立 `GalaxyFeature` 会重复表达"条数 + 对比度"，并在模型里产生两条互相打架的
螺线；所以保留在布局层，本轮新增的是**布局之外**的环、臂刺、不对称、核球形状等。

### 1.2 一个必须写明的取舍

上述比例是**样本频率**，不是"每颗星系必须如此"。本项目把它们当先验：同一形态下换 seed，
结构是否出现、出现几条、是哪一种科学构造都会变。**不把频率当硬约束逐颗对齐**，否则
同形态星系会又变成"同一个模板"。

## 2. 两种来源，一条分界

| 星系 | 结构来源 | seed 决定什么 |
| --- | --- | --- |
| 银河系、M31、M33、LMC、SMC、M51、M101、M81、M104、M87、Cen A、M83 | `GalaxyStructureFactory.catalogue(id)` 逐条写死 | 只决定星点、尘埃、盘参数抖动；**结构不随 seed 变** |
| 只有形态分类 / 什么都没有 | `GalaxyStructureFactory.randomFor(shape, …)` | 抽哪些结构、几条、哪种变体、半径 / 方位 / 强度 |

每个星系都有**唯一 seed**：

- 天球近邻星系、团成员、走廊星系：`GalaxySeeds.forIndex(worldSeed, index)`，用 SplitMix64 终混，
  连续 8192 个 index 无碰撞（`GalaxySeedsTest`）；
- 有星表 id 的星系：`GalaxySeeds.forCatalogue(worldSeed, id)`，由 id 决定，同一颗 M31 在
  不同列表顺序 / 不同位置都得到同一个 seed；
- 三个命名空间（`DOMAIN_NEARBY` / `DOMAIN_CLUSTER` / `DOMAIN_CORRIDOR`）互不重叠。

## 3. 随机先验与形态约束

`MAX_RANDOM_FEATURES = 4`：最多四条，避免"圣诞树"。概率（节选，完整见代码）：

| 形态 | 内环 | 外环 | 核环 | 臂刺 / 羽毛 | ansae | 盒状核球 | m=1 | flare |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 大设计旋涡 | — | 0.12 | — | 0.78（羽毛优先） | — | — | 0.28 | 0.60 |
| 棒旋 | 0.55 | 0.18 | 0.22 | 0.52 | 0.15 | 0.42 | 0.26 | — |
| 多臂旋涡 | 0.12 | — | — | 0.82 | — | — | 0.32 | 0.60 |
| 絮状旋涡 | — | — | 0.10 | 0.45 | — | — | 0.30 | 0.65 |
| 透镜 | 0.42 | 0.18 | — | — | 0.30 | — | — | 0.45 |
| 椭圆 | — | — | — | **0（硬约束）** | — | 0.52 | — | — |
| 不规则 | — | — | — | **0（硬约束）** | 0.10 | — | 0.58 | — |

**硬约束**（由 `GalaxyParameters.init` 与工厂双重保证）：

1. 没有旋臂的形态不得有 `ARM_BRANCH`；
2. 环半径 ≤ 1.02 × 盘半径（否则会变成悬浮在盘外的光圈）；
3. 环 / 臂刺的半径、宽度、轴比、谐波必须在物理范围内。

同一种结构的变体（每个 seed 再抽一次）：

| 结构 | 变体 |
| --- | --- |
| 核环 | 星暴环 / 双环 / 年老星族 |
| 内环 | R 闭合 / R′ 断裂 / 透镜状 lens |
| 外环 | R1 / R1′ / R2′ / R1R2′ |
| 臂刺 | spur（30–50°）/ feather（15–25° 拖尾） |
| ansae | 圆形 / 线状（平行四边形棒）/ 弧形（半环）/ 蓝色星暴（NGC 4151 类） |
| 盒状核球 | 盒状 / 花生状（X 形） |
| 壳层 | 两条对称弧 / 单侧潮汐尾 |

## 4. 结果

### 4.1 图

| 图 | 说明 |
| --- | --- |
| `out/galaxy-scene-seed7-2560x1440.png` | 银河系：花生核球 + 猎户臂 + 3 kpc 臂 + HI flare（全部标 `实测`） |
| `out/galaxy-scene-m51-seed7-1920x1080.png` | M51：羽状臂刺 + HII 链 + 与 NGC 5195 的潮汐尾（标 `实测`） |
| `out/galaxy-scene-barred_spiral-seed10-1920x1080-macro.png` | 随机棒旋 seed 10：透镜状内环 + R1 外环 + 臂刺 + 花生核球（标 `随机`） |
| `out/galaxy-scene-barred_spiral-seed10-1920x1080-baseline.png` | 同 seed、同机位、`--no-features` 对照 |

### 4.2 指标（1920×1080，同机位）

| 图 | 平均亮度 | 对比度 | 饱和像素比 | 色相桶 | 弥散耗时 |
| --- | --- | --- | --- | --- | --- |
| seed 10 + 二级结构 | **0.138** | **0.356** | 6.68% | 7/12 | 7.2 s |
| seed 10 无二级结构 | 0.109 | 0.331 | 6.06% | 7/12 | 3.7 s |
| 变化 | **+26.6%** | +7.6% | +0.62 pp | 不变 | +94% |

（表中是 `ImageBuffer.metrics()` 的色调映射后数值；§4.3 的差值是未做 gamma 还原的线性亮度，
两套数不能直接相加比较。）

### 4.3 "环真的画出来了吗"——径向亮度差

```powershell
python tools/feature_diff.py `
  out/galaxy-scene-barred_spiral-seed10-1920x1080-macro.png `
  out/galaxy-scene-barred_spiral-seed10-1920x1080-baseline.png `
  --expect-radius 430
```

输出（线性亮度，未做 gamma 还原）：

```text
平均亮度：结构 0.2084  对照 0.1673  差 +0.0411
增亮 >0.01 的像素 26.36%  变暗 <-0.01 的像素 6.27%
径向差值最大的半径（px, diff）：(429, 0.2316), (428, 0.2316), (427, 0.2306), ...
期望半径 430 px：窗口内峰值 (429, 0.2316)，期望处 0.2295
```

差值在 **半径 427–440 px** 出现明显峰（峰值约 0.232 线性亮度）；26.4% 的像素增亮 > 0.01，
6.3% 变暗（后者来自粒子层随机流被结构采样重排，不是结构本身变暗）。

这个半径与 seed 10 的 R1 外环在 42° 倾角下的投影一致（盘半径 10.46 kpc、外环约 0.9 R_d、
距离 29.3 kpc、fov 32° → 长轴约 600 px、短轴约 450 px）。也就是说：**环不是"数据类里有、
画面里没有"，它在正确的半径上留下了可测的亮度峰。**

## 5. 稳定性

- `GalaxySeedsTest`：8192 个连续 index 无重复；三个命名空间无重叠；已知星系 seed 只由 id 决定。
- `GalaxyStructureTest`：400 个 seed 覆盖 ≥ 4 类结构、≥ 8 种科学变体；同 seed 完全一致；
  无旋臂形态不产生臂刺；环 / 臂刺半径都在盘内。
- `GalaxyFeatureModelTest`：把"环 / 伪环 / 臂刺 / m=1 / flare / 盒状 / 花生"逐条锁进连续密度函数，
  防止以后调参把结构调没。
- 低分辨率扫 seed 1–12（棒旋）：`seed 2` 内环 + R1 外环 + 臂刺；`seed 6` ansae + 花生核球 + HII 链；
  `seed 10` 内环 + 外环 + 臂刺 + 花生；`seed 12` 内环 + 核环 + HII 复合体。**没有两个 seed 结构组合相同。**

### 5.1 多 seed 联系表（2026-11-08 复核）

```powershell
# 每个 seed 出一张 720²（55° 仰角、fov 24°，让环落在画面中部）
foreach ($s in 1..12) {
  .\gradlew.bat -p pre_dev_sky_lab run --console=plain -q --args="galaxy-scene --width 720 --height 720 --seed $s --shape barred_spiral --inclination 55 --azimuth 150 --fov 24 --tag sheet2"
}
python tools\seed_sheet.py --pattern "out/galaxy-scene-barred_spiral-seed*-720x720-sheet2.png" `
  --labels tools/seed_labels_barred_spiral.txt --out out/galaxy-scene-barred-spiral-seeds-sheet.png --columns 3
```

![12 个棒旋 seed 的结构组合对照](assets/2026-11-08-galaxy-secondary-structures-seeds-sheet.png)

标注文件 `tools/seed_labels_barred_spiral.txt` 是**手写的**（每行 `SEED n :: 说明`），
放在 `tools/` 而不是 `out/`：`out/` 是可重建产物目录，手写数据放进去下次就被清掉。

| seed | 臂 | 结构组合 | 观察 |
| --- | --- | --- | --- |
| 1 | 2 | R′ 内伪环 + 羽毛 + m=1 | 半侧明显更亮、更长，不对称就在这一条 |
| 2 | 3 | R′ 内伪环 + R1 外环 + spur | 外环长轴与棒垂直，与 R1 定义一致 |
| 3 | 3 | 仅透镜状内环 | **只有一条结构**——随机不是"人人满配" |
| 4 | 2 | R 闭合内环 + spur | 闭合环，与 1 的断裂环可区分 |
| 5 | 2 | spur + HII 链 | 没有环，只有刺与串珠 |
| 6 | 3 | ansae + 花生核球 + HII 链 | 棒端两处亮结，俯视可见 |
| 7 | 4 | spur + 盒状核球 | 四臂里两条更长 |
| 8 | 2 | R′ + spur + 盒状 + HII（四条） | 撞到 `MAX_RANDOM_FEATURES` 上限 |
| 9 | 3 | R1 外环 + spur | 与 2 同类型环，但半径 / 强度不同 |
| 10 | 2 | 透镜内环 + R1 外环 + spur + 花生 | 结构最全的一张（主视觉） |
| 11 | 4 | R 闭合内环 + 花生 + HII | 四臂 + 内环 |
| 12 | 3 | R′ + 核环（双环）+ 巨 HII 复合体 | 核环尺度最小，需更近机位才看得清 |

结论：**同一形态下 12 个 seed 无重复组合，臂数 2/3/4 都在，有 1 条结构的也有 4 条结构的。**
代价是 —— 在 720² 单张上，ansae、核环、HII 链这类小尺度结构只占十几个像素，
判读要靠更近的机位（`--fov` 更小）或局部裁切，不能只看全图。


## 6. 未验证 / 风险

- **未验证**：全部结论只到 JVM 离屏渲染；一体机 / 真机上的帧率、显存、贴图烘焙时间均未测。
  （本轮 `--no-features` 对照显示弥散步进耗时约翻倍，集成时必须按 ADR-0006 的降级顺序处理。）
- **未验证**：每种变体都能在 384² 的 impostor 贴片里被肉眼辨认。臂刺与 HII 链在贴片尺度下可能并成一条。
- **未验证**：环的年轻星比例是否会让内环偏蓝过头；目前只有模型断言，没有与观测色指数对照。
- M31 的 "10 kpc 环" 在代码里按 `0.62 × diskRadius` 折算，是为了适配程序化盘半径；
  它**不是**对 10 kpc 的精确拟合，属于"结构位置关系正确、绝对尺度按模型缩放"。

## 7. 引用

只引用结论，未复制论文图表或正文。访问日期均为 2026-11-08。

| 文献 | URL | 许可 / 备注 |
| --- | --- | --- |
| Buta, R. J. (2011/2013), *Galaxy Morphology*（NED Level 5 综述） | http://ned.ipac.caltech.edu/level5/Sept11/Buta/paper.pdf | NASA/IPAC NED 教学综述；仅引用分类与频率 |
| Buta, R. & Combes, F. (1996), *Galactic Rings* | https://ned.ipac.caltech.edu/level5/Rings/paper.pdf | 综述；环频率与 R1/R2 分类 |
| Comerón, S. et al. (2014), *ARRAKIS: Atlas of Resonance Rings As Known In the S4G* | https://arxiv.org/abs/1312.0866 | arXiv 预印本；S4G 环频率 16% / 35% |
| Comerón, S. et al. (2010), 核环频率 | 经 Buta & Combes 与 ARRAKIS 转引 | 原始论文未逐页核对，数值按综述引用 |
| La Vigne, M. A., Vogel, S. N. & Ostriker, E. C. (2006), *A HST Archival Survey of Feathers in Spiral Galaxies* | https://arxiv.org/abs/astro-ph/0606761 | arXiv 预印本；20% / 83% 两档频率 |
| Jog, C. J. & Combes, F. (2009), *Lopsided Spiral Galaxies* | https://ned.ipac.caltech.edu/level5/Sept09/Jog/Jog2.html | NED 综述；A₁ ≥ 0.1 约 30% |
| Patra, N. N. (2020), *H i scale height in spiral galaxies*, MNRAS 493 | https://doi.org/10.1093/mnras/staa2959 | 订阅期刊；仅引用"几百 pc → 1–2 kpc"结论 |
| Wegg, C. & Gerhard, O. (2013), *Mapping the 3D density of the Galactic bulge with VVV red clump stars* | https://arxiv.org/abs/1308.0593 | arXiv 预印本；盒状 / 花生核球与 X 结构 |
| Martínez-Valpuesta, I. et al. (2007), *A Morphological and Statistical Analysis of Ansae in Barred Galaxies* | https://iopscience.iop.org/article/10.1086/522205 | 订阅期刊；早型棒旋 40%、晚型几乎为零 |
| Malin, D. F. & Carter, D. (1983), *A catalog of elliptical galaxies with shells* | https://doi.org/10.1086/161467 | 订阅期刊；场椭圆约 17% 有壳层 |
| Schweizer, F. & Ford, W. K. (1985) 壳层频率 44% | 经 Kormendy & Djorgovski 综述转引 https://ned.ipac.caltech.edu/level5/Sept01/Kormendy/Kormendy5.html | 综述转引；用于说明样本差异 |
