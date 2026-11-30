# BUG-0228：贴地影子开关读数正常但整帧 0 像素差（影子根本没画出来）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-29 |
| 最后更新 | 2026-11-29（同日：形状改成骨架剪影 + 三处渲染缺陷修正，已复核） |
| 状态 | **已修复 · 待真机**（`模拟器已验证`：同机位 A/B 差 30.51%、99.9% 单向变暗） |
| 复现次数 | 1（自查发现，不是用户报告） |
| 影响模块 | `surface`（`GroundShadow` 形状口径 / `GroundShadowDisc` 渲染）· `debug/command`（探针色） |
| 回归锁 | `GroundShadowTest`（10 条，JVM 纯函数：投影方向 / 低太阳拉长 / 覆盖度并集 / 退化保护 / 浓度斜坡 / 重建节流） |
| 相关文档 | [`changes/2026-11-29-ground-shadows.md`](../changes/2026-11-29-ground-shadows.md) §7 · [`design/surface-world.md`](../design/surface-world.md) §11 · [BUG-0164](BUG-0164-window-ground-sky-not-following-sun.md)（同一个包围盒口径坑） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `shadow off` / `shadow on` 像素差 0 / 逐像素相同 | 现象 |
| `人偶=在画` / `飞船=在画` | 同一帧的读回（看起来一切正常） |
| `GROUND-SHADOW: AvatarGroundShadow 已建` | 实体确实建出来了 |
| `surface world shadow strength 2` 无效 | 把浓度拉到 2 倍也没变化 |

**可观察的行为**：

- 同一机位（`capture camera move` 俯角 −52°，`forward=(0.36,−0.93,0.11)`）连拍两次，
  `surface world shadow off` 与 `on` 两张图**逐像素相同**（差≥2 的像素 `0`，均值差 `+0.00`）；
- 同一帧的读回是正确的：`开关=off 人偶=隐藏` / `开关=on 人偶=在画`（读回分两次单独发，排除"指令没到"）；
- `surface world shadow strength 2`（浓度上限，理论上纯黑）仍然 0 像素差；
- 把地形图层关掉重做 A/B 仍然 0 —— 不是"被地形盖住"这一种可能。

**不成立的行为**：

- 不是"没建实体"：`scene objects` 里有 `AvatarGroundShadowMesh` / `AvatarGroundShadow`；
- 不是"太阳下山"：`太阳上分量=0.50`；
- 不是"命令没到"：第二次单独发 `surface world` 读回状态已翻转。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.x，`surface world` 场景（出舱后），`sun phase 30`，`cloud off`、`indicator off` |
| 前置 | 影子默认 `on`、浓度 1.00 |
| 步骤 | 1. `capture camera move` 俯角 −52°<br>2. `surface world shadow off` → 连拍<br>3. `surface world shadow on` → 连拍<br>4. 逐像素求差 |
| 触发概率 | 必现（同一构建内 5 次 A/B 全是 0 像素） |

## 3. 根因（按证据强度分条）

### 3.1 确定：`setDepthTest(true)` 会把大格距的影子咬掉

影子是"逐顶点采样地面高度"的四边形网格，格与格之间是**直线弦**，在起伏地形上会切到地表以下。

- 同一个构建里只把 `setDepthTest` 从 `false` 改成 `true`：
  A/B 差异包围盒从 `y=414..2063`（两块影子都在）缩到 `y=1617..2063`（只剩脚下小人影），
  船影（26×26 网格、低太阳 40 m 长轴、格距 1.5 m）**整片消失**。
- 判据：贴地 decal 的正确做法是关深度测试（Unity / Godot 的 blob shadow 同一口径），
  代价是"山脊挡在影子前面"时影子会画到山脊上。

### 3.2 确定：包围盒盒心写进了负象限（BUG-0164 同型）

`MeshResource.createWithMeshModel / replaceWithMeshModel` 的第二个参数是「**中心 + 半尺寸**」，
不是 min/max。本轮为了让盒"包住负象限"把盒心写成 `(-halfX,-halfY,-halfZ)`，
盒实际落在 `(-2halfX..0)`，几何有一半在盒外。改成 `Vector3.ZERO`（几何本来就相对原点）。

### 3.3 未定位：初版椭圆盘的 0 像素在重写后不再复现

初版（极坐标椭圆盘、`setDepthTest(true)`、`setOpacity(1f)`）在同一机位也是 0 像素，
但那次**没有**取到逐层对照（没有探针色通道），重写之后问题消失，**没有二分到单点**。
下面这些变量在重写里同时变了，各自贡献多少未测：

