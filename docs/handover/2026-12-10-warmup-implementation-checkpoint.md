# 检查点：行星表面 GPU 窗面预热的实现进度（供上下文压缩后继续）

- 日期：2026-12-10
- 性质：**上下文压缩检查点**，不是交接报告（交接收尾仍由 `handoff-session` 技能产出）
- 权威设计：`docs/changes/2026-12-10-surface-gpu-warmup-plan.md`
- 权威读数与分析：`docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` §13–§15
- 平台缺陷背景：`docs/bugs/BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md`

---

## 1. 一句话方案

真机首次加载 `planetSurface.glsl`（4 万行级节点图）要 **152.6 s**。产品形态**不设黑屏 loading**：
在行星系内、锁定行星且导航球准星对准（≤5.2°）时起一次**后台**预热，同时把接近段的限速时间常数
`T` 从常量 10 s 按"剩余预热时间 ÷ 剩余对数距离"放大（上限 80 s），用**看得见的逼近**把编译时间吃掉。
预热没准备好就继续飞（画面是 T1 球面代理），绝不在帧回调里同步加载材质。

## 2. 用户拍板的六条口径（不要再改）

| # | 口径 |
| --- | --- |
| 1 | 接受一次 8–10 s、甚至更长的加载；**不允许黑屏** |
| 2 | 用减速藏加载：飞船提速变慢、画面基本不变，玩家无感 |
| 3 | 场景是**行星系内巡航靠近行星**，不是跃迁让恒星突脸 |
| 4 | 触发 = 行星系内 + 锁定行星（绿圈）+ 准星对准（≤5.2°）；另有临时目标（黄圈） |
| 5 | 双目标裁决：两者与船头夹角均 <90° ⇒ 按距离由近到远；任一 ≥90° ⇒ 先瞄准的优先 |
| 6 | 足迹口径拆开：判据闸用 128 纹素口径，着色器带限用屏幕像素口径（`fix_split`） |

## 3. 官方评审的三条硬约束（决定方案形态，不要重开）

1. **不能暂停 / 取消 / 读进度**：`loadFromAssetBundle` 是同步静态调用，官方 API 无 cancel / progress。
   ⇒ 方案不依赖暂停；"两个预热文件谁近编谁"**没有对象**。
2. **全项目只有一份 `PlanetSurfaceMaterial`**，官方限制着色器图不能声明 variant。
   ⇒ 排列顺序只对**每目标贴图产物**（圆面图集槽 / DEM）有意义，对编译无意义。
3. 后台线程 + `withContext(Dispatchers.IO)` 是官方推荐做法（我们用自己的 `ST-T1-MaterialWarm` 线程，
   因为原生调用不可取消，不能挂在协程上）。

## 4. 已实施（代码在库里，测试全绿）

| 层 | 文件 | 内容 | 验证 |
| --- | --- | --- | --- |
| 纯判定 | `surface/gpu/SurfaceWarmupTrigger.kt` | 触发三条件 + 双目标排序（`WarmupCandidate` / `plan` / `shouldWarm`） | JVM 33 例（`SurfaceWarmupTriggerTest`） |
| 纯控制律 | `surface/gpu/SurfaceWarmupApproachLaw.kt` | `handoverDistanceM(R)=R/sin27.7°`、`timeConstantSeconds(剩余秒, 距离, 换带距, 基准10s, 上限80s)` | JVM（`SurfaceWarmupApproachLawTest`） |
| 足迹口径 | `surface/gpu/PlanetSurfaceRecipe.shadingFootprintM` | 128→1920 像素换算 + 8 m 精度下限 | JVM（`PlanetSurfaceShadingFootprintTest`） |
| 宿主装配 | `tablet/SurfaceWarmupHost.kt` | 每帧把会话状态翻译成候选与一次请求，日志闩一次性 | 模拟器 |
| 组合根接入 | `tablet/PortholeEditorHost.kt`（`updateNavSphere` 末尾） | `surfaceWarmup.tick(locked, temporary, arrivedSystem != null, heading)` | 模拟器 |
| 后台执行 | `surface/adapter/PlanetSurfaceShaderSurface.kt` | `warmInBackground`（原子状态位 + `ST-T1-MaterialWarm` 线程）、`prewarm`、`DeviceShaderWarmPolicy` | 模拟器 + 真机 |

### 4.1 实测读数（可作为回归基线）

