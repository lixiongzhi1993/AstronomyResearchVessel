# 调研：地形动态加载与距离分级渲染（业界做法 vs 本项目）

> ⚠️ **2026-12-13 适用路径已废弃**。本文调研服务的 `SURF-12` 瓦片流地表世界已删除，
> 由 [`seamless-landing-v3-continuous-cdlod.md`](seamless-landing-v3-continuous-cdlod.md)
> 取代；本文的业界对标结论（CDLOD / 距离分级 / 移动端实例化）仍可参考。

- 日期：2026-11-29
- 触发：负责人「地形动态加载/距离分级渲染似乎都有问题……参考优秀的开源项目实现来对照当前项目实现」
- 适用路径：`SURF-12` 瓦片流地表世界（`TiledTerrain`，生产默认），以及 `SURF-2` 环带（回退路径）
- 现行设计：[`tiled-terrain-path.md`](tiled-terrain-path.md) · 缺陷记录：[BUG-0230](../bugs/BUG-0230-tiled-stream-drops-inflight-chunks.md)
  · 修改报告：[`2026-11-29-tiled-stream-holes-and-thrash.md`](../changes/2026-11-29-tiled-stream-holes-and-thrash.md)
- 档位说明：本文引用的**业界做法**是「文献 / 官方文档」（不是本项目实测）；
  **读数**一律来自 `TiledStreamSimulationTest` 的逐帧仿真（JVM 可复现，档位 `模拟器已验证` 的前置）。

---

## 0. 一句话结论

地形 LOD 的问题从来不是"分级不够多"，而是**四件事没对齐**：细化度量的口径、父子替换的时序、
分裂合并的稳定性、以及**换块速率与上传吞吐的匹配**。本项目四项全缺，其中第 4 项最致命——
它不是"加载慢"，而是"**算完的块被当场丢掉、永远不上传**"，于是飞行时地面 100% 是空的。

---

## 1. 四种主流架构，各自解决的是哪一个瓶颈

| 架构 | 代表 | 细化度量 | 关键手法 | 它没解决什么 |
| --- | --- | --- | --- | --- |
| **几何裁剪图** Geometry Clipmaps | Losasso & Hoppe, SIGGRAPH 2004 | **固定环带**，每环一级 | 环格数恒定 ⇒ 每帧只做 **O(1) 的环平移**（改索引、不重建几何）；高度图常驻显存，顶点在 GPU 上位移 | 环带宽度固定 ⇒ 远处要么太粗要么白烧顶点；**转向不变**（以相机为中心但各向同性），视野方向的细化靠不住 |
| **CDLOD** | Strugar 2010（`fstrugar/CDLOD`，MIT） | **距离区间**四叉树，每节点在 `[min,max]` 距离区间内存在 | 节点在区间内做**顶点 morph**（位置插值到父节点形态）⇒ 切换时没有跳变；morph 区间天然是**滞回** | 需要顶点着色器做位移；CPU 仍要选块 |
| **3D Tiles HLOD** | Cesium（`Cesium3DTileset`） | 每块自带 `geometricError` + 屏幕空间误差 `screenSpaceError` | `refine: REPLACE` + **`forbidHoles`**（子块未就绪前父块不卸载）；`maximumScreenSpaceError` / `cacheBytes` 做预算；`preloadWhenHidden` 预热 | 面向**下载型**瓦片，把带宽当主要成本；对"本地程序化生成"的 CPU 建块代价没有建模 |
| **立方球四叉树 + 滞回** | 各类行星渲染器（含本项目的对标实现 tellux） | 屏幕空间误差 | 分裂/合并**两套阈值**；2:1 邻级约束 + 裙边补缝 | 参数（阈值、叶边长、准入速率）几乎都是手感值，**必须按自己的高度场谱与吞吐实测** |

**本项目取的是第四种**（[`tiled-terrain-path.md`](tiled-terrain-path.md) §4），
并且向第三种借了 `forbidHoles`。第一、二种不取的原因：
我们的高度场是**程序化 CPU 生成**（不是常驻高度图），几何裁剪图的"顶点在 GPU 上位移"用不了
（`gpu-dual-path.mdc`：这条通道还没打通），环带对"视线方向"也不敏感。

---

## 2. 逐条对照：本项目修前 → 业界做法 → 修后

