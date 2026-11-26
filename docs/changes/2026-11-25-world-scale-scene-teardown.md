# 修改报告：世界尺度场景销毁（离开视界即拆，只留身份与 seed）

- 日期：2026-11-25
- 触发：项目负责人（2026-11-25 两段原话，见 §1）
- 影响面：设计（世界尺度生命周期）· 代码（`surface` / `porthole` / `universe` / `tablet` 组合根）
- 当前状态：**已实现三轮** —— ① 天体表面世界（2026-11-25 上午，模拟器验证）；② 行星系层与团成员层（2026-11-25 晚，模拟器验证）；③ 星系逼近 / 目的地占位模型改为销毁（同晚，模拟器验证）。星系层其余常驻实体清单仍见 §5。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计原则 | 离开某层只做 `ModelComponent.isVisible = false` / 把实体停到地下 / 挪出视野 | **按世界视界销毁该尺度的场景实体与 GPU 资源**（`removeEntity` / `removeChild` / `close()`），不再依赖显隐 | 负责人 2026-11-25：「采用地面世界场景销毁的方式处理，而不是 isVisible 简单地切换状态」 |
| 2 | 尺度定义 | 「世界」只有房间世界树与宇宙世界树两棵 | **四级世界尺度**（天体表面世界 ⊂ 行星系 ⊂ 星系 ⊂ 星系团），**离开某级 = 销毁该级及其全部下级**；**进入下级也算离开上级** | 负责人 2026-11-25 第二段：「进入其下一级天文结构，比如从星系团外部进入星系团内某个星系时，星系团的场景建模删除」 |
| 3 | 身份与种子 | 身份有时从场景对象读回（`rig.bodyLabel` 等），缓存与实体混在一起 | 身份 = **稳定 id 串**，场景内容一律由 id 派生；场景可无状态重建，销毁不丢任何信息 | 负责人 2026-11-25：「虽然场景销毁，但是生成此场景的唯一 seed 数据需要保存」；[ADR-0018](../architecture/ADR-0018-seeded-celestial-sources.md) 已定「种子由路径派生，不落存档」 |
| 4 | 行星系层 | `clearSkyBodies()` 摘实体但保留代理网格缓存；轨道环只置不可见 | 出界销毁代理 / 环 / 轨道环网格 / 恒星眩光 | 同上 |
| 5 | 星系团层（新增向内触发） | 进星系时 `clearVoidGalaxies()` 只置不可见 | **进星系即销毁**团成员星系网格 | 负责人第二条补充原话 |

## 2. 每条变更的展开

### 2.1 四级世界尺度与出界判定

| 尺度 | 内容（场景） | 出界判定（现有钩子） |
| --- | --- | --- |
| **天体表面世界** | T3 地形块 / T2 曲壳带窗面 / 天穹 / 云穹 / 云团 / 太阳盘 | `dropSurfaceOwnership(reason)`（`PortholeEditorHost.kt:14537`）：半角跌破退出阈值 · 进跃迁档 · `SYSTEM-DETACH` |
| **行星系** | 行星球面代理 / 星环 / 圆面贴片 / 轨道环 / 中心天体与眩光 | `SYSTEM-DETACH`（`PortholeEditorHost.kt:13529`，判据 = 日距 > 最外轨道 × 4） |
| **星系** | 星系内天图（程序化底图）/ 团成员星系以外的星系层内容 | 天空剖面切到 `VOID`（`applySkyProfileNow`，`PortholeEditorHost.kt:15377` 起） |
| **星系团** | 团成员星系网格（`voidGalaxyMesh`，最多约 1 000 片） | **向内**：进团内某个星系（同处 `clearVoidGalaxies()`）；**向外**：飞出团 |

两条判定原则（本次新增，写进契约）：

1. **离开 = 销毁该级 + 全部下级**。离开星系团时，"团成员星系网格"与"当前所在星系的内景"一起没了，不需要再逐级判断。
2. **进入下级也是离开上级**。进团内某星系 → 先销毁团成员星系网格，再建星系内景；落地 → 先销毁该行星系的代理，再建地形（或至少同帧决定谁留下）。

> 为什么要写"进入下级也算离开"：上一版审计里唯一真正的**半清**就是这一条 ——
> `clearVoidGalaxies()` 只把实体置不可见，而"记账已空"⇒ 下一次 `showVoidGalaxies` 走"已有网格"分支
> 直接 `replaceWithMeshModel`，实体仍在旧世界树里（与 [BUG-0103](../../bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md)
> 的"记账清了、东西还在"同一形态）。

