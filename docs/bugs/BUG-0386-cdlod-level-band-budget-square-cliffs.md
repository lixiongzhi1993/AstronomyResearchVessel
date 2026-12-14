# BUG-0386：CDLOD 地表出现大量未拼接的正方形方块（level 离散频带 + morph 口径错位）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-13 |
| 最后更新 | 2026-12-14（§8.2：斜视时位移与法线的输出空间） |
| 状态 | 已修复 · 第 3 次复发已修；JVM + 构建已验证，斜视画面人眼未判定，真机未复测 |
| 复现次数 | 3 |
| 影响模块 | `surface`（CDLOD `CdlodBandBudget` / `CdlodNodeSelector` / `CdlodMorph` / `cdlodVertex.glsl`） |
| 回归锁 | `CdlodBandBudgetTest`（距离口径 8 例）+ `CdlodVertexShaderParityTest.cdMaxBand 距离阈值与 TcHashU32 波长表位对位` / `cdMaxBand 奈奎斯特系数与 CdlodBandBudget 一致` / `斜视时共享边两侧位移和坡面法线都跟随天体旋转` + `CdlodInstanceStreamerTest.maxBand slot is deprecated and always zero` + `CdlodNodeSelectorTest.no lod gap across node boundaries` |
| 相关文档 | [seamless-landing-v3-continuous-cdlod.md §3.3 / §3.6](../design/seamless-landing-v3-continuous-cdlod.md) · [changes/2026-12-13-cdlod-continuous-bands-and-morph.md](../changes/2026-12-13-cdlod-continuous-bands-and-morph.md) · [BUG-0382](BUG-0382-cdlod-morph-dist-includes-terrain-height.md)（同期 morph 距离口径，本条的连带） · [BUG-0385](BUG-0385-cdlod-horizon-corner-only-culls-visible-face.md)（同期地平线剔除，与本条不同源） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前CDLOD方案总是会出现大量这种正方形，未正常拼接的方块，需要全面分析原因」（2026-12-13，地球 200 km 高度截图，`land 200000 2 42 90` + `surface attitude 0 -80`）

| 关键词 | 说明 |
| --- | --- |
| `正方形未拼接` `方块` `悬崖` `竖墙` `接缝` `块状` `台阶` | 用户描述的表现 |
| `maxBand` `level 离散` `频带裁剪` `cdMaxBand` `morph 口径` `最近点距离` `中心距离` `cdlodVertex` `CdlodNodeSelector` | 代码 / 文档里的同义说法 |

**可观察的行为**：

- 地表被分割成大量**正方形/矩形区块**，块与块之间是**垂直悬崖**（高度台阶）与未缝合的接缝；
- 台阶高度与频带振幅同量级（band 4 = 550 m、3σ 峰值 > 1.6 km），不是像素级裂缝，是**地形几何本身**在两块之间不连续；
- 200 km 高度下最明显（L6↔L7 边界：maxBand 3 vs 4，band 4 振幅 550 m，该处 ~3 px 可见）。

**不成立的行为**（用来排除误解）：

- 不是 [BUG-0382] 的「块内网格畸变 / morphK 塌陷」：那条是 morph 距离含地形高度，块**在画**但形状错；本条是**相邻块边界两侧高度函数不一致**，块内形状正常、边界处台阶；
- 不是 [BUG-0385] 的「露天空」：那条是整块没被选中（地平线误剔）；本条是块**都被选中**，但块之间高度对不上；
- 不是 `float32` 大数抵消（`finalPos − centerPos` 那种）：边界两侧各自内部连续，只是**两侧取值不同**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（截图）；JVM（数值可复现） |
| 前置 | CDLOD 地形管线（`surface cdlod rig on`）；岩质天体（地球） |
| 步骤 | 1. `land 200000 2 42 90`（离地 200 km）；2. `surface attitude 0 -80`（俯视地表）；3. 看地表 —— 大量正方形块状台阶、未缝合接缝 |
| 触发概率 | 必现（任何使相邻节点落在不同 `maxBand` 档位的高度都出现；200 km 处 L6↔L7 最明显） |

## 3. 根因

