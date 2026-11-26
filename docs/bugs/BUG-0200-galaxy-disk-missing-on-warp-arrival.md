# BUG-0200：跃迁逼近星系时盘面不建（着色器路拿到贴片烘焙结果），并每帧空转摆位刷警告

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25（**已修复**：根因 A 是 `WarpApproachRig.prepare` 漏传 `withPlate`；根因 B 补 `isBuilt` 守卫 + 贴片回退） |
| 状态 | **已修复 · 模拟器已验证**（盘面建件与警告清零；帧画面未抽帧） |
| 复现次数 | **1**（2026-11-25 从母星系外跃迁回银河系，`WARP-APPROACH` 到 `galaxy:Milky Way`） |
| 影响模块 | `universe`（`GalaxyModelView` / `WarpApproachRig` / `GalaxyModelBake`）、`surface`（同型缺陷） |
| 回归锁 | 无 JVM 锁（平台实体 + 建件顺序）；判据 = `rg "着色器底盘路缺少参数"` 与 `rg "GALAXY-DISK: 实体没有变换组件"` 均为 0，见 §6 |
| 相关文档 | [ADR-0022](../architecture/)（着色器底盘）· [BUG-0118](BUG-0118-galaxy-disk-object-space-offset.md)（盘面几何）· [BUG-0199](BUG-0199-surface-textures-closed-after-release.md)（同轮发现的地表贴图缺陷） |

## 1. 现象

> **关键词**：`GALAXY-MODEL: 着色器底盘路缺少参数，盘面不建（只有星点）` /
> `GALAXY-DISK: 实体没有变换组件，摆位被跳过（底盘会停在原点）` / `图集 32x32` /
> `SURFACE-GPU: 实体没有变换组件，摆位被跳过（窗面会停在原点）`

**可观察的行为**（2026-11-25 23:08:19–23:08:23，模拟器）：

- 跃迁逼近 `galaxy:Milky Way` 时，烘焙日志是 `GALAXY-MODEL: 烘焙完成 … 32²=1236 ms`
  （**CPU 贴片路**的文案），紧接着建件日志 `WARP-APPROACH: 模型建件 … 图集 32x32`；
- 但模型视图同时打印 `GALAXY-MODEL: 着色器底盘路缺少参数，盘面不建（只有星点）`
  ⇒ 同一件模型里"视图走着色器路、烘焙却给了贴片"；
- 之后每帧空转摆位，20 行/s 的 `GALAXY-DISK: 实体没有变换组件，摆位被跳过` 共 **65 行**；
- 同一趟里 23:07:21 的 `chart:group/1014/g0` 走的是正常着色器路：
  `GALAXY-MODEL: 点云完成 …（底盘走着色器，不烘贴片）` + `GALAXY-DISK: 着色器底盘建件 61 ms`；
- 同型缺陷（窗面）：地球 23:19:29、火星 23:25:25 各一次
  `SURFACE-GPU: 实体没有变换组件，摆位被跳过（窗面会停在原点）`。

**不成立的行为**（排除误解）：