| 读数 | 值 | 环境 / 证据 |
| --- | --- | --- |
| 模拟器预热耗时 | **492 ms**（`材质预热完成 用时=492ms 线程=ST-T1-MaterialWarm`） | 模拟器已验证，2026-12-10 10:14:51 |
| 锁定 + 对准触发 | `SURFACE-WARM: 准星对准 -> 请求预热 顺序=地球@0.00°` | 模拟器已验证，10:15:13 |
| 5.2° 阈值日志闩 | 转开水星（22.82°）再转回地球（0.00°），计数仍为 1 | 模拟器已验证 |
| 真机冷编译（强制 `gpuwarm=1`） | **152 557 ms**，期间 `am_anr = 0`、运行时未重启 | 真机已验证（BUG-0343 §12） |
| 真机默认策略 | 直接拒（`DeviceShaderWarmPolicy.isAllowed()==false`），每帧退回 CPU 光栅 | 真机已验证 |
| 退回 CPU 光栅代价 | 30 km 地球：`ST/t2Raster` 238–244 ms（≈3.7 fps） | 真机已验证 |

## 5. 未完成清单（按顺序推进）

| # | 任务 | 状态 | 判据 |
| --- | --- | --- | --- |
| P5-a | **预热剩余时间**可从适配层读出（无平台进度 API ⇒ 用"预估总时长 − 已过"外推） | ✅ 已完成 | `PlanetSurfaceShaderSurface.warmupRemainingSeconds()` + `SurfaceWarmupApproachLaw.remainingSeconds`（JVM 4 例） |
| P5-b | **接近段减速接线**：`ApproachCorridor.clampedStepAu` / `cappedStepTowardAim` 的 `timeToImpactSeconds` 由预热剩余时间现算 | ✅ 已完成 | 模拟器 A/B：224 km/s vs 312 km/s（2026-12-10 10:54） |
| P5-c | 目标半径 / 中心解析（`WarpTarget.id` → `Planet` / `Moon` 同名认领，系内局部中心 AU） | ✅ 已完成 | `SurfaceWarmupHost.corridorTimeToImpactSeconds`；认领不到回退 10 s，不猜 |
| P5-d | 双目标"先瞄准"的**时间记忆** | 不做 | 只有每目标贴图产物才需要；子任务未实现前无对象（设计 §3.4） |
| P6 | 资产包裁剪：阶梯素材（14 份 `planetSurfaceL*.glsl` + `CompileLadderScene.usda`）拆到 `debug` 专用模块 | ✅ 已完成 | 产品包 **6.65 MB → 1.80 MB**（−73%）；阶梯包 4.84 MB 只进 debug；`make-shader-ladder.py --check` 通过 |
| P6b | **release 打包缺陷**（自查发现）：`editor-asset` 是 `debugImplementation` ⇒ release 里五条着色器通路零材质 | ✅ 已修复（构建期已验证） | [BUG-0345](../bugs/BUG-0345-product-materials-missing-in-release-apk.md) · [修改报告](../changes/2026-12-10-release-asset-packaging.md)；`assembleRelease` 从 FAILED → SUCCESSFUL，release 包内 `editor-asset.bundle` 1 804 203 B、无阶梯包 |
| P8 | **O3 单次采样**：「高度 + 五类地貌 + 法线 + 细节」从 3 份内联压到 1 份（`debug 2` / `debug 29` / `debug 9` 共用） | ✅ 代码已落地，**效果待真机** | 产物 SPIR-V −4.5%（1 316 398 → 1 257 794 B）；桌面 `matc` 287 vs 290 s（不敏感）；`assembleDebug` + 单测全绿。见[修改报告](../changes/2026-12-10-surface-shader-inline-dedupe.md) |
| P9 | O5 按图层拆材质（地面 / 云 / 大气） | **暂缓** | §10.1 实测：云 1.3 s + 大气 0.55 s，拆开只省 ≈10% 编译；若做，目标应改为帧时间 |
| P7 | 真机验证（减速是否真能藏住、帧率是否被编译线程拖塌） | 待授权 | 每轮需开发人员明确「开始真机调试」 |
| O4 / O6 / O7 | 剩余优化：32 位哈希进产品（帧时间）/ 锚点相对坐标（低空 GPU）/ 按高度分档材质（远档） | 另一条线 | 见 perf §13.5；O3 已并入 P8 |

### 5.1 本轮（2026-12-10 第二轮）新增的实测读数

| 读数 | 值 | 证据 |
| --- | --- | --- |
| 减速生效 | `SURFACE-WARM: 接近段减速 目标=地球 剩余=200.3s T=80.0s 中心距=14167km` | logcat 10:53:40 |
| 减速效果 A/B（半角 20°、超巡 300 km/s） | 演习窗口开 **224 km/s**（≈ 17 793/80）；关 **312 km/s** | `status` 每 4 s 两读 |
| 进带后放行 | 中心距 14 167→13 815 km 期间 176 km/s；越过 13 706 km 立刻回 300 km/s、日志停止 | logcat 10:53:40–43 |
| 演习窗口调试口 | `adb shell setprop debug.spacetraveler.warmhold 300`（0 / 未设 = 关） | 模拟器 |