### 2.2 现状审计（2026-11-25 代码事实）

| 尺度 | 现在的"隐藏"做了什么 | 留下了什么未销毁 |
| --- | --- | --- |
| 天体表面 T3 | `TerrainMeshPool.hideAll()`：36 个槽位 `isVisible=false` + 清 key | **36 个实体仍挂在 `terrainRoot` 下**；网格 / 片元材质 / 地平线贴图全在（`TerrainMeshPool.kt:669`） |
| 天体表面 T2 | `PlanetSurfaceShaderSurface` 停到 `PARKED_HEIGHT_M = -50f` | 实体 + 着色器材质 + 贴图常驻（`PlanetSurfaceShaderSurface.kt:200`） |
| 天体表面天空 | `hideSkyDome` / `hideCloudDome` / `hideCloudPuffs` / 太阳盘 → `setVisible(false)` | 四份实体 + 网格常驻（`PortholeSpace.kt:5357 / 5492 / 5571 / 5692`） |
| 行星系 | `clearSkyBodies()` 摘实体 + 关圆面贴片；`clearOrbitRings()` 置不可见；`setCenterBodyVisible(false)` | 代理网格缓存 `planetProxyMeshes` / 星环网格 `planetRingMeshes` / 轨道环网格 `orbitGroupMeshes` 全留着；轨道环实体仍在场景里（`PortholeSpace.kt:4483 / 7124 / 6896`） |
| 星系 | `closeProceduralSkyTexture()` 真销毁 | 星系内景的其余层（见 §5 未决） |
| 星系团 | `clearVoidGalaxies()` 只 `setEntityVisible(false)` | `voidGalaxyMesh` 整份网格 + 团成员实体（`PortholeSpace.kt:3169`） |

**结论**：八层里只有"行星系代理实体"和"程序化天图"是真销毁，其余六层都是显隐 / 停地下 / 挪位置。
用户报的"舷窗下半截还留着上一个天体的地面"就是第一行这一条的直接后果（[BUG-0127](../../bugs/BUG-0127-t3-terrain-follows-into-warp.md)）。

> **2026-11-25 晚已改**：本表是改动**前**的审计快照，保留用于对照。改完之后的落点与实测见 §2.7。

### 2.3 销毁契约

```
interface WorldSceneOwner {
    /** 该尺度持有的全部实体与 GPU 资源；幂等，可在任意帧调用 */
    fun disposeScene(reason: String)
}
```

四条硬规矩：

1. **单一持有者**：建与毁在同一个类里（`TerrainSurfaceRig` 建地形就由它毁；`PortholeSpace` 建团成员层就由它毁）。
   组合根只调 `disposeScene`，不许自己去 `removeEntity` 别人的实体。
2. **销毁顺序由内到外**：表面 → 行星系 → 星系 → 星系团。理由：下级的根节点可能挂在上级的容器上，
   先拆下级可以保证"摘下时父节点还在"（`BUG-0091` 的顺序教训）。
3. **销毁后同帧不得再引用**：所有缓存字段一并置 `null` / `empty`，并在下一次使用时按 id 重建。
   不允许出现"字段还在、资源已关"的中间态（`BUG-0084` 第 2 次复现就是拿到了已关闭的贴图）。
4. **销毁必须有一行日志**：`世界拆场 尺度=… 原因=… 实体=N 网格=N 材质=N 身份=…`。
   没有这行，下次再出现"半清"就只能靠猜。

### 2.4 身份与 seed 保留（本变更的核心不变量）

| 尺度 | 必须保留的身份 | 现在就存在哪 | 场景由谁派生 |
| --- | --- | --- | --- |
| 星系团 | `WarpTarget.id` | `FlightSession.location` | `ProceduralUniverse.galaxiesOf` → `fnv1a64("<团 id>/g<i>")` |
| 星系 | `galaxy.id` | 同上 | `DeepSkyGalaxyRecipe.seedOf`（`SKY_WORLD_SEED` + 身份）· `ProceduralUniverse.systemsOf` · `GalaxyModelBake.bake(id)` |
| 行星系 | `system.id` | 同上 | `PlanetarySystemGenerator.generate(systemId)`（`seed` 默认 `0L`） |
| 天体表面 | `bodyPath`（如 `Sol/planet/2`） | 锁定目标 / 落点 | `celestialBodySeedOf(bodyPath)` → `TerrainChunkKey(bodySeed, face, level, x, y)` |