**一句话**：三处口径错位叠加 —— ① 频带裁剪 `maxBand` 按四叉树 `level` 离散取，违反 C2「高度是方向的纯函数、与 level 无关」；② morph 偶顶点高度沿用当前节点 `maxBand`，收敛不到粗邻居；③ 节点选择用「中心距离」、morph 用「顶点距离」，淘汰临界错位导致 morph 未完成就换级。

- 根因 A（路径：`surface/cdlod/CdlodBandBudget.kt:maxBandFor` → `cdlodVertex.glsl:cdHeight`）：
  `maxBand` 按节点 `level` 离散决定（`maxBandFor(level, radius)`）。相邻 level 的节点 maxBand
  差 1，共享边界上细侧多算一个频带（L6↔L7 处 band 4 振幅 550 m、3σ 峰值 >1.6 km）⇒
  边界两侧高度悬崖。这**直接违反**设计 §3.3 C2「同一方向永远同一高度，与块地址、级别无关」。
  morph 无法消除它 —— morph 只改顶点坐标，不改高度函数本身。

- 根因 B（路径：`cdlodVertex.glsl` 偶顶点分支）：
  `eh = cdHeight(evenDir, bodySeed, maxBand)` 用**当前节点**的 maxBand 采偶顶点高度。
  即使 `morphK = 1.0`，偶顶点高度也收敛不到「粗邻居」在偶顶点处的真实高度 —— 根因 A 的连带。

- 根因 C（路径：`surface/cdlod/CdlodNodeSelector.kt:selectNode` 用 `centerWorldM.distanceTo(cameraBodyM)`）：
  节点选择用**块中心到相机**距离，morph 用**顶点到相机**距离（`distance(cameraBody, dir*radiusM)`），
  两口径差 ~`levelSize/2`。节点被淘汰（中心 2.5·levelSize）时，边界顶点 morphK 只有 ~0.3，
  奇顶点没收缩完就换级 ⇒ 边界裂缝。设计 §3.6 白纸黑字写的是「相机到节点**最近点**的 3D 距离」，
  实现用了中心距离 —— **实现偏离设计**。

- 根因 D（路径：`cdlodVertex.glsl` 顶点分支 → `offset` / `normalOut` → 引擎
  `mx_geometrymodifier_vertexshader.glsl`）：**位移与法线输出在天体固定系，而实例被
  `cdlodRoot.rotation = skyToStage` 旋转**。平台把 `modelPositionOffset` 加到 world 位置时
  只乘 `inverse(getWorldToRootMatrix())`（平台根），不代做 `cdlodRoot` 的姿态（KB 06 §4.0.23）。
  于是块中心按 `skyToStage` 摆对、块内位移仍在体固系，两者方向不一致：块被撕成互不相连的
  矩形片，斜视（俯仰 −25° / −10°）表现为**浮空的蓝色方形贴片**，正好朝下（−80°）时两者近乎同向，
  误差不可见 —— 这解释了「只有斜视才看得到」。
  同一处连带：`normalOut` 留在体固系，片元用 `space="world"` 读回插值法线后与 `sunDir`
  直接点积，明暗面会随 `cdlodRoot` 姿态转歪。

**为什么以前没发现**：

- `no lod gap across node boundaries` 只锁「相邻叶子 level 差 ≤1」，没锁「共享边界两侧**高度函数**一致」；
  高度连续性（C2）没有一条"同方向同高度"的跨节点数值锁，只有单点高度 parity 锁。
