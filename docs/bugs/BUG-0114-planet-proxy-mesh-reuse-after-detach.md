# BUG-0114：行星代理网格跨行星系复用，摘实体后可能被平台关掉

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复（预防性） · 待模拟器人眼 |
| 复现次数 | 0（审计发现，尚未在设备上观察到现象） |
| 影响模块 | `universe`（`PortholeSpace` 的行星球面代理 T1） |
| 回归锁 | 无 JVM 锁（要平台 ECS 生命周期）；判据见 §6 |
| 相关文档 | [BUG-0112](BUG-0112-center-body-closed-mesh-on-docking.md)（同一机制，已在星体三层上复现过） |

## 1. 现象（关键词优先，写用户原话）

> **本轮不是用户报告的**，是修 BUG-0112 时按"同一机制还有谁"扫出来的。

| 关键词 | 说明 |
| --- | --- |
| 行星不显示 / 行星球没了 / 进 T1 看不到行星 | 预期现象（如果被平台关掉） |
| `closed MeshResource` / `You can't construct ModelComponent with a closed` | 预期日志串 |
| `planetProxyMeshes` / `clearPlanetSphereProxies` / `PlanetProxy-…` | 代码入口 |
| `行星球面代理实体` | `logLayerBuildFailure` 的图层名 |

**可观察的行为**（若发生）：

- 从行星系 A 离开、进过别的行星系 B，再回到 A（或同一系统进出两次）后，T1 球面代理挂不上，
  窗外只剩 impostor 纸板；日志出现 `行星球面代理实体 … closed MeshResource`。

**不成立的行为**：

- 不是"没建网格"：缓存键命中，日志里不会出现"行星球面代理"建网格失败。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机 |
| 前置 | 进过 T1（代理实体建好、网格入缓存）→ 离开该行星系（`clearSkyBodies`）→ 期间发生过 GC |
| 步骤 | 1. 进行星系 A 的 T1 → 2. 跃迁离开（窗外进虚空/深空）→ 3. 等几秒 → 4. 回到 A 进 T1 |
| 触发概率 | 未测（取决于 GC 何时收掉被摘下的实体） |

## 3. 根因

**一句话**：`planetProxyMeshes` 是跨系统复用的共享网格缓存，却没有 `toGlobal()`；
`clearPlanetSphereProxies()` 把这些实体 `removeChild` 后丢掉引用，平台按引用计数释放时会把
缓存里的那份网格一起关掉。

- 路径 A：`PortholeSpace.clearSkyBodies → clearPlanetSphereProxies`：`removeChild(entity)` +
  `rig.planetProxies.clear()`，实体从此只由 GC 决定何时释放。
- 路径 B：`ensurePlanetProxyEntity` 下一次用同一份 `meshCache.mesh` 建实体 ⇒
  若那份网格已被平台关掉，`ModelEntity` 抛 `closed MeshResource`。
- 与 BUG-0112 完全同型，只是这条路径当前没有被实测触发过（星体三层会频繁换星体，所以先在那边炸）。

**为什么以前没发现**：`valid` 从不读；失败被 `logLayerBuildFailure` 汇总成一行；
而"进 T1 看不到行星"很容易被归到 BUG-0002 / BUG-0006 那类"图层没建出来"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 代理网格建好即 `persistSharedResource(…, "行星球面代理网格")`（`toGlobal`）；释放仍在关闭场景那一段（唯一 close 点） | `PortholeSpace.updatePlanetSphereProxies` |

**不变式**：

> `planetProxyMeshes` 里的每一份网格在缓存期间必须 `valid == true`；只有关闭场景
> 那一段允许 `close()`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 + 全量单测 | 通过 | JVM |
| 设备上复现 / 复验 | **未做**（本 bug 未被观察到，只有机制推断） | `未验证` |

**未验证的部分**：

- 现象本身没被观察到；这次是**预防性**修复，判据只能靠"以后不出这个日志"。
- 同一机制在别的缓存上是否还成立，见 §9 的审计表。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据：

- `rg "行星球面代理实体"` 不得出现 `closed MeshResource`。
- 进出两个行星系各两次，每次进 T1 都要看得见行星圆面（不是 impostor 纸板）。

## 7. 踩坑教训

1. 一个"资源生命周期 + 缓存"的缺陷**不会只在一处**。修 BUG-0112 时必须顺着
   `private var …Mesh` / `HashMap<String, …Mesh>` 这类字段全量扫一遍：谁被摘掉实体、
   谁被复用、谁负责 close。
2. 共享资源的"谁负责关"要写进 KDoc，否则下一次改动会多出一个 close 点，
   把共用那份关掉（BUG-0030 的教训同样适用）。

**如果只能留一句**：缓存网格 = 全局资源，close 点只能有一个。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | —（审计） | 推断：离开行星系 + GC | —（首次） | — |

## 9. 同类缓存审计表（2026-11-16）

| 缓存 | 实体会被销毁/摘下后复用吗 | 现状 | 结论 |
| --- | --- | --- | --- |
| `starPhotosphereMesh` / `starCoronaMesh` / `starProminenceMesh` + 3 张星体贴图 | 是（换星体时 `detach` + `destroy`） | 已 `toGlobal`（BUG-0112） | ✅ |
| `planetProxyMeshes` | 是（`clearPlanetSphereProxies` 摘实体） | 已 `toGlobal`（本记录） | ✅ |
| `bodyImpostorMesh` | 否（`clearSkyBodies` 只隐藏实体、不摘不销毁） | 未钉 | 观察（若以后改成销毁实体，必须钉） |
| `voidGalaxyMesh` | 否（原地 `replaceWithMeshModel`，实体不销毁） | 未钉 | 观察 |
| `voidGalaxyImpostorMesh` | 是（`detachVoidGalaxyImpostor` 会 `close`） | 显式关 + 下次重建 | ✅ 安全 |
| `redshiftCurtainMesh` | 是（`detachRedshiftCurtain` 会 `close`） | 显式关 + 下次重建 | ✅ 安全 |
| `orbitGroupMeshes` / `escapeRingMesh` / `starGlareMesh` / `warpBeaconMesh` | 原地替换或只改显隐 | 未钉 | 观察 |
| `surfaceViewQuadMesh` / `skySphereMesh` / 共享星点层网格 | 只建一次，实体不销毁 | 未钉 | 观察 |