**不变量**（写进代码注释与单测名）：

> 对任意一层，`身份` 是纯字符串；销毁场景不改变身份；用同一身份重建两次，产出的场景**逐值一致**。

因此本变更**不需要新增任何存档字段**：ADR-0018 已经定下"种子由路径派生、不落存档"，
本变更只是把这条从"天体"扩到"四级世界"。

三条禁令：

- ❌ 从场景对象读回身份（`rig.bodyLabel` 只能当**断言**用，不能当唯一来源）。
- ❌ 把新的程序化输入藏进实体（必须由 id 派生，或加进身份值对象）。
- ❌ 用"缓存命中"掩盖身份丢失（缓存是性能，不是身份）。

### 2.5 关于「星系模型从后方出现、再往前方远去」的机制假设

负责人 2026-11-25 怀疑与"把模型挪到 1 000 m 之外代替显隐"有关。核对代码后，机制**不完全一样**，
但同属"只隐藏不销毁"这一族：

| 事实 | 代码位置 |
| --- | --- |
| 逼近模型窗口关掉时走 `rig.setVisible(false)`，实体与烘焙结果都留着 | `WarpApproachRig.clearVisible()`（`WarpApproachRig.kt:242`） |
| 疾驰档"船尾星系后掠"复用同一套模型，**方向取船尾**、时钟 ×5 | `startShearDeparture`（`PortholeEditorHost.kt:15995`） |
| 后掠结束才 `stop()`（那时才真 `close()`） | `GalaxyDepartureRig.stop()`（`GalaxyDepartureRig.kt:240`） |

所以"贴脸 + 白闪之后又从后方冒出一颗同样的星系"至少有两种可能，**都需要日志才能判**：

- **A（设计如此）**：进疾驰档那一帧触发了船尾后掠，同一颗星系按"刚甩在身后"重画一次。
- **B（缺陷）**：`clearVisible()` 的 `isVisible=false` 在**当帧没有生效**（见 §2.6），
  残留实体在换天 / 换世界树之后被重新解释到新的相对方位。

判据（复测用）：抓 `WARP-APPROACH: 已清途中星系占位` / `GALAXY-DEPARTURE: …` / `WARP-SHEAR: 船尾星系后掠开始`
三行的时间戳，与画面出现的时刻对齐。已在 [BUG-0103](../../bugs/BUG-0103-galaxy-impostor-lingering-after-arrival.md) §8 记第 2 行（待确认）。

**2026-11-25 晚的结构性处置**：A / B 两种可能不再需要逐帧分辨 ——

- 逼近窗口一关就 `WarpApproachRig.clearVisible()` **销毁**模型（§2.7），B 的载体不存在了；
- 目的地占位清场也改成销毁（网格 + 材质），它在换天那一帧同样不可能"留在世界树里被重新解释"；
- A（船尾后掠）只在 `TRANSIT` 且档位 ≥ `JUMP_SECTOR` 时起播，抵达后 `GalaxyDepartureRig.stop()` 本来就是真 `close()`。

所以"贴脸白闪后同一颗星系又从后方出现"这一类，现在只剩**真机人眼复测**要补（§4 最后一行）。

### 2.6 `ModelComponent.isVisible` 的平台现状（回答"更新过的模拟器是否改了"）

| 事实 | 依据 |
| --- | --- |
| 平台坑的记录日期是 **2026-11-16**，即**已经跑在 6.2.1 模拟器上**（6.2.1 于 2026-11-14 装机，平台侧 runtime `6.2.0.0-rls.2026110102`） | KB 06 §4.0.4.1 表格第 2 条「`ModelComponent.isVisible` 反复切换后不再恢复绘制」 |
| 此后**没有装过更新的模拟器**（`02-environment.md` 最后更新 2026-11-14） | 无可验的新版本 |
| 该坑是在**着色器图材质**的探针实体上记录的；同一机制下普通材质实体（天穹 / 云穹 / 星点层）长期正常 | 产品路径里 `SkyDome` / `StarLayer` 的显隐一直有效 |