- 200 km 高度是 L6↔L7 悬崖最可见的机位，此前贴地/近地验证看不到这个量级的台阶，被默认机位掩盖。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `cdlodVertex.glsl` 新增 `cdMaxBand(dist)`：频带上限按**逐顶点到相机球面距离**连续决定（`nyquist = dist × 0.1`），替换 per-instance `maxBand`；相邻节点共享边顶点 `dist` 位对位一致 ⇒ maxBand 一致 ⇒ 高度一致 | `editor-asset/.../cdlodVertex.glsl` |
| 2 | 偶顶点高度改用自己的距离重算频带：`evenDist` → `cdMaxBand(evenDist)` → `eh`，保证 morphK=1 精确落到粗级网格高度 | `editor-asset/.../cdlodVertex.glsl` |
| 3 | morph 因子 `clamp` 改 `smoothstep(lodStart, lodEnd, dist)`（C1 连续、端点导数为 0） | `cdlodVertex.glsl` + `CdlodMorph.morphFactor` |
| 4 | 节点选择改「最近点距离」口径：新增 `nearestDirection`（四角 ∪ 四边大圆弧最近点）→ `nearestSurfaceDistanceM`，与 morph 顶点距离对齐；实现回到设计 §3.6 | `surface/cdlod/CdlodNodeSelector.kt` |
| 5 | `CdlodBandBudget` 由 `maxBandFor(level)` 改为 `maxBandForDistance(distM)`；per-instance `maxBand` 移除，customData[6] 保留为废弃槽位（恒 0，维持 USDA 端口顺序） | `CdlodBandBudget.kt` + `CdlodInstanceStreamer.kt` + `CdlodVertexScene.usda` |
| 6 | **第 3 次（根因 D）**：位移改 `offset = q_stage←body·(relative·displayScale − position)`（先减未缩放网格位置再整体旋转）；`normalOut` 同样转场景根，片元用 `stageToSky` 共轭转回体固系再算光照 | `cdlodVertex.glsl` + `CdlodSurfaceRig.kt`（注释口径）+ `CdlodVertexShaderParityTest.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> 对任意两个相邻节点（任意 level 组合），它们共享边界上的同一物理顶点，其
> `cdMaxBand(distance(cameraBody, dir*radiusM))` 逐位相同，因而 `cdHeight(dir)` 逐位相同；
> 且 morph 的 `dist`、节点选择的 `dist` 都用「球面位置 dir×radiusM 到相机的距离」这一个口径。
> **第 3 次补一条**：该顶点在**场景根坐标系**里的最终位置还必须与 `cdlodRoot` 姿态无关 ——
> 位移与坡面法线都乘 `skyToStage` 后输出，跨面共享边两侧差 <0.05 m。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM（`cdlod.*` 全套 55 例） | `CdlodBandBudgetTest` 8 例（距离口径范围/单调/奈奎斯特一致/leaf 边界与旧 level 口径等价/远近距离已知值/非法入参）+ `CdlodNodeSelectorTest` 7 例（含 `no lod gap`）+ `CdlodVertexShaderParityTest` 12 例（含新增 cdMaxBand 阈值/系数位对位）+ `CdlodInstanceStreamerTest` 9 例（含 maxBand 槽位恒 0）全部通过 | `模拟器已验证`（JVM 纯函数） |
| 模拟器画面（2026-12-13，T7） | 重装新 apk，`land 200000 2 42 90` + `surface attitude 0 -80`；`terrain status` 确认 CDLOD 390 实例可见。200 km 俯视截图 `bug0386-retest-200km-v2.png` 与修复前 `bug0385-retest-p80.png` 做梯度/方向 A/B：修复前强边缘(>8) 8084 px、水平+垂直方向占 66.2%（矩形 chunk 边界签名）；修复后强边缘 2683 px（降为 1/3）、水平+垂直仅占 27.2%（多为斜向自然纹理）；grad std 2.64→1.42。方块悬崖/接缝已消除 | `模拟器已验证` |
| JVM（2026-12-14，根因 D） | `斜视时共享边两侧位移和坡面法线都跟随天体旋转`：东面东缘与北面南缘取同一物理点，`FlightQuat.fromLocalEuler(0.8, −0.44, 0.2)`；断言旧路径（未旋转 delta）错开 >1,000 m、新路径差 <0.05 m。`surface.cdlod.*` 8 套件 56 例全绿；全量 6,854 例、1 跳过、0 失败 | `模拟器已验证`（纯函数） |
| 着色器进包（2026-12-14） | `tools/asset/pack-shaders.ps1 -Scene CdlodVertex` 先清对应 `.CacheData/MaterialCache` 再打包（不清会复用旧 material，改 `.glsl` 不生效）；`python tools/asset/verify_bundle.py` 通过 | `构建期核实` |
| 模拟器画面（2026-12-14，斜视） | 地球 200 km、头显方位 −70°，俯仰 −25° 北 / −25° 南 / −10° 东 / −80° 俯视四机位截图。「上部悬浮亮区」像素：北 56.4k→28.3k、南 62.9k→42.7k、东 47.8k→4.6k；但同一指标在**俯视机位也报 65.6k**（该机位不可能有天空贴片），说明指标混入地形明暗，**不能单独证明贴片消失**。本轮未做人眼判定 | **`未验证`（画面观感）** |

**未验证的部分**（不许省略）：

- 近地（贴地）机位 morph 过渡是否平滑无 pop（本轮只验了 200 km 俯视机位）；
- 真机同机位复测（真机需授权）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.cdlod.*"
```

