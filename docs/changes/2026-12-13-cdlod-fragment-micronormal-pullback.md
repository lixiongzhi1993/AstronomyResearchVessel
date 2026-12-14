# 修改报告：CDLOD 片元微法线拉回本项目（双阶段 Custom Function 突破 + 有限差分 + 绝对格号）

- 日期：2026-12-13
- 触发：自查发现（真机截图 96.4% 平坦块状观感 → 上一轮「dFdx 法线归观感」的挡板已被双阶段突破）
- 影响面：设计 · 代码（`editor-asset/…/cdlodVertex.glsl` + `surface/cdlod/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计推翻 | 片元 dFdx 法线归**观感专门分支**（上一轮 `2026-12-13-cdlod-implementation-adjustments.md` §2.2），本项目不排期 | 片元微法线**拉回本项目**，走双阶段 Custom Function | KB 06 §4.0.8 #3 更新（2026-12-13）：一个 Custom Function 双输出可分别驱动 vertex + fragment，`dualStageGuarded` 探针进包验证通过 |
| 2 | 方法修正 | 片元法线 = `cross(dFdx(worldPos), dFdy(worldPos))`（Mikkelsen 屏幕导数） | 片元微法线 = **有限差分坡度**（复用 T3 已验证的 `tcPerturbNormal`） | `surf_pos` 屏幕导数在三角形内为常数仍 faceted；有限差分是 T3 已验证代码、不依赖 dFdx |
| 3 | 坐标通道修正 | 高频噪声沿用 `dir × 频率`（与几何段同构） | 高频噪声用**绝对整数格号**（复用 `TerrainChunkDetailFrame`，CPU 拆整数+小数） | Float32 数值验证：band 12–14 的 `dir × 频率` 超 2^24，fract 全线崩坏 |

## 2. 每条变更的展开

### 2.1 片元微法线拉回本项目（双阶段突破）

- **原来的设计**：上一轮 §2.2 判定「一份材质只能一个 `Custom Function`」挡住片元 dFdx 法线，
  径向 Lambert 只保证明暗面位置正确，山脊/坡面局部明暗归观感专门分支。
- **新的设计**：一个 `Custom Function` 开 `#ifdef HAS_MODIFIER_POSITION` 双分支，顶点算几何位移 +
  坡面法线，片元算高频微法线 + 光照。片元微法线成为**本项目验收范围**（P2「该连续连续、
  该一致一致」），不再推给观感分支。
- **为什么改**：KB 06 §4.0.8 #3 被实测推翻旧结论——「一份材质只能一个 Custom Function」**不构成障碍**：
  顶点阶段与片元阶段可以是同一个 Custom Function 节点图，MaterialX 在两个阶段各生成一次调用。
  旧结论只对「两个独立 Custom Function」成立。
- **影响**：`cdlodVertex.glsl` 从单阶段（顶点算光照写 color）改双阶段（顶点写插值数据、
  片元算微法线+光照）；`CdlodVertexScene.usda` 的材质连线重构。
- **没覆盖的**：真机帧率（片元每像素 4–5 次高频噪声采样 + 有限差分）仍 `未验证`，归 R4。

### 2.2 片元微法线方法：dFdx → 有限差分

- **原来的设计**：§3.4 第 1 步 `normalize(cross(dFdx(worldPos), dFdy(worldPos)))`。
- **新的设计**：`tcPerturbNormal` 同构——沿切平面基（由坡面法线 n 构造）取 ±0.6 格邻点高度差求
  坡度，`normalize(n − gradient × strength)` 扰动 n。
- **为什么改**：`dFdx/dFdy(worldPos)` 对**线性插值的顶点位置**求导，在单个三角形内是**常数**，
  得到的法线按三角形面片分块（faceted），恰好是「块状」的一种来源；而有限差分显式采样
  「格点高度差」，给出 quad 内亚顶点尺度的连续坡度，是 T3 已验证的成熟做法，且不引入 dFdx
  （`#ifdef HAS_MODIFIER_POSITION` 隔离仍保留，但片元分支无 dFdx，隔离更简单）。
- **影响**：片元分支复用 `tcPerturbNormal` / `tcDetailAt` 的算法结构（非拷贝 GLSL 源码，
  按 CDLOD 的 localBody 通道重写坐标来源）。
- **没覆盖的**：微法线强度（`TC_DETAIL_BUMP_STRENGTH`）沿用 T3 值，CDLOD 视角下的观感标定归专门分支。

### 2.3 高频噪声坐标：dir×频率 → 绝对格号

- **原来的设计**：高频噪声与几何段同构，`cdFbm3(dir × freq)`。
- **新的设计**：`cell = ivec3(base) + ivec3(floor(fraction + localBody / cellM))`，`base/fraction`
  由 CPU（Double）按节点球面中心拆「整数格号 + 格内小数」（`TerrainChunkDetailFrame.of` 同构）。
- **为什么改**：数值验证（Float32 位对位）：band 12（0.42 m，f=1.5e7）在 `|dir|>0.55` 时
  fract 精度 ≤ 1 位，band 13/14 全线 fract=0，三线性插值退化为 cell 阶跃。绝对格号把大数
  拆到 CPU（Double 取整），片元只做整数加法 + 小量 fract，精度完美且跨节点连续。
- **影响**：`CdlodSurfaceRig` 每节点新增一份格号基准 uniform；`localBody` 由顶点写进
  color4 通道（不能从片元 world 反推：6.4e6 加法精度 0.5 m 会跳格）。
- **没覆盖的**：CDLOD 节点锚点与 T3 块锚点的格号拆分差异（`TerrainChunkDetailFrame` 的
  单测需参数化为 CDLOD 节点，见 ADR-0034 §6 阶段 2）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0034-cdlod-dual-stage-fragment-micronormal.md` | 新增：架构决策全文 |
| `docs/design/seamless-landing-v3-continuous-cdlod.md` | §3.4 片元着色器「实施后」注记改指 ADR-0034（片元微法线拉回本项目） |
| `docs/changes/README.md` | 加索引行（本报告） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| Float32 精度数值验证（Python 位对位） | band 12–14 `dir×频率` fract 崩坏，绝对格号方案成立 | `模拟器已验证`（数值） |
| 双阶段 Custom Function 进包（`dualStageGuarded` 探针） | `#ifdef HAS_MODIFIER_POSITION` 隔离后进包 | `模拟器已验证`（上一轮探针） |
| 有限差分微法线 + 绝对格号（T3 `terrainChunk.glsl`） | 跨块无缝、微法线出图 | `真机已验证`（T3 既有验证，非本轮） |
| 阶段 1 探针（ADR-0034 §7 两个通道假设） | **待做** | `未验证` |

## 5. 未决问题

- ADR-0034 §7 两个通道假设（片元 `ND_normal_vector3 space="world"` 读修改后法线、normal 通道不破坏位移）
  `未验证`，是阶段 1 探针的第一目标；备选方案见 ADR §7。
- 真机帧率（片元高频噪声 + 有限差分成本）`未验证`。
- 微法线观感强度标定归专门分支，本项目只保证通道状态正确。
