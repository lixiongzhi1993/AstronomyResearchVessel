# 性能预算与瓶颈判读

- 来源：官方 agent-vault 6.1
  - `documentation/spatial-sdk_performance-&-debugging_performance-optimization.md`
  - `documentation/spatial-sdk_performance-&-debugging_troubleshoot-common-bottlenecks-and-issues.md`
  - `documentation/spatial-sdk_performance-&-debugging_retrieve-and-analyze-traces.md`
  - `experience/checklists/*`
- 档位：**官方文档（未实测）**。这些是**设计上限**，不是在 Space Pro 上量出来的数字。
  > 按 `shared-knowledge-base.mdc`：性能预算必须在目标设备实测，
  > 官方数字只能当"起步假设"，不能写进验收指标。

---

## 1. 硬数字（官方建议值）

### 1.1 几何与绘制

| 指标 | 上限 | 原文口径 |
| --- | --- | --- |
| 单个空间容器的三角面总数 | **Shared Space：175 000**<br>**Full Space：350 000** | 《性能优化》"面数过多" |
| 整个场景模型面数 | **不超过 350 000** | 《排查常见性能瓶颈》 |
| DrawCall | **Shared Space ≤ 80**<br>**Full Space ≤ 90** | 同上 |
| 蒙皮网格模型数量 | 整场景**不超过 15 个** | 《性能优化》"物体过多" |

> 两个 350 000 是同一个数但口径不同（一个按"单容器"、一个按"整场景"），
> **取更严的那个**：Full Space 下按整场景 350k 控制。

### 1.2 模型本身

| 指标 | 建议 |
| --- | --- |
| 单个模型骨骼数 | **≤ 72** |
| 每个顶点受影响的骨骼权重 | **≤ 4** |

### 1.3 显存 / 纹理

| 项 | 数值 |
| --- | --- |
| 纹理内存公式 | `宽 × 高 × 通道数 × 每通道字节` |
| 512 × 512 | 约 **1 MB**（适合次要物体） |
| 2048 × 2048 | 约 **16 MB**（适合前景主体） |
| 压缩格式 | 用硬件支持的 **ASTC / ETC2** |

### 1.4 场景复杂度三档（用来给自己定位）

| | 低复杂度 | 中复杂度 | 高复杂度 |
| --- | --- | --- | --- |
| 空间结构 | 单房间 | 多房间组合 | 开放空间 |
| 模型数量 | ≤ 20 | 20–50 | 50+ |
| 三角面（每眼） | ≤ 100 000 | 100 000–200 000 | 200 000–300 000 |
| 纹理资源总量 | ≤ 32 MB | ≤ 100 MB | ≥ 150 MB |
| 光照 | 1 个动态光源 | 1–2 个动态光源（含局部阴影） | 1 个动态光源 |
| 活跃角色 | ≤ 1 | 1–3 | 1–3 |
| 交互扩展空间 | 充足 | 有限 | 极小（接近设备极限） |

### 1.5 GPU / CPU 负载归属（用来判断该优化谁）

| 因素 | GPU 影响 | CPU 影响 |
| --- | --- | --- |
| 模型数量 | 中 | 低 |
| 三角面数 | **极高** | 无 |
| 纹理尺寸 | 高 | 无 |
| 光照与阴影 | 高 | 低 |
| 动态渲染 | 中 | 中 |
| 物理模拟 | **无** | **高** |
| 3D 交互 | 低 | **高** |

---

## 2. 判读顺序（官方要求的三步）

### 第一步：先比两个帧率

```
APP FPS   ←→   SPR FPS   （SPR = com.pico.spatial.runtime 进程）
```

| 现象 | 结论 | 感知 |
| --- | --- | --- |
| APP 低、SPR 满速（90） | **应用侧瓶颈** | Shared：只有本应用卡；Full：全屏都卡（因为它是唯一内容源） |
| 两者相等且都低 | **引擎侧瓶颈**（CPU 或 GPU） | Shared 与 Full 都全屏卡 |
| APP 更低、SPR 也低 | 两者叠加 | 最复杂；先修引擎到 90，再修应用 |

> 官方明确：**`APP FPS < SPR FPS` 本身不证明因果方向**。
> 必须先找到"最早变慢的那一段"，再判断是应用交得晚（引擎在 `waitForCommands` 等）
> 还是引擎自己慢（应用在等引擎消费）。

