# 交接：地形接缝缝合（P0/P1）+ 夜面地面可读性

- 日期：2026-12-11（下午）
- 本轮班次：模拟器开发（EMULATOR）；**未上真机**
- 接续上一份：`docs/handover/handoff-2026-12-11-real-device-perf.md`（真机性能与近天体帧预算，本轮未动）

## 1. 变更内容

### 1.1 地形跨级接缝（BUG-0361）

| 内容 | 路径 |
| --- | --- |
| 跨级边界缝合（粗侧 24 段弦 → 细侧顶点吸附） | `app/src/main/java/com/spacetraveler/surface/TerrainSeamStitch.kt`（新） |
| 建块侧接线：`edgeChords` / 缝合边裙边 1 m / 边界带取证 | `surface/TerrainChunkMesh.kt` |
| 叶子集变化时重算缝合表、`seamReadout()`、`rebuildAllChunks()` | `surface/adapter/TerrainSurfaceRig.kt` |
| 调试开关 `terrainEdgeBand` / `terrainSeamStitch` | `debug/DebugSwitches.kt` |
| 指令 `terrain edges on\|off` / `terrain seam on\|off` | `debug/command/DebugCommand.kt`、`DebugCommandParser.kt` |
| 指令分支（舱内 + 贴地两处）与 `applyTerrain*` | `tablet/PortholeEditorHost.kt`、`content/SurfaceStage.kt`、`content/SurfaceWorldRig.kt` |
| `T3-FRAME` 增 `缝合=N块/M边` | `content/SurfaceWorldRig.kt`（`logFrameReadoutOnce`） |
| 判据与设计 | `docs/design/continuous-terrain-research.md`、`docs/design/tiled-terrain-path.md` §4.4 / §11 / §12、`docs/design/landing-and-terrain.md` §5.4 |
| 修改报告 / 缺陷记录 | `docs/changes/2026-12-11-terrain-seam-stitching.md`、`docs/bugs/BUG-0361-terrain-block-seams-long-straight-steps.md` |

**判据变更（旧判据已废弃）**：原来写的是「细块边界到粗块折线的最大缝 ≤ 粗块裙边深度」——
这条把"加深裙边"当成合法修法，代价是块边界上一道 `0.05 × 块边长` 的竖直幕墙（L11 ≈ 244 m、L10 ≈ 489 m）。
现判据是 **C1 相邻块边界水密（逐点 ≤ 1 cm）+ C2 已缝合边裙边 ≤ 1 m**；未缝合边（跨立方球面 / 无更粗邻居）仍用 5% 裙边。

### 1.2 夜面地面可读性

| 内容 | 路径 |
| --- | --- |
| 载具照明灯纯函数模型（衰减 / 朝向 / 增益夹取） | `surface/ShipLamp.kt`（新） |
| 片元路径端口 37（灯心）/ 38（增益）与 `setShipLamp` | `surface/gpu/TerrainChunkShaderParams.kt`、`surface/adapter/TerrainMeshPool.kt` |
| 每帧写灯心（按位移节流）、`applyShipLamp()` | `surface/adapter/TerrainSurfaceRig.kt` |
| GLSL `tcShipLampAt` + 夜面常量 0.10 | `editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl`、`.../Scenes/TerrainChunkScene.usda` |
| 环境光地板 0.06 → 0.10 | `surface/SurfaceColorizer.kt` |
| 指令 `surface lamp <0-1.5>\|status` | `debug/command/*`、`tablet/PortholeEditorHost.kt`、`content/SurfaceStage.kt` |
| 设计与报告 | `docs/design/landing-and-terrain.md` §5.5 / §5.6、`docs/changes/2026-12-11-night-ground-readability-ship-lamp.md` |

**注意分工**：整片夜面黑 → 环境光地板；落点起伏 → 载具灯；身边一圈亮 → `AvatarLamp`（已有）。
三者不要互相顶替。

### 1.3 测试与索引

- `app/src/test/java/com/spacetraveler/surface/TerrainSeamStitchTest.kt`（新，4 例）、`ShipLampTest.kt`（新，12 例）。
- `surface/gpu/TerrainChunkShaderParamsTest.kt`：补齐载具灯端口 37/38 的期望（此前 3 项一直红）。
- `docs/index/*` 与 `docs/requirements/*` 已同步，`build_index.py --check` 退出码 0。

## 2. 开发总结（已验证 / 未验证分开写）

### 已验证