**结论**：不能声称"已修复"；当前版本（6.2.1）**仍按"存在该坑"处理**。
但本变更之后这条影响被降到最低 —— **产品路径不再依赖 `isVisible` 做世界级切换**，
显隐只剩"同一世界内的局部开关"（HUD、标记、云层细节），出问题也不会污染到下一个天体。

### 2.7 实现落点（2026-11-25 晚）

| 尺度 / 对象 | 入口 | 做了什么 |
| --- | --- | --- |
| 天体表面世界 | `PortholeEditorHost.destroySurfaceWorld` → `PortholeSpace.disposeSurfaceWorld` | 出带确认 2.0 s 后：`TerrainSurfaceRig.dispose()`（36 槽位实体 + 网格 + 材质 + 地平线贴图）· T2 窗面（CPU 槽 + GPU 着色器面）· 天空四件（天穹 / 云穹 / 云团 / 太阳盘）· 曲壳带四边形；`cloudPuffMesh` 顺带补上原先漏关的一份 |
| 行星系层 | `SYSTEM-DETACH` → `PortholeSpace.disposePlanetSystemWorld` | 逐窗摘 系统天体 / 6 组轨道线 / 恒星眩光实体；`clearPlanetSphereProxies()` 摘代理、星环、圆面；关 `planetProxyMeshes` / `planetRingMeshes` / `orbitGroupMeshes` / `bodyImpostorMesh` / `starGlareMesh`；`detachStarLayer()` + `releaseStarResources(keepBlackHoleLensTexture = true)`；记账字段全归零 |
| 星系团成员层 | `PortholeSpace.clearVoidGalaxies`（剖面离开 `VOID` 时由 `applySkyProfileNow` 调） | 摘团成员实体 + `close(voidGalaxyMesh)` + 清 `voidGalaxies`。**不再只 `setEntityVisible(false)`** |
| 星系逼近模型 | `WarpApproachRig.clearVisible` | 摘实体 + `close()` 网格 / 贴图 / 材质 + 丢烘焙结果。窗口关着时**每帧都会调**，所以带早退（三个字段都空就直接返回），日志只留一行 |
| 目的地星系占位 | `PortholeSpace.clearVoidGalaxyImpostor` → `detachVoidGalaxyImpostor` | 摘实体 + 关网格 + 关材质（原来只置不可见） |

三条实现约束：