- 网格：极坐标环带（145 顶点）→ 矩形网格（400 / 676 顶点）；
- 材质：`setDepthTest(true)` → `false`；
- 包围盒：盒心 `ZERO`（这条改动前后都满足，但半尺寸从 `maxRadius` 变成 `span/2 + 0.5`）。

**教训写在 §8**：下次遇到"读回正确但 0 像素"，第一件事是加**探针色开关**，不要靠推理。

## 4. 修复

| # | 位置 | 改了什么 | 不变式 |
| --- | --- | --- | --- |
| 1 | `GroundShadowDisc` 的材质 | `setDepthTest(false)` | 贴地 decal 不参与深度测试；影子永不被地形按深度咬掉 |
| 2 | `GroundShadowDisc.rebuild` | 盒心 `Vector3.ZERO`、半尺寸 `(spanX/2+0.5, 4, spanZ/2+0.5)` | 盒心必须落在实体原点（同 BUG-0164） |
| 3 | `GroundShadowDisc.setProbeTint` | 新增：顶点 RGB 换品红 | 探针色下如果还看不到，问题一定在实体 / 材质 / 包围盒，不在浓度 |
| 4 | `GroundShadow` | 形状换成骨架投影的胶囊并集 | 影子方向与太阳同源；低太阳的拉长由几何给出，不再拟合 |

**画面不变式**（必须成立）：

> 同机位（`avatar lamp off` 去掉加法光池的排序干扰）、`sun phase 30`、浓度 1：
> `shadow off` ↔ `on` 的差≥2 像素必须 > 5% 且**变暗比例 > 99%**（`0.62` 的乘性压暗不可能提亮）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 探针色（`tint probe`） | 画面出现十字形两块（机身 + 翼展并集）+ 脚下小块 ⇒ 几何被光栅化、轮廓是骨架形状 | `模拟器已验证` |
| 同机位 A/B（`lamp off`，`shadow off` ↔ `on`） | 差≥2 像素 **1 390 323（30.51%）**、**99.9% 变暗**、最大暗化 −90/255、包围盒 `y=414..2063` | `模拟器已验证` |
| 深度测试同构建对照 | `true` ⇒ 只剩脚下小人影（包围盒 `y=1617..2063`）；`false` ⇒ 两块都在 | `模拟器已验证` |
| 未关光池的同机位 A/B | 差 10.73%，但 16.5% 像素**变亮**（+88）——结论：加法光池与影子同为透明层，A/B 必须先关光池 | `模拟器已验证` |
| JVM 单测 | `GroundShadowTest` 10 例全绿 | 纯函数锁 |
| 真机 | 未做 | `未验证` |

## 6. 复测清单（每次改动影子模块都跑）

1. `.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.GroundShadowTest"` 必须全绿。
2. 模拟器：`sun phase 30` → `egress` → `surface world cloud off` → `avatar lamp off` →
   `surface world shadow off` 连拍 → `on` 连拍 → `diff.py`。
   **判据**：差≥2 像素 > 5%，变暗比例 > 99%。
3. `surface world shadow tint probe` 拍一张：必须看到"机身 + 翼展"的十字形轮廓，
   而不是一个圆斑（看到圆斑说明形状回退成椭圆了）。

## 7. 踩坑教训

- **"读回正确"不等于"画出来了"**。`人偶=在画` 只说明我们自己那个 `isVisible` 布尔为真，
  它和平台是否提交这个 draw call 没有因果关系。
- **0 像素差先分清"没画"和"画了看不见"**：加一个探针色（品红）开关的成本是十几行，
  比连续猜五次材质参数便宜。
- **A/B 要一次只动一个透明层**：加法光池和影子都是透明层，一起切会改变透明排序，
  出现"变暗 83% + 变亮 16%"这种自相矛盾的读数。
- 同机位 A/B 的**变亮像素必须是 0**。乘性压暗在数学上不可能提亮，只要出现提亮，
  就说明还有别的层被排序改变了。

**如果只能留一句**：贴地 decal 的第一条不是"颜色对不对"，而是"它到底有没有被光栅化" ——
先给探针色，再谈参数。

## 8. 复现历史

| 日期 | 环境 | 触发条件 | 为什么上次没拦住 | 本次差异 |
| --- | --- | --- | --- | --- |
| 2026-11-29 | 模拟器 6.2.x | `surface world shadow off/on` 同机位 A/B | 首次记录；初版只有"读回 + 实体存在"两条件，都没有触及"是否被光栅化" | 本轮加入探针色通道与深度测试同构建对照 |