### 第二步：把干扰项排掉（否则测到的是假数）

| 干扰 | 官方原文 | 处理 |
| --- | --- | --- |
| 非焦点窗口被限流 | 高负载时系统主动降低**非焦点 WindowContainer** 的帧率 | 测哪个窗口就让它处于焦点 |
| 引擎省电模式 | HMD 几乎静止 + 无交互输入 + 无内容更新 → 引擎进低帧率模式 | 真机调试**不要**同时凑齐这三条 |
| 多应用干扰 | Shared Space 下别的应用也在占引擎 | 只跑单个应用再测 |

### 第三步：定位具体瓶颈类型

| 类型 | 现象 | 典型原因 | 方向 |
| --- | --- | --- | --- |
| 应用侧单帧过重 | APP 低 / SPR 满 | 动画、物理、VFX、锁、同步加载挤在一条主线程路径 | 见 [04](04-official-experience.md) §2 |
| 引擎 CPU | 引擎 CPU 阶段长、GPU 空转 | 2D：文字转贴图多、复杂矢量、`ViewAttachment`/`3D-Effect View` 过多<br>3D：大量未实例化 Mesh、重复材质 | 合批、实例化、减附件 |
| 引擎 GPU | 引擎 GPU 长、下一帧 CPU 被堵 | 2D：毛玻璃、半透明特效（后处理 Pass + Overdraw + 带宽）<br>3D：模型/三角面/纹理/光源阴影过多 | 见 §1 预算 |

---

## 3. Trace 名称速查（诊断时按名字找 Slice / Counter）

### 3.1 应用进程

| 类别 | Trace 名 | 含义 |
| --- | --- | --- |
| 初始化 | `Spatial_App_Initialize` | SDK 初始化全流程 |
| 帧 | `Choreographer#beginSpatialFrame` / `Choreographer#endSpatialFrame` | 一帧的开始 / 结束 |
| 帧 | `3d_ec` | 3D 内容刷新 |
| 帧 | `System_Update` / `System_Update: {类名}` | 所有 `System.update()` / 某个自定义 System |
| 帧 | `frameRate` | 应用最近一秒帧率 |
| 资源加载（仅 UI 线程） | `LoadEntity: {name}` / `LoadEntity_Asset: {name}` / `LoadAsset: {name}` / `LoadMesh: {name}` / `LoadTexture: {name}` | **只在主线程加载才会出现** → 出现即说明阻塞了主线程 |
| 资源计数 | `assetBundleCount` / `meshResourceCount` / `textureResourceCount` / `animationResourceCount` / `physicsMaterialResourceCount` / `shapeResourceCount` / `videoMaterialCount` / `shaderGraphMaterialCount` | Counter |
| 特性计数 | `transformComponentCount` / `modelComponentCount` / `collisionComponentCount` / `rigidBodyComponentCount` / `pointLightComponentCount` / `spotLightComponentCount` / `directionalLightComponentCount` / `portalComponentCount` / `portalWorldComponentCount` / `portalCrossingComponentCount` / `particleComponentCount` / `groundShadowComponentCount` 等 | Counter |
| 丢帧 | **`frameDrop`** | 每掉一次 +1（只在 Perfetto 里看得到，Android Studio Profiler 不显示 Counter） |
| 2D | `CPU Utilization` / `GPU Utilization` / `Effect_*Count`（3DClip / 3DRS / 3DView / GlassEffect / MeshRoundCorner / Tooltip / TotalEffects）/ `Translucent UI Mesh Nums` | 2D 渲染成本 |

### 3.2 引擎进程 `com.pico.spatial.runtime`

| Trace 名 | 含义 |
| --- | --- |
| `frameRate` | **引擎渲染帧率**（判读第一项） |
| `Draw Call Count` / `3D Mesh Draw Call Count` / `Particle Draw Call Count` / `Shadow Draw Call Count` | 绘制调用数（分来源） |
| `Triangle Count` / `3D Mesh Triangle Count` / `Particle Triangle Count` / `Shadow Triangle Count` | 三角面（分来源） |
| `Vertex Count` + 三个分项 | 顶点数 |
| `Visible Lights` / `Visible Directional Lights` / `Visible Point Lights` / `Visible Spot Lights` | 可见光源 |
| `Mesh Memory` / `Scene Graph Memory` / `Texture2D Memory` | 内存占用 |
| `Skeletal Animation Count` | 正在播放的骨骼动画数 |