### 5.2 P6 / P6b 的读数（2026-12-10 第三轮）

| 读数 | 值 | 证据 |
| --- | --- | --- |
| 产品包体积 | **6 645 517 → 1 804 287 B**（−73%） | `editor-asset/build/spatial/bundle/editor-asset.bundle` |
| 阶梯包体积 | **4 844 270 B**（只在 debug 包里） | `ladder-asset/build/spatial/bundle/ladder-asset.bundle` |
| debug APK | 两份都在（1 804 229 + 4 844 111 B） | 解包 `app-debug.apk` |
| release APK | 只有产品包（1 804 203 B），APK 267 MB | 解包 `app-release-unsigned.apk` |
| release 构建 | `minifyReleaseWithR8` 从 FAILED → SUCCESSFUL（补 `-dontwarn`） | `:app:assembleRelease` |
| 阶梯生成物 | 14 份变体 + 场景 `--check` 全通过 | `make-shader-ladder.py --check` 退出码 0 |
| 预热耗时复测（新装包后**首次**启动） | **3 253 ms**（同进程只起一次后台线程） | logcat 11:27:18–21；首次冷启，非回归 |
| 预热耗时复测（同一安装**第二次**冷进程） | **623 ms** | logcat 11:28:49；与基线 492 ms 同量级，符合"页面缓存已热"的预期 |

### 5.3 P8（O3 单次采样）的读数（2026-12-10 第四轮）

| 读数 | 值 | 证据 |
| --- | --- | --- |
| 产品图内联份数（`psHeightM` / `psLfUnit` / `psLandDetail`） | 2 / 3 / 2 → **1 / 1 / 1** | `rg` 数调用点；未调用的 `psNormalAt` / `psLfMeters` 不参与编译 |
| 离线 `matc`（`Ladder32Full`，32 位全量） | **287 229 ms / 1 257 794 B**（改动前 290 536 ms / 1 316 398 B） | 同一机器、同一 `shader_sdk.db`，A/B 各一次 |
| 判读 | 产物 **−4.5%**、耗时 **−1.1%（噪声）** ⇒ **`matc` 不是 Adreno 编译的代理** | perf §13.8 |
| 构建与单测 | `assembleDebug` SUCCESSFUL；两份 bundle 守卫通过；`testDebugUnitTest` 全绿 | 2026-12-10 12:2x |


## 6. 关键常量与它们的依据（改之前先读注释）

| 常量 | 值 | 依据 |
| --- | --- | --- |
| `SurfaceWarmupTrigger.ALIGN_CONE_DEGREES` | 5.2° | 导航球指向环外沿 `NavSphereSpec.WARP_HINT_RING_DEGREES`（由测试钉住同值） |
| `SurfaceWarmupTrigger.SAME_HEMISPHERE_DEGREES` | 90° | 用户口径"夹角小于 90 度" |
| `SurfaceWarmupApproachLaw.HANDOVER_HALF_ANGLE_DEGREES` | 27.7° | `PortholeSpace.surfaceShellHandoverDeg()`：房间尺度推出的保角径上限 |
| `SurfaceWarmupApproachLaw.timeConstantSeconds` 上限 | 80 s | 4° 半角起藏 152 s 正好 80 s；再大会变成爬行 |
| `ApproachCorridor.TIME_TO_IMPACT_SECONDS` | 10 s | 任何一帧都还有 ≥10 s 才撞上（负责人 2026-11-18 拍板） |
| 着色器足迹下限 | 8 m | float32 在 `direction × 7.5e4` 上 ulp 0.66 m ⇒ 小于 5 m 会闪 |

## 7. 接线位置（下次直接跳这里，不要重新找）

| 要改什么 | 位置 |
| --- | --- |
| 触发判定每帧调用 | `PortholeEditorHost.updateNavSphere` 末尾（`~15038`） |
| 接近段限速调用 | `PortholeEditorHost` 系内超巡段（`~21064`，`ApproachCorridor.clampedStepAu`） |
| 预热状态位 / 后台线程 | `PlanetSurfaceShaderSurface.warmInBackground`（`~1470`） |
| 真机策略闸 | `DeviceShaderWarmPolicy`（同文件末尾） |
| 命令入口 | `spaceframe status/on/off`、`surface gpu`、`surface ladder` |

## 8. 纪律提醒（本任务的特殊点）

- **真机默认不开预热**（会冻渲染线程 / ANR，BUG-0343），所以减速在真机当前**空转**是**预期行为**，
  不是 bug；对照组用 `setprop debug.spacetraveler.gpuwarm 1`。
- 减速只改**限速斜率**，视界 / 触界降档 / 停靠闸全部照旧（`first-principles.mdc` §四）。
- 预热**只编一次**（`warmState` 原子位）；一旦 READY，本进程内所有行星都受益，不需要第二次。
