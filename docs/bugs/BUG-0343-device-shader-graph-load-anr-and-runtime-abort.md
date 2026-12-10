# BUG-0343：真机加载行星表面着色器图 → 主线程 ANR，或后台线程把 XR 运行时着色器编译器 OOM 打死

- 发现：2026-12-10 真机（PICO Space Pro `PB3110MGLB140225B`，Spatial Runtime `6.3.0-rls.2026112601`）
- 所属模块：`surface/adapter`（`PlanetSurfaceShaderSurface`）、`porthole`（圆面 / 窗面建件）、`content`（Stage 装配）
- 与 [BUG-0342](BUG-0342-disc-atlas-baked-on-main-thread-anr.md) 的关系：**同一失效类别**（主线程同步建资源），
  但 0342 是 CPU 烘图集、本条是**平台侧着色器编译**；0342 的修复（占位 + 后台补全）在本条上**反而更糟**，
  所以必须单独建档，且**不能**照搬"挪到后台线程"的结论。
- 档位：根因 `真机已验证`（两条线程路径各有一次完整取证 + 一次决定性 A/B，见 §9）；**未修复**，当前用策略闸临时关掉。
- **性质（2026-12-10 §9 改判）：不是平台缺陷，是我们的着色器图超出本机编译器能力**（`uvec2` 64 位模拟命中 115 处）。

## 1. 现象

| 关键词 | 形态 |
| --- | --- |
| 应用无响应 / `am_anr` / `Input dispatching timed out` | 主线程路径的表现 |
| 整个画面回到系统桌面 / 应用与 `com.pico.spatial.runtime` 一起重启 | 后台线程路径的表现 |
| `SURFACE-GPU: 材质预热开始` 之后再无任何日志 | 后台线程卡在 `loadFromAssetBundle` 里 |
| dropbox `SYSTEM_TOMBSTONE`，`Cmdline: com.pico.spatial.runtime`，`name: Slow[0..5]`，`signal 6 (SIGABRT)`，栈在 `libllvm-qgl.so` → `operator new` → `std::__terminate` | 平台着色器编译器分配失败 |

**不成立的行为**（排除误解）：

- 不是我们的进程 OOM：崩溃进程是 `com.pico.spatial.runtime`，我们的 `PSS` 当时 424 MB、`RSS` 672 MB（`res` 读数），远低于设备上限；
- 不是 GPU hang：dropbox 那条是 `SYSTEM_TOMBSTONE`（CPU 侧 `SIGABRT`），与 05:22:36 的 `GPU_NO_RETIRE`（见 [BUG-0344](BUG-0344-egress-gpu-no-retire.md)）是两回事；
- 不是"预热没开始"：`SURFACE-GPU: 材质预热开始 path=PlanetSurfaceScene/Root/PlanetSurface/PlanetSurfaceMaterial 线程=ST-T1-MaterialWarm` 明确出现过。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro，debug APK，**无线** adb（`192.168.31.124:8020`） |
| 前置 | 冷启动进入舱内 Stage（`am start --ez com.spacetraveler.extra.OPEN_STAGE true`） |
| 步骤 A（主线程） | `land 200000 3` → 帧回调 `ensureSkyDisc` → `PlanetSurfaceShaderSurface.show` → `loadFromAssetBundle` |
| 步骤 B（后台线程） | 舱内装配期 `PlanetSurfaceShaderSurface.warmInBackground` → 后台线程 `loadFromAssetBundle` |
| 频率 | **必现**（同一进程里只有"第一次成功编译"这一次机会；但本次三次尝试都没有成功过一次） |

## 3. 根因

`ShaderGraphMaterial.loadFromAssetBundle` 会触发平台把着色器图编译成 Adreno 的目标码，这一步发生在
`com.pico.spatial.runtime` 的着色器编译线程（tombstone 里的 `Slow[N]`）上：

| 路径 | 实测结果 |
| --- | --- |
| 主线程调用 | 主线程被按住 5–6 s ⇒ `Input dispatching timed out`，ANR |
| 后台线程调用（预热） | 33 s 后 `SIGABRT`：`libllvm-qgl.so` 里 `operator new` 抛出、`std::__terminate` ⇒ **整个 XR 运行时与所有应用一起重启** |

后台线程那条的 dropbox 原文（2026-12-10 05:12:32，`pid: 26180`）：

