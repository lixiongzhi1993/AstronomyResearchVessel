# 修改报告：起飞侧退层交接（滞回 + 新层先就位），乙判定为平台边界

- 日期：2026-11-30
- 触发：上一轮交接「起飞侧不硬切」「乙（T2 窗面 ↔ T3 几何交叉淡入）」「接管后 LOD 弹入淡化」三条未完成
- 影响面：设计（换层时序）· 代码（`surface` 分带判据 / `porthole` 窗面覆盖读数 / `tablet` 组合根）· 缺陷记录 BUG-0160

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | T3 进出带用**同一个**高度判据（`canUseTerrainBand`），上升穿过 545 m 当帧就收层 | 进门仍是 `canUseTerrainBand`；**留带**用 `canKeepTerrainBand`（视距 ×1.03 ⇒ 地球 545 → **578 m**），把这条边沿变成单向 | 复现 #7：退层当帧收 47–63 块，而 T2 窗面此时还没盖满 |
| 2 | 设计 | 退层 = 立刻 `setPublishingVisible(false)` + 收天空穹顶 + 解除所有权 | 退层先进入**交接**：地形继续上屏当背板，直到 `PortholeSpace.surfaceViewCoverage() ≥ 0.98` 或等满 3 s；交接期间不解除所有权、不收天空 | 与 BUG-0157「新层先就位再退旧层」同一条 |
| 3 | 代码 | `PortholeSpace` 没有"窗面这一帧盖了多少"的读数 | 新增 `surfaceViewCoverage()`：CPU 读斜坡 alpha，GPU 在画时 snapTo(1)，未激活读 0 | 交接需要可断言的判据，不能靠"应该淡完了" |
| 4 | 设计 | 乙（T2 ↔ T3 交叉淡入）当作"待做的 2–4 天工程" | **判定为平台边界**：GPU 窗面必须 OPAQUE、地形材质加 opacity 端口会让整份材质静默消失、窗面着色器无 alpha 输出 | 见 §2.2 的三条证据 |
| 5 | 设计 | 接管后 54 块"陆续上屏"，需要做弹入淡化 | **不需要**：预装配带（甲）在门开那一帧一次性翻牌（实测 62 块），下一帧 `在画=63` | 复现 #7 的下降侧读数 |

## 2. 每条变更的展开

### 2.1 起飞侧退层：滞回 + 交接门

- **原来的设计**：`advanceTerrainBand` 用 `SurfaceDrawDistance.canUseTerrainBand(radius, h)` 一个判据同时管进门与留带。上升穿过 545 m（地球）时，`gateOpen` 当帧为假 ⇒ 走"预装配只装不画"分支，`rig.setPublishingVisible(false)` 立刻把 42–63 块收掉；同一帧 T2 窗面才刚被 `showSurfaceView` 挂上（CPU 路径 alpha 从 0 起斜坡 0.45 s，GPU 路径直接满强度但材质 OPAQUE）。结果：两层在交接瞬间**都没有满覆盖**，观感是"窗外闪一下 / 地面忽然变糊"。
- **新的设计**：
  1. **单向滞回**：`TERRAIN_BAND_EXIT_MULTIPLE = 1.03`，`canKeepTerrainBand(radius, h)` = 在 `接管上沿 × 1.03` 以内仍算"留在带内"。地球 545 → **578 m**。
     注意 1.03 作用在**视距**上：`h ≈ D²/(2R)` ⇒ 视距 +3% 在高度上是 **+6.1%**。写成"566 m"是错的（那是把 3% 直加到高度上的算法），实测日志 `T3-EXIT 开始交接 578.4m` 与 578.2 m 一致。
  2. **退层交接**：`preloadOnly && terrainPublishedLastFrame` 时进入交接，记 `terrainExitHandoverSinceNanos`，逐帧读 `surfaceViewCoverage()`；只要覆盖 < 0.98 且未满 `TERRAIN_EXIT_HANDOVER_TIMEOUT_SECONDS = 3.0`，就继续 `setPublishingVisible(true)`（地形当背板）。
  3. **交接期间三不拆**：`setTerrainOwnedBody(null)` / `hideSkyDome()` 五连 / `setGroundSkyOrientation(null)` 全部被 `terrainExitHandoverActive` 挡住；否则淡入中的 T2 背后只剩星空，会混合成"蓝 + 黑"。
  4. 回到接管带（下降、门重新打开）时立即取消交接 —— 旧层就是新层。
- **为什么改**：起飞是本轮唯一还没被看过的边沿。判据从"停靠途中切换次数"扩展到"两个方向都必须是新层先就位"。
- **影响**：`SurfaceDrawDistance.kt`（新常量 + 新判据）、`PortholeEditorHost.kt`（交接状态机 + 三处例外）、`PortholeSpace.kt`（覆盖读数）。行为上：起飞从 545 m 起地形仍在上屏，到 ~578 m 才开始收，收的时机由窗面覆盖决定。
- **实测**：

