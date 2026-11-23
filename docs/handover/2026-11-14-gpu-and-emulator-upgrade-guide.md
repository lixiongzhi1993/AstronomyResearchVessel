# PICO Spatial 6.2 模拟器 GPU 能力报告 + 升级说明（跨项目复制版）

- 快照日期：**2026-11-14**
- 适用版本：PICO Emulator **6.2.1 (build 2611101711)**、平台 runtime **6.2.0.x**、Android 16 / API 36、Spatial SDK BOM **6.2.8**（Kotlin 侧）、Spatial Tools **6.2.2**（asset bundle 侧）
- 用途：把一个旧项目的模拟器从 6.1.0 升到 6.2.1，并给后续开发提供 GPU 能力边界、可用路线、验证方法与坑位清单
- 证据档位：`模拟器已验证` / `官方文档` / `未验证`。本文**不把“官方文档写了”当成已验证**，也不把某台电脑的绝对耗时当成另一台电脑的预算
- 称谓：文中**“本项目”** = 导出源项目 SpaceTraveler；**“旧项目”** = 接收这份文档的项目
- 重要：**本文不把任何一台电脑的 GPU 型号当成标准**。每台机器用第 A2 节的命令现场核实；型号不同不影响能力判定，能力和限制以 Vulkan 版本、扩展、贴图上限、驱动加载状态为准

> **这份文档的性质**：它是一份**跨项目导出快照**，方便整个文件复制到另一个仓库。
> 它不是长期并行维护的第二份知识库。平台事实的权威来源仍是本仓库的
> `docs/knowledge-base/pico-emulator/`（`01-capability.md` / `02-environment.md` /
> `05-observed-limits.md` / `06-api-surface.md`）。复制到旧项目后，如果现场实测与本文件冲突，
> 以**旧项目现场实测**为准，并回写旧项目自己的知识库。

> **怎么用这份文档**：
> 1. 先做**第二部分**（B4 → B11）把模拟器升到 6.2.1；
> 2. 再用 **A2** 在这台机器上核实 GPU（不要照抄任何型号）；
> 3. 开发时按 **A12** 选路线、按 **A11** 做最小探针、按 **A15** 做冒烟。

---

## 目录