```
Cmdline: com.pico.spatial.runtime
pid: 26180, tid: 26420, name: Slow[5]  >>> com.pico.spatial.runtime <<<
signal 6 (SIGABRT), code -1 (SI_QUEUE)
  #06 ... libc++.so (operator new(unsigned long)+124)
  #07 ... libllvm-qgl.so (...+24)
  #08 ... libllvm-qgl.so (...+64)
  #09 ... libllvm-qgl.so (...+48)
  #04 ... libc++.so (__cxxabiv1::failed_throw ...)
```

05:00:42 / 05:14:22 两次同栈，只是外层帧停在 `scudo_malloc` —— **同一处分配失败**。

**结论**：这条材质图（20+ 参数端口 + 大量数学）在本机 Spatial Runtime 6.3.0 上编译不起来，
与"从哪个线程调"无关；换个线程只改变"谁先撑不住"。

## 4. 修复（临时降级，非最终解）

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 真机默认**不加载**着色器图材质；`show()` 在材质未就绪时直接放弃本帧（退回 CPU 窗面 / 球面代理） | `PlanetSurfaceShaderSurface.show` |
| 2 | 预热收敛成**一次、单线程**，并把"真机禁用"做成显式策略（可用 `setprop debug.spacetraveler.gpuwarm 1` 打开做对照） | `PlanetSurfaceShaderSurface.warmInBackground` / `DeviceShaderWarmPolicy` |
| 3 | 舱内装配期不再把预热挂在 `Dispatchers.IO` 协程上（原生调用不可取消，协程取消会让状态位卡在"进行中"） | `UniverseStage` |

**不变式**（可断言）：

> 帧回调路径上永远不存在"第一次编译着色器图"这件事；
> 材质没就绪时，本帧必须给出可画的降级物（CPU 窗面 / 球面代理），不得空等、不得空场景。

**代价（必须写清）**：真机上 GPU 圆面 / GPU 窗面全部退回 CPU 路径，近距离天体帧率 4–8 fps
（`perf report`：`systemCruise` 256 ms + `cruiseSurfaceBand` 250 ms + `t2Raster` 242 ms）。这是**已知代价**，不是回归。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 主线程路径 | `am_anr` 事件 + `/data/anr` 主线程栈停在 `loadFromAssetBundle` | `真机已验证` |
| 后台线程路径 | 三次 `SYSTEM_TOMBSTONE`（05:00:42 / 05:12:32 / 05:14:22）全在 `libllvm-qgl.so` + `operator new` | `真机已验证` |
| 策略闸 | 关掉后连续运行 40 分钟、多次 `land` / `tier` / `music`，`am_anr` 0 次、无新 tombstone | `真机已验证` |
| 日志 | `SURFACE-GPU: 真机不预热着色器图（会冻住渲染线程 -> 运行时重启），本帧退回 CPU/球面代理` | `真机已验证` |
| 编译阶梯（§10） | 32 位混洗两档 37.4 s / 41.2 s 均成功；`umulExtended` 档 ≥7 min 不返回 | `真机已验证` |

## 6. 复测清单（每次编译后）

1. `adb -s <IP:8020> logcat -d -b events | Select-String am_anr` 无新增；
2. `adb -s <IP:8020> shell "dumpsys dropbox | tail -n 20"` 无新的 `SYSTEM_TOMBSTONE`（时间点对得上本次会话）；
3. `land 200000 3` 后 `perf report` 里 `terrain` / `flight` 有数字、进程存活、画面有降级物；
4. 想验"能不能编译"时**才**打开 `setprop debug.spacetraveler.gpuwarm 1`，并且**单独一次会话**做，
   不要和别的测量混在一起（它会把运行时带崩）。

## 7. 复现历史

| # | 日期 | 环境 | 触发 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 05:00 | 真机 | 主线程 `ensureSkyDisc` | —（首次建档） | 主线程 ANR |
| 2 | 2026-12-10 05:12 | 真机 | 后台预热 | 以为"挪到后台就安全" | 运行时 `SIGABRT`（LLVM `bad_alloc`） |
| 3 | 2026-12-10 05:14 | 真机 | 后台预热（复验） | 同上 | 同栈，`scudo_malloc` |

## 8. 踩坑教训

- "把重活挪到后台线程"是**经验法则**，不是定理：本例里后台线程只是把"我们的 ANR"换成"平台的崩溃"，
  用户看到的结果更差（整个 XR 运行时重启）。