> 引擎进程的计数是**当前系统所有进程的总和**。
> Shared Space 下要算"我这个容器占多少"，用**容器启动前后的差值**。

### 3.3 需要额外开启的统计

`animation*` / `geometry*` / `lighting*` / `material*` / `physics*` / `texture*` / `totalEntities`
这一组**耗时较长**，只有 Perfetto 配置里勾了 **`spatial.debug`** 才出现，
官方提醒这会影响实时性能，**只在必要时开**。

### 3.4 工具链

| 工具 | 用途 |
| --- | --- |
| **PICO Spatial Profiler** | 基于 Perfetto 定制。能把引擎每帧按 `Frame`/`CPUTime`/`GPUTime` 重组（SpatialFrames），并自动标出晚帧/丢帧/过早帧 |
| 快速诊断 CLI | `perf live run -app <package>`；指标含 App FPS / App CPU / Sys FPS / Sys CPU / GPU / GPU Freq / GPU Temp |
| 前置 | 让 App FPS 正确显示需先执行 **`adb shell setprop debug.sprt.fps.log 1`** |
| Android Studio Profiler | 看 Slice；**不显示 Counter** |
| Perfetto UI | 看 Slice + Counter（`frameDrop`、各项 Count 都只有这里有） |

Profiler 的 Bottlenecks 轨道会给出的八类异常：`Heavy Draw Calls`、`Complex 3D Geometry`、
`Busy Particles Update`、`Complex Lighting`、`Heavy 3D Content`、`Too Many View Attachments`、
`Too Many 2D Effect Views`、`Heavy Frame Job`、`Heavy System Update`。

---

## 4. 冷启动与 ANR 的官方口径

| 项 | 官方数字 / 说法 |
| --- | --- |
| 卡顿可感知阈值 | 超过 **100 ms** 就明显 |
| ANR 阈值 | 超过 **5 s** |
| 主线程热点 | `System.update`、`SpatialView` 的 `initial` / `update` 块都跑在主线程 |
| 不要做 | 在这些块里**同步加载 3D 资产**（往往几十毫秒起步）、每帧新建对象 |
| 建议 | 用 `remember` 提前拿 Entity，别每次 update 去查；用 `EntityQueryCondition.hasComponent()` |
| 异步 API | 支持资产的异步路径如 `Entity.loadSuspend`；`AssetBundle` 用异步加载 |
| 冷启动 | 只加载默认容器所需资产；复杂场景先给 splash 而不是黑屏 |

---

## 5. 对本项目的结论

| # | 官方数字 / 结论 | 我们的现状 | 判断 |
| --- | --- | --- | --- |
| 1 | Full Space 三角面 ≤ 350 000 | 星点球壳 + 恒星三层 + 天球 + 地表 chunk | **需要真机量**。程序化球壳与地表分块最容易超——`TerrainMeshBudgetProbe` 就是为这个建的 |
| 2 | DrawCall Full ≤ 90 | 恒星三层（光球 + 日冕批次 + 日珥批次）+ 星点 + 天体 impostor + 舱壁 | 结构上是"少而大"的几批，方向正确；但**日珥是 3 块板，星体也是多块**，数量要数清 |
| 3 | 纹理 2048² ≈ 16 MB | KB C24：ESO 银河全景 2048×1024 解码成 ARGB_8888 | **2048×1024 的 ARGB_8888 ≈ 8 MB**；KB C30 记的"4K 银河带 33 MB / 含 mipmap 43 MB"是 4K 版本。**用 2K 版能省一半以上** |
| 4 | 引擎会降非焦点窗口帧率 | 我们做多窗口（评分硬指标） | 多窗口性能对比必须锁定焦点，否则数据无效 |
| 5 | `frameDrop` 只在 Perfetto 里可见 | 目前只看 logcat | 真机阶段要接 PICO Spatial Profiler，不能只靠日志 |
| 6 | `adb shell setprop debug.sprt.fps.log 1` | 未用过 | **真机第一件事就是开它**，否则拿不到 App FPS |
| 7 | 引擎计数是全系统总和 | — | 测我们自己的开销要用"容器启动前后差值" |
| 8 | `spatial.debug` 会拖慢实时性能 | — | 只在抓 Trace 时开，别长期开着 |
