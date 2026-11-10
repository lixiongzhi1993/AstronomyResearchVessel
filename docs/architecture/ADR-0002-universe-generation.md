# ADR-0002：宇宙生成算法走自研，不逆向第三方商业软件

- 状态：**已采纳**（2026-10-30）
- 最近修订：2026-10-31 第 3 版 —— 核实 SpaceEngine PRO DLC 的商用 EULA，确认它**不放开反向工程**（见 1.1.1）
- 决策者：项目负责人
- 影响范围：宇宙 / 星系 / 恒星系 / 地表的全部程序化生成

## 1. 背景

最初设想是**逆向 SpaceEngine 的太空场景生成算法**，再从它的实现推导本项目的生成器。
调研后确认这条路不能走，有三个独立原因：

### 1.1 许可（决定性）

SpaceEngine EULA 原文（安装目录 `license/SpaceEngine License.txt`）：

> The source code, design, and structure of the Software are trade secrets.
> **You will not disassemble, decompile, reverse engineer, or distribute it**, in whole or in part,
> except to the extent expressly permitted by law.

同文件限定「personal, non-commercial use only」。**PRO DLC 只放开商用与内容使用，
没有放开反向工程。** 而赛事强制公开 GitHub 仓库、作品要沉淀到云打包平台——
这是分发，不是本地研究。

逆向工具 REA 自身也写明「analysis of software you own or are **authorized to examine**」，
SpaceEngine 明确不授权，不满足该前置条件。

### 1.1.1 已核实：PRO DLC 的商用授权不包括反向工程（2026-10-31）

疑问是「买了 PRO DLC 拿到商用授权，能不能据此逆向」。逐条查了 PRO 的 EULA 原文，
答案是**不能**，理由有四个，各自独立成立。

