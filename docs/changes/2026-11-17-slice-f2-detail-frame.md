# 修改报告：T3 切片 F2（反照率细节 / 微法线 / 跨块连续）落地

- 日期：2026-11-17
- 触发：自查（按 [`t3-terrain-implementation-plan.md`](../design/t3-terrain-implementation-plan.md) §6.6 的 F2 阶段继续实施）
- 影响面：设计（§6.6 的噪格坐标方案被修正）· 代码（`surface/gpu`、`surface/adapter`、`editor-asset`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 技术方案修正 | 噪声坐标 = `object 坐标 + 每槽位锚点相对偏移 uniform` | 噪声坐标 = `CPU double 取整的整数格号 + 格内小数` 两个端口，片元只做 `ivec3` 加法 + `fract` | §1 说明：两项都在 6.4e6 量级，加完进 float32 已被量化到 0.5 m（BUG-0123 根因 B / ADR-0003 §2.2.1） |
| 2 | 新增能力 | 片段着色器只有 Lambert + 色板 + 距离雾（F1，15 端口） | 增加反照率细节（两八度值噪声倍率）、微法线扰动（切平面有限差分）、细节按距离淡出；端口扩到 22 | 计划 §6.6 F2 |
| 3 | 新增常量 | — | 细格 2 m / 粗格 8 m、细节强度 0.35、微法线步长 0.6 格 / 强度 0.55、淡出 2%–12% 视距 | 近环块顶点间距 0.8 m（细节不抢顶点频率）；远块 2 m 格小于一像素（不淡出即摩尔纹） |
| 4 | 新增调试能力 | — | 法线探针立方体（`TerrainChunkShaderProbe`）一次性验证 `ND_normal_vector3`，验完 `ATTACHED = false` | KB 06 §4.0.4.3 / §4.0.4.4 |

## 2. 每条变更的展开

### 2.1 噪格坐标：从「object + 偏移」改成「整数格号 + 格内小数」

- **原来的设计**（计划 §6.6 表格 F2 行原文）：
  「噪声坐标 = object 坐标 + 每槽位「锚点相对偏移」uniform（`place()` 已算）」。
- **新的设计**：
  CPU（double）把**块锚点的绝对天体坐标**除以格宽、`floor` 取整，得到
  `fineCellBase` / `fineCellFraction`（细格 2 m）与 `coarseCellBase` / `coarseCellFraction`（粗格 8 m），
  四个 `float3` 端口 + 一个 `detailSeed`。片元里
  `cell = ivec3(base) + ivec3(floor(fraction + fragPos / cellM))`，`fract(...)` 作格内位置。
- **为什么改**：`object 坐标`（≤ 19 m）与`锚点偏移`（6.4e6 m 量级）相加后进 float32，
  在 6.4e6 处 ulp ≈ 0.5 m ⇒ 相邻两块对**同一个物理点**会算出差 1 个格号的噪声坐标，
  边界上一圈纹理缝。整数格号走 `ivec3` 加法是精确的，且格号 ≤ 2²⁴ 时 float32 能精确表示
  （最大岩石行星 2.5 R⊕ ⇒ 7.96e6）。
- **影响**：`terrainChunk.glsl` 端口 16–20；`TerrainChunkDetailFrame` 新增；
  `TerrainChunkShaderParams` 新增 `detailFrame` / `detailSeed`；`TerrainMeshPool` 新增 5 个参数常量；
  `TerrainChunkScene.usda` 新增 5 个端口。
- **没覆盖的**：真机上逐像素接缝是否为零没有 A/B 截图；只有「相邻块在共享点还原同一格坐标」的
  纯函数单测（容差 1e-6 格 = 2 µm）。属于 `未验证` 档。

### 2.2 细节与微法线

- **反照率细节**：细 / 粗两八度值噪声 → `clamp(1 + wobble×2×0.35, 0.60, 1.40)`；
  岩石化（按坡度去饱和 + 变暗）与山顶（向色板末段过渡）先算，细节乘在其上。
- **微法线**：以插值法线为基准，在切平面沿 tangent / bitangent 各采样一次（步长 0.6 格），
  有限差分得到梯度，`normalize(n − gradient×0.55)`。只改**光照用的法线**，不动真实几何。
- **距离淡出**：`smoothstep(0.02×视距, 0.12×视距)`，10 km 视距 ⇒ 200 m 起淡、1200 m 淡完。
  水下不做细节（海底不该有陆地纹理）。
- **没覆盖的**：「删除法线顶点属性、法线彻底改中心差分」与「删除 CPU 顶点色烘焙」两条副产品
  仍留在后续切片（本轮保持两条路径可 A/B）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/t3-terrain-implementation-plan.md`](../design/t3-terrain-implementation-plan.md) | 状态行、切片进度图、§6.6.2（新增 F2 落地小节 + 偏离说明 + 验收表），§8 步 4 |
| [`docs/knowledge-base/pico-emulator/06-api-surface.md`](../../docs/knowledge-base/pico-emulator/06-api-surface.md) | 新增 §4.0.4.4（22 端口可运行、32 位哈希可编译、整数格号方案） |
| [`docs/knowledge-base/CHANGELOG.md`](../../docs/knowledge-base/CHANGELOG.md) | 追加一行 |
| [`docs/design/t3-terrain-implementation-plan.md`](../design/t3-terrain-implementation-plan.md) §9 | 未改（禁止项已覆盖「片元不许出现 6.4e6 量级」） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿（新增 `TerrainChunkShaderParamsTest` 3 例：形参顺序 / `.usda` 端口顺序与类型 / Kotlin 常量下标） | JVM |
| `spatialbundle pack`（`:app:assembleDebug` 内） | 退出码 0，`editor-asset.bundle` 544 716 B | 模拟器已验证 |
| `land 9` + logcat | `T3-DIAG … 上传=24次 失败=0`，`离地=9.00m`（修正超巡初速后） | 模拟器已验证 |
| 截图 `.tmp-shots/f2-terrain.png` | 均值 99.3 / 方差 63.3，舷窗外地形可见，法线探针立方体不再挡视野 | 模拟器已验证 |

## 5. 未决问题

1. **真机帧率代价**未测：细节是两个八度 × 每像素 3 次噪声采样（微法线 +2），只有真机能给数字
   （KB C70：模拟器改步数不改变帧间隔，不能当性能证据）。
2. **逐像素接缝**未做真机 A/B：模拟器截图分辨率下 1 像素的缝肉眼难判，需真机贴地来回移动取证。
3. **删顶点色烘焙 / 删法线属性**两条负成本副产品仍未做，留给切片 G 之后的收尾。
