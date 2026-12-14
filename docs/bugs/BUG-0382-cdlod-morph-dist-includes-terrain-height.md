# BUG-0382：地块形状 / 拼接异常（CDLOD morph 距离把地形高度算进去了）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-13 |
| 最后更新 | 2026-12-14（补选级相机与天底最近点） |
| 状态 | 已修复 · 待真机 |
| 复现次数 | 2 |
| 影响模块 | `surface`（CDLOD 顶点着色器 `cdlodVertex.glsl`） |
| 回归锁 | `CdlodVertexShaderParityTest.morph 距离口径用球面位置不用含高度 finePos` |
| 相关文档 | [`continuous-terrain-research.md`](../design/continuous-terrain-research.md) · v3 §3.3「高度忽略」 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「如图所示，当前地块形状或拼接异常，继续你的工作」（2026-12-13，CDLOD 地面截图）

| 关键词 | 说明 |
| --- | --- |
| `地块形状异常` `拼接异常` `块状` `畸变` `塌陷` | 用户描述的表现 |
| `morph` `morphK` `finePos` `dist` `lodStart` `lodEnd` | 代码里的同义说法 |
| `cdlodVertex` `cdFaceDirection` `cdHeight` | CDLOD 顶点着色器相关符号 |

**可观察的行为**：

- CDLOD 地面视角，脚下细级地块（L17/L18，块边长 ≈ 38–40 m）呈现**形状不规则**：同一块内
  一部分三角形塌陷成粗级（大三角），另一部分留在细级，块轮廓不再是规整的 33×33 网格；
- 相邻地块边界不再重合，出现**撕裂 / 错位**（相邻块边界顶点被各自的 morphK 拉到不同位置）。

**不成立的行为**（用来排除误解）：

- 不是高度场不连续：`cdHeight(dir)` 是方向的解析纯函数，同一方向必给同一高度
  （`CdlodHeightTest` 已锁）。
- 不是 [BUG-0361](../bugs/BUG-0361-terrain-block-seams-long-straight-steps.md) 的 T3 跨级弦差
  （那是旧 TILED 管线的裙边 / 弦采样问题；本 bug 是 CDLOD v3 管线的 morph 距离口径问题）。
- 不是 [BUG-0376](../bugs/BUG-0376-terrain-missing-chunk-holes.md) 的缺块 / 冒洞。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（截图）；JVM / 数值脚本（量化） |
| 前置 | CDLOD 地形管线（`surface cdlod rig on`）；有较大地形起伏的天体（高山 / 低洼并存） |
| 步骤 | 1. 落到 / 出舱到地表；2. 俯视脚下细级地块；3. 观察块内网格是否均匀细级、块边界是否重合 |
| 触发概率 | 必现（只要脚下细块内有地形高差 > morph 区间；L18 morph 区间仅 ~15 m） |

## 3. 根因

**一句话**：CDLOD 顶点着色器的 morph 因子 `morphK` 用**含地形高度的位置** `finePos` 算相机距离，
而 CPU 节点选择（`CdlodNodeSelector.distM`）用**球面中心距离**（不含高度）；两者口径不一致，
地形起伏（±数 km）远大于 morph 区间（L18 仅 ~15 m），把脚下细块的高山顶点误判为"远处"而拉满塌陷。

- 根因 A（`editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl` 顶点主函数）：
  修复前是 `float dist = distance(cameraBody, finePos);`，`finePos = dir * (radiusM + h)`，
  `h` 是相对海平面的高程（可到 ±数 km）。于是：
  - 高山顶点（h = +8000 m）的 `dist` 被撑大到数 km，`morphK = clamp((dist − lodStart) / (lodEnd − lodStart))`
    直接撞到 1.0（塌陷到粗级）；
  - 同一块内的低洼顶点（h ≈ 0）`dist ≈ 100 m`，`morphK = 0.0`（留在细级）。
  一块 33×33 网格里部分顶点塌、部分不塌 ⇒ 块内网格畸变，块边界顶点被各自拉到不同位置 ⇒ 相邻块裂开。
- 根因 B（口径不一致，`surface/cdlod/CdlodNodeSelector.kt` vs GLSL）：
  CPU 侧 `distM = centerWorldM.distanceTo(cameraBodyM)`，`centerWorldM = node.centerDirection() * bodyRadiusM`
  是**球面中心距离**（v3 §3.3「高度忽略」）；GPU 侧却用含高度的 `finePos`。同一套 morph 规则，
  选择器按球面距离、着色器按含高度距离，两者对"这块该 morph 到什么程度"给出不同答案。