人工 / 日志判据（无法 JVM 化时）：

- 模拟器 `land 200000 2 42 90` + `surface attitude 0 -80`，逐块看地表是否有正方形台阶/接缝；
- 近地（<1 km）看脚下细块边界是否平滑过渡（morph smoothstep 无 pop）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **「高度是方向的纯函数」必须锁到跨节点数值，不能只锁单点 parity**。C2 的敌人是任何
   「按节点属性（level / 地址）改变高度函数参数」的离散开关；频带裁剪这种性能优化一旦
   绑在 level 上，就悄悄把纯函数变成了分段函数。
2. **节点选择与 morph 必须共用同一个「距离」口径**。一个用中心、一个用顶点，差 ~levelSize/2，
   淘汰临界与 morph 区间端点错开，morph 还没来得及收缩就换级 —— 裂缝在数学上就闭合不了。
3. **OVGrid 的「距离决定 octave」是这类问题的标准解**：让频带裁剪成为**相机距离的连续函数**，
   相邻块共享边上的顶点算出的距离逐位一致，高度天然一致 —— 不需要任何接缝缝合/裙边。
4. **morph 偶顶点必须用偶顶点自己的距离重算高度**，不能带当前节点的频带参数去采偶顶点，
   否则 morphK=1 时收敛到的是「当前节点频带下的偶顶点」，不是粗邻居的真实高度。
5. **「几何量在哪个空间相加」要和「实例在哪个空间旋转」一起验**。前两次修复都在验证
   「同一坐标系内的连续性」（高度函数、格号），没有一条用例验证「位移输出空间 = 实例所在空间」。
   平台的 GeometryModifier 只做平台根变换，父实体的姿态旋转**不会**代做（KB 06 §4.0.23）——
   这类「块中心对了、块内没对」的缺陷只会在斜视机位出现，正俯视永远验不出来。
6. **测试可能把缺陷锁成期望**。旧用例断言「顶点位置 + 未旋转 delta」，等于把根因 D 写进期望值，
   所以一直绿。跨坐标系的一致性用例必须**先断言旧路径必然错开**（复现），再断言新路径一致，
   否则去掉正确修复也能通过。

**如果只能留一句**：高度函数里禁止出现按 level/地址的离散开关；节点选择与 morph 共用「最近点球面距离」口径，频带裁剪是「相机距离」的连续函数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-13 | 模拟器截图 + JVM | 地球 200 km 高度俯视，相邻节点落在不同 maxBand 档位 | —（首次） | — |
| 2 | 2026-12-14 | 模拟器 + JVM | 地球 2000 km 侧视，滚转后地块边缘成排透星 | 旧锁从正确的 i、j 起算，没验共享平面在世界变换后的格号还能否区分 | 保持 126 个实例、改变显示缩放，黑缝位置跟着变；不是海色或地平线剔除 |
| 3 | 2026-12-14 | 模拟器（地球 200 km，斜视 −25° / −10°）+ JVM | 抬头斜视时天空出现一片一片浮空蓝色方形贴片 | 前两次只验「同一坐标系内的高度 / 格号连续」；旧跨面用例用未旋转 delta 当期望，把缺陷锁成了绿 | 位移与法线留在体固系、实例被 `skyToStage` 旋转；正俯视同向故不可见，**斜视才暴露** |

### 8.1 高空共享网格复测