- [0. 30 秒结论](#0-30-秒结论)
- **第一部分：GPU 功能报告与开发指南**
  - [A1. 先分清四层，不要混着说](#a1-先分清四层不要混着说)
  - [A2. 在任何一台机器上核实 GPU](#a2-在任何一台机器上核实-gpu)
  - [A3. 能力矩阵：Kotlin 侧到底能用什么](#a3-能力矩阵kotlin-侧到底能用什么)
  - [A4. 路线 A：网格 + UnlitMaterial（默认）](#a4-路线-a网格--unlitmaterial默认)
  - [A5. 路线 B：ShaderGraphMaterial（asset bundle）](#a5-路线-bshadergraphmaterialasset-bundle)
  - [A6. 路线 C：离屏渲染到贴图](#a6-路线-c离屏渲染到贴图)
  - [A7. 路线 D：粒子系统](#a7-路线-d粒子系统)
  - [A8. 性能与容量纪律](#a8-性能与容量纪律)
  - [A9. GPU 资源的生命周期](#a9-gpu-资源的生命周期)
  - [A10. 双路径规则：模拟器版 / 真机 GPU 版](#a10-双路径规则模拟器版--真机-gpu-版)
  - [A11. 在模拟器上验证一个 GPU 功能的可照抄流程](#a11-在模拟器上验证一个-gpu-功能的可照抄流程)
  - [A12. 路线选择决策树](#a12-路线选择决策树)
  - [A13. 反模式](#a13-反模式)
  - [A14. 未验证清单](#a14-未验证清单)
  - [A15. 当天可跑的 GPU 验收清单](#a15-当天可跑的-gpu-验收清单)
  - [A16. 附录：命令、日志与错误串](#a16-附录命令日志与错误串)
- **第二部分：模拟器升级说明（6.1.0 → 6.2.1）**
  - [B1. 一句话与代价](#b1-一句话与代价)
  - [B2. 升级改变了什么](#b2-升级改变了什么)
  - [B3. 版本矩阵：四条独立的版本线](#b3-版本矩阵四条独立的版本线)
  - [B4. 升级前：备份与记录](#b4-升级前备份与记录)
  - [B5. 下载模拟器](#b5-下载模拟器)
  - [B6. 重排目录（最容易白干的一步）](#b6-重排目录最容易白干的一步)
  - [B7. 替换与保留旧树](#b7-替换与保留旧树)
  - [B8. 改 AVD 内存（按宿主余量，不按机型）](#b8-改-avd-内存按宿主余量不按机型)
  - [B9. 路径重定位（换机器 / 换盘 / 换目录才需要）](#b9-路径重定位换机器--换盘--换目录才需要)
  - [B10. 冷启动](#b10-冷启动)
  - [B11. 升级验收](#b11-升级验收)
  - [B12. 升级后必然发生的三件事](#b12-升级后必然发生的三件事)
  - [B13. 回滚](#b13-回滚)
  - [B14. 故障排查表](#b14-故障排查表)
  - [B15. 旧项目落地 checklist](#b15-旧项目落地-checklist)
  - [B16. 不要做](#b16-不要做)

---

## 0. 30 秒结论

| # | 结论 | 档位 |
| --- | --- | --- |
| 1 | 模拟器**有真 GPU**：guest Vulkan 直接用宿主显卡，光栅化、采样、计算都是真卡在做。**不要再写“模拟器没有 GPU”** | `模拟器已验证` |
| 2 | 但**不能手写 GLSL**：Kotlin 侧唯一入口是 `ShaderGraphMaterial.loadFromAssetBundle(...)`，shader 本体必须由 Spatial Editor 导出成 asset bundle | `模拟器已验证` |
| 3 | **主画面后处理没有入口**：Bloom / Vignette / ColorGrading 只在引擎 C++ 里有组件，Kotlin AAR 里 0 命中。想做 bloom 只能用几何 / 加法壳伪造 | `模拟器已验证`（字节码 0 命中） |
| 4 | **离屏渲染可用**：`Entity.renderMaterialToTexture` + `TextureResource.createRenderTexture` 已在模拟器跑通，可以把材质渲到贴图再当贴图用 | `模拟器已验证` |
| 5 | **粒子可用**（6.2）：但默认参数不出图，必须设发射形状、加法混合、起始颜色 | `模拟器已验证`（绘制存在） |
| 6 | **性能不可外推**：模拟器 GPU 利用率 / 温度读不到；帧率是 PC 的，不是 Space Pro 的。所有“毫秒”只能当相对量级 | `模拟器已验证`（不可读） |
| 7 | **默认走“网格 + UnlitMaterial”**；只有非自定义着色器不可时才上 ShaderGraph。需要真机形态时按双路径规则做两版 | 项目规则 |
| 8 | **模拟器版本 ≠ SDK 版本 ≠ 插件版本 ≠ Tools 版本**。四件事必须分开核对；只升模拟器不会让你多出 6.2 的 GPU API | `模拟器已验证` |

---

# 第一部分：GPU 功能报告与开发指南

## A1. 先分清四层，不要混着说

“模拟器有没有 GPU”“能不能写着色器”“能不能做 bloom”是三个不同的问题。按下面四层回答，才不会得出错误结论。

| 层 | 事实 | 档位 |
| --- | --- | --- |
| ① **硬件层：有没有真 GPU** | 有。guest Vulkan 设备来自宿主真卡（具体选哪块由模拟器 / 驱动决定；多卡机器可能与宿主 GL 探测报的不一致）；GLES 3.2；SurfaceFlinger 走 Vulkan(Ganesh)。不同机器的设备名 / 驱动 / 扩展会不同，**这不是能力标准** | `模拟器已验证`（本机） |
| ② **SDK 层：能不能指定着色器** | **不能手写 GLSL，但能跑自带着色器图**。Kotlin 只暴露 `ShaderGraphMaterial.loadFromAssetBundle(bundle, name)` + 一批 `setXxx(name, value)` 参数设置器；shader 本体来自 asset bundle 里的 USD 着色器图（`materialType="SHADER_GRAPH"` + MaterialX） | `模拟器已验证` |
| ③ **画面层：主画面后处理** | **没有 Kotlin 入口**。Bloom / Vignette / ColorGrading 只在 C++（`libspatial_client.so`）里有组件；`PostProcessingConfig` 唯一字段 `perObjectToneMappingEnabled` 只服务 `SceneCaptureComponent` | `模拟器已验证`（字节码 0 命中） |
| ④ **离屏渲染层：能不能把材质渲到贴图** | **能**。`Entity.renderMaterialToTexture(material, texture, callback)` + `TextureResource.createRenderTexture(...)` 已完整跑通（返回值 / 回调 / 结果贴图三者都有证据） | `模拟器已验证` |

**机制（一句话）**：模拟器用 gfxstream 把 guest 的 Vulkan / GLES 调用转到宿主驱动；Windows 上常见后端是 `-gpu angle_indirect`。所以它是真卡渲染，但 guest 内看不到宿主 GPU 的利用率 / 温度。

**一句话**：模拟器在硬件上完全够跑体积步进、后处理这类重着色；缺的是 **SDK / 资产通道**，不是显卡。

---

## A2. 在任何一台机器上核实 GPU

### A2.1 命令

先设好 `adb`（用模拟器自带的 platform-tools，避免 PATH 上版本不一致）：

```powershell
$ADB = "<模拟器根>\platform-tools\adb.exe"

& $ADB devices
& $ADB shell "cmd gpu vkjson" > vkjson.txt
& $ADB shell "getprop ro.opengles.version"
& $ADB shell "dumpsys gpu"
& $ADB shell "dumpsys SurfaceFlinger"
```

宿主机侧还可以看模拟器自己的探测结果：

```text
%TEMP%\AndroidEmulator\nativeInfo.json
```

### A2.2 判读表

| 读到的字段 | 怎么看 | 结论 |
| --- | --- | --- |
| `vkjson` 里的 `deviceName` | 宿主 Vulkan 设备名，**每台机器不同**，不要背型号 | 有真实设备 |
| `driverName` / `driverInfo` | 宿主驱动名 / 版本 | 驱动被透传 |
| `apiVersion` | 数值换算：`4206592` = Vulkan **1.3.0**；`4210688` = 1.4.0 | 版本够用 |
| `maxImageDimension2D` | 单张 2D 贴图上限；**换机器要现场读**（本机读到 32768，不代表你的机器一样） | 按这个值决定贴图分辨率，超了要降 |
| `dumpsys gpu` 的 `vkLoadingFailureCount` | 必须为 **0**；`createdVulkanDevice=1` | Vulkan 加载成功 |
| `dumpsys gpu` 的 `glLoadingCount` / `createdGlesContext` | 非零 / 1 | GLES 也加载成功 |
| `dumpsys SurfaceFlinger` | 出现 `RE Vulkan (Ganesh)` / `Vulkan device initialized: 1` | 合成器也走 Vulkan |
| `ro.opengles.version` | `196610` = **GLES 3.2** | 版本够用 |
| `nativeInfo.json` 的 GL renderer / Vulkan device | 两者可能不是同一块卡（例如独显 / 核显各报一个） | **双适配器正常**，不要据此判“模拟器用错卡” |

### A2.3 不能读什么

| 项 | 实测结论 | 影响 |
| --- | --- | --- |
| 模拟器内 GPU 利用率 / 频率 / 温度 | **读不到**：没有 `kgsl` / `gpu_busy` 节点；性能面板常显示 `GPU=0% / 0Mhz` | 不能拿它证明“没用 GPU”，也不能拿它做性能结论 |
| `dumpsys gfxinfo` | 对空间应用常是 **0 帧** | 不能当帧时间证据 |
| 应用进程的 GPU 内存 | `summary.graphics` / `Graphics` 常为 0；GPU 资源记在 `com.pico.spatial.runtime` 的 PSS 里 | 不要只盯应用进程 |
| 模拟器帧率 | 是 PC 的帧率，与 XR2 芯片无关 | 不能填真机性能预算 |
| 模拟器相机 / 头显位姿设置 | **没有可用入口**；工具栏相机按钮实测无效 | 想换观察视角只能移动内容，不能移动相机 |

### A2.4 两种“看起来像故障”的正常现象

1. **guest Vulkan 报独显，宿主 GL 探测报核显**：模拟器可能挑到与系统默认不同的 Vulkan 适配器；GL 探测走系统默认适配器。两块都是宿主真卡，不是 SwiftShader。
2. **`vkLoadingCount` 每次启动不一样**（本机见过 6 / 17）：只要 `vkLoadingFailureCount=0`，就不是问题。

> 如果 `deviceName` 是 `Microsoft Basic Render Driver`、SwiftShader 或类似软件设备，才需要处理：先更新宿主显卡驱动，再检查启动参数里的 `-gpu` 后端（常见 `angle_indirect` / `host`；`swiftshader` 只用于诊断，不用于验收）。

---

## A3. 能力矩阵：Kotlin 侧到底能用什么

> 判据：**“引擎有” ≠ “Kotlin 能调”**。调研新 SDK 时先看 AAR 的 Kotlin 侧，再看引擎符号；反过来会得出“能做 Bloom”的错误结论。

### A3.1 已可用，且模拟器验证过

| 能力 | Kotlin 入口 | 用途 | 档位 |
| --- | --- | --- | --- |
| 程序化网格 | `MeshResource` / `MeshModel` | 任意几何、星点、轨道带、壳（`ShapeResource` 是碰撞形状，不是渲染网格） | `模拟器已验证` |
| 无光照材质 | `UnlitMaterial` | 颜色可控、适合做像素判据 | `模拟器已验证` |
| PBR 材质 | `PhysicallyBasedMaterial` | 有光照 / IBL 时用 | `未验证`（无光源场景可能全黑） |
| 程序化贴图 | `TextureResource.create(Bitmap)` | 噪声、渐变、棋盘、数据可视化 | `模拟器已验证` |
| 网格原地替换 | `MeshResource.replaceWithMeshModel(...)` | 编辑期改顶点，避免重建 | `模拟器已验证` |
| 着色器图材质 | `ShaderGraphMaterial.loadFromAssetBundle(bundle, name)` | 自定义着色（需 Editor 出 bundle） | `模拟器已验证`（常量色形态） |
| 离屏渲染 | `Entity.renderMaterialToTexture(...)` + `createRenderTexture(...)` | 烘焙、程序化贴图、预览 | `模拟器已验证` |
| 粒子 | `ParticleComponent` | 光点、尘埃、尾迹、日珥 | `模拟器已验证`（绘制存在） |
| 传送门 | `PortalComponent` / `PortalWorldComponent` | 窗内另一个世界、多窗共享世界 | `模拟器已验证` |
| 单网格多实体共用 | 同一份 `MeshResource` 给多个 `ModelEntity` | 省内存 / 省建网格时间 | `模拟器已验证` |

### A3.2 6.2 存在但**未验证**（用前先做最小探针）

| 能力 | Kotlin 入口 | 现状 |
| --- | --- | --- |
| 场景捕获 | `SceneCaptureComponent` + `PostProcessingConfig` | API 存在；只验证了离屏材质，不验证整场景捕获 |
| RawMesh 流式网格 | `RawMesh` / `MeshResource` | API 存在；未做绘制验证 |
| Stage 环境调暗 / 颜色乘法 | `StageProperties.getDimming()` / `getColorMultiply()` | 6.2 新增；DSL `Stage()` 没开这两个参数，需要绕过 DSL 直接构造 |
| 手部追踪 | `HandTrackingResult` 等 | 平台侧符号存在；模拟器输入侧另有限制 |

### A3.3 明确不可用（不要照着引擎符号写代码）

| 能力 | 证据 | 替代 |
| --- | --- | --- |
| 手写 GLSL / 自定义片元 | Kotlin 只给 `ShaderGraphMaterial.loadFromAssetBundle`；无参构造是 `internal` | 走 asset bundle 里的着色器图 |
| 主画面 Bloom / Vignette / ColorGrading | Kotlin AAR 里 `Bloom` / `Vignette` / `ColorGrading` **0 命中** | 多层加法壳、发光面片、贴图伪造 |
| 主画面景深 / 运动模糊 / 色差 / 暗角 | 同上，无后期管线 | 几何 / 半透明叠加板伪造 |
| 天空盒 / 环境盒 | 无 `Skybox` 类；只有 IBL 环境光照 | 天球网格 + 程序化贴图 |
| 相机组件 | 无 `CameraComponent` | 用头显位姿摆内容，不能自定义视角 |
| 全局雾 | 无 `Fog` 类 | 体积雾用几何 / 粒子 / 着色器图伪造 |
| 动态阴影 / IBL 生成 / 无障碍 / 骨骼姿态 / 视频模糊 | 引擎侧有符号；Kotlin 侧**未找到同名 API** | 等 SDK 后续版本，或烘焙 / 自发光 / 手写姿态 |

> **读法**：A3.3 不是“永远没有”，是“当前这套 Kotlin SDK 没有入口”。以后 SDK 升级后要重新按符号搜一遍，不要直接沿用旧结论。

---

## A4. 路线 A：网格 + UnlitMaterial（默认）

### A4.1 什么时候用

**默认就用这条**。它能覆盖绝大多数画面需求：舱壁、面板、天球、星点、行星 impostor、轨道环、加法发光壳、透明贴片、程序化贴图。

**不要**为了“看起来更高级”而上 ShaderGraph：每改一次着色器都要走 Spatial Editor + bundle 的构建回合，调试成本远高于改一行 `UnlitMaterial`。

### A4.2 硬规则

| 规则 | 为什么 | 怎么做 |
| --- | --- | --- |
| **颜色关键路径必须显式关色调映射** | `UnlitMaterial` 的 `isApplyToneMapping()` 平台默认是 **true**；同帧 A/B 实测 `255→205 / 200→176 / 150→129 / 100→71 / 50→22 / 12→2`，中灰掉 30–70%、近黑掉到 1/6 | 每个 `UnlitMaterial.create(...)` 后写 `setApplyToneMapping(false)`；拿不准就读回 `isApplyToneMapping()` |
| **双面四边形要关剔除** | 默认剔除会让法线朝 +Z、相机朝 −Z 的四边形整块看不见 | `setCullingMode(MaterialCullingMode.NONE)` |
| **加法混合的亮度用基色，不要用 `setOpacity`** | `BlendingMode.ADD` 下 `setOpacity` 的语义**未验证**：可能被忽略，也可能参与乘算 | 需要淡入淡出时先做 A/B；在没有结论前，亮度写 `setBaseColor` |
| **摆位相对眼睛，不要相对 Stage 原点** | 模拟器假房间地板不在 `y=0`（实测地板约 `y≈0.39 m`、站立眼高约 `y≈2.84 m`）；按常量摆会整体下沉 / 浮起 | 从 `HMDTrackingProvider` 拿眼位，或从房间扫描的 `FLOOR` 面取 `originM.y` |
| **单位写进名字** | 项目里同时有米、厘米、像素、帧 | `heightM` / `widthPx` / `radiusMeters` |
| **共享网格，不共享材质** | `MeshResource` 可以给多个实体共用；材质的状态（不透明度、混合、贴图）是材质级 | 网格由创建者 `close()` 一次；每个实体一份材质 |
| **`createBox` 的第一参数是半尺寸** | `createBox(Vector3, Float)` 的 `size` 是 half extent，实际盒体 = `2 × size` | 想要 1 m 宽的盒子就传 0.5；标定方法见 A15 |

### A4.3 最小代码骨架

```kotlin
// 1) 网格：只建一次，多个实体共用
val quadMesh = MeshResource.createBox(
    Vector3(0.5f, 0.5f, 0.001f), // 半尺寸：实际约 1 m × 1 m × 2 mm
    0.0f,
)

// 2) 材质：颜色关键路径显式关色调映射
val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
    setBaseColor(Color4(1f, 1f, 1f, 1f))
    setBaseColorTexture(texture)
    setApplyToneMapping(false)                 // 不写 = 走平台映射
    setCullingMode(MaterialCullingMode.NONE)   // 双面
}

// 3) 实体：位置相对当前眼位算，不要写死 y=1.5
val entity = ModelEntity(mesh = quadMesh, material = material)
entity.components[TransformComponent::class.java]?.let { transform ->
    transform.setPosition(Vector3(eye.x, eye.y + 0.05f, eye.z - 0.55f))
    transform.setScaleVector(Vector3(1f, 1f, 1f))
}
content.addEntity(entity)

// 4) 释放：先摘实体，再 close；网格由创建者关一次
// content.removeEntity(entity)
// material.close()
// quadMesh.close()
```

### A4.4 已知成本（模拟器，相对量级）

| 操作 | 实测 | 说明 |
| --- | --- | --- |
| `MeshResource.createWithMeshModel`（625 顶点） | 659 ms 均值 / 992 ms 最大 | **约 0.5–1 s/次**，不能每帧建 |
| 同上（5,329 顶点） | 818 / 997 ms | 成本主要不是顶点数，是“建一个网格对象” |
| 同上（37,249 顶点） | 1,037 / 1,095 ms | 同上 |
| 8 个 × 5,329 顶点连建 | 7,920 ms 总 | 任何“抵达那一帧才建”的设计都起不来 |
| `replaceWithMeshModel`（625 顶点） | 9.29 / 12.11 ms | 原地换，最便宜 |
| `replaceWithMeshModel`（5,329 顶点） | 66.23 / 78.15 ms | 近似线性 |
| `replaceWithMeshModel`（37,249 顶点） | 433.13 / 464.05 ms | 约 **11.5 ms / 1000 顶点**；一帧留一半给上传 ⇒ 每帧 ≤ 700 顶点 |

> 这是模拟器（x86 + 转译层）的绝对数；**真机绝对值未验证**，但“原地替换比新建快两个数量级”“大网格必须拆小”这两个相对结论可以沿用。

---

## A5. 路线 B：ShaderGraphMaterial（asset bundle）

### A5.1 端到端链路

```text
Spatial Editor 工程（.usda 着色器图）
        │  com.pico.spatial.tools:6.2.2 / spatialbundle.exe
        ▼
editor-asset.bundle（38 KB 级）
        │  放进 APK assets；androidResources { noCompress += ".bundle" }
        ▼
AssetBundle.load("asset://editor-asset.bundle")
        │  path 必须是 bundle 内全路径
        ▼
ShaderGraphMaterial.loadFromAssetBundle(bundle, "Scene/Root/Plane/Material")
        │
        ▼
ModelEntity(mesh = ..., material = shaderGraphMaterial)
```

### A5.2 `.usda` 里让材质成立的结构

下面是**本项目已验证能出图**的结构。我们**没有逐项做删项实验**，所以按整段抄，不要凭感觉删：

| 项 | 值 | 作用 / 风险 |
| --- | --- | --- |
| 材质 `customData` | `materialType = "SHADER_GRAPH"` | 声明走着色器图通道；不声明可能被当普通 USD 材质 |
| `instanceable = false` | 材质 prim 上显式写 | 避免材质被实例化；实测文件里有，删项未验证 |
| `reorder properties` | `["outputs:mtlx:surface"]` | 把表面输出排在最前；实测文件里有，删项未验证 |
| `outputs:mtlx:surface.connect` | → `.../UnlitSurface.outputs:out` | MaterialX 表面输出必须接到 shader 上，这是图能成立的关键 |
| 末端 Shader | `info:id = "ND_realitykit_unlit_surfaceshader"`，`inputs:color` 给颜色 | 片元输出颜色；先用常量色验证通道 |
| 色调映射开关 | `customData.applyToneMapping = 0` + shader `inputs:applyPostProcessToneMap = 0` | 与 A4.2 同一个坑；本探针里是关的，未单独 A/B |
| 透明判定 | `customData.opacityThreshold = 0` + `inputs:hasPremultipliedAlpha = 0` | 本探针里是 0；未单独 A/B |
| 几何 prim | `def Plane` + `MaterialBindingAPI` + `material:binding` | 材质必须绑在有层级的 prim 上，全路径才有意义 |

最小片段（常量品红）：

```text
def Xform "Root" {
    def Plane "ProbePlane" (
        prepend apiSchemas = ["MaterialBindingAPI"]
    ) {
        rel material:binding = </Root/ProbePlane/ProbeMaterial>

        def Material "ProbeMaterial" (
            customData = {
                bool applyToneMapping = 0
                float opacityThreshold = 0
                string materialType = "SHADER_GRAPH"
            }
            instanceable = false
        ) {
            reorder properties = ["outputs:mtlx:surface"]
            token outputs:mtlx:surface.connect = </Root/ProbePlane/ProbeMaterial/UnlitSurface.outputs:out>

            def Shader "UnlitSurface" {
                uniform token info:id = "ND_realitykit_unlit_surfaceshader"
                bool inputs:applyPostProcessToneMap = 0
                color3f inputs:color = (1, 0, 1)
                bool inputs:hasPremultipliedAlpha = 0
                token outputs:out
            }
        }
    }
}
```

> 这段的结构来自本项目自建的探针场景，**不引入任何第三方资产**。它只证明“通道通”，不证明“复杂着色图能跑”——见 A5.6。

### A5.3 Gradle 配置

`editor-asset` 模块（打 bundle）：

```groovy
plugins {
    id 'com.android.library'
    id 'com.pico.spatial.tools' version '6.2.2'
}

android {
    namespace 'your.editorasset'   // 改成旧项目自己的 namespace
    compileSdk 35
    defaultConfig { minSdk 26 }
}

spatial {
    name = "editor-asset"          // 产物名；app 侧按这个名加载
    spatialToolsVersion = 6.2      // 导出器工具链版本
}
```

> 上面是 Groovy 写法。旧项目若用 `build.gradle.kts`，插件行改成
> `id("com.pico.spatial.tools") version "6.2.2"`，`spatial { }` 里的键名不变。

app 模块：

```kotlin
android {
    androidResources {
        noCompress += listOf(".bundle")   // 不压缩，否则运行时读不到
    }
}

dependencies {
    // 验证 / 开图资产只进 debug 包；产品包不要带
    debugImplementation(project(":editor-asset"))
}
```

仓库必须包含：

```kotlin
maven { url = uri("https://artifact.bytedance.com/repository/Volcengine") }
```

### A5.4 加载

```kotlin
val bundle = AssetBundle.load("asset://editor-asset.bundle") // FROM_ASSETS
val material = ShaderGraphMaterial.loadFromAssetBundle(
    bundle,
    "ProbeScene/Root/ProbePlane/ProbeMaterial", // 必须是 bundle 内全路径
)
```

**路径坑**：传叶子名 `ProbeMaterial` 会报
`ResourceLoadingException { error code: 2, message: No entry for path: ProbeMaterial }`。
全路径从 bundle 内的 `AssetInfo.json` 的 `materialinstance` 项读，不要猜。

### A5.5 工具链坑（都踩过）

| 坑 | 现象 | 处理 |
| --- | --- | --- |
| `com.pico.spatial.tools:6.2.2` 解析不到 | 构建报未找到插件 | 确认 Volcengine 仓库在 `settings.gradle.kts` 里 |
| 插件找不到 `spatialbundle.exe` | 打包失败 / 提示路径不存在 | 插件默认找 `%LOCALAPPDATA%\PICO\sdk\6.2`；Editor 实际可能装在 `<用户目录>\.pico\6.2\editor`。二选一：目录联接，或 `local.properties` 写 `spatial.tools.dir=<你的 .pico 目录>` |
| `pico-cli editor install --editor-version 6.2` “假失败” | 日志先打印 `Successfully installed editor ...`，随后报 `version 6.2 was not discovered under PICO_HOME` 并以**退出码 3** 结束 | 实际已装好；判断标准是 `spatialbundle.exe pack` 能否跑通，**不看 CLI 退出码** |
| `spatialbundle.exe --help` 启动慢 / 报联网错误 | `EditorDeployInfo` 刷新失败 | 离线不影响 pack，只是慢几秒 |
| release 包里带着验证 bundle | APK 里多出 `assets/editor-asset.bundle` | 用 `debugImplementation`，不要用 `implementation`；解包比对产物 |
| 改了 `.usda` 但 APK 没变 | 以为改的是源码，实际读的是旧 bundle | 清 `editor-asset/build/spatial/bundle/` 后重打 |

### A5.6 边界

- **已验证**：unlit 常量色图 → bundle → `loadFromAssetBundle` → 模拟器上渲出纯色面（品红 137,653 px；关掉探针的对照跑 = 0 px）。
- **未验证**：贴图采样、`Time` 驱动、Fresnel、噪声、场景纹理（`Scene Texel Size` 暗示有场景纹理，但没有证据）、复杂 MaterialX 图、真机表现。
- **不要**因为“通道通了”就认为“可以写任意着色器”。每加一种节点组合，都按 A11 做一次最小探针。

---

## A6. 路线 C：离屏渲染到贴图

### A6.1 用途

- 把材质渲到贴图，再当普通贴图用（程序化贴图、烘焙、预览）；
- 在不支持屏幕采样的前提下，做“先渲染一次、之后只采样”的效果；
- 生成棋盘 / 渐变 / 数据图，供 UI 或 3D 面板使用。

**它不是**主画面后处理：不能读屏幕颜色，不能做全屏 bloom / 景深。

### A6.2 步骤与代码

```kotlin
// 1) 离屏渲染目标
val target = TextureResource.createRenderTexture(
    RenderTextureDescriptor(
        256,                                  // 宽（px）
        256,                                  // 高（px）
        TexturePixelFormat.RGBA8_UNORM,       // 已验证的格式
    ),
    "MyRenderTarget",
)

// 2) 源材质 + 源实体（必须先进场景）
val sourceMaterial = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
    setBaseColor(Color4(1f, 1f, 1f, 1f))
    setBaseColorTexture(checkerTexture)
    setApplyToneMapping(false)
}
val sourceEntity = ModelEntity(mesh = quadMesh, material = sourceMaterial)
content.addEntity(sourceEntity)

// 3) 消歧：把源实体藏掉 / 移出视野，确保画面里看到的是“渲染结果”
sourceEntity.components[ModelComponent::class.java]?.isVisible = false
sourceEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -50f, 0f))

// 4) 渲到贴图；回调在平台侧渲染完成后触发
val accepted = sourceEntity.renderMaterialToTexture(sourceMaterial, target) { _, tex, ts ->
    // 只记日志 / 记状态；不要在这里做重 IO
}

// 5) 把结果贴到显示四边形上
val displayMaterial = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
    setBaseColor(Color4(1f, 1f, 1f, 1f))
    setBaseColorTexture(target)
    setApplyToneMapping(false)
}
```

### A6.3 判据

| 判据 | 通过条件 | 说明 |
| --- | --- | --- |
| 返回值 | `accepted=true` | 只是“请求被接受”，不等于渲染成功 |
| 回调 | 回调真的回来，带回 `TextureResource` 与时间戳 | 回调不回来 = 平台没执行 |
| 画面 | 显示四边形上出现**不可能自然出现的图案**（棋盘 / 同心圆 / 品红） | 不要用纯色当唯一判据，房间/星空可能碰巧同色 |
| 源实体 | 源实体 `isVisible=false` 且移到视野外，图案仍在 | 排除“看到的是源实体本身” |

### A6.4 坑

- **源实体必须先进场景**：`renderMaterialToTexture` 是遍历场景实体来渲的；没挂上去就没有源。
- **回调线程不要做重活**：只记状态，避免阻塞渲染线程。
- **目标贴图尺寸**：先小后大；大图会吃显存，也会拉长渲染时间。
- **色调映射**：源材质和显示材质都显式关，否则颜色会被映射两次。
- **生命周期**：`target`、`sourceMaterial`、`displayMaterial` 要有明确的 `close()` 所有者；`quadMesh` 若是共享网格，只由创建者关一次。离屏贴图不是 GC 管的。

---

## A7. 路线 D：粒子系统

### A7.1 最小可用参数

在 6.2.1 模拟器上，`ParticleComponent` **默认参数不出图**；补上下面三项才看见（判据：红色像素 2,809 → 31,092，差异块集中在正前方 1.75 m）：

| 必须设 | 值 | 不设会怎样 |
| --- | --- | --- |
| `emitterShape` | `ParticleEmitterShape(SPHERE, Vector3(0.3f,0.3f,0.3f), ParticleEmissionLocation.VOLUME, 0f, 0f)` | 默认是零尺寸点，粒子全挤在一个像素里 |
| `blendingMode` | `ParticleBlendingMode.ADDITIVE` | 亮背景（真实房间）下看不出来 |
| `startColor` | `ParticleColorVaryingProperty(CONSTANT, Color4(1f,0.1f,0.1f,1f), 同)` | 默认色与背景接近，肉眼分不清 |

其余标量只为“1.75 m 外一眼可见”，不是硬要求：`birthRate=200` / `lifetime=4 s` / `startSize=0.12 m` / `startSpeed=0.05 m/s` / `maxParticleCount=512`。

### A7.2 代码骨架

```kotlin
val entity = Entity().apply { setName("ParticleProbe") }
entity.components.set(
    ParticleComponent().apply {
        isEmitting = true
        birthRate = 200f
        lifetime = 4f
        startSize = 0.12f
        startSpeed = 0.05f
        maxParticleCount = 512
        emitterShape = ParticleEmitterShape(
            ParticleEmitterShapeType.SPHERE,
            Vector3(0.3f, 0.3f, 0.3f),
            ParticleEmissionLocation.VOLUME,
            0f,
            0f,
        )
        blendingMode = ParticleBlendingMode.ADDITIVE
        startColor = ParticleColorVaryingProperty(
            ParticleVaryingPropertyType.CONSTANT,
            Color4(1f, 0.1f, 0.1f, 1f),
            Color4(1f, 0.1f, 0.1f, 1f),
        )
    },
)
entity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.5f, -1.75f))
content.addEntity(entity)
```

### A7.3 证据与边界

- 平台日志：`add component ParticleComponent, size = 2`、`policy_name:"Particle", total_frames:8141`、遥测 `func_name:"ParticleComponent"`；**没有** `NoSuchMethodError`。
- 档位：`模拟器已验证`（绘制存在）；真机观感 / 性能 `未验证`。
- 用途：视觉点缀（尘埃、尾迹、日珥、发光点），**不要**拿它做物理模拟或大量碰撞。

---

## A8. 性能与容量纪律

### A8.1 官方设计上限（起步假设，不是设备实测）

| 指标 | 上限 |
| --- | --- |
| 单容器三角面（Shared / Full） | **175,000 / 350,000** |
| 整场景三角面 | **350,000** |
| DrawCall（Shared / Full） | **≤ 80 / ≤ 90** |
| 蒙皮模型数量 | **≤ 15** |
| 单模型骨骼数 / 每顶点权重 | **≤ 72 / ≤ 4** |
| 纹理内存 | `宽 × 高 × 通道数 × 每通道字节`；2048² ≈ **16 MB** |
| 压缩格式 | ASTC / ETC2 |

> 这些是官方**设计建议**，不是“超过就一定崩”的硬阈值。真机验收必须在目标设备量，不能用模拟器数字填。

### A8.2 模拟器实测成本（只当相对量级）

| 操作 | 实测 | 结论 |
| --- | --- | --- |
| `TextureResource.create(Bitmap)` 小图 | **800–919 ms**（128×85 与 128×131 一样慢） | 平台对象成本，与像素数关系不大；不能每帧换图 |
| 同上，3000×1500（约 18 MB）后台注册 | **4,735 ms**（空闲口径 800–919 ms） | 后台化只解决“主线程被占”，不解决总成本；大图要排在重活之后 |
| `MeshResource.create*` | **0.5–1 s/次** | 一个网格只建一次；预建槽位，之后只 replace |
| `replaceWithMeshModel` | 约 **11.5 ms / 1000 顶点** | 一帧留一半给上传 ⇒ 每帧 ≤ 700 顶点 |
| 8 个 × 5,329 顶点连建 | **7.9 s** | 抵达那一帧才建 = 起不来 |

### A8.3 调度规则

1. **网格对象数比顶点数更贵**：预建固定数量的槽位，之后只 `replaceWithMeshModel`。
2. **大网格必须拆小**：程序化地形 / 轨道线 / 大规模点云，按“每帧 ≤ 700 顶点”切片；不要一次 replace 几万顶点。
3. **大图注册排在重活之后**：先让建件队列清空，再启动 CMB / 天球 / 大贴图的后台 `create`；否则会出现“后台 4.7 s 墙钟”。
4. **贴图没有“更新像素”API**：`TextureResource` 只有 `create(Bitmap)` / `load(path)` / `close()`；换一帧图 = 新建 + 关旧图。降本只能降频率或降分辨率。
5. **不要用 `delay()` 猜时序**：等资源用事件 / 状态，不要用固定延时。

### A8.4 资源池：只有冷启动能清

空间渲染资源（`TextureResource` / `MeshResource`）不在应用堆里，而在系统服务 `com.pico.spatial.runtime` 的独立内存池里。

| 事实 | 影响 |
| --- | --- |
| `am force-stop com.pico.spatial.runtime` 是**空操作**（服务仍在，pid 不变） | 应用侧“自己清一下”走不通 |
| 模拟器是 production build，`adb root` 报 `adbd cannot run as root in production builds` | 不能 kill 系统服务 |
| 池子回收有**滞后** | 连续快速装包 / force-stop 几轮可能把它逼到 `NO_MEMORY` |
| 只有**整套模拟器冷启动**能清 | 反复装包后出现 `TextureResource.create` 抛 `NO_MEMORY`，先冷启动，不要连续热重启 |

### A8.5 不要从模拟器外推的东西

- 帧率 / 卡顿 / 发热 / 降频；
- GPU 利用率 / 频率 / 温度；
- 真机上的绝对 `create` / `replace` 毫秒数；
- FFR / 可变着色率的效果（Spatial SDK 没有这个入口）；
- 真实房间的网格精度与覆盖。

---

## A9. GPU 资源的生命周期

### A9.1 三条不变式

1. **`removeEntity` 不是释放**。自己 `create` 出来的 `MeshResource` / `UnlitMaterial` / `TextureResource`，必须在某个明确的生命周期尽头 `close()`；否则“隐藏”就等于每次显示泄漏一份。
2. **先摘实体，再 close 资源；关完置 `null`**。同一函数里不要混用两种顺序；跨帧路径尤其危险。
3. **共享网格由创建者关一次**；材质不要共用（不透明度、混合、贴图都是材质级状态）。

### A9.2 缓存与失效

| 缓存 | 失效判据 | 备注 |
| --- | --- | --- |
| 球面 / 固定拓扑网格 | 半径 / 拓扑变化 | 参数恒定可永久复用 |
| 星点网格 | 星表**引用**变了 | 星表若变成可变对象，这条判据会漏 |
| 穹顶 / 天空层实体 | 不透明度目标值变化 | 0→1 只 `addEntity`，不要重建网格 |
| `SpatialViewContent` 相关的“已挂载”标记 | **实例引用**变化 | SDK 没承诺复用 content 实例；只按数值早退会在换实例时让物体永不出现 |

### A9.3 检查清单

```text
[ ] 每个 create 都有对应的 close 所有者？
[ ] close 在 removeEntity / destroy 之后？
[ ] close 完字段置 null，重复调用只剩判空？
[ ] 共享网格只 close 一次？
[ ] 材质没有跨实体共用？
[ ] 贴图换新后，持有者同步换了引用（不是还指着已 close 的旧图）？
[ ] 缓存有明确的失效判据？
[ ] release() / dispose() 真的被调用（不是死代码）？
```

> 反面案例（本项目踩过）：换画质后旧贴图被 `close()`，但持有者是 `val`，下次重组又把**已释放**的对象交回编辑器；单次看不炸，下一次场景重建就黑窗。教训：**凡是被 `close()` 的平台资源，引用持有者必须同步换。**

---

## A10. 双路径规则：模拟器版 / 真机 GPU 版

### A10.1 什么时候适用

画面必须靠**自定义片元着色**才算做完，而现在能用两条通道验收：

1. 网格 + `UnlitMaterial` + CPU 算好的顶点 / 贴图；
2. asset bundle 里的着色器图（只验证过无光照 / 常量色这类形态）。

普通网格、透明四边形、贴图**不算**，不要拆两版。

### A10.2 接口与组合根

- 两版共用一个接口；领域层不 `import com.pico.spatial.*`；
- **只在组合根选模式**，默认模拟器版；
- 禁止在渲染循环里散落 `if (gpu)`。

```kotlin
enum class FogPath { EMULATOR, DEVICE_GPU }

// 组合根唯一的开关
fun resolvedPath(requested: FogPath, shaderBound: Boolean): FogPath =
    if (requested == FogPath.DEVICE_GPU && shaderBound) FogPath.DEVICE_GPU
    else FogPath.EMULATOR
```

### A10.3 算法写成纯函数

真机版的采样、步长、颜色、透明度上限写成**纯 Kotlin 函数**，JVM 能测；不要只留一个空类。

```kotlin
object GpuVolumeFog {
    const val MAX_ALPHA = 0.40f

    // 纯函数：eye / direction / galaxies → 颜色 + 覆盖度
    fun march(
        eyeMpc: ChartVector,
        directionUnit: ChartVector,
        galaxiesMpc: List<ChartVector>,
        marchLengthMpc: Double,
    ): FogSample { /* ... */ }
}
```

### A10.4 着色器未绑定时退回

着色器资源还没绑上：**退回模拟器版**，日志写明退了什么；不能画出空场景。绑上之后，真机版替换的是**同一次绘制**，不是再叠一层模拟器版。

---

## A11. 在模拟器上验证一个 GPU 功能的可照抄流程

### A11.1 十步

1. **核实 GPU 身份**：按 A2 跑 `vkjson` / `dumpsys gpu`，确认 `deviceName` 非软件设备、`vkLoadingFailureCount=0`。
2. **确认眼位**：`HMDTrackingProvider` 第一次读可能是 `(0,0,0)`，等约 1 s 拿真实值；不要用 Stage 原点当眼睛。
3. **摆探针**：相对眼位放在 **0.55 m**（比编辑器平板 0.75 m 更近），或放到 1.75 m 以外；避免被默认窗口容器（约 1.5 m）挡住。
4. **用不可能自然出现的颜色 / 图案**：品红、纯绿、棋盘、同心圆；不要用纯白 / 纯蓝当唯一判据。
5. **关色调映射**：`setApplyToneMapping(false)`；双面四边形关剔除。
6. **准备 A/B**：同一个构建里放“探针开 / 关”两块，或用一个默认关闭的开关跑两次；**不要**用“改一行重装再截一张”做颜色对比（相机、曝光、时间都变了）。
7. **截图**：`adb exec-out screencap -p`（单帧约 6 s）或 `adb emu screenrecord screenshot <宿主绝对目录>`（**目录必须已存在**，否则返回 `OK` 但不产文件）；宿主 `ImageGrab` 通常白屏，兜底用 `PrintWindow(PW_RENDERFULLCONTENT)`。
8. **确认窗口在前台**：模拟器窗口被遮挡 / 最小化时，整个 XR 运行时可能掉到 2–4 fps，截图黑帧。
9. **按颜色掩膜计数**：用脚本数目标颜色像素 / 包围盒；不要把“整帧均值变了”当结论。
10. **删除取证代码**：探针默认关闭；临时日志、强制分支、调试开关在验收后全部清掉。

### A11.2 取证坑

| 坑 | 现象 | 处理 |
| --- | --- | --- |
| 默认窗口容器遮挡 | 正前方 z≈−1.2 m 的探针完全看不到 | 挪到 0.55 m 或 1.75 m 外 |
| 编辑器平板遮挡 | 0.75 m 的平板挡住探针 | 探针放到比它更近 |
| Stage 原点不是地板 | 按 `y=1.5` 摆的物体整体偏下 / 偏上 | 从眼位或 `FLOOR` 面取高度 |
| 头显位姿首帧为零 | 探针摆到 `(0,0,0)` 附近 | 等真实眼位到了再摆一次 |
| 截图太慢 | 亚秒级闪变抓不到 | 用持续可见的状态，不要赌连拍 |
| 窗口在后台 | 黑帧 / 2–4 fps | 把模拟器窗口调到前台再测 |
| 纯色判据 | 房间 / 星空碰巧同色 | 用棋盘 / 品红 / 同心圆 |
| `dumpsys gfxinfo` | 0 帧 + 超长耗时 | 不能当帧时间证据 |
| `GPU=0%` | 以为没 GPU | 只是不可读；看 `vkjson` / `dumpsys gpu` |

### A11.3 判据表

| 功能 | 通过判据 | 不通过时先查 |
| --- | --- | --- |
| `UnlitMaterial` 四边形 | 目标颜色像素数显著高于“探针关”的对照 | 色调映射、剔除、遮挡、位置 |
| 程序化贴图 | 贴图图案出现在四边形上 | `TextureResource.create` 是否成功、`setBaseColorTexture` 是否调用 |
| `renderMaterialToTexture` | `accepted=true` + 回调回来 + 显示四边形出现棋盘 | 源实体是否进场景、目标贴图是否创建、回调是否被吞 |
| `ShaderGraphMaterial` | 纯色面出现，且“探针关”的对照为 0 | bundle 是否进 APK、`noCompress`、全路径、Tools/Editor 版本 |
| 粒子 | 目标颜色像素数上升，差异块集中在探针位置 | 发射形状、混合模式、起始颜色、`isEmitting` |
| 性能改动 | 同一会话 A/B，目标操作的日志耗时下降 | 是否在测主线程、资源池是否已满、窗口是否前台 |

---

## A12. 路线选择决策树

```text
需要画东西？
├─ 普通几何 / 贴图 / 透明片 / 加法发光壳
│   → 路线 A：网格 + UnlitMaterial（默认）
├─ 需要程序化贴图 / 烘焙 / 预览
│   → 路线 C：renderMaterialToTexture
├─ 需要粒子 / 尘埃 / 尾迹 / 日珥
│   → 路线 D：ParticleComponent
├─ 需要自定义着色（Fresnel / 噪声 / 流动 / 体积步进）
│   ├─ 能靠几何 + 贴图 + 加法壳伪造？
│   │   → 路线 A（优先）
│   └─ 非自定义着色不可
│       → 路线 B：ShaderGraphMaterial + bundle
│           + 按 A10 做“模拟器版 / 真机 GPU 版”两版
├─ 需要 Bloom / Vignette / ColorGrading / 屏幕采样
│   → 当前不可用；用多层加法壳 / 发光面片 / 叠加板伪造
└─ 需要动态阴影 / IBL / 骨骼姿态 / 视频模糊
    → 当前 Kotlin 无入口；等 SDK，或烘焙 / 自发光 / 手写姿态
```

---

## A13. 反模式

- ❌ 说“模拟器没有 GPU”，或反过来只写 GLSL、模拟器里无法调试。
- ❌ 把 `UnlitMaterial` 的默认色调映射当“无操作”：设了 `setBaseColor` 不等于屏幕上就是这个颜色。
- ❌ 用 `setOpacity` 驱动 `BlendingMode.ADD` 的亮度（语义未验证）；先用基色。
- ❌ 每帧 `createWithMeshModel` / 每帧 `TextureResource.create`。
- ❌ 把 `removeEntity` 当释放；把 `close()` 放在 `removeEntity` 之前。
- ❌ 多实体共用一份材质（不透明度 / 混合会互相污染）。
- ❌ 用 `delay()` 对齐资源时序。
- ❌ 用纯色当唯一像素判据。
- ❌ 用模拟器帧率 / GPU 利用率填真机预算。
- ❌ 在渲染循环里散落 `if (gpu)`；只在组合根选模式。
- ❌ 把验证用 asset bundle 打进 release 包。
- ❌ 在 `content` lambda 里做非幂等写状态（它每次重组都重跑）。

---

## A14. 未验证清单

| # | 项 | 为什么还没定 |
| --- | --- | --- |
| 1 | ShaderGraph 的贴图 / `Time` / Fresnel / 噪声 / 场景纹理 | 只验证了 unlit 常量色 |
| 2 | `renderMaterialToTexture` 复杂材质 / 大目标 / 回调时序 | 只验证了简单棋盘 256×256 |
| 3 | 粒子在真机上的观感与性能 | 只在模拟器验了“画出来” |
| 4 | `BlendingMode.ADD` 下 `setOpacity` 是否生效 | 需要 ADD 四边形 A/B |
| 5 | `SceneCaptureComponent` / `RawMesh` 的实际绘制 | API 存在，未做最小探针 |
| 6 | `StageProperties` 调暗 / 颜色乘法 | 6.2 新增，未验证 |
| 7 | 真机 GPU / 热 / 帧率 | 没有 Space Pro |
| 8 | `root.destroy()` 是否销毁子树 | 只做了兜底 |
| 9 | `SpatialViewContent` 是否长期复用 | SDK 没承诺 |
| 10 | 8 GB AVD 内存是否足够 | 只验证了 4 GB 会坏、16 GB 可用 |

---

## A15. 当天可跑的 GPU 验收清单

按顺序做，任何一步失败先停：

```text
[ ] 1. adb devices 有 emulator-5554 device
[ ] 2. cmd gpu vkjson 有 deviceName，且不是软件设备
[ ] 3. dumpsys gpu 的 vkLoadingFailureCount = 0
[ ] 4. 画一块正前方 0.55 m 的品红 Unlit 四边形，截图能数到品红像素
[ ] 5. 同一构建关掉探针，品红像素回落到背景噪声
[ ] 6. 用 TextureResource.create 造棋盘贴图，贴到四边形上，图案可见
[ ] 7. 用 renderMaterialToTexture 渲棋盘到 256×256，再贴到显示四边形，图案可见
[ ] 8. 加载 editor-asset.bundle 的常量色 shader graph，纯色面可见
[ ] 9. 挂 ParticleComponent（球体体积 + ADDITIVE + 红色），红色像素上升
[ ] 10. 记录一次 create / replace 的日志耗时，确认没有每帧重建
[ ] 11. 把模拟器窗口调到前台重测一次帧率/截图（后台会掉到 2–4 fps）
[ ] 12. 删除所有取证日志 / 强制分支 / 默认开启的探针
```

**标定 `createBox` 半尺寸的方法**：同一位置放一块已知尺寸的屏幕 + 一块纯色背板，截图量两者包围盒比值；若背板是屏幕的两倍宽，说明你把半尺寸当成了全尺寸。

---

## A16. 附录：命令、日志与错误串

### A16.1 命令

```powershell
$ADB = "<模拟器根>\platform-tools\adb.exe"

# 设备 / 版本
& $ADB devices
& $ADB shell "getprop ro.build.version.release"
& $ADB shell "getprop ro.build.display.id"
& $ADB shell "getprop ro.build.version.sdk"
& $ADB shell "getprop sys.spatial.runtime.version"
& $ADB shell "getprop ro.opengles.version"

# GPU
& $ADB shell "cmd gpu vkjson" > vkjson.txt
& $ADB shell "dumpsys gpu"
& $ADB shell "dumpsys SurfaceFlinger"

# 内存 / 资源池
& $ADB shell "head -n 5 /proc/meminfo"
& $ADB shell "dumpsys meminfo com.pico.spatial.runtime"

# 截图（目录必须已存在；返回 OK 不代表一定产文件）
& $ADB exec-out screencap -p > shot.png
& $ADB emu screenrecord screenshot "<宿主绝对目录>"
```

### A16.2 日志关键字

```text
add component ParticleComponent
policy_name:"Particle"
ParticleComponent
ResourceLoadingException
NO_ENTRY
No entry for path
NO_MEMORY
Kill self because of LowMemory
```

### A16.3 常见错误串

| 错误 | 含义 | 处理 |
| --- | --- | --- |
| `No entry for path: <叶子名>` | `ShaderGraphMaterial` 的 path 不是全路径 | 从 `AssetInfo.json` 读 `materialinstance` 全路径 |
| `ResourceLoadingException { error code: NO_ENTRY, url: asset://... }` | bundle 不存在 / 没进 APK / 被压缩 | 检查 `debugImplementation`、`noCompress ".bundle"`、assets 路径 |
| `Cannot access 'constructor(): ShaderGraphMaterial': it is internal` | 想无参构造着色器材质 | 唯一入口是 `loadFromAssetBundle` |
| `TextureResource.create` 抛 `NO_MEMORY` | 资源池满 | 冷启动模拟器；不要连续热重启 / 连续装包 |
| `Kill self because of LowMemory` | 快照 / 宿主内存问题 | 冷启动 + 删锁文件；检查宿主余量 |

---

# 第二部分：模拟器升级说明（6.1.0 → 6.2.1）

## B1. 一句话与代价

**6.1.0 → 6.2.1 可以原地升级成功**，但代价是：

| 代价 | 实测 |
| --- | --- |
| 下载 / 占用 | 新包 **7.29 GB**（276 文件，含 `system.img` 6,982,467,584 字节 ≈ 6.5 GiB）；旧树再留 7.3 GB；AVD 约 12.5 GB |
| 目录重排 | 新包结构和旧版不同，**必须重排**，否则脚本与 AVD 路径全对不上 |
| userdata 重置 | 升级后 `pm path <包名>` 为空，app 与空间布局都要重来 |
| 冷启动 | 必须无快照冷启动，旧快照可能带旧资源池 / 旧状态 |
| AVD 内存 | 默认 4 GB 会“点图标打不开”；建议按宿主余量给 16 GB |

---

## B2. 升级改变了什么

| 项 | 6.1.0（旧） | 6.2.1（新） | 档位 |
| --- | --- | --- | --- |
| 模拟器版本 | 6.1.0 | **6.2.1 (build 2611101711)** | `模拟器已验证` |
| 平台 runtime | — | **6.2.0.0-rls.2026110102**（`sys.spatial.runtime.version`） | `模拟器已验证` |
| Android | — | **16**（`ro.build.version.release=16`） | `模拟器已验证` |
| 平台 display id | — | **6.2.0**（`ro.build.display.id=6.2.0`） | `模拟器已验证` |
| API level | — | **36**（`ro.build.version.sdk=36`） | `模拟器已验证` |
| 系统镜像 | — | **6,982,467,584 字节 ≈ 6.5 GiB** 的 `system.img` | `模拟器已验证` |
| 手部追踪模型 | — | 包内新增 `hand_detector.onnx` / `hand_landmarks_detector.onnx` | 包内容实测 |
| onnxruntime | — | 重组为 `onnx/cuda` 与 `onnx/directml` 两个执行提供器 | 包内容实测 |
| 包目录结构 | `emulator/` + `system-images/` 两层 | 下载包根部直接是 `emulator.exe`，`platform-tools` / `platforms` 藏在 `system-images/` 下 | `模拟器已验证` |
| AVD userdata | 保留 | **被重置** | `模拟器已验证` |
| 屏幕分辨率（本 AVD） | 2064×2208 / 320 dpi | 不变 | `模拟器已验证` |
| GPU 后端 | `angle_indirect` | 不变（仍可观察宿主 GPU） | `模拟器已验证` |

**没有改变**：构建用的 Android SDK Platform 35、项目的 compileSdk / minSdk / targetSdk（本例都是 35）、既有 Kotlin 代码（BOM 不变时）。**不要**因为模拟器升到 Android 16 就把 compileSdk 改成 36；构建 SDK 与模拟器镜像是两件事。

---

## B3. 版本矩阵：四条独立的版本线

| 组件 | 本项目现状 | 6.2 线推荐 | 说明 |
| --- | --- | --- | --- |
| **PICO Emulator** | **6.2.1** | 6.2.1 | 本文件的主角 |
| **平台 runtime** | **6.2.0.0-rls.2026110102** | 随模拟器 | 组件实现是否存在的判据 |
| **Spatial SDK BOM** | **6.2.8** | **6.2.8** | Kotlin API；只升模拟器不会多出 6.2 API |
| **Spatial IDE 插件** | 6.1.1（实测可编译 / 运行） | **6.2.3** | 官方要求同线；6.1.1 + 6.2.8 实测能跑，但 IDE 辅助功能可能滞后 |
| **Spatial Tools（bundle）** | **6.2.2** | **6.2.2** | 只在用 `editor-asset` / ShaderGraph 时需要 |
| **Spatial Editor** | 6.2（`<用户目录>\.pico\6.2\editor`） | 6.2 | `spatialbundle.exe` 的来源 |
| Android Studio | 2025.1.4.x | 2025.1.1–.4 | 官方只支持这四个版本 |
| JDK | JBR 21 | JBR 21 | 不要用 17 |
| 构建 SDK Platform | 35 | 35 | 不要指向模拟器自带的 `platforms`（只有 34） |

### B3.1 兼容性实测

- BOM **6.1.9 → 6.2.8**：模块清单完全一样（9 个）；`core` 类数 **533 → 721（+188，0 移除）**；`tracking` **78 → 78（完全没变）**；`Stage` / `WindowContainer` 公开成员逐条一致；`minSdkVersion` 都是 **24**。⇒ **纯增量，现有代码不用改**。
- 旧 app（BOM 6.1.9 + 插件 6.1.1）在 **6.2.1 模拟器**上能装、能跑、能出画面。⇒ **向后兼容没坏**。
- 但**这不等于能用 6.2 的新 API**。`ParticleComponent` / `renderMaterialToTexture` / `createRenderTexture` 等是 6.2 Kotlin 侧新增；要用就得升 BOM。
- 插件 6.1.1 + BOM 6.2.8 实测编译与运行通过；官方“插件与 BOM 同线”更多影响模板 / Device Manager / 代码提示，不影响编译产物。**能升就升 6.2.3**，不要手改插件目录，走 IDE GUI。

---

## B4. 升级前：备份与记录

### B4.1 记录旧版本

```powershell
# 模拟器版本
Get-Content "<模拟器根>\emulator\source.properties"

# 设备内版本
& $ADB shell "getprop ro.build.version.release"
& $ADB shell "getprop ro.build.display.id"
& $ADB shell "getprop ro.build.version.sdk"
& $ADB shell "getprop sys.spatial.runtime.version"
```

把 `Pkg.Revision` / `Pkg.BuildId` 记进升级记录；回滚时要用。

### B4.2 备份 AVD 覆盖层（必须）

**先关模拟器**，再备份 `Pico.avd` 下的三个覆盖层：

```text
system.img.qcow2   → system.img.qcow2.bak-<旧版本>
vendor.img.qcow2   → vendor.img.qcow2.bak-<旧版本>
cache.img.qcow2    → cache.img.qcow2.bak-<旧版本>
```

它们是覆盖层，backing file 指向旧的 `system.img`；换镜像后不备份也能试，但一旦起不来就分不清是“覆盖层不一致”还是“新版不兼容”。

> 可选：整个 `Pico.avd` 目录再复制一份。**不要在模拟器运行中复制**（qcow2 正在写，拷出来是坏镜像）。

### B4.3 备份 APK / 数据

- userdata 会被重置，**app 与空间布局都会丢**；留一份 `app-debug.apk` 在手边。
- 如果项目有必须保留的本地数据，先在应用内导出。

### B4.4 磁盘与 git

- 需要约 **20 GB** 空闲（新树 7.3 GB + 旧树 7.3 GB + AVD 12.5 GB）。
- 模拟器 / AVD 不提交 git（`.gitignore` 拦），判据 `git check-ignore -v <AVD 目录>`。

---

## B5. 下载模拟器

三条路，按“要不要重下”排序：

| 场景 | 做法 | 代价 |
| --- | --- | --- |
| 只想更新官方 CLI 语料 | `pico-cli knowledge pull`（不是模拟器） | 几百 MB |
| 用 CLI 下模拟器 | 见下 | 约 **7.3 GB** |
| IDE 插件提示有新模拟器 | `Settings → Languages & Frameworks → PICO Spatial Tools` → 勾选 PICO Emulator → Apply。装到 IDE 配置的 SDK 目录，再把新树覆盖到你的便携目录 | 约 3.4 GB 下载（解开约 7.3 GB） |
| 手上只有离线 zip | 解压 `pico_emulator_<版本>_win.zip`，保持 `emulator/` + `system-images/` 两层 | 无下载 |

### B5.1 CLI 下载的真实姿势

`pico-cli emulator install --yes` 会把下载转手给内置的 `primer-cli`，外层只打印
`stage=resolving, percent=0`，**看起来像卡死**。直接调 primer 才能看到真实进度：

```powershell
java -jar "<pico-cli 安装目录>\vendor\primer-cli\primer-cli-all.jar" tools install `
  --artifact=emulator --source=cn --location="<安装目录>" --latest --accept-license --download-details
```

要点：

- `pico-cli`（0.7.0）**不认仓库内的便携副本**：`emulator doctor` 的 `picoBundles` 为空，只扫 `~/.pico`；它会往 `--location` 装第二份。
- 不要用单次 `curl` 测速判断可行性：单连接慢，不代表多线程分块下不完。
- 关遥测：`$env:PICO_CLI_NO_TELEMETRY = "1"`。
- 下载完先看 `emulator\source.properties` 的 `Pkg.Revision` / `Pkg.BuildId`，再看 `emulator.exe -version`。

---

## B6. 重排目录（最容易白干的一步）

新版下载包的结构与旧版不同：

```text
下载来的 <bundle>/                 ← 里面直接是 emulator.exe / qemu / lib64 / source.properties
├── system-images/
│   ├── platform-tools        ┐
│   ├── platforms             ├ 要提到根
│   └── system-images         ┘ （这一层留在 system-images 下）
```

重排成：

```text
<模拟器根>/
├── emulator/                  ← emulator.exe + qemu + lib64 + resources + source.properties
├── platform-tools/            ← adb.exe
├── platforms/                 ← 只有 android-34，不要拿去构建
└── system-images/
    └── system-images/
        ├── system.img
        ├── vendor.img
        ├── ramdisk.img
        └── ...
```

**不重排的后果**：

- 启动脚本找不到 `<模拟器根>\emulator\emulator.exe`；
- AVD 的 `kernel.path` / `disk.*Partition.path` / qcow2 backing 全部对不上；
- 表现为 `Unknown AVD name`、`Could not open backing file` 或直接闪退。

重排后核对：

```powershell
Get-Content "<模拟器根>\emulator\source.properties"
# 期望：Pkg.Revision=6.2.1 / Pkg.BuildId=2611101711
& "<模拟器根>\emulator\emulator.exe" -version
```

---

## B7. 替换与保留旧树

推荐“改名保留”：

```text
pico-sdk/          → pico-sdk-<旧版本>/     （整棵旧树保留，回滚用）
新树               → pico-sdk/
```

或者装到新路径，启动脚本 / 环境变量指向新路径；旧的先别删。

**保留旧树的价值**：回滚只需要两个改名 + 恢复三个 qcow2 覆盖层，不用重新下载 7.3 GB。确认新版本验收通过、且项目不再需要回滚后，再删旧树。

---

## B8. 改 AVD 内存（按宿主余量，不按机型）

编辑 `Pico.avd/config.ini`：

```ini
hw.ramSize=16384
```

### B8.1 为什么是 16 GB

- `hw.ramSize=4096` 时，`MemTotal` 只有 4.0 GB，而 `dumpsys meminfo` 的 Used RAM 会到 **5.87 GB**（靠 zram 撑），swap 只剩 2 MB；lowmemorykiller 连续杀 launcher，表现为**点 app 图标打不开**（应用进程约 1.7 s 后被 AMS 移除，**应用侧无 FATAL / 无 tombstone**）。
- 改成 16384 + 冷启后：`MemTotal` 约 **15.6 GiB**，`MemAvailable` 充足，点图标 40 s 后进程仍在。

### B8.2 宿主余量判据

guest RAM 是宿主内存 **1:1** 换来的（qemu 私有内存 ≈ `hw.ramSize` + 1.5 GB）。给 16 GB 之前先看：

```text
宿主 Available − 16 GB 是否仍 > 6 GB ？
```

- 是：可以用 16 GB。
- 否：先关应用（Electron / 浏览器 / Steam / Gradle 守护进程）腾内存；**不要**直接降到 4096（已知会坏）。
- 8 GB 是否足够：**未验证**。要用先做“点图标 30 s 仍在前台”的验收。

### B8.3 写法

- **必须无 BOM**：Windows PowerShell 5.1 的 `Set-Content -Encoding UTF8` 会写 `EF BB BF`，首行 `AvdId=Pico` 会带隐藏字符（PowerShell 7 的 `utf8` 默认无 BOM，但跨机器脚本不要赌）。
- 用 `[System.IO.File]::WriteAllLines(..., New-Object System.Text.UTF8Encoding($false))`，或直接用编辑器保存为“UTF-8 无 BOM”。
- 改完不用给启动脚本加 `-memory`，emulator 自己读 `config.ini`。

### B8.4 GPU 与分辨率

- 保持 `hw.gpu.mode=angle_indirect`；如果宿主机驱动有问题，再试 `host`。`swiftshader` 只用于诊断，不用于验收。
- **不要改分辨率 / dpi**：PICO 侧按 2K 设计，改了布局会塌。保持 2064×2208 / 320。

---

## B9. 路径重定位（换机器 / 换盘 / 换目录才需要）

AVD 不是“纯相对路径”的目录。至少这些文件写死了绝对路径：

| 文件 | 写死的路径 |
| --- | --- |
| `avd/Pico.ini` | `path=<绝对路径>/Pico.avd` |
| `avd/Pico.avd/hardware-qemu.ini` | `kernel.path` / `disk.*Partition.path` / `android.sdk.root` / `android.avd.home` |
| `avd/Pico.avd/hardware.ini`（模板） | 同上 |
| `avd/Pico.avd/snapshots/*/hardware.ini` | 同上（快照自带一份） |
| `avd/Pico.avd/emu-launch-params.txt` | 上次启动用的 `emulator.exe` 绝对路径 |
| `avd/Pico.avd/*.qcow2` | **backing file 的绝对路径写在镜像头里**，文本替换改不到 |

### B9.1 文本路径

把任何 `X:\...\pico-sdk` 改成新的 `<模拟器根>`，`X:\...\avd` 改成新的 `<AVD 目录>`。

### B9.2 qcow2 backing

```powershell
& "<模拟器根>\emulator\qemu-img.exe" info "<AVD 目录>\Pico.avd\system.img.qcow2"
# 看 "backing file:" 行

& "<模拟器根>\emulator\qemu-img.exe" rebase -u -b "<模拟器根>\system-images\system-images\system.img" -F raw "<AVD 目录>\Pico.avd\system.img.qcow2"
```

`vendor.img.qcow2` 同理。**模拟器运行中不要 rebase**（文件被 qemu 独占打开）。

### B9.3 清残留锁

异常退出会留下：

```text
<AVD 目录>\Pico.avd\multiinstance.lock
<AVD 目录>\Pico.avd\hardware-qemu.ini.lock
```

确认没有 qemu 进程后再删；运行中删的是正在用的锁。

> 如果升级在原路径、原目录名，重定位通常不是必需；但**跑一次幂等脚本/命令更安全**，尤其是 qcow2 backing 曾指向旧 SDK 的情况。

---

## B10. 冷启动

```powershell
$env:ANDROID_AVD_HOME  = "<AVD 目录>"
$env:ANDROID_SDK_ROOT  = "<模拟器根>"
$env:ANDROID_HOME      = "<模拟器根>"

& "<模拟器根>\emulator\emulator.exe" `
  -avd Pico `
  -gpu angle_indirect `
  -allow-host-audio `
  -writable-system `
  -no-snapshot-load `
  -no-snapshot-save
```

> 这三个环境变量只用于**启动模拟器**。构建时 `ANDROID_HOME` 要另行指向构建用的 Android SDK（有 Platform 35 的那份），不要指向模拟器根。

### B10.1 为什么必须无快照

- 旧快照里含系统服务 `com.pico.spatial.runtime` 的整个进程状态，资源池占用会跟着还原；
- 只做 `adb emu kill` + 带快照重启，**清不掉资源池**；
- 快照可能损坏，恢复后低内存杀手会反复杀 app。

### B10.2 引导判据

- 冷启动约 **25 s** 到 `sys.boot_completed=1`；
- 控制台里仍可能打印 `SNAPSHOT_LOAD_SUCCESS`，**不代表真的加载了快照**（`-no-snapshot-load` 生效，只是新版把它记成“无快照可载”）；
- 判据只看 `adb shell getprop sys.boot_completed` 是否为 `1`。

---

## B11. 升级验收

按顺序逐条过：

```text
[ ] 1. <模拟器根>\emulator\source.properties：Pkg.Revision=6.2.1，Pkg.BuildId=2611101711
[ ] 2. adb devices：emulator-5554  device
[ ] 3. getprop ro.build.version.release：16
[ ] 4. getprop ro.build.display.id：6.2.0
[ ] 5. getprop ro.build.version.sdk：36
[ ] 6. getprop sys.spatial.runtime.version：6.2.0.0-rls.2026110102
[ ] 7. head -n 3 /proc/meminfo：MemTotal ≈ 16,376,352 kB（若 hw.ramSize=16384）
[ ] 8. pm path <包名>：为空（预期，userdata 被重置）
[ ] 9. adb install -r app-debug.apk：Success
[ ] 10. 点 app 图标，30–40 s 后进程仍在、前台是本应用
[ ] 11. logcat 无 FATAL / 无 tombstone
[ ] 12. screencap 尺寸与本 AVD 配置一致（本项目 2064×2208），画面不是全黑 / 全白（均值 / 方差有内容）
[ ] 13. cmd gpu vkjson：deviceName 非软件设备，vkLoadingFailureCount=0
[ ] 14. dumpsys SurfaceFlinger：RE Vulkan (Ganesh) / Vulkan device initialized: 1
```

> 第 10 条是 C52 的关键判据：`am start` 能起 **不能** 当验证；内存不足时它也能起十几秒，随后被杀。必须看“点图标 30 s 后仍在前台”。

---

## B12. 升级后必然发生的三件事

1. **userdata 被重置**（本次整树替换实测；若你的升级方式保留了 userdata，以实际为准）：`pm path <包名>` 为空，app 与空间布局都要重来。准备 APK，重装后重新布置场景。
2. **资源池被清空**：这是好事；但如果之后连续快速装包 / force-stop，又会把池子逼满。出现 `NO_MEMORY` 就再冷启动。
3. **旧快照不可信**：不要热启动恢复旧快照；用 `-no-snapshot-load -no-snapshot-save`，直到新状态稳定。

---

## B13. 回滚

```text
1. 关模拟器（adb emu kill；必要时 Stop-Process qemu）
2. 删除或改名新树：pico-sdk → pico-sdk-6.2.1
3. 把旧树改回：pico-sdk-<旧版本> → pico-sdk
4. 恢复三个覆盖层：*.bak-<旧版本> → 原名
5. 重定位路径（B9）
6. 冷启动（B10）
7. 按旧版本重新验收（B11 的版本号改成旧值）
```

如果升级时没有保留旧树，就只能重新下载旧版本；这就是 B7 要保留整棵树的原因。

---

## B14. 故障排查表

| 现象 | 可能原因 | 处理 |
| --- | --- | --- |
| `Unknown AVD name [Pico]` | 缺 `ANDROID_AVD_HOME` / 路径不对 | 设三个环境变量（B10） |
| 找不到 `emulator.exe` | 新包没重排 | 按 B6 重排 |
| `Could not open backing file: ...` | qcow2 backing 指向旧 SDK | 按 B9.2 rebase |
| 点 app 图标没反应 / 1.7 s 后进程消失 | `hw.ramSize=4096`，LMK 杀 launcher | 改 16384 + 冷启（B8） |
| `Kill self because of LowMemory` | 快照损坏 / 宿主内存不足 | 冷启动 + 删锁；腾宿主内存 |
| 整个模拟器窗口卡死 | 宿主内存不足（不是 app 卡死） | 杀 qemu → 删锁 → 冷启；看宿主 `Available` |
| `adb emu kill` 回 OK 但 qemu 不退 | 模拟器/宿主问题 | `Stop-Process -Name qemu-system-x86_64 -Force` |
| 截图全黑 / 全白 | 窗口在后台 / 抓宿主窗口 | 窗口调前台；用 `adb screencap` 或 `adb emu screenrecord screenshot` |
| 构建报“缺 Platform 35” | `ANDROID_HOME` 指向了模拟器根（只有 android-34） | 指向构建用的 Android SDK |
| `pico-cli doctor` 报缺 Platform 35 | 同上，假阳性 | 同上 |
| `pico-cli emulator install` 像卡死 | 外层只打印 resolving | 直接调 primer（B5.1） |
| `pico-cli editor install` 退出码 3 | 已知假失败 | 检查 `spatialbundle.exe pack` 能否跑通 |
| `SNAPSHOT_LOAD_SUCCESS` 但没加载快照 | 新版的日志口径 | 只看 `sys.boot_completed` |
| `adb root` 失败 | production build | 不需要 root；用冷启动清池 |
| `am force-stop com.pico.spatial.runtime` 无效 | 系统服务不是普通应用 | 冷启动模拟器 |
| GPU 设备是 SwiftShader / Basic Render | 驱动 / 后端问题 | 更新驱动；试 `-gpu host` / `angle_indirect`；`swiftshader` 只诊断 |
| BOM 升级后编译失败 | 插件 / Tools / 缓存不同线 | 对齐 B3；`clean` 后重试；确认 Volcengine 仓库 |

---

## B15. 旧项目落地 checklist

```text
[ ] 1. 记录旧版本（source.properties + 三条 getprop）
[ ] 2. 关模拟器，备份三个 qcow2 覆盖层 + APK
[ ] 3. 确认磁盘 ≥ 20 GB 空闲
[ ] 4. 下载 6.2.1（IDE / primer / 离线 zip 三选一）
[ ] 5. 按 B6 重排目录
[ ] 6. 旧树改名保留，新树就位
[ ] 7. 按宿主余量改 hw.ramSize（优先 16384；4 GB 已知会坏）
[ ] 8. 必要时重定位 ini + qcow2 backing；清残留锁
[ ] 9. 无快照冷启动，等 boot_completed=1
[ ] 10. 按 B11 逐条验收
[ ] 11. 重装 APK，点图标 30 s 验收
[ ] 12. 需要 6.2 GPU API 的，升 BOM 6.2.8（推荐同时升插件 6.2.3）
[ ] 13. 需要自定义着色的，装 Editor 6.2 + Tools 6.2.2，按 A5 打通 bundle
[ ] 14. 按 A15 做 GPU 冒烟
[ ] 15. 把新版本矩阵写进旧项目自己的环境文档
[ ] 16. 确认稳定后再删旧树；否则保留回滚路径
```

---

## B16. 不要做

- ❌ 把 `pico-sdk/` 或 `avd/` 提交进 git（十几 GB；`.gitignore` 要拦住）。
- ❌ 在模拟器运行中复制 / rebase AVD。
- ❌ 拷完直接热启动（快照里是旧路径 + 可能已满的渲染池）。
- ❌ 把 `ANDROID_HOME` 指向模拟器根去构建（那里只有 android-34）。
- ❌ 改 AVD 分辨率 / dpi（PICO 侧按 2K 设计）。
- ❌ 在宿主内存不够时硬给 16 GB guest（会让宿主先崩）。
- ❌ 用 4 GB 跑新模拟器（已知“点图标打不开”）。
- ❌ 把 `SNAPSHOT_LOAD_SUCCESS` 当“快照已加载”。
- ❌ 只升模拟器就以为能用 6.2 的 GPU API。
- ❌ 只升 BOM 不升插件，却指望 IDE 模板 / Device Manager 正常。
- ❌ 相信 `pico-cli editor install` 的退出码。
- ❌ 用 `adb root` / `force-stop com.pico.spatial.runtime` 清资源池。
- ❌ 把模拟器帧率 / GPU 利用率写进真机性能预算。
- ❌ 升级后不重装 APK 就断言“应用坏了”。

---

## 附录：本快照的来源

本文件是以下材料的**跨项目导出快照**，建议复制到旧项目后随项目一起维护：

- 模拟器能力：`docs/knowledge-base/pico-emulator/01-capability.md`
- 环境与版本：`docs/knowledge-base/pico-emulator/02-environment.md`
- 实测限制（C30 / C48–C56 等）：`docs/knowledge-base/pico-emulator/05-observed-limits.md`
- API 地形图（§4.0 / §7）：`docs/knowledge-base/pico-emulator/06-api-surface.md`
- 性能预算（官方数字）：`docs/knowledge-base/pico-spatial-runtime/03-performance-budget.md`
- 工具链：`docs/knowledge-base/pico-spatial-runtime/05-toolchain.md`
- 模拟器副本与升级步骤：`docs/emulator/README.md`
- GPU 代码审查：`docs/review/code-review-2026-11-14-gpu.md`

> 旧项目如果没有这些文件，不影响阅读：本文已把需要的结论写全，来源列表只用于追溯。

> 再次强调：**换一台机器，GPU 型号、驱动版本、绝对耗时、`vkLoadingCount` 都会变**。
> 不要照抄型号，也不要照抄毫秒数；按 A2 现场核实，按 A11 重新做最小探针。
