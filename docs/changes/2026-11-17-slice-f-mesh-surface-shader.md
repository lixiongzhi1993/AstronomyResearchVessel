# 修改报告：切片 F 不能用「挂现有材质」，需要新的网格表面片元着色器

- 日期：2026-11-17
- 触发：自查发现（源码层调研 `planetSurface.glsl` / `planetSurfaceLite.glsl` 与平台 MaterialX stdlib）
- 影响面：设计 · 文档（`docs/design/t3-terrain-implementation-plan.md`）；本轮**未改产品代码**

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 切片 F = 「把 `ChunkMesh` 转 `MeshModel` 并挂上**现有** `ShaderGraphMaterial`」 | 切片 F = 「写一份**新的网格表面着色器** `terrainChunk.glsl`（F1 机制 → F2 微细节），再挂到地形块」 | 现有 `planetSurface.glsl` 是球面光线追踪器，不消费网格几何（§2.1 / §2.2） |
| 2 | 设计修正 | 「删除法线顶点属性」在切片 F 一次做完 | 后移到 F2（F1 先用插值顶点法线证明机制） | §2.3，避免 F1 同时验证两件不相关的事 |

## 2. 每条变更的展开

### 2.1 切片 F 从「挂现有材质」改成「新着色器」

- **原来的设计**：`docs/design/t3-terrain-implementation-plan.md` §2.1「F 的关键事实」原写
  「同一个 `ShaderGraphMaterial`……也能挂任意 `MeshResource`……所以 F 不需要新通道，只需要把
  `TerrainChunkMeshBuilder` 产出的 `ChunkMesh` 转成 `MeshModel` 并挂上现有材质」；
  §6.6「改法」原写 `ChunkMesh.positionsM → MeshModel → ModelEntity + ShaderGraphMaterial → 片元：hitLocalBody / λ`。
- **新的设计**：切片 F 分两阶段（§6.6 全文）：
  - **F1（先验机制）**：新 `terrainChunk.glsl`（Lite 先行），主函数输入 = 插值顶点位置 + 插值顶点法线
    （`ND_normal_vector3`，编译不过则退化片元中心差分），Lambert + 距离雾 + 色板，无微细节；
  - **F2（微细节 + 连续）**：复用 Lite 的 `psValueNoise`/`psLandDetail`，噪声坐标 = object 坐标 +
    每槽位「锚点相对偏移」uniform（`TerrainMeshPool.place()` 已算 ENU 偏移）；法线可改片元中心差分，
    此后才删法线顶点属性。
- **为什么改**：现有着色器主函数 `planetSurface()` 是**球面光线追踪器** —— 从窗面四边形重建视线、
  与球求交（`tHit = b − sqrt(b² − cTerm)`）、再在球面法线上着色，**完全不读网格顶点**。直接把 `ChunkMesh`
  挂上它，画出来的是**一颗按参数摆位的球**，不是 625 顶点的地形块；旧表述的「片元：hitLocalBody / λ」
  是球面路径的量，对网格表面不成立。结论来自逐行读 `planetSurfaceLite.glsl` 主函数与 §6.6.1 求交公式。
- **影响**：`t3-terrain-implementation-plan.md` §0.1（状态行）、§2（依赖图）、§2.1（关键事实）、
  §6.6（改法，重写为 F1/F2 两阶段）、§6.6.1（加范围限定）、§8（步 3/4/4′ 状态）。产品代码未动。
- **没覆盖的**：`terrainChunk.glsl` 的实际 GLSL 文本、`.usda` 材质图、`TerrainMeshPool` 切材质——
  都是切片 F 实施时写，本轮只把「怎么做」定稳。

### 2.2 「删除法线顶点属性」后移到 F2

- **原来的设计**：§6.6「三条副产品」第 2 条把「删除法线顶点属性」列为切片 F 的一次性动作。
- **新的设计**：F1 保留顶点法线（最简单机制证明），F2 才把法线改成片元中心差分并删除法线属性。
- **为什么改**：F1 的目标是隔离验证「机制 + 逐像素光照」这一件事，而 `ND_normal_vector3` 在模拟器能否编译
  是切片 F 里风险最大的未知；同时把法线改中心差分会引入第二件不相关的事，画错时无法定位。
- **影响**：§6.6「改法」阶段表 + §6.6「三条副产品」第 2 条加「后移到 F2」注记。
- **没覆盖的**：无。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/t3-terrain-implementation-plan.md` | 状态行、§2 依赖图、§2.1、§6.6（F1/F2 两阶段）、§6.6.1 范围限定、§8 步 3/4/4′ |
| `docs/changes/README.md` | 新增本报告索引行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 逐行读 `planetSurfaceLite.glsl` 主函数 | 主函数 `planetSurface()` 从四边形重建视线、与球求交，不读网格顶点 | 未验证（代码审读，非运行） |
| 读平台 MaterialX stdlib `stdlib_defs.mtlx` 第 1117 行 | `ND_normal_vector3` 节点存在，`space` ∈ `model,object,tangent,world` | 未验证（接口层审读，模拟器编译待探针） |
| 读 `TerrainChunkMeshBuilder.build` 与 `TerrainMeshPool.place` | 顶点为块内相对坐标、`place()` 已算 ENU 偏移（可作为锚点相对 uniform） | 未验证（代码审读） |

## 5. 未决问题

- `ND_normal_vector3` 在模拟器上能否真正编译进 `Custom Function`（需探针构建，切片 F 的第一步）。
- 跨块噪声连续的「锚点相对偏移 uniform」方案是否在模拟器上无缝（需 F2 截图 A/B）。