1. **先摘实体、再关资源**：反过来的话平台可能还在用已关闭的网格画这一帧（`GalaxyModelRig.close` 的同一条注释）。
2. **黑洞透镜贴图除外**：它是每张 9.7 s 烘出来的，拆行星系时保留（`keepBlackHoleLensTexture = true`），只在拆舞台时真关。
3. **身份不进销毁路径**：`system.id` / `galaxyId` / `bodyPath` 全在 `FlightSession` / 落点，销毁函数只收资源。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/changes/README.md` | 追加本行索引 |
| `docs/bugs/BUG-0103-…md` | §8 追加第 2 行（疑似复现，待确认）+ 状态退回「观察中」 |
| `docs/bugs/README.md` | BUG-0103 的次数 / 状态 / 最近验证列同步 |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | **未改**：现有条目（§4.0.4.1）已经写清，且本轮没有新的实测数据 |

## 4. 验证

2026-11-25 模拟器（`emulator-5554`，BOM 6.2.8 / 模拟器 6.2.1）：

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 表面世界出界全销毁 | `planet 30 2` 后 2.0 s：`T3-POOL: 已释放` + `SURFACE-DISPOSE: 表面世界已销毁 T2窗面=1件 天空件=2件` + `表面世界已拆 T3=(槽位=36 占用=0) 耗时=71ms` | `模拟器已验证` |
| 表面回访可重建 | `landing start` 重新落地：`T3-POOL: 槽位建满 36 个` + `云团粒子层已装上` | `模拟器已验证` |
| 行星系层出界全销毁 | `tier lock jump_stellar` → `SYSTEM-DETACH Sol`：`SYSTEM-DISPOSE: 行星系层已销毁 实体=8件 网格=8件 恒星三层=已释放`；`status` 同帧 `弧=0` | `模拟器已验证` |
| 行星系回访可重建 | `land 500 2`：`中心天体球已装上` + `天体层重建 天体数=15` + `行星球面代理 激活=1` + `轨道线已装上 组=0…5` | `模拟器已验证` |
| 逼近模型收尾即销毁 | `galaxy approach` 演示走完：`WARP-APPROACH: 模型已收起并释放` **只有 1 行**（后续帧被早退挡掉） | `模拟器已验证` |
| 端到端闭环（返航 → 非洲方向 → 起飞 → 火星） | 离开太阳系 `SYSTEM-DETACH` → 地表起飞离带 `SURFACE-DISPOSE 出带确认=2.0s T3=(槽位=36 占用=0 上传=84次)` → 火星落地 `T3-POOL 槽位建满 36 个` → `ROUTE FINISHED 跳过=0` + `DOCKED 5.000m`；全程 `舱内无残留地面`（`porthole side` 显示=星空） | `模拟器已验证`（日志）/ 人眼 `未验证` |
| 团成员层销毁 | **2026-11-25 22:5x 实测（`emulator-5554`）**：`chart:group/10009` → 进星系 `g0` → 飞越盘外边界 → `所在=团内虚空 团成员星系=1` + `PORTHOLE-SPACE: 虚空星系层已装上 星系=1 顶点=4`；随后 `sky procedural`（进入下一级星系内景）→ `PORTHOLE-SPACE: 虚空星系层已销毁 实体=1件 网格=1件` | `模拟器已验证` |
| 真机人眼：贴脸白闪后不再有同款星系从后方出现 | — | `未验证`（需真机一次跨星系跃迁） |

**本轮端到端测试顺带发现两件与本变更无关的事**：

1. [BUG-0197](../bugs/BUG-0197-route-descent-timeout-skips-waypoint.md)：低空远横距起航线会被 240 s 下降超时静默跳过航点（已建档）。
2. [BUG-0192](../bugs/BUG-0192-star-arrival-traps-autopilot-in-interference.md) 第二种形态（起飞后立刻起跨系航线卡在 `干扰=是 锥=否`）**本轮未复现**：
   地球 100 m → `route start LAND|火星|0.0|0.0`，`SEEKING` 期间 `干扰` 短暂为是，随后自动清掉、升 `SUPERCRUISE`、`DOCKED` 5 m，`跳过=0`。

## 5. 未决问题

1. **表面世界"天空四件"**已按建议**同拆**（§2.7）。实测落地重建：`T3-POOL 槽位建满 36 个 合计≈1.5 s` + `云团粒子层 建件≈0.5 s`，
   落在"落地前预建窗口"内（`landing start` 的 APPROACH 段有 20 s 量级），暂时不需要另做预建。
2. **行星系代理网格缓存**已按建议**同拆**。回访重建实测 ~1–2 s（`land 500 2` 后 18 s 内全部回来，日志逐项可见）。
   若将来"跳跃式抵达"没有这么长的窗口，再考虑在锁定 / 降档阶段预建。
3. **天图位图缓存（CPU）**：`GalaxySkyTextureCache` 的位图不是 ECS 场景，本轮**不动**（仍保留）。
4. **星系内景的其余常驻实体**：本轮只销毁了逼近模型 / 去向占位 / 团成员层；
   盘面着色器与离别模型本来就在 `stop()` / `close()` 里真关，`GalaxyModelRig` 没有别的常驻使用者。
   `galaxy` 层若还有其它常驻实体，留给下一次审计。
5. **团成员层**（Tier 3）内向触发**已于 2026-11-25 深夜实测通过**（见 §4 表）；
   仍待做的是真机人眼，以及"团内虚空 → 直接离开团"这条向外触发的实测。
6. **端到端"从团外深空返航"这一段本轮没能用自动驾驶跑通**，原因不在拆场，而在返航目标的登记时机：
   `HomeReturnTargets` 只在**写盘**（`PortholeEditorHost.kt:17969`）与**目标表重建**
   （`:3186`）两处更新，两处都要求 `shipChartPositionOf(location)` 有坐标；
   而 `galaxy boundary cross` 之后层级变成 `galaxy=null / system=Sol`，星图无坐标 ⇒
   写盘被 `星图无坐标` 跳过（日志有一行 `FLIGHT-SAVE: 跳过写盘（星图无坐标）`），
   返航目标因此没登记，`target find 太阳 / Sol` 都查不到。
   **待确认**：这是"调试强制越界"特有的状态，还是玩家真能停在那；若是后者，
   需要让"团外深空"也有一种可算的全局坐标（当前只有"在某个星系里"才有坐标）。
   本轮的返航段因此改用 `land 500 2` 摆回太阳系，**拆场验证不受影响**（摆回时行星系层同样是重建的）。