**为什么以前没发现**：CDLOD v3 是刚迁入的新管线，morph 段从旧着色器移植时直接把"顶点到相机距离"
写成 `finePos`（直观但错）；parity 锁只覆盖了高度 / 光照常量的位对位，**没有锁 morph 的距离口径**，
所以编译不报错、JVM 测不到，只能在画面里看到"地块形状异常"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | morph 距离改用**球面位置**：`float dist = distance(cameraBody, dir * radiusM);`（不含地形高度，与 CPU `distM` 同口径） | `editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl` |
| 2 | 补 parity 锁：断言 morph 段的 `dist` 必须是 `dir * radiusM` 且不含 `finePos` | `app/src/test/java/com/spacetraveler/surface/cdlod/CdlodVertexShaderParityTest.kt` |
| 3 | `CdlodMorph.morphFactor` 的 `distM` 参数注释写明"口径必须是球面距离（不含地形高度）" | `surface/cdlod/CdlodNodeSelector.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> morph 因子的相机距离 `dist` 一律用**球面位置** `dir × radiusM`（不含地形高度 `h`），
> 与 CPU 节点选择的 `distM` 同口径；任何把 `finePos`（含高度）塞进 morph 距离的改动都必须失败。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 数值脚本（Python，h = 4000 m / 脚下 100 m / L18） | 含高度 `dist ≈ 3900 m → morphK = 1.00`（塌陷）；不含高度 `dist = 100 m → morphK = 0.00`（保持细级） | `模拟器已验证`（纯函数） |
| JVM（`CdlodVertexShaderParityTest` 新增 1 条） | morph 段 `dist` 用 `distance(cameraBody, dir * radiusM)`、不含 `finePos`；`cdlod.*` 全套通过 | `模拟器已验证` |
| 模拟器俯视实拍（CDLOD 出舱 / `sun phase 45`） | 俯视脚下地形纹理连续均匀，无规则块状边界 / 无塌陷大三角（边缘密度中位 0.004，无规则网格热点） | `模拟器已验证`（画面状态，不判帧率） |

**未验证的部分**：

- 真机画面（真机低空 / 贴地，同一脚下细块是否还见形状畸变）；
- 高山 / 深谷极端地形（h 到 ±8000 m）下俯视的块边界是否完全重合（数值脚本已证 morphK 归零，
  但真机 Float32 下 `dir * radiusM` 的球面距离与 CPU 的距离是否逐位一致未在真机比对）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.cdlod.CdlodVertexShaderParityTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.cdlod.*"
```

人工 / 日志判据（无法 JVM 化时）：

- 模拟器 CDLOD 出舱后俯视脚下：细级地块应呈现均匀的 33×33 细网格，无部分塌陷的大三角；
  块边界应与相邻块连续（无撕裂 / 错位）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"距离"在 CDLOD 里有两套口径，混用就是畸变**：节点选择（CPU）用球面中心距离、顶点 morph
   （GPU）若用含高度位置，同一个 morph 区间会被地形起伏（数 km）压成一条零宽线。凡是"距离"，
   都要先问一句"含不含地形高度"，并在 CPU / GPU 两侧各锁一个口径断言。
2. **parity 锁要锁到"语义"，不只是锁常量位对位**：之前的高度 / 光照 parity 只比对常量数值，
   这条漏了 morph 距离的语义，导致"抄错了距离来源"也能编译通过、JVM 全绿、只能人眼在画面里看。
   对这类"两个实现必须同口径"的地方，锁法应该是"断言源码里用了哪个表达式、禁止哪个表达式"。

**如果只能留一句**：morph 的距离口径 = 球面距离（不含地形高度），CPU 与 GPU 必须同口径，且要用一条能失败的锁钉死。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-13 | 模拟器截图 + 数值脚本 | CDLOD 地面俯视，脚下细块内有地形高差 | —（首次） | — |
| 2 | 2026-12-14 | 模拟器 + JVM | 地球 42°N 90°E，接触面高 1110.1 m，停靠离地 5 m | 原锁只查顶点一端不含地形，相机端仍是距心 6372115.1 m | 选级距离错误地包含了 1110.1 m 山高，盆地反向同错；块内最近点还漏掉天底 |

### 8.1 第二次修复与复测

按 v3 §3.6，`CdlodView` 从同一 `SurfaceFrame` 算 `up × (R + 离地)`，供
`CdlodNodeSelector` 和顶点 morph 共用；`nearestDirection` 在块内直接返回天底。
接触面高仍在公共浮动原点扣除，船位、碰撞、限速不变。旧截图只验形状，不能证明选级正确。
复测 `CdlodNodeSelectorTest`：5 m 山顶、海面、干盆地均选到同一最细叶；天底在块内
必须按内部最短距离细分。模拟器同一停靠点从 1160 个实例变为 1578 个，仅作诊断，
不以实例数代替叶级断言。真机未验证。

## 9. 未决 / 边界

- 真机画面复测（同机位俯视脚下细块）留待真机授权后做。
- morph 距离"含不含高度"的口径只此一处用到；若未来在别处再引入相机距离（如片元 LOD / 阴影），
  沿用同一口径，并把新出现的位置也纳入 parity 锁。
