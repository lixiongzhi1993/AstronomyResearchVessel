# 修改报告：行星表面 GPU 窗面的预热触发、足迹口径与接近段减速

- 日期：2026-12-10
- 触发：用户提问「真机 GPU 光栅能不能开」→ 调研 → 用户定产品形态（允许 loading、不许黑屏、
  用减速藏预热）→ 用户定预热触发条件（锁定 + 准星对准）→ 用户指定本报告。
- 影响面：设计（预热触发时机、足迹口径、接近段限速常数）· 代码
  （`surface/gpu`、`surface/adapter`、`porthole`、`navigation`、`tablet`）
- 分析过程与读数：[`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md`](../perf/2026-12-10-planet-surface-shader-gpu-feasibility.md) §13–§15

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复（口径） | GPU 判据闸与着色器带限**共用**同一个 128 纹素足迹 | 拆成两条：闸用纹素足迹（64 m），着色器用**屏幕像素足迹**（按下限钳制） | 用户 2026-12-10 选 `fix_split`；perf §14.8 |
| 2 | 设计（触发时机） | 启动即预热（`UniverseStage.LaunchedEffect`） | **行星系内 + 锁定行星 + 准星对准（≤5.2°）** 才起预热 | 用户 2026-12-10 原话 |
| 3 | 设计（接近段） | `ApproachCorridor` 的 10 s 到站律是常量 | 可传入时间常数 `T`，由"剩余预热时间 / 剩余对数距离"现算 | 用户 2026-12-10（藏预热） |
| 4 | 设计（双目标） | 无 | 每目标产物的裁决规则（绿圈优先 / 按距离 / 按先瞄准） | 用户 2026-12-10 |
| 5 | 明确不做 | — | 不做 loading 页、不做减速期 HUD 读数 | 用户 2026-12-10 |

---

## 2. 官方资料与示例项目评审

评审对象：`docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/`（676 文件）。

| 方案要素 | 官方有没有对应能力 | 评审结论 |
| --- | --- | --- |
| 预热能否**暂停/取消/读进度** | ❌ 无。`loadFromAssetBundle` 是同步静态调用；`AssetBundle` 全表只有同步 `loadMaterial`；`grep -i cancel｜abort｜progress｜isLoading` 在 api-reference **0 命中** | **方案不能依赖暂停**。"一次跑完"是硬前提 |
| 有没有"每目标一份材质" | ❌ 不存在。全项目只有一份 `PlanetSurfaceMaterial`；官方限制着色器图**不能声明 variant** | **"按目标排序预编译"无对象**，规则改用于每目标**贴图产物** |
| 异步加载怎么做 | `Entity.loadSuspend` / `loadModelSuspend`；官方示例统一用 `withContext(Dispatchers.IO)` 包同步调用（`sample_bundle.md`、`spatial-sdk_ecs_create-entities.md` §55–97） | 我们的后台线程做法**与官方一致**，保留 |
| 官方对冷加载的建议 | `experience/patterns/budget-shadergraph-warm-up-in-assetbundle-cold-load-paths.md`：控制同批图数量、异步 + loading 过渡、ROM 升级视为新冷启动；典型 Lit ≈ 650 ms | 我们的图比典型重 **235×**，所以"藏"比"等"更必要 |
| 能否靠运行时缓存省掉 | ❌ 官方明写不许声称应用能控编译调度与缓存填充 | 方案不含"预编译一次" |
| `preloadModel` 能否预热材质 | ❌ 只预热场景 | 不用 |
| 减速是不是"绕过飞控" | `first-principles.mdc` §四：允许**连续运动学控制**，禁止跳变；限速与判定必须仍然生效 | 减速只是**改限速常数的输入**，判定链不变 ⇒ 合规 |

### 2.1 评审后对方案的修改（三处）

| # | 初版方案 | 评审发现 | 改法 |
| --- | --- | --- | --- |
| R1 | "按目标创建 2 份预热文件，谁近编谁" | 只有一份材质，编的是同一份 | 规则改用于每目标**贴图产物**（圆面图集槽 / DEM）；shader 触发只看"有没有锁定+对准" |
| R2 | 直接给着色器喂屏幕像素足迹 | float32 在 `direction × k`（`k≈7.5e4`）上 ulp ≈ 0.66 m，足迹 7.3 m 时误差 9% 像素 ⇒ 会闪 | 加**精度下限** `SHADING_FOOTPRINT_FLOOR_M`，取下限与屏幕足迹的较大者 |
| R3 | 预热触发放到"跃迁到站" | 跃迁到站只让**恒星**突脸（`ARRIVAL_HALF_ANGLE_DEG=30`），不触发 T2 窗面 | 触发改挂"锁定行星 + 准星对准"（用户口径） |

---

## 3. 每条变更的展开

### 3.1 足迹口径拆分（变更 1）

- **原来的设计**：`PlanetSurfaceRecipe.footprintM(..., widthPx = SURFACE_VIEW_BASE_WIDTH_PX = 128)` 算一个足迹，
  同时喂 **64 m 判据闸** 与 **`PARAMETER_FOOTPRINT`**。
- **新的设计**：

```
闸（接管高度）       = 纹素足迹（128 口径）           → 真机 64 m，约 17.6 km 处破
着色器带限           = max(纹素足迹 × 128/1920, 8 m)  → 30 km 处 109 m → 8 m（细 13.6 倍）
```

- **为什么改**：`GPU_REFERENCE_WIDTH_PX = 1920` 与 `gpuTexelGroundM()` 就是为这件事加的，
  但**全仓库 0 处调用**。后果是着色器以为一个屏幕像素覆盖 109 m，把所有按足迹带限的细节
  压平 15 倍（用户 2026-12-05「从太空看天体表面模糊」的形态）。