- 不是着色器材质不可用：同一进程 23:07 已经成功建过着色器底盘（61 ms）；
- 不是"星点也没了"：星点 6000 颗建件成功（`模型建件 6000 星 / 24000 顶点`）；
- 不是每帧重建：建件只发生一次，后续 65 行全部是**摆位**空转。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554` |
| 前置 | 组合根 `galaxyDiskUsesShader = true`（着色器材质探测通过）；从团外跃迁回银河系，目标是"没有内部结构"的终点星系 |
| 步骤 | 1. `target lock 太阳`（5.2 Mly）→ 满杆跃迁；<br>2. 等航点降档到 `galaxy:Milky Way`，观察 `WARP-APPROACH` 建件；<br>3. 读 `GALAXY-MODEL` / `GALAXY-DISK` 日志 |
| 触发概率 | 本次 1/1；是否与"上一颗星系刚走过着色器路"有关未验证 |

## 3. 根因

### 3.1 根因 A：**逼近台的烘焙入口漏了 `withPlate`**（2026-11-25 已定位）

`WarpApproachRig` 里有两处烘焙入口，只有一处带了开关：

```kotlin
// prepare(galaxyId) 的后台任务（真正的逼近烘焙在这里）
runCatching { GalaxyModelBake.bake(galaxyId) }            // ❌ 默认 withPlate = true
// 同文件另一个私有助手
GalaxyModelBake.bake(galaxyId, withPlate = bakesPlate)     // ✔ 只有这里带开关
```

`bake(galaxyId, withPlate = true)` ⇒ 走 CPU 贴片路 ⇒ `diskProperties == null`；
而视图按 `useShaderDisk = true` 建件 ⇒ 就是日志里的矛盾组合。
`GalaxyDepartureRig` 走的是带开关那一处，所以**出发**（23:07:21）正常、**逼近**（23:08:19）异常。
`WarpApproachRig.kt:272` 的私有 `bake()` 当时**没有任何调用点**（死代码），
这正是"两处开关同源"的设计被一次手写调用绕开的地方。

### 3.2 根因 B：未建成的实体仍每帧摆位、每帧打日志（明确）

`GalaxyModelView.placeAt`（约 125–130 行）无条件调用 `disk?.placeAt(...)`；
盘面没建出来时实体没有 `TransformComponent`，`placeAt` 只能每帧跳过一次并打一行警告。
同一写法也在 `PlanetSurfaceShaderSurface` 的窗面摆位上（本轮 2 行）。

**不变式（修好后必须成立）**：

> 着色器路拿不到 `diskProperties` 时，必须**二选一**：要么回退到贴片建出盘面，
> 要么明确失败一次（一行日志）并让 `placeAt` 对未建成实体静默；
> 任何"未建成实体"的摆位调用都不得产生逐帧日志。

## 4. 修复（2026-11-25 已实施）

1. **根因 A（真因）**：`WarpApproachRig.prepare` 改成调私有 `bake(galaxyId)`，
   即 `GalaxyModelBake.bake(galaxyId, withPlate = bakesPlate)`。现在"要不要烘贴片"
   **只有一处定义**，调用点不会再各写一份（此前漏掉的那一处就是本 bug）。
2. **根因 B**：`GalaxyModelView.placeAt` / `setExposure` / `setStretch` / `setVisible` /
   `ensureUniverseHosted` 全部改成 `disk?.takeIf { it.isBuilt }` 守卫，未建成时静默返回。
3. **防御（第二种故障形态）**：`GalaxyModelView.show` 在
   `useShaderDisk && diskProperties == null && plate != null` 时**回退到 CPU 贴片**并打一行
   "已回退"，不再"星点照画、盘面静默缺失"。
4. 窗面同型（`PlanetSurfaceShaderSurface`）改用 `missingTransformWarningReported` 去重，
   只报一次。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志（23:08:19–23:08:23） | 矛盾组合 + 65 行空转警告 + 1 行"缺少参数" | `模拟器已验证` |
| 画面后果 | 银河系盘面缺失（只剩星点），停靠期间同样缺失；视频待负责人看 | `未验证`（未抽帧） |
| **修复后（2026-11-26 00:18–00:20，团外 → 星系群 PGC 1014）** | `GALAXY-MODEL: 点云完成 …（底盘走着色器，不烘贴片）` + `GALAXY-DISK: 着色器底盘建件 50–70 ms（盘半径 3.0 m…）`；`着色器底盘路缺少参数` = **0 行**；`GALAXY-DISK: 实体没有变换组件` = **0 行** | `模拟器已验证` |
| **修复后（2026-11-26 00:18:05，返航锁定 `galaxy:Milky Way` 后的逼近烘焙）** | `GALAXY-MODEL: 点云完成 星系=galaxy:Milky Way 269 ms / 6000 星（底盘走着色器，不烘贴片）` + 同帧 `GALAXY-DISK: 着色器底盘建件 50 ms` | `模拟器已验证` |
| 画面后果（修复后） | 与 65 行警告同源的现象已消失；**帧画面未抽帧核对**（不属本轮复测范围） | `未验证` |
| 真机 | 无设备可接 | `未验证` |

## 6. 复测清单（每次编译后）

1. 跃迁逼近任意星系，日志必须出现 `点云完成`（着色器路）**或** `烘焙完成` + 成功建出盘面，
   不允许出现 `着色器底盘路缺少参数`；
2. `rg "实体没有变换组件，摆位被跳过"` 为 **0 行**（星系与窗面都算）；
3. 画面判据（人眼）：停靠/逼近时盘面可见，轴比与配方一致（见 BUG-0118 的 A/B 方法）。

## 7. 踩坑教训

1. **"缺少参数"不是无害降级**：它让盘面整件消失，而日志只打一行 W，容易被当噪声忽略；
2. **未建成实体上的每帧操作会放大成刷屏**：`placeAt` 这种每帧调用必须先判 `isBuilt`；
3. **两处开关同源是设计意图**（`gpu-dual-path.mdc`：只在组合根定一次），
   但"同源"必须体现在**只有一个调用点**：本 bug 就是有人手写了一次 `bake(galaxyId)`
   绕开了带开关的助手，而那个助手当时还没有调用点（死代码）。
   **新增开关后要把绕过它的路径删掉**，否则下一个调用点还会漏。

**如果只能留一句**：建件失败要**回退或明确失败一次**，不许每帧空转。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 团外 → 银河系，`WARP-APPROACH` 建件 | 以往取证只看"盘面画出来没有"，没有对照烘焙路文案与视图路是否一致；`placeAt` 空转也没进判据 | 首次抓到"着色器视图 + 贴片烘焙"的矛盾组合 |
| 2 | 2026-11-26 | 模拟器 | 修复后同形态：团外 → PGC 1014 / 返航锁定 `galaxy:Milky Way` | 上次的候选是"装机包与源码不一致"，被本次静态定位否定：真因是 `prepare()` 里那一次手写 `bake(galaxyId)` 绕开了 `withPlate = bakesPlate` | **未复现**：两次逼近都是 `点云完成（底盘走着色器，不烘贴片）` + `着色器底盘建件`；空转警告 0 行 |