`land 2000000 2 42 90`、`surface attitude 0 -80`、`sun phase 45`。同一东经、
纬度和飞船姿态下，`depth100-wide` 与 `depth40-valid` 都有星空穿过球面；
减小显示深度本身不解决。`CdlodSurfaceRig.placeRoot` 将共享网格一起压缩时，
2,000 km 的 40 km 对照档把 1/8 m 格距缩到约 0.77 mm；距观察点 12.28 km
处 Float32 间隔约 0.98 mm。`cdlodVertex` 依赖 `round(position.xz * 8 + 4)`
还原 9×9 格号，丢格会令相邻块端点不再对应。直接使用同一位置的理想格号做测试会漏掉它。

修复不变式：共享平面保持原尺寸，修改器输出 `rotate(relative × scale − position)`，
只压缩最终地形、根的视点偏移和光晕。`CdlodVertexShaderParityTest` 先复现世界坐标往返
合并格点，再断言九列格号往返一致、根节点不缩放。复测需同时覆盖 200 km、2000 km 和滚转机位。

2026-12-14 `模拟器已验证`：头视 −35°/−8°、126 实例、相同 40 km 显示上限，
原图 2064×2208 的地表区域 `[880,1220) × [942,1000)` 中 `max(R,G,B) < 40`
的像素由 5319 降至 0（`.tmp-shots/depth40-valid.png` → `grid-final-2000km.png`）。
`grid-final-roll.png` 滚转 45° 未见成排黑缝，`grid-final-200km.png` 轨道线止于球缘。
这是独立机位对照，不证明从 2000 km 飞到了 200 km。真机未验证。

### 8.2 斜视浮空蓝色方形贴片（第 3 次，根因 D）

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器，地球 200 km（`land 200000 2 42 90`），头显方位 −70° |
| 现象 | 俯仰 −25°（北 / 南）、−10°（东）时，**天空区**出现一片一片蓝色矩形贴片，像是从地表上脱落悬在空中；同一机位 `surface attitude 0 -80` 俯视时看不到 |
| 排除 | 贴片随 `terrain draw off` 一起消失 ⇒ 是 CDLOD 地形，不是天球层 / 星空层；`terrain status` 显示块在画（不是地平线误剔，那是 BUG-0385） |
| 根因 | §3 根因 D：位移与法线输出在体固系，实例被 `skyToStage` 旋转；斜视时两者方向错开，块被撕散 |
| 修复 | §4 #6；`offset = q·(relative·displayScale − position)`、`normalOut = q·n`、片元用共轭转回 |
| 校验 | JVM 跨面用例（旧路径 >1,000 m、新路径 <0.05 m）；四机位截图；`pack-shaders.ps1 -Scene CdlodVertex` 清缓存重打 + `verify_bundle.py` |
| 档位 | 几何契约 `模拟器已验证`；**画面观感 `未验证`**（本轮无人眼判定，自动指标混入地形明暗） |

**复测方法**（每次改 `cdlodVertex.glsl` 或根位姿后）：

1. `land 200000 2 42 90` 设初态，等 `terrain status` 实例数稳定；
2. 依次 `surface attitude 0 -25` / `180 -25` / `90 -10` / `0 -80`，每个机位看一眼**画面上方**有没有孤立矩形；
3. 有疑问就 `terrain draw off` 再 `on`：跟着消失的是地形，不消失的是天球层；
4. 人眼判定通过前，不许把这条记成「画面已验证」。

## 9. 未决 / 边界

- 「法线 eps 随 dist 缩放」（nickyvanurk 手法，`eps = max(1.0, dist*0.004)`）评估后**不单独实施**：
  本项目坡面法线差分已用「bandLimit（距离连续频带上限）+ step（随 level 的顶点间距）」双重随距离，
  远处 bandLimit 小、差分本身不采高频，已达成「远处坡度平滑、不采高频」的目标；
  额外引入世界空间 eps 差分步长会破坏「同一频带集差分」的节点边界法线一致性（新接缝风险）。
- morph 区间仍用 `LOD_DIST_SCALE=5, MORPH_ZONE=0.15`（满足 Taos 常量约束），smoothstep 只改
  插值形态不改区间端点；若后续要按「节点完整存活区间」重排 morph 区间，需另走设计变更。
- 真机复测留待真机授权后做。