| # | 维度 | 业界做法 | 本项目修前 | 修后 | 依据 |
| --- | --- | --- | --- | --- | --- |
| 1 | 细化度量 | 顶点间距（几何误差）折算屏幕像素 | 同口径（`TiledTerrainPlanner.ratioOf`），✅ 本来就对 | 不变 | §4.3 规则 B |
| 2 | 父子替换时序 | Cesium `forbidHoles`：**子块进显存前父块不退场** | `protectedKeys` 只有"毫米级钉住"一处，**瓦片流完全没接**（`pinnedChunks` 只传了环带那条路的策略）⇒ 父块被 LRU 顶掉 ⇒ 洞 | 每帧算"最近一层已驻留祖先"进 `pinnedChunks`（`TileResidency.protectedAncestors`）；只保护**最近一层**，因为更上层已被它盖住 | §5.2；实测近景洞帧 240/240 → 0 |
| 3 | 分裂/合并稳定性 | 两套阈值（CDLOD 的 morph 区间、四叉树的分裂/合并死区） | **单阈值** `ratio > 1.0` 就拆、`≤ 1.0` 就并 ⇒ 阈值附近逐帧抖 | `mergeHoldRatio = 0.8`：刚拆开的节点在 `0.8–1.0` 死区内保持 | §4.3 规则 C；实测翻转 7.23 → 0.89 次/帧（150 m/s） |
| 4 | 换块速率 vs 吞吐 | Clipmaps 用 O(1) 环平移让"换块速率"与"移动速度"无关 | 令牌桶 8 块/秒，而 50 m/s 要 14、150 m/s 要 27 ⇒ **永久欠账** | 瓦片流准入 24 块/秒（= 1 块/帧上传预算的 80%）；环带仍 8 | §6.1；实测在画数 0.3 → 60.3 |
| 5 | 生成延迟容忍 | Cesium `progressiveResolution` / `foveatedScreenSpaceError`：先把粗的显示出来，细的后到 | `onBuildFinished` 只认**本帧计划**；移动 3 帧后算完的块 100% 出计划 ⇒ **当场丢弃 + 归还槽位** | `recentWantedChunks`（近 `2×容量` 帧内想过的块都收）+ 上传后再按"是否还需要"淘汰 | `TerrainStreamer`；这是"上传 40 块/归还 41 块"的直接原因 |
| 6 | 最小叶边长 | 由**数据带宽**定（clipmaps 的环格数、CDLOD 的 morph 间距） | 12 m 下限不存在（旧 4 m）；12 m 不是手感值，见下 | `minLeafEdgeM = 12` | 本高度场最高几何波长 1.8 m（`SurfaceTerrain`）⇒ 12 m 边 = 0.5 m 间距 = 3.6× 过采样；4 m 是 10×，几何不变、换块 ×4 |
| 7 | 高速自适应 | 见 #4（clipmaps 用结构消除它） | 无 | `e_min = max(12, 0.5 s × 地速)`：换块速率钉在 ≤20 块/秒 | §4.3 规则 D |

### 2.1 为什么第 5 条（丢弃）在旧代码里是 100%，不是概率

设背景建块延迟 = 3 帧、帧率 30 fps、地速 `v`。一个**刚提交的块**在 3 帧后算完，
此时相机的位移是 `3v/30 = v/10` 米。块要被"仍然需要"，它必须还在当下的计划里。
叶块边长约 `e`，计划整体每帧平移 `v/30` 米 ⇒ 3 帧内边界至少扫过 `v/10` 米。
当 `v/10 > e`（即 `v > 10e`）时，**任何**块都必然出计划。
50 m/s、`e ≈ 12 m` 时 `v/10 = 5 m`，还没越界——但计划不是刚性平移：
细化边界会重组，叶块在 1–3 帧内就可能被父级替换或被邻居挤掉，实测就是 **0 次成功上传**。
`v = 150 m/s` 时更是必然。所以"地形不加载"不是慢，是**从不显示**。

---

## 3. 实测基线（`TiledStreamSimulationTest`，300 帧，30 fps，建块延迟 3 帧）

同一套规划器 + 同一个 `TerrainStreamer`，只换参数。`洞` = 计划叶子此刻既不在画、
也没有在画的祖先/后代（真洞）；`近景洞` = 其中 2 km 内的（"天光从脚下漏出来"那种）。

| 速度 | 在画均（/63 叶） | 翻转/帧 | 近景洞帧（/240） | 上传总 |
| --- | --- | --- | --- | --- |
| 0 m/s 修前 → 修后 | 54.7 → **62.9** | 0.00 → 0.00 | 0 → 0 | 33 → 6 |
| 10 m/s 修前 → 修后 | 12.2 → **61.9** | 0.69 → **0.23** | 0 → 0 | 64 → 64 |
| 50 m/s 修前 → 修后 | 0.3 → **60.3** | 3.18 → **0.46** | **240 → 0** | 64 → 114 |
| 150 m/s 修前 → 修后 | 0.0 → **57.9** | 7.23 → **0.89** | **240 → 0** | 64 → 185 |

三项消融（10 / 50 m/s）：

| 变体 | 有洞帧（/240） | 结论 |
| --- | --- | --- |
| 滞回 0.8 + 父级兜底 | 43 / 65 | 基准 |
| 滞回 0.8，**无**父级兜底 | 84 / 143 | 父级兜底把有洞帧**减半** |
| **无**滞回（=1.0）+ 兜底 | 43 / 65 | 与本配置下"有滞回"同读数 |