| 结论 | 手段 | 档位 |
| --- | --- | --- |
| 缝合后相邻块逐点落差 `0.000000 m`（2047 个边界顶点）；未缝合同夹具 `30.92 m` | `TerrainSeamStitchTest` | JVM |
| 已缝合边裙边 = 1.0 m；未缝合边仍 5% | 同上 | JVM |
| 载具灯曲线：衰减长度处 0.5、背坡保底 0.25、增益夹到 0–1.5、非有限值按 0、关灯恒 0 | `ShipLampTest` | JVM |
| GLSL `TC_SHIP_LAMP_*` / `TC_AMBIENT_NIGHT_WITH_ATMOSPHERE` 与 Kotlin 侧逐值相同；端口名与 `.usda` 声明一致；灯加在照度上且与自阴影无关 | 同上（读源文件的结构锁） | JVM |
| 全量单测 6882 项 0 失败 | `.\gradlew.bat :app:testDebugUnitTest` | JVM |
| 贴地期间 `T3-FRAME` 读到 `缝合=56块/88边`（缝合确实在跑，不是编译进去没生效） | 模拟器日志 | 模拟器已验证 |
| `terrain seam off` 同机位有 902 px 变化、集中在一条块边界上 | 模拟器连拍求差 | 模拟器已验证 |
| `terrain edges on` 的**可见性**只是"按两个实测坑修正过"（贴地 0.4 m 避开背面剔除 + 侧向法线避开顶点色被色板覆盖），修正后**没有再截一张确认** | 源码 + 两个实测坑 | 未验证 |
| 载具灯初版读数：`ship-lamp-on` 帧在近地分区比两张关灯帧亮（128.5 vs 67.6 / 55.1），但**三帧机位不同**，只能算"没炸、朝对方向"，不能隔离灯效 | 模拟器三帧分区亮度 | 未验证（灯效待同机位 A/B） |

### 未验证

- **整幅缝合前后同机位 A/B**（C3 / C4）：三次截图机位不同，且截图管道中途冻结（需重建 Stage）——
  目前只有"单条边界 902 px 变化"这一个局部证据。要补：固定机位 → `terrain seam off` 截图 →
  `terrain seam on` 截图 → 逐块求差，判"块边界台阶是否消失"。
- **真机**：本轮未上真机。真机上要看的不是缝合数值（JVM 已锁），而是"同样的位置台阶还在不在"
  与"灯在真机亮度下是否过曝"。
- **载具灯同机位 A/B**：`surface lamp 0` vs `0.45` 两张必须是同一机位，本轮三帧机位不同，不能当 A/B。
- **顶点色路径（A 路）的灯**：A 路没有灯端口，`applyShipLamp()` 返回 0。哪个天体走 A 路要看
  `TerrainSurfaceRig.bakesLightIntoVertexColor`，降级时灯不亮是预期行为。

## 3. 未完成工作

1. **提交本轮改动**（本轮没有执行 `git commit`）。工作树里同时混着三个主题：
   地形缝合 + 载具灯、商城（app / 消耗品 / 召唤物落平板旁）、宠物道具抓放。建议分三次提交，不要一把梭。
2. **整幅缝合 A/B（模拟器）**：固定机位、同一片日面地形、`land 5` 停靠，`seam off` / `on` 各一张。
3. **真机验收**（需开发人员每轮明确授权）：
   - 接缝：同机位看块边界台阶是否消失（tile 边缘不应再有"半块亮半块暗"的长直边）。
   - 载具灯：夜面落点 `surface lamp 0|0.45` 同机位 A/B，判过曝。
4. **P2 强制 2:1 平衡**（`失衡 29 对 → 0`）：未拍板。依调研 §7，先做 P2 会让覆盖先下降而台阶仍在，
   所以排在 P1 之后；启动前先读 `continuous-terrain-research.md` §7 的代价表。
5. **P3 边界法线一致化 / P4 顶点阶段位移**：均未开始，P3 只在浮点误差仍可见时才值得做。

## 4. 注意事项

### 本轮踩过的坑（都会再犯）

1. **抬高取证带会被背面剔除**：地面眼高只有 1.3–1.6 m，把边界带抬到 +6 m 后从下方看是背面，
   水平面全部被剔掉 ⇒ 一个洋红像素都没有。取证带必须**贴地**（现在 0.4 m）。
2. **顶点色在片元路径里不存在**：火星这类天体 `usesVertexAlbedo = 0`，片元着色器用程序化色板
   覆盖顶点色 RGB。任何"用颜色取证"的手段在片元路径上都会静默失效 —— 改用**法线 × 光照**（NdotL）造对比。
3. **`terrain status` 贴地期间被白名单拒掉**：贴地 Stage 只认自己的指令子集。要读数就把它挂进
   `T3-FRAME` 周期日志（现在 `缝合=N块/M边` 就在那里），不要以为"指令存在就一定读得到"。
4. **加 GPU 端口必须三处同改**：`terrainChunk.glsl` 形参、`TerrainChunkScene.usda` 的 `Default_N`、
   Kotlin `TerrainChunkShaderParams` / `TerrainMeshPool`，再加测试里的期望表。漏一处就是 3 个红测试。
5. **裙边不是"越深越安全"**：加深裙边只是在边界上立一道更长的墙，侧视时更显眼。
   接缝应靠"两侧顶点落在同一条折线上"解决，裙边只兜浮点误差。

### 不要做

- ❌ 用"加深裙边"当接缝的修法（旧判据的教训，见 BUG-0361）。
- ❌ 把 `terrain seam off` 的截图当作"产品画面"——它是取证开关，不是产品档。
- ❌ 在顶点色路径（A 路）上期待载具灯生效；那不是 bug，是这条路没有灯端口。
- ❌ 用不同机位的截图做亮度 A/B。
- ❌ 把 `T3-FRAME` 的 `缝合=56块/88边` 当成"画面无台阶"的证明 —— 它只证明缝合表在跑。

### 环境状态

- 模拟器仍在运行；玩家已 `board` 回舱、`hud show` 恢复四屏。
- `terrain edge band` / `terrain seam stitch` 两个调试开关默认值：`edgeBand = false`、`seamStitch = true`。
- 真机链路未开（本轮未授权）。