- 平台侧崩溃要看 `dropbox` 的 `SYSTEM_TOMBSTONE`，`logcat` 里是**空的** ——
  这次如果没有翻 dropbox，就会误判成"应用自己退出了"。
- 别在同一轮里既做预热试验又做帧率采集：运行时一重启，之前所有样本都作废。

如果只能留一句：**平台编译器扛不住这张材质图时，任何线程位置都救不了，只能退回 CPU 路径并明确写清代价。**

---

## 9. 对照实验（2026-12-10，决定性 A/B）

为了分清"平台编译不了这张图"与"后台线程不能调"，加了一个**只改输入**的对照口：
`setprop debug.spacetraveler.shaderpath <bundle 内路径>`（见 `DeviceShaderWarmPolicy.probePath`）。
同一个后台线程（`ST-T1-MaterialWarm`）、同一份 bundle、同一台设备，只换材质：

| # | 材质 | 图规模 | 结果 |
| --- | --- | --- | --- |
| 1 | `ProbeScene/Root/ProbePlane/ProbeMaterial`（常量色） | 极简 | **78 ms 完成**，进程存活 |
| 2 | `PlanetSurfaceScene/Root/PlanetSurfaceLite/PlanetSurfaceLiteMaterial` | 152 646 B / 3 083 行 / 45 处 `uvec2` | **40 639 ms 完成**（超过 40 s），随后帧循环停摆（`status` 回 `本次未在 1800 ms 内执行`） |
| 3 | `PlanetSurfaceScene/Root/PlanetSurface/PlanetSurfaceMaterial` | 200 632 B / 3 797 行 / 115 处 `uvec2` | **编译失败**：平台 `libllvm-qgl.so` `bad_alloc` → 运行时 `SIGABRT`（§3） |

**结论（三条，都可复现）**：

1. **不是"后台线程不能调"**：同一线程加载小材质 78 ms 正常返回。
2. **不是"平台完全不能编译着色器图"**：常量色图正常。
3. **是这张图的规模与形态超出本机着色器编译器**：`uvec2` 64 位模拟的命中数是
   115（Full）/ 45（Lite），与 KB 05 `C73`（"真机版 64 位 `uvec2` 模拟爆编译器"）完全一致；
   Lite 少了 70 处就已经从"编译失败"变成"40 s 编译成功"。

**因此 `BUG-0343` 的性质改判**：

| 项 | 改判前 | 改判后 |
| --- | --- | --- |
| 责任归属 | 疑似平台缺陷 | **我们的着色器图过重**（平台在其能力边界内正常工作） |
| 可绕过的方向 | 只能退回 CPU | ① 去掉/减少 `uvec2` 64 位模拟（优先，C73 已指出这是真机雷区）；② 拆成多份小材质；③ 改用顶点/参数通道把整数哈希搬到 CPU |

**仍未验证**：去掉 `uvec2` 之后 Full 版能不能在 5 s 内编译完成（这是下一步实验，
需要改 `planetSurface.glsl` 的哈希实现，属于算法改动，要单独一轮）。

> **⚠️ 上述第 3 条归因已被 §10 的实测推翻**（"`uvec2` 命中数决定编译时间"不成立）。
> §9 的三行读数仍然有效，但它们之间的差不是 `uvec2` 造成的。

---

## 10. 修正实验（2026-12-10 06:21，编译阶梯）：`uvec2` 数量不是主因

§9 的推断依赖"只差 `uvec2` 数量"这个前提，而三份材质其实同时差着**别的变量**。
所以造了三份**只改哈希实现**的材质（节点图逐字相同，`make-shader-ladder.py` 机械派生，
场景 `CompileLadderScene`），用 `surface ladder` 在同一进程、同一后台线程依次加载：

| 档 | 内容 | 编译耗时 | 结论 |
| --- | --- | --- | --- |
| L1 | 32 位混洗，27 八度，**0 处** 64 位模拟 | **37 430 ms** | 去掉 `uvec2` 只省 10% |
| L2 | 32 位混洗，36 八度，**0 处** 64 位模拟 | **41 165 ms** | 与 Lite（45 处 / 40 639 ms）**基本相同** |
| L3 | 64 位 + `umulExtended`，36 八度 | **≥7 分钟未返回** | ES 3.1 路线在本机不可用 |