> 最后一行要说清：**在 63 叶的满预算计划下，滞回在生产形态里几乎不触发**
> （叶子恒为 63、比值远大于 1），所以它的收益体现在 `翻转/帧` 与"阈值附近的抖动"上，
> 而不是有洞帧。不要在文档里写成"滞回消除了洞"。

---

## 4. 本轮落地（只动常量与状态机，不动几何形状）

| 文件 | 改了什么 |
| --- | --- |
| `TerrainStreamer.kt` | `recentWantedChunks`（近 `2×capacity` 帧内想过的块在算完后仍可上传）；环带准入留在 8，瓦片流由调用方传 24 |
| `TiledTerrainPlanner.kt` | `minLeafEdgeM` 4 → 12；`mergeHoldRatio = 0.8` + `shouldKeepExpanded`；`leafCrossSeconds = 0.5` ⇒ 叶边长随速度上调；`plan()` 收 `speedMps` / `previousLeaves` |
| `TileResidency.kt` | `protectedAncestors` 只保护**最近一层**已驻留祖先（旧行为保护整条祖先链，一层圈下来能吃掉半个槽位池） |
| `TileBudget.kt` | `DEFAULT_NEW_TILES_PER_SECOND` 12 → 24 |
| `TerrainSurfaceRig.kt` | 由 `anchorDirection` 的角位移算出**地速**（快攻慢放平滑）传给规划器；把 `protectedAncestors` 接进 `pinnedChunks`；记录上一帧叶子用于滞回判定 |

---

## 5. 还没做（按收益排序，写清为什么现在可以等）

| # | 项 | 收益 | 为什么现在不做 |
| --- | --- | --- | --- |
| 1 | **顶点 morph**（CDLOD / UE Landscape 的 morph） | 分裂瞬间不再"跳一下"，`翻转` 可以更激进而不影响观感 | 需要顶点色/着色器通道承载 morph 目标位置；当前 `UnlitMaterial` + 顶点色路径没有这条通道，属 `gpu-dual-path.mdc` 的真机版范围 |
| 2 | **同一份高度图常驻显存 + GPU 位移** | 消掉 CPU 建块（30 ms/块），换块可以做到每帧几十块 | 同 #1，且本路径的第二阶段是云（`SURF-13`），先把地表走稳 |
| 3 | **CPU 建块移到工作线程/多线程** | 现在每帧建 2 块 × 30 ms 已在预算内，瓶颈是上传不是构建 | 实测欠账来自准入与丢弃，不来自构建吞吐；先不引入线程复杂度 |
| 4 | **叶块几何独立于贴图（每块一份材质共享实例）** | 降槽位内存 | 已按 §10 R3 规划，未到瓶颈 |
| 5 | **邻级 2:1 硬约束** | 目前靠裙边补缝（实测最深 30.9 m vs 裙边 244 m） | 余量 2.4×，先不锁死 |

---

## 6. 引用（业界做法的来源，档位：文献 / 官方文档，非本项目实测）

| 来源 | 用于本文哪一条 |
| --- | --- |
| Losasso, Hoppe. *Geometry Clipmaps: Terrain Rendering Using Nested Regular Grids*, SIGGRAPH 2004 — <https://hhoppe.com/proj/geomclipmap/> | §1 固定环带 / O(1) 环平移 / GPU 位移 |
| Strugar. *Continuous Distance-Dependent Level of Detail for Rendering Heightmaps*, JCGT 2010；实现 <https://github.com/fstrugar/CDLOD>（MIT） | §1 CDLOD 距离区间 + morph；§5 顶点 morph |
| Cesium `Cesium3DTileset`（`forbidHoles` / `maximumScreenSpaceError` / `cacheBytes` / `progressiveResolution`）— <https://cesium.com/learn/cesiumjs/ref-doc/Cesium3DTileset.html> | §2 #2 父子时序、#5 延迟容忍 |
| 3D Tiles 规范 `refine: REPLACE` / `geometricError` — <https://github.com/CesiumGS/3d-tiles> | §1 HLOD、§2 #1 细化度量 |
| Unreal Engine Landscape 的 LOD (`LOD0ScreenSize` / `LOD0DistributionSetting` + 逐组件 morph) | §1 滞回与 morph 的工程形态（未引用其源码） |
| 项目内对标：[`tellux-reference-analysis.md`](tellux-reference-analysis.md) | 四叉树 + 屏幕误差 + 缓存 + 父级兜底的整体调度形态 |

> 引用纪律（`algorithm-provenance.mdc`）：以上只取**公开文献与官方文档的算法描述**，
> 未反编译、未读取任何商业软件实现；参数（12 m、0.8、24 块/秒、0.5 s）
> 全部由**本项目自己的高度场谱与吞吐实测**标定，不是抄来的数值。