- **为什么加下限**：着色器仍用**绝对方向**做坐标（`direction × k`，`k = R/85 ≈ 7.5e4`），
  float32 在该量级 ulp ≈ 0.0078 格 ≈ **0.66 m** 地表。足迹小于 ~5 m 时误差超过 1/8 像素会闪。
  取 **8 m** 上限（误差 8%），并把"能不能再细"留给 O6（锚点相对坐标）。
- **不影响**：接管高度不变（闸仍 128 口径），所以"15 km 走 CPU"这个行为这轮**不改**。
- **没覆盖的**：低空（< 17.6 km）仍走 CPU 光栅 —— 需要 O6 后才能下探到 1 m。

### 3.2 预热触发（变更 2）

- **原来的设计**：`UniverseStage` 的 `LaunchedEffect(Unit)` 里无条件起一次后台预热。
- **新的设计**：条件为**三条全真**
  1. 在行星系内（`arrivedSystem != null`）；
  2. 锁定目标或临时目标是**行星 / 矮行星 / 卫星**（`WarpTargetKind.isOrbitingBody`）；
  3. 该目标与船头夹角 **≤ 5.2°**（准星圈 = `NavSphereSpec.WARP_HINT_RING_DEGREES`）。
- **为什么改**：避免"不飞行星也付 152 s 编译"，且与用户口径一致。
- **保留**：`UniverseStage` 的启动预热**保留为降级路径**（在策略允许时），因为
  152 s 的冷编放不进"锁定后才开始"的 22 s 跑道（perf §14.2 第 3 行）。两者由同一个
  `warmState` 去重，不会重复编译。**这一点与用户口径有张力，写在 §5 未决。**
- **裁决规则（双目标）**：`SurfaceWarmupTrigger.plan()` 返回有序候选：
  - 两者与船头夹角均 < 90° ⇒ **按距离由近到远**；
  - 任一 ≥ 90° ⇒ **当前瞄准的那个优先**（"先瞄准"需时间记忆，见 §5 未决）。

### 3.3 接近段时间常数（变更 3）

- **原来的设计**：`ApproachCorridor.TIME_TO_IMPACT_SECONDS = 10.0` 是常量。
- **新的设计**：`clampedStepAu(..., timeToImpactSeconds: Double = TIME_TO_IMPACT_SECONDS)`，
  并新增纯函数 `SurfaceWarmupApproachLaw.timeConstantSeconds(...)`：

```
T = remainingWarmSeconds / ln(dNow / dHandover)       // 窗口刚好够藏完
T = clamp(T, BASE, MAX)                               // 窗口不够则退 CPU
```

- **判据**：`dHandover = R / sin(27.7°) = 13 706 km`（T2 换带角）。
- **代价**：默认参数不变 ⇒ 不改任何现有手感；只有调用方显式传入才生效。
- **没覆盖的**：本轮只落"能传 T + 有纯函数"，**不接**到 `FlightSession`（那需要
  "预热进度 → 期望时长"的运行时状态机，见 §5）。

### 3.4 双目标每目标产物（变更 4）

- **设计**：圆面图集槽（`createBodyDiscAtlas`）与 DEM 贴图**按目标分裂、可分片**（自建 Kotlin 循环）。
- **本轮不实现**：它们是 BUG-0342 的既有路径，改成可中断分片属于另一件事，见 §5。

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测：`SurfaceWarmupTriggerTest`（触发三条件 / 双目标排序） | 33 例全绿 | JVM |
| JVM 单测：`SurfaceWarmupApproachLawTest`（对数距离 / 窗口不足退化） | 同上 | JVM |
| JVM 单测：`PlanetSurfaceShadingFootprintTest`（128→1920 换算 / 下限钳制） | 同上 | JVM |
| 全量 `:app:testDebugUnitTest` | 6 702 例 / 0 失败 | JVM |
| **模拟器：启动期材质预热** | `材质预热开始` → `材质预热完成 用时=492ms 线程=ST-T1-MaterialWarm`（后台线程，无 ANR，2026-12-10 10:14:51） | 模拟器已验证 |
| **模拟器：锁定 + 对准 → 触发** | `ST-SurfaceWarm: SURFACE-WARM: 准星对准 -> 请求预热 顺序=地球@0.00°`（10:15:13，`target angle` 夹角 0.00°） | 模拟器已验证 |
| **模拟器：5.2° 阈值的日志闩** | 转开水星（夹角 22.82°）再转回地球（0.00°），`SURFACE-WARM` 计数**仍为 1** | 模拟器已验证 |
| 真机：锁定+对准后观察 `材质预热开始` | **未验证**（`DeviceShaderWarmPolicy` 在真机直接挡掉，见 §5） | 真机 |
| 真机：30 km 舷窗细节是否变清晰 + `SURFACE-VIEW` 接管高度变化 | **未验证** | 真机 |

---

## 5. 未决问题（要拍板）

1. **启动预热是否保留**：用户口径是"锁定+对准才预热"，但 152 s 装不进 22 s 跑道。
   保留启动预热（去重后不浪费）能在玩家上机时就编完；去掉则完全符合口径但首次接近必等。
   **建议保留**。
2. **"先瞄准"的时间记忆**：`plan()` 现在用"当前瞄准"近似"先瞄准"。若要严格按时间先后，
   需要一小段状态（记录每个目标首次进入 5.2° 的时刻）。
3. **`T_MAX`**：按用户口径取 80 s（藏 152 s）。这个值会让从 4° 起飞的接近段变成 80 s，
   观感是"高速但明显减速"，**真机手感未验证**。
4. **低空（< 17.6 km）**：仍走 CPU 光栅，O6（锚点相对坐标）才能下探。