**（a）PRO 是附加授权，不替换基础 EULA。**
PRO EULA（[Steam 页面](https://store.steampowered.com/eula/1026970_eula_0)，**Version 1.8.1，March 2024**）
第 1.1 条把许可对象定义为「SpaceEngine PRO」；而 [官方 License 页](https://spaceengine.org/manual/license/)
写明购买方式为「the SpaceEngine PRO DLC (**in addition to the regular SpaceEngine copy**)」，
PRO 商店页也写着「This content requires the base game SpaceEngine on Steam in order to play」。
基础 EULA 的 `LIMITATIONS` 段（含「will not disassemble, decompile, reverse engineer」）
因此**继续有效**。

**（b）PRO EULA 只是没写禁令，不是放行。** 第 2.1 条：

> Licensor **reserves all rights in the Software not expressly granted** to Licensee in this Agreement.

3.1.1 列出的六项授权（a 公开运行 / b 发布输出 / c 分发输出的副本 / d 输出用于更大作品 /
e 改配置与数据文件 / f 录制直播）**没有任何一项涉及读取或还原程序**。
沉默不构成许可：这也正与《计算机软件保护条例》第 18 条
「许可使用合同中软件著作权人未明确许可的权利，被许可人不得行使」的取向一致。

**（c）PRO EULA 反而点明了可执行文件不能动。** 第 3.1.1.e 条：

> Modifying Software's configuration and **data files, but not Software's executable** …

它明确把「配置 / 数据文件」和「可执行文件」分开授权。一个连改都不许的可执行文件，
谈不上「可以反编译来读算法」。

**（d）法域上两头都堵。** EULA 第 11.1 条约定适用美国法：

- 美国：DMCA §1201(f) 的反向工程例外只管**互操作性**、且要求「独立开发的程序」不侵权
  （[17 U.S.C. §1201(f)](https://www.law.cornell.edu/uscode/text/17/1201)）。
  我们是要读它的生成算法做自己的 App，不满足互操作性要件；
  *Bowers v. Baystate* / *Blizzard v. bnetd* 又确认当事人**可以合同放弃**这项例外。
- 中国：《计算机软件保护条例》第 17 条允许的只是「通过安装、显示、传输或者存储等方式使用」，
  不含反编译；第 18 条「许可合同中未明确许可的权利，被许可人不得行使」；
  第 24 条第（三）项把「故意避开或者破坏技术措施」直接列为侵权。
  司法上，约定禁止反向工程的条款在中国被认定有效（郭力诉微软案），
  且浙江高院明确「为开发竞品而长期、大规模使用他人软件」不属于第 17 条的「学习研究」。

结论：**买 PRO 买到的只是「商用与输出物使用」，买不到「读程序」**。
把它当作逆向的许可证，等于在合同、著作权、商业秘密三条线上同时踩空。

**同一条研究还澄清了一个容易混淆的点**：PRO 确实放开了**输出物**的使用——商店页
写明解锁「exporting planet textures」「exporting skyboxes（含 HDR DDS cubemap）」，
EULA 3.1.1.d 允许「Using copies of Software's output … as a part of a larger work」，
条件是署名「Produced in part with SpaceEngine PRO © Cosmographic Software LLC」，
且**禁止二次转售资产**（3.4.1）、**不含音乐**（4.2）、商用需按人头买许可（3.6）。
这条路径是**合法的**，但它与「逆向」是两件事：它给的是成品贴图 / 天空盒 / 模型，
**不给算法**。本项目不采用，理由见第 3 节。

### 1.2 技术

SpaceEngine 的生成与渲染是为桌面 CPU/GPU 设计的。目标平台是移动级 SoC 上的 Spatial SDK，
预算差一个量级以上——就算拿到算法也搬不过去。这与
CivilizationSandbox 那边「26.5M 面不能上 XR」是同一类判断。

### 1.3 工期

距提交截止 50 天。从零搭一个可玩的生成器已经很紧，没有余量去做逆向 + 移植。

## 2. 决策

**自研分层程序化生成**，全链路由一个显式 `seed` 驱动。

```
seed ──► 星系层 ──► 恒星系层 ──► 行星层 ──► 地表 / 大气层
        (旋臂与密度)  (轨道与类型)  (半径、温度、成分)  (噪声地形与云)
```

约定：

1. **同一种子必然生成同一个宇宙**。禁止用系统时间当默认种子；随机源只在一处。
2. **参数集中**。星系密度、旋臂张角、恒星质量函数、行星出现率等全部落在一份
   带注释的配置里，可追溯、可复现、可调。
3. **分层解耦**。每一层只依赖上一层输出的几个标量（位置、质量、金属丰度……），
   不反向依赖，便于单独测试与替换。
4. **按需生成**。只生成「飞船当前位置附近」可见的东西；不做全宇宙一次算完。
5. **来源先于实现**（第 2 版新增）。每层开工前，从第 4 节的表里确认出处与许可证，
   写进文件头注释之后才写第一行代码。**表里没有的来源，按「不能用」处理。**

具体的分层接口、参数表与数值，写在
[`docs/design/universe-generation.md`](../design/universe-generation.md)，本文不重复正文。

## 3. 与 SpaceEngine 的关系

- **只借鉴公开表述的分层思路**（星系 → 恒星系 → 行星 → 地表这个分解方式在公开文献里普遍存在）。
- **不读它的二进制、不抄它的常量表、不用它的任何资产。**
- `REASource/` 目录不参与构建、不入库。

**关于「买 PRO 后合法使用它的输出物」这条路（2026-10-31 新增判断）**：合同上成立
（见 1.1.1 末段），但本项目明确不采用，四条理由：

1. **产品叙事冲突**。本项目的卖点是「一个种子生成一个宇宙」。塞进别人导出的成品贴图，
   评审若追问「这颗行星怎么来的」，答案是「买的」，与作品定位自相矛盾。
2. **平台预算不匹配**。SE PRO 解锁的是 8K–32K 级别的桌面贴图与天空盒，
   一体机上直接超预算；降采样之后，优势也就不剩多少。
3. **只有使用权，没有所有权**。PRO EULA 3.2 明确「assets … remain the original work of the
   Licensor, and ownership of these assets is not provided to Licensee」，
   衍生物也归对方；3.4.1 还禁止二次转售。这会让作品长期背一个不可转让的依赖。
4. **上游更干净**。真实天体贴图的上游多为 NASA / USGS 公有领域素材，
   需要写实贴图时直接取上游即可，许可比 SE 的二级授权清楚得多。

若将来确实要接这条路径，必须先在资产目录写 `SOURCE.md`（Steam 订单与 EULA 版本号、
署名文本、导出参数），并按 [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc)
第 5 节留痕；**但届时也要重新评估第 1 条和第 4 条是否仍然成立**。

## 4. 算法来源（2026-10-30 核实，不再是「待补」）

四层的来源已逐项查实。**实现时文件头注释照抄下表的「出处」与「用法」两列**，
这是 [`algorithm-provenance.mdc`](../../.cursor/rules/algorithm-provenance.mdc) 第 3 节的要求。

| 层 | 采用的方法 | 出处 | 用法与边界 |
| --- | --- | --- | --- |
| 星系 | 旋臂按**对数螺线**做概率密度调制；指数盘径向密度；薄盘垂直 `sech²`；fBm 扰动 | Lin & Shu (1964), *On the Spiral Structure of Disk Galaxies*, ApJ 140, 646, [doi:10.1086/147955](https://doi.org/10.1086/147955) | 档 1 公开文献。只取「**旋臂是引力密度波，不是实体物质**」这一物理结论来解释为什么用密度调制而非实体臂；不复制原文公式与图表 |
| 恒星 | 质量按**分段幂律 IMF** 抽样，再由质量推光度 / 半径 / 温度 / 寿命 | Kroupa (2001), *On the variation of the initial mass function*, MNRAS 322, 231, [doi:10.1046/j.1365-8711.2001.04022.x](https://doi.org/10.1046/j.1365-8711.2001.04022.x) | 档 1。幂指数直接采用论文的 α₀…α₃（负指数形式 ξ(m) ∝ m^(−α)） |
| 行星 | 轨道周期与半径按**分箱出现率**联合抽样；类型由半径 + 平衡温度判定 | Fressin et al. (2013), *The False Positive Rate of Kepler and the Occurrence of Planets*, ApJ 766, 81, [doi:10.1088/0004-637X/766/2/81](https://doi.org/10.1088/0004-637X/766/2/81) | 档 1。只取 Table 2 的出现率数值与五个半径分档，不抄排版 |
| 地表 | **ridged multifractal** 造山脊 + fBm 造大陆 + 域扭曲（domain warping） | Musgrave, *Texturing & Modeling: A Procedural Approach*（第 16、20 章） | 档 1 公开出版的方法描述。**只按文字描述自行实现，不复制书附代码 / CD 内容** |
| 地表噪声底 | Simplex / OpenSimplex2 噪声函数 | [Auburn/FastNoiseLite](https://github.com/Auburn/FastNoiseLite)（**MIT**，仓库自带 Java 版）；[KdotJPG/OpenSimplex2](https://github.com/KdotJPG/OpenSimplex2)（**CC0 / Unlicense**，自带 Java 版） | 档 2 开源白名单。直接移植 Java 版到 Kotlin，**保留原版权声明**（MIT 要求） |
| 恒星颜色 | Planck 谱 × CIE 1931 配色函数 → XYZ → sRGB | CIE 1931 标准配色函数（公开标准）；ATNF《The Colour of Stars》给的光谱型↔温度区间作为分档依据 | 自己算，**不用第三方颜色查找表**（见 5.3） |

> 共同前提：以上全部只用「方法」、不复制「实现」。没有任何一项来自反编译、反汇编或逆向。

## 5. 数据源许可审计（2026-10-30 实测）

真实星表是唯一考虑过的外部数据。实测结果推翻了此前的乐观假设。

### 5.1 HYG —— 有 ShareAlike 传染风险，不进产物

[HYG v4.4](https://codeberg.org/astronexus/hyg)（119,614 颗星，约 14 MB）

- 实测许可：**CC BY-SA 4.0**（v4.x 起；v2/v3 是 CC BY-SA 2.5）
- 结论：⚠️ **不进仓库、不进 APK**。SA 要求改编物同许可分发，而「编译进 App 的星表数据」
  是否构成「改编」没有明确边界。为一个可选的真实星空，让整个作品背上同许可义务不划算。
- 允许的唯一用法：**离线分布校核**——拿它对比我们生成器的恒星密度 / 光谱型比例是否离谱，
  用完即删。不提交、不打包。

### 5.2 Gaia DR3 —— 明确不可用

- 实测许可：**CC BY-NC 3.0 IGO**（ESA Cosmos 与 Gaia 数据许可页一致）
- 条款：任何**直接或间接产生经济收益**的商用，须先向 `data.licences@esa.int` 申请书面授权
- 结论：❌ **不可用**。本赛事有奖金、要商用，属 NC 直接冲突；申请授权周期不可控，
  距截止 50 天，不值得赌。

### 5.3 第三方颜色查找表 —— 无许可声明，不用

常见的 bbr_color 一类表（vendian.org 等）没有明确许可证。颜色换算只需 Planck 曲线 +
CIE 1931 的十几行代码，没有必要引入一个来源不清的文件。

### 5.4 本节修正了两处旧表述

1. 本文第 1 版写「可选的第 3 档：用 HYG / Gaia 一类公开星表补真实恒星」——
   **Gaia 不能商用，HYG 有 SA 风险**。真实星表整体降级为「离线校核」，不作为成品数据。
2. 第 1 版说「不预先指定具体论文」并在实现时再查。现在来源**先于代码**固定，见第 2 节第 5 条。

## 6. 代价

| 代价 | 说明 | 缓解 |
| --- | --- | --- |
| 视觉真实度不如 SpaceEngine | 没有它的光照与地形细节 | 本项目走风格化，不追求照片级；移动端预算本来就容不下 |
| 调参工作量大 | 参数之间互相影响，好看需要时间 | 参数集中 + 可热调；先保「可辨认」再求「好看」 |
| 缺少参照实现 | 没有对照验证 | 每层写单元测试：同 seed 同输出、边界值不崩；HYG 只作离线校核 |
| 天文真实性有偏差 | 简化模型必然偏离观测统计 | 用文献分档而非真实星表；在文档里标明「风格化近似」 |

## 7. 验收

1. 同一 `seed` 两次运行，星系 / 恒星系 / 行星三级输出**逐字段一致**。
2. 生成一颗可降落行星的地表网格，在真机预算内（面数与帧率由真机采集）。
3. 全程不依赖网络。
4. 每个生成模块的文件头都有可追溯的来源注释，能指回第 4 节的某一行。
5. **产物中不含 Gaia 数据、不含 HYG 数据**；HYG 若用于离线校核，必须证明未入库、未进 APK。

## 8. 备选方案（未采纳）

- 逆向 SpaceEngine：许可禁止，见第 1.1 节。
- 只用公开星表做静态天空，不做生成：失去「旅行」的可玩性来源；且 Gaia 不可商用、HYG 有 SA 风险。
- 用第三方游戏引擎的现成星系包：许可与本项目技术栈均不匹配。
