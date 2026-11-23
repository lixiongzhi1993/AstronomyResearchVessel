# 修改报告：地表渲染（T2）改走 GPU 着色器图通道

- 日期：2026-11-16
- 触发：负责人给出参考工程 [webgl-seascape-video](https://github.com/holooooo/webgl-seascape-video)（`episodes/01-realistic-seascape/interactive.html`），
  要求"分析能否用到模拟器里，尝试替换地面渲染为使用 GPU 生成"
- 影响面：设计（[ADR-0013](../architecture/ADR-0013-near-ground-world-stages.md) §2 的前提）· 实现（`surface` 包、`editor-asset` 模块）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计前提 | ADR-0013 §2："三样视觉能力全部是**可商用开源代码移植（CPU 光栅，无自定义 GLSL）**" | 地表着色**允许**走 GPU：着色器图 + `Custom Function` 节点里的 GLSL。CPU 光栅降为"探针未通过时的退路" | `Custom Function` 官方文档允许注入任意 GLSL（含循环）；`ShaderGraphMaterial` 支持 11 类运行时参数 |
| 2 | 实现路线 | T2 = 128×62 CPU 逐纹素光栅，8 分片摊到 8 帧 | T2 = 片元着色器单 pass 光线步进；分片调度与 `Bitmap` 上传链路退役 | 见 §2.1 的成本对照 |
| 3 | 视觉口径 | 靠 `AtmosphericSky`（CPU 移植的 Nishita + opengl_sky）出天空/云 | 天空/光照进着色器；**体积云与 Bloom 明确不做**（平台没入口） | KB 06 §4.0.2 ③、`Custom Function` 限制表（无 `sampler3D`） |
| 4 | 一致性约束 | 无（只有 CPU 一套高度场） | GLSL 高度场必须与 CPU 碰撞高度场**同源**，否则登陆时脚会陷进/浮出地面 | 负责人 2026-11-16 口径："后续玩家需要登陆天体"；`SurfaceContact` 读 `TerrainHeightField` |

## 2. 每条变更的展开

### 2.1 为什么可以走 GPU（以及为什么以前说不行）

留下的旧结论是 [`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) 与 KB 06 §4.0.2 的
"SDK 层不能手写 GLSL"。**这条只对了一半**：Kotlin 侧确实没有 `MaterialBuilder` 入口，
但着色器图里的 **`Custom Function` 节点**接受外部 GLSL 文件（`#include` 也支持）。
限制只有四条：不能 `uniform`、不能 `half`、不能 `samplerCube`、不能声明材质变体。
循环、`out` 多返回值、`sampler2D`、`ddx/ddy` 都可用——光线步进需要的恰好都在。

外部数据不走 `uniform` 而是走节点 Input 端口，运行时用 `ShaderGraphMaterial.setParameter(name, value)`
喂进去（11 种类型：Int / Boolean / Float / Color3/4 / Vector2/3/4 / Matrix3/4 / Texture）。

**成本对照**（改成 GPU 的动机，数字来自 BUG-0116 实测）：

| 项 | CPU（现状，0.1 m 纹素） | GPU（估算） |
| --- | --- | --- |
| 像素数 | 128 × 62 ≈ 7,936 | 同量级 |
| 每帧 CPU | 70–83 ms（8 分片之一） | 0（只剩 `setParameter`） |
| 每帧 GPU | — | 1–2 ms（RTX 4060 量级）；真机 5–15 ms（**未验证**） |
| 画质上限 | 128×62 放大，地平线靠解析覆盖率羽化 | 可直画屏幕分辨率，边缘天然抗锯齿 |

### 2.2 与参考工程的差异（不要照抄的地方）

| 参考工程的做法 | 本项目为什么不能照抄 |
| --- | --- |
| 无限平面 + 自有 `terrain()` 高度函数 | 我们的地形是**球面方向**上的连续函数（15 频带、51 个八度），而且要跟碰撞同源 |
| `sampler3D` 采体积噪声做云 | `Custom Function` 只支持 `sampler2D`；要用 3D 噪声必须自己打成 flipbook 图集再手工三线性插值 |
| ACES + Bloom + 暗角 + 颗粒 | Bloom/暗角/分级**没有 Kotlin 入口**（只有 `perCapture` 级别的 `perObjectToneMappingEnabled`） |
| 屏幕全幅 1 个 pass | 我们是舷窗四边形，像素数少得多；但也不能全屏直画（真机超预算） |

### 2.3 碰撞一致性：这次新增的硬约束

负责人指出"后续玩家需要登陆天体"，因此**可见地形 = 可碰撞地形**，GPU 侧不能是"另一套形状"。
`SurfaceContact` 用双精度读 `TerrainHeightField.heightForTexelM(...)`，所以 GLSL 版必须逐项对齐：

1. 同一套频带表（`SurfaceTerrain.BANDS`）、同一组振幅与波长；
2. 同一个哈希（`ValueNoise3.hash` 是 **64 位**整数混洗）→ GLSL ES 3.0 没有 64 位整数，
   必须用 `uvec2` 手工重写（乘、异或、移位都要按 2⁶⁴ 环绕）；
3. 同一个采样坐标约定（`direction × (地球半径 / 波长)`）；
4. **float32 精度陷阱**：最细频带波长 0.12 m 时晶格坐标可达 5×10⁷，
   超过 float32 能精确表示整数的上限（2²⁴ ≈ 1.68×10⁷）→ 晶格会"跳格"。
   处理方式二选一：近场坐标用 double-single（两个 float 拼精度），或把最细 4 个频带
   换成"按纹素地距淡出"的上限（`bandWeightFor` 本来就在做这件事，需确认近场是否可接受）。

> 结论：**先探针、后同源移植**。探针只验通道与成本，出图不能当"地形对不对"的判据。

### 2.4 噪声资源：自己生成，不下载

负责人要求"尝试从网上查找对应的开源可商用资源，比如 3D 噪声贴图"。查证结论：

| 来源 | 许可 | 能不能用 |
| --- | --- | --- |
| [Calinou/free-blue-noise-textures](https://github.com/Calinou/free-blue-noise-textures) | CC0-1.0 | 可用，但内容是**蓝噪声**（抖动/降噪用），不是云的形状 |
| [sixthsurge/volume-noise-generator](https://github.com/sixthsurge/volume-noise-generator) | MIT | 可用的**生成器**，输出二进制 3D 数据；要自己转 flipbook PNG |
| [Harpia Games 3D Cloud Noise Generator](https://harpiagames.com/cloud-noise-generator) | 站点未写明产出物许可 | **按不可商用处理**，不用 |
| [OpenGameArt 700+ Noise](https://opengameart.org/content/700-noise-textures) | CC0 | 可用，但只有 2D |
| 本项目自建（用 `ValueNoise3` + Worley 生成 128³，打成 16×8 flipbook PNG） | 自有 | **首选**：零许可、与地形同源、体积可控 |

按 [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc) 第 1 档（程序化）优先于第 2 档，
且只有自建才能同时满足"许可干净"与"和地形同源"。

### 2.5 迭代方式（影响可行性判断）

`AssetBundle.load(path, LoadType.FROM_STORAGE)` 存在（字节码实测），所以**改一次着色器不需要重装 APK**：
`spatialbundle pack` → `adb push` 到设备 → 重启进程。构建回合从"整包重装"降到"打包 + 推文件"。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [ADR-0013](../architecture/ADR-0013-near-ground-world-stages.md) §2 | 待补一行指针指向本报告（本次先记在报告里，ADR 正文随探针结论一并改） |
| [`docs/changes/README.md`](README.md) | 新增一行索引 |
| `editor-asset/src/main/res3d/probe/Sources/Shaders/terrainProbe.glsl` | 新增探针着色器（自写，注释写明坐标系与平台限制） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 查 SDK 字节码（`core-6.2.8.aar`） | `ShaderGraphMaterial.setParameter` 8 个重载、`getParameterNames`、`AssetBundle.load(path, LoadType)` 三者都在 | 编译期核实 |
| 查官方文档 | `Custom Function` 节点接受 GLSL、支持循环与 `#include`；禁 `uniform` / `half` / `samplerCube` | 文档核实（**不是**模拟器已验证） |
| **探针出图（2026-11-16，Emulator 6.2.1 / SDK 6.2.8）** | **通了**。同一位置轮播四档、逐像素求差：`probePosition` 出左上绿→右下紫的平滑渐变（`Position(object)` 进得到 GLSL）；`terrainProbe` 出「上方淡蓝天 + 下方地形带，有地平线」；`debugMode=1` 出「上半黑 + 中间亮黄」的步数热力图。纯品红对照块四行全 `(254,0,254)` ⇒ 摆位没错、板没被挡住 | `模拟器已验证` |
| **参数从 Kotlin 逐帧喂（同上）** | 通了。9 个端口 `CustomFunction_Default_1..9` 逐个 `setParameter` 后 `getParameter(name, Float::class.javaObjectType)` 读回一致；`debugMode` 0↔1 切换后**画面内容随之改变**（地形 ↔ 热力图）⇒ 参数真的进了着色器，不只是读回自洽 | `模拟器已验证` |
| **帧代价（同上）** | **测不出**。基线（三块板全藏）已 33.3 ms、慢帧 16/55；板放大到填满视野、步数 16→128，8 档帧间隔全部 33.3 ms、差 0.0 ms。`pico-cli perf live` 同期给 `SPR CPU 96–133%`、`GPU 0%`；`dumpsys gfxinfo framestats` 给 `Total frames rendered: 0`（空间层不走该管线） | `未验证`（**模拟器通道不存在**，见 KB C70） |

**禁止**把本报告第 3、4 行读成"GPU 地表的性能已经知道"。已知的是**通道通、参数驱动、出图正确**；
每像素预算必须真机（XR2 Gen2）量。

出图证据：`.tmp-shots/phase5/crop_{control,A,B,heat}.png`（探针位置见
`app/src/main/java/com/spacetraveler/surface/probe/SurfaceShaderProbe.kt`）。

## 5. 未决问题

1. `Custom Function` 节点在 `.usda` 里的序列化格式没有公开文档（编辑器里只有二进制实现）→
   **本轮已解决**：手写 `.usda` + `gradlew :editor-asset:packageDebugAssets` 即可，不需要开编辑器。
   写法见 KB `06-api-surface.md` §4.0.4。
2. 探针通过后，`uvec2` 版 64 位哈希能否与 CPU 逐位一致（需 Kotlin 侧镜像实现做 JVM 对拍）。
   **仍未做**：本轮只验通道，没写真实高度场。
3. 真机（XR2 Gen2）的每像素预算完全未知，模拟器上的数字不能当真机预算 →
   **本轮升级为硬结论**：模拟器**根本测不出**这个数字（KB C70），必须真机。
4. 水面是否需要"真实波法线"（参考工程用 8–20 个正弦叠加）：本项目的海是大尺度海平面，
   可能要按"近处波浪 + 远处镜面"分档，未定。
5. 新发现的三条通用坑（`isVisible` 反复切失效、`SpatialViewContent` 重建、真实房间的墙挡视线）
   会影响**后续所有** Stage 内实体探针，已回写 KB §4.0.4.1，但项目内其它探针尚未按这三条复查。