```text
T3-EXIT: 开始交接 天体=地球 离地=578.4m（先把 T2 窗面盖上来，再收地形）
T3-EXIT: 交接完成 天体=地球 窗面覆盖=1.00 等待=0.09s 离地=580.9m
T3-RIG: 上屏收起（预装配转隐藏）收起 42 块
```

  三次独立爬升顺序一致（等待 0.05 / 0.09 / 0.11 s；另有一次 3.77 s 是窗口从更大眼距起淡入）。
- **没覆盖的**：交接窗口只有 0.05–0.11 s，模拟器 `screencap` 单帧 ~2.5 s 且会冻结，**帧级"没有断崖"没有直接取证**；改用"覆盖 ≥0.98 才收旧层"这条日志不变式断言。

### 2.2 乙（交叉淡入）：为什么停在这里

三条独立的封堵，任一条成立都足以否决"淡入"：

| 层 | 结论 | 证据 |
| --- | --- | --- |
| T2 GPU 窗面 | 材质**必须** OPAQUE | `PlanetSurfaceShaderSurface.kt:311`：盘外天空由着色器画，`TRANSPARENT` 拿不到逐像素 alpha（KB 06 §4.0.4.2） |
| T3 地形块 | 不能加 opacity 端口 | `TerrainChunkScene.usda` 2026-11-18：给 `UnlitSurface.inputs:opacity` 接第二个 CustomFunction ⇒ **整份材质从 bundle 静默消失**，pack 仍退出码 0 |
| 窗面着色器 | 没有 alpha 输出 | `planetSurfaceLite.glsl` 的 CustomFunction 只 `out vec3 colorOut` |

所以两条边沿的正确形态只能是「新层画满 → 旧层退」。CPU 光栅四边形那条路（`slot.setOpacity` 0.45 s 斜坡）**仍然**是淡入，只是近地（足迹 < 1 m）才会用到。

**没覆盖的**：如果将来要给 `planetSurfaceLite` / `terrainChunk` 加 alpha 端口，需要走 Spatial Editor + `spatialbundle` 的构建回合，并且要重新验证"整份材质还在 AssetInfo.json 里"；本轮不做。

### 2.3 「接管后 LOD 弹入淡化」为什么取消

预装配带（甲，上一轮）把 63 块的建块 + 上传都放在门外完成，门开那一帧 `TerrainRig` 一次翻牌：

```text
T3-RIG: 上屏翻牌（预装配转可见）显示 62 块
SURFACE-VIEW: T3 地形接管 天体=地球      ← 同一毫秒
T3-DIAG … 在画=63 占用=63               ← 下一帧就满
```

⇒ 没有"54 块陆续上屏"这个过程了，也就没有需要淡化的逐块弹入。剩下的只有"整层换面"（F-c）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/bugs/BUG-0160-autoland-two-jumps-ocean-to-land.md`](../bugs/BUG-0160-autoland-two-jumps-ocean-to-land.md) | 头部（最后更新 / 状态 / 复现次数 2 → 7）；§5.1 新增起飞侧读数与 F-c 三条封堵证据；§8 复现 #7；§9 把 F-c 从"待做"改成"平台边界" |
| [`docs/bugs/README.md`](../bugs/README.md) | BUG-0160 行的次数 / 状态 / 最近验证 |
| [`docs/design/landing-world-transition-research.md`](../design/landing-world-transition-research.md) | §5 乙的状态改成"平台边界（2026-11-30 查证）"；§7 未决第 1 条（GPU 能不能做 alpha）已答 |
| [`docs/knowledge-base/pico-emulator/05-observed-limits.md`](../../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 `C92`：两层都做不了 alpha（平台事实 + 证据） |
| [`docs/knowledge-base/CHANGELOG.md`](../../knowledge-base/CHANGELOG.md) | 追加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器起飞连续爬升（100 → 700 m）三次 | `T3-EXIT` 开始/完成成对出现，旧层在覆盖 = 1.00 后才收 | `模拟器已验证` |
| 模拟器下降回穿（640 → 500 m） | `上屏翻牌 显示 62 块` 与 `接管` 同毫秒，下一帧 `在画=63`，无空帧 | `模拟器已验证` |
| 560 m 同机位 A/B（地形 vs T2 窗面） | 窗区平均差 14.4 / p95 85 / 无全黑帧；差值集中在地平线—天空那条带 | `模拟器已验证` |
| `SurfaceDrawDistanceTest` / `ChunkBuildBudgetTest` / `SystemBodyTableTest` | 全量 `:app:testDebugUnitTest` 通过 | `模拟器已验证`（JVM） |
| 545–578 m 帧级断崖 | 截图帧率不够，未取证 | `未验证` |

## 5. 未决问题

1. **真机接管高度与交接耗时**：模拟器 578 m / 0.09 s 不能当真机预算；真机的 GPU 窗面首帧时间未知。
2. **交接超时 3 s 的策略**：现在超时就收旧层（宁可硬切也不留两块）。真机若出现 3 s 以上首帧，需要重新定阈值 —— 优先验一次真机 `SURFACE-VIEW` 首帧光栅耗时。
3. **地平线位置不一致**：A/B 的差值集中在地平线带 —— T3 的地形只画到 31–36 km（`T3-TILED 地平=35696m`），T2 的着色器画到几何地平。这不是过渡问题，是"地面画多远"的预算问题，留给 LOD / 预算那条线。