**改判（第二次）**：

| 项 | §9 的推断 | §10 实测 |
| --- | --- | --- |
| 编译时间的主因 | `uvec2` 64 位模拟的命中数 | **整套程序化噪声链的规模**（函数内联 + 循环展开 + 图优化） |
| 八度数的影响 | 假定线性 | 弱因子：27 → 36 八度只 +10% |
| 去掉 `uvec2` 能否救编译 | 预期能（<5 s） | **不能**（仍 37–41 s） |
| 能否救逐像素 ALU | 能 | **仍能**（与本节无关，见 `docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` §2） |

所以 `BUG-0343` 的**责任归属不变**（是我们的图过重，不是平台缺陷），
但**修复方向要改**：不能靠"换哈希宽度"降低编译时间，只能靠
**拆材质 / 删功能分区 / 换承载形态**。下一步的量法见可行性文档 §9.5。

> 证据：`artifacts/device-logs/20261210-061911-shader-compile-ladder/host-logcat.log`，筛 `SHADER-LADDER`。

---

## 11. 分区实验（2026-12-10 06:42–06:57，真机）：35 s 全在**法线**上

§10 只证明"与哈希无关"，没有指出成本落在哪一段。§11 用同一套阶梯，把 4105 行的
`planetSurface` 按"函数体走多远"切成 11 档（每档只改 `sourceFile`，**且每档都是新的
GLSL ⇒ 都是冷编译**，见 C102 的缓存陷阱）：

| 档 | 内容 | 冷编译 |
| --- | --- | --- |
| L0-skeleton | 只算种子就 `return`，其余 4105 行**留着但不调用** | 872 ms |
| L1-height-only | 只调一次 `psHeightM`（九段 36 八度） | 1 211 ms |
| L2-lf-only | 只调一次 `psLfMeters`（五类地貌） | 2 941 ms |
| L3-dem-normal | 只调 `psDemNormalAt` | 700 ms |
| **L4-normal-fn** | 只调 `psNormalAt`（内部 4× 高度 + 4× 地貌） | **12 328 ms** |
| **L5-normal** | 主体算完高度 + 法线就早退 | **34 880 ms** |
| L6-albedo | 再加 `psBiome` + 反照率 | 37 003 ms |
| L7-terrain | 地形链走完（到受光） | 38 172 ms |
| L8-haze-only | 只调临边大气 | 553 ms |
| L9-clouds-only | 只调 `psApplyCloudDecks`（体积云） | 1 346 ms |
| L10-no-cloud | 全量减云（水面分支也走完） | 42 124 ms |

**三条结论**：

1. **未调用的代码不参与编译**：4105 行全留着、只调种子 = 872 ms。所以"文件大"不是原因。
2. **云 / 大气 / 哈希都不是主因**：云 1.3 s、大气 0.55 s、32 位 vs 64 位只差 10%。
3. **主因是"同一棵子树被内联成多份"**：`psNormalAt` 一份就把 4 份高度 + 4 份地貌内联进来
   （12.3 s）；主体里再算一次高度（共 5–6 份）→ **34.9 s**。
   1 份 2.9 s → 4 份 12.3 s → 6 份 34.9 s，**边际成本在涨（超线性）**。

### 11.1 修复方向（都改画面，待拍板）

见 `docs/perf/2026-12-10-planet-surface-shader-gpu-feasibility.md` §10.4 / §11：
N1 法线改用一次高度求值 + `dFdx/dFdy`；N2 前向 2 差分；N3 高度 + 地貌 + 法线合成单函数；
N4 高度/法线烘成贴图。**拆功能材质（云 / 地貌 / 大气各一份）已被实测否掉**。

### 11.2 顺带确认的两件事

- **32 位改造后不再 OOM**：`L10-no-cloud`（等价产品规模的 32 位版）42 s 编完、原生堆稳定
  在 30 MB，未出现 §3 的 `bad_alloc`。⇒ §3 的崩溃是 64 位模拟的代码体积撑爆原生堆，
  已随 32 位改造消失；剩下的只是**慢**。
- **编译在后台线程不冻主线程**：整轮阶梯期间调试指令通道照常回包（`surface ladder` 的
  回执与后续 `logcat` 都能拿到）。

