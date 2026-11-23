# BUG-0127：跃迁时天体地表地形跟着飞船一起飞

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-18 |
| 最后更新 | 2026-11-18 |
| 状态 | 已修复 · 模拟器已验证（日志 + 像素判据） |
| 复现次数 | 1（用户报告） |
| 影响模块 | `surface` / `tablet` / `universe` |
| 回归锁 | 无 JVM 锁（要 ECS `ModelComponent.isVisible` 与渲染帧）· 判据见 §6 |
| 相关文档 | [`landing-and-terrain.md`](../design/landing-and-terrain.md) §6.4 · [`BUG-0125`](BUG-0125-terrain-band-coverage-half-of-fog.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「飞船跃迁时，周围伴随着天体表面世界地形一起飞，疑似存在大量测试脚手架未清理」

| 关键词 | 说明 |
| --- | --- |
| `地形跟着飞` / `地表一起飞` / `窗外还有地面` | 玩家视角 |
| `SURFACE-EXIT` / `地形块=` | 组合根统一出口日志 |
| `T3-DIAG 在画=` / `T3-POOL` | 地形槽位读数 |
| `terrainRoot` / `TerrainMeshPool` / `hideAll` | 代码入口 |

**可观察的行为**：

- 在地球贴地（T4，离地 5 m）之后直接升档跃迁，舷窗里仍然是一整片地表；房间与地表一起"飞"，
  星空被地形块挡住。
- 36 块 T3 地形全部可见，且摆位停在最后一次锚点系（窗心前方）。
- 只有"先飞出 T2 带、再跃迁"不会复现（那时 `advanceTerrainBand` 的视距判据已经 reset 过）。

**不成立的行为**：

- 不是星空层 / Portal 画错：`SYSTEM-DETACH` 之后星空本身是黑的（见 §5 的像素判据）。
- 不是 T2 窗面四边形没撤：T2 的 `hideSurfaceView()` 一直在调，问题只在 36 个 T3 槽位。
- 不是"跃迁视觉特效残留"：退出跃迁、回到贴地后地形重新流式上传，说明槽位本身没坏。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`Pico(AVD) - 16`） |
| 前置 | 已抵达行星系；贴地到 T4（`land 5 2`）；`terrainSurfaceRig` 已建满 36 槽 |
| 步骤 | 1. `land 5 2` 等 `T3-DIAG 离地≈5 m 计划=36`；2. `face escape`；3. `tier jump_stellar`；4. `lever 1` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`TerrainSurfaceRig.reset()` 只清了流式队列，没有把 36 个预建 `ModelEntity` 的
`ModelComponent.isVisible` 关掉；而"进跃迁档"和"飞出星系"两条退出路径根本没有调用它。

- 根因 A（`surface/adapter/TerrainSurfaceRig.kt:reset`）：
  旧实现只做 `streamer.reset()`、`builtMeshes.clear()`、`completedBuilds.clear()`。
  槽位池 `TerrainMeshPool` 是**预分配、刻意复用**的（36 个 `ModelEntity`，
  `MeshResource.createWithMeshModel` 约 18 s，见 BUG-0049 第 19 次），
  复位必须显式改 ECS 可见性；只清记账 = 实体仍然可见、仍按最后一次 `terrainRoot` 变换摆位。
- 根因 B（`tablet/PortholeEditorHost.kt`）：
  贴地所有权有四条退出路径，旧版只有"半角跌破 T2 阈值"与"T3 视距不够"各自抄了一份清理；
  **进跃迁档**（`session.tier().isJump`）与 **`SYSTEM-DETACH`** 完全没清。
  后者更隐蔽：`advanceSystemCruise` 在 `SYSTEM-DETACH` 那一帧直接 `return`，
  根本走不到 `advanceSurfaceShellBand` 的角度判据。
- 根因 C（结构）：同一条清理逻辑存在两份拷贝，新增退出路径时必然漏一处。

**为什么以前没发现**：贴地后直接跃迁不是常规验收步骤；`T3-DIAG` 只报"在画"，
不报"槽位是否可见"，而 `reset` 的返回值也没人看。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `TerrainMeshPool.hideAll()`：36 槽逐个 `isVisible=false`、清 key、返回真正隐藏数 | `surface/adapter/TerrainMeshPool.kt` |
| 2 | `TerrainSurfaceRig.reset()` 调 `pool.hideAll()`，返回隐藏块数，清 `lastViewDistanceM` | `surface/adapter/TerrainSurfaceRig.kt` |
| 3 | 新增唯一出口 `dropSurfaceOwnership(reason)`：地形槽 + T2 窗面 + 地形归属 + 穹顶 + 体积云 + 地面太阳盘 + 天球朝向 | `tablet/PortholeEditorHost.kt` |
| 4 | 四条退出路径统一调它：跃迁档、无贴地天体、半角跌破 T2、`SYSTEM-DETACH` | 同上 |

**不变式**：

> 离开贴地带 / 进入跃迁档 / 飞出当前行星系之后，`TerrainMeshPool` 的 36 个槽位
> `ModelComponent.isVisible` 全为 `false`，且 `TerrainSurfaceRig.reset()` 的返回值
> 等于当时真正可见的槽位数；带外每帧调用它是幂等的。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志：贴地 → 跃迁 | `SURFACE-EXIT: 撤贴地所有权（跃迁档=恒星际跃迁）地形块=36 曲壳带=开 窗面=无` | `模拟器已验证` |
| 模拟器日志：飞出 Sol | `SYSTEM-DETACH: 已离开 Sol（日距=2209.8AU，门槛=271.1AU），窗外天体 / 轨道线 / 恒星眩光 / 贴地地形已撤下` | `模拟器已验证` |
| 舷窗矩形像素（裁窗，不用整帧） | 贴地时 亮度 28.3 / 方差 518.3 / 暗像素 52.8% → 跃迁中 6.1 / 334.7 / **92.3%** | `模拟器已验证` |
| 回贴地 | `land 5 2` 后重新流式：`上传=72次 失败=0 在画=36` | `模拟器已验证` |
| 起飞路径（2026-11-18 复测） | `planet 3 2` → 干扰门强制亚光速 → `T3-DIAG 离地=5.53m 计划=36` → `face escape` + 杆 1.0（锥=是）→ 200 km/s → `SURFACE-EXIT（半角 57.97°）地形块=0`（此时 T3 已在 40 km 处由视距判据撤掉）→ `tier super` 成功 | `模拟器已验证` |

**未验证的部分**：

- 真机（渲染帧率、Portal 合成、真机帧时序）未验证。
- 没有 JVM 锁：`ModelComponent.isVisible` 是平台 ECS，JVM 里没有等价物。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

1. `land 5 2` → 等 `T3-DIAG 计划=36 在画≥1`。
2. `face escape` → `tier jump_stellar` → `lever 1`。
3. 日志必须出现 `SURFACE-EXIT ... 地形块=36`（若已先飞出 T3，则允许为 0），
   且之后不再出现 `T3-DIAG`。
4. 截图只裁舷窗矩形：暗像素占比 ≥ 90%，不得有连续的地形色块。

## 7. 踩坑教训

1. **预分配资源池的"复位"必须包含可见性**。只清队列不会让实体消失，它只会停在最后一次变换上。
2. **帧循环里的提前 `return` 是清理逻辑的天敌**。`SYSTEM-DETACH` 和"无贴地天体"两支都在
   `advanceSurfaceShellBand` 之前返回，清理必须放在这些返回之前（或统一出口里）。
3. **同一段清理抄两份，必然漏第三份**。退出路径只会越加越多，出口必须只有一个。
4. **判据不能只看 `T3-DIAG 在画`**：它读的是流式器的记账，不是 ECS 可见性。

**如果只能留一句**：预建的 36 个地形实体不是"缓存"，离开地表时必须逐个关 `isVisible`，
并且所有退出路径只能走同一个出口。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-18 | 模拟器 | 贴地 T4 后直接 `tier jump_stellar` + 杆 1.0 | —（首次） | — |

## 9. 未决 / 边界

- 真机验证未做。
- `terrainSurfaceRig` 本身不释放（刻意复用 36 份 `MeshResource`），所以"撤所有权"只保证不可见，
  不保证 GPU 资源归还；资源释放仍走 `dispose`。
- `TerrainMeshPool.hideAll()` 清 `key` 但不复位实体变换：下一次进带会重写，不复位反而少一次无谓写入；
  若将来有"池外读取实体变换"的代码，需要重新评估。