> 证据：`artifacts/device-logs/20261210-0642-surface-partition-ladder/host-logcat.log`
> （`SHADER-LADDER` 前缀，含 `start` / `done … 用时=Nms`）。

## 12. 复测：N1 之后（2026-12-10 07:24–07:37，真机）

§11 的 N1（法线改用一次高度求值 + 屏幕空间导数 `dFdx/dFdy`）合入、装到真机（APK 07:10 构建 /
07:12 安装）之后，重测了一轮。**判据是产品窗面，不是阶梯**。

| 项 | 读数 | 证据 |
| --- | --- | --- |
| GPU 判据门 | 30 km 高度、地球：足迹 **108.9 m** ≥ 64 m、`GPU参数=有`、`GPU=未建` | `surface gpu` |
| 默认策略 | `DeviceShaderWarmPolicy` 真机默认拒 ⇒ 每帧退回 CPU 光栅，`warmInBackground` 直接 `false` | 无 `材质预热开始` |
| 强制打开（`setprop debug.spacetraveler.gpuwarm 1` + 重启进程） | `材质预热开始` 07:32:44.595 → `材质预热完成 用时=152557ms` 07:35:17.153（线程 `ST-T1-MaterialWarm`） | `artifacts/device-logs/20261210-072442-n1-normal-visual/device-log-combined.log` |
| 期间失效 | `am_anr` / `am_crash` / 非我方 `am_kill` **= 0**；`com.pico.spatial.runtime` 未重启 | 同上（`logcat -b events`） |
| 同一材质的阶梯读数 | **19 585 ms**（`L12-32bit-full`，同机，作为阶梯**最后一档**） | `artifacts/device-logs/20261210-061911-shader-compile-ladder` |
| 退回 CPU 光栅的代价 | 30 km 地球：`FRAME 间隔=267 ms 帧体=265 ms`，`ST/t2Raster` **238–244 ms**（≈3.7 fps） | `.../host-logcat.log` 07:29–07:30 |
| 主循环本体 | `perf report`：56.0 fps / 帧体 11.1 ms（HUD 收起）；45.6 fps / 12.3 ms（HUD 打开，`updateHud` 0.73 → 1.26 ms） | 同上 |

**结论（三条）**：

1. **§3 的两种失效在 N1 之后都没有再出现**：2.5 分钟的加载全程，应用与 XR 运行时都活着，
   主循环照常出帧。⇒ N1 之后这条路径不再是"必崩"，只是"太久"。
2. **152.6 s 与 19.5 s 不是同一口径**，不能互相换算。两者至少差在两个变量上：
   ① **哈希宽度** —— 产品 `planetSurface.glsl` 仍是 64 位 `uvec2` 模拟（115 处），
   阶梯最后一档 `Ladder32Full` 是 **32 位**变体；② **进程上下文** —— 阶梯是同一进程里
   依次编过 11 份相关材质之后的读数，产品路径是这个进程里**第一次**编这份材质。
   哪一个占大头**未验证**（§9 量到的「32 位只快 10%」是 N1 之前、且同样是阶梯尾部读数）。
   ⇒ **§11 的「41 s → 19.5 s」只能证明 N1 减少了内联份数，不能当产品路径的冷编译成本。**
3. **产品窗面仍未接管**：预热完成后没有再观察到 `GPU 窗面已接管` —— 当时舷窗处于
   `墙=悬浮`（[BUG-0279](BUG-0279-porthole-stuck-detached-after-rescan.md) 第 4 次复现）、
   `画=0`，窗面根本没在画，所以"预热完成后建件能不能成功"**仍未验证**。

**下一步（按代价排序）**：

1. 把 32 位哈希改造（`docs/perf/...-feasibility.md` §6 阶段 1）**真正落到产品材质**，
   再用"干净进程、只加载产品材质"的口径量一次冷编译 —— 这是唯一能把上面两个变量拆开的实验；
2. 目标是把产品材质的冷编译压到 20 s 以内、并在**第一帧之前**完成加载（现在是
   `UniverseStage` 的 `LaunchedEffect` 里起预热，那时帧循环已经在跑）；
3. 修 [BUG-0279](BUG-0279-porthole-stuck-detached-after-rescan.md) 的悬浮窗，否则舷窗不在视野里时
   无法判断 GPU 窗面是否建成。

> 本轮结束时 `debug.spacetraveler.gpuwarm` 已复位为 `0`（设备恢复默认策略）。
