# PICO Emulator 能力边界（Spatial SDK / Kotlin 视角）

- 核实时间：**2026-10-30**，来源为 PICO 官方文档
- 用途：**初选前（12.24 之前）本项目唯一的运行环境**。官方《环境要求》原文：
  「目前，你可以使用 PICO Emulator 来运行场景」
- 姊妹文档：Unity 侧的能力表在 `E:\CivilizationSandbox\docs\architecture\PICO-emulator-capability.md`。
  **那份按 Unity SDK 的三条开发模式写，与本项目的 Spatial SDK 不是一套东西，不要混用。**
- **跨项目共享知识库（2026-10-31 起）**：模拟器、SDK API、赛事事实的规范版在
  `docs/knowledge-base\`（`pico-emulator/` 实测 + `pico-spatial-runtime/` 官方架构与性能预算 + `competition/`）。
  本文继续保留本项目的实测编号 C1–C15；新增结论优先写进知识库，这里只留指针。
  两套的分工：**「本机能不能跑」看 `pico-emulator/`，「官方怎么设计、预算是多少」看 `pico-spatial-runtime/`**，
  冲突以实测为准。

---

## 0. 一句话结论

**模拟器能验流程与逻辑，不能验观感与性能。**
对本项目最要紧的一条：**空间网格模拟 + 视频透视模拟都支持**，
所以 Step 3（immersion 过渡）与 Step 4（舱壁贴合）的**流程**可以在模拟器里先跑通。

> **2026-10-30 已实测跑通**：环境安装、构建 APK、模拟器启动、空间应用运行全部通过。
> 其中**空间感知确实在跑**（`SPR-OpenXRPicoSpatialSensingExtension: onSenseDataUpdatedPICO`），
> 空间 UI 节点树 134 个节点。安装步骤与坑见
> [`../handover/environment-setup.md`](../handover/environment-setup.md)。

---

## 1. 安装（硬门槛，版本不能随便选）

官方只接受这四个 Android Studio 版本：

```
2025.1.1 / 2025.1.2 / 2025.1.3 / 2025.1.4
```

```
① Android Studio（上述四版之一）
② SDK Manager → 勾 Show Package Details
   → Android SDK Platform 35 (VanillaIceCream)
   → Sources for Android 35
③ Plugins → 齿轮 → Install Plugin from Disk → PICO Spatial Plugin 的原始 .zip
   （★ 直接导入原始 zip，切勿解压）
④ 重启 IDE → Settings > Languages & Frameworks > PICO Spatial Tools
   → 勾 PICO Emulator → Apply
⑤ Device Manager → + → Create PICO Emulator → 启动
```

**关键认知**：Emulator **不是独立程序**，是 Android Studio 的 Device Manager 里的一台虚拟设备。
装它必须先有 Android Studio 与 PICO Spatial Plugin。

### 系统要求

| 项 | 要求 | 本机实测（2026-10-30） |
| --- | --- | --- |
| OS | Windows 10 64 位及以上 | ✅ Windows 11 |
| **RAM** | **≥ 16 GB** | ⚠️ 15.8 GB，**踩线** |
| 磁盘可用 | ≥ 40 GB | ✅ C: 395 / D: 898 GB |
| CPU | ≥ Intel Core i5 | 未记录 |
| GPU | ≥ NVIDIA GTX 1060 | ✅ RTX 3080 Ti Laptop |

### 本机已具备（2026-10-30 已补装完毕）

| 项 | 状态 |
| --- | --- |
| Android Studio | ✅ **2025.1.4.8**（build 251.27812.49）装在 `E:\AndroidDev\android-studio` |
| JDK | ✅ **AS 自带 JBR 21.0.8**（`E:\AndroidDev\android-studio\jbr`）。**插件要求 `jdk.minMajor=21`，不再用 JDK 17** |
| Android SDK | ✅ 独立一套：`E:\AndroidDev\sdk` |
| ├ Platform 35 / Sources 35 | ✅ 均已装 |
| ├ build-tools | ✅ `35.0.0` / `36.0.0` |
| └ `emulator` 包 | ✅ 已装 |
| PICO Spatial Plugin | ✅ 6.1.1（JetBrains 市场免费，**无需登录官网**） |
| PICO Emulator | ✅ **6.2.1（build 2611101711）**（2026-11-14 从 6.1.0 升级；Android 16 / PICO 6.2.0 / API 36），`docs/emulator/pico-sdk`，旧树备份 `docs/emulator/pico-sdk-6.1.0` |

> **注意**：官方那套「Device Manager → Create PICO Emulator」需要 IDE 图形界面。
> 本次为可复现性改走 **命令行**（直接把 emulator 包按 SDK 布局摆好 + 手建 AVD），
> 效果等价。命令与三个必踩的坑见 [`../handover/environment-setup.md`](../handover/environment-setup.md) 第 3 节。

---

## 2. Spatial SDK 在模拟器里能做什么

官方《什么是 PICO Emulator》列出的能力：

| 能力 | 对本项目的意义 |
| --- | --- |
| 安装 `.apk` | 日常部署 |
| 推送 `.obb` / **`.bundle`** | **3D 资源管线可在模拟器验证**（`editor-asset` 编出的 `.bundle`） |
| 模拟**眼手交互**或手柄交互 | 空间交互能调 |
| 键盘映射为手柄按键 | 无手柄也能操作 |
| UI 调试：性能数据 / 包围盒 / 碰撞体 / 坐标轴四种模式 | Compose UI 布局与碰撞体排查 |
| **MR 模拟：视频透视模拟 + 空间网格模拟** | **Step 3 与 Step 4 的关键** |

### 明确**不支持**（官方《了解 PICO Emulator 与真机的差异》，Spatial SDK 段）

> **补充实测（2026-10-30）**：官方能力表写明 **PICO Spatial 模式交互只支持「系统键盘」**。
> 本地验证一致：`ControllerTrackingProvider.supportState = DEVICE_NOT_SUPPORTED`、左右手位姿全为 `null`；
> 鼠标事件到应用只有屏幕像素（`z=0`、`kind=Unknown`、`targetedEntity=null`）。
> **结论：模拟器无法提供手柄指向光线，也无法在应用层还原 3D 命中点。**
> 因此模拟器阶段「需要点的控件放 2D 窗口，Stage 只用来看」，详见
> [`ADR-0004`](ADR-0004-stage-immersion-and-singleton.md) §4.6。

| 不支持 | 对本项目的影响 |
| --- | --- |
| 全身动捕、独立追踪 | 本项目用不到，无影响 |
| SpatialML | 未规划，无影响 |
| 8K 与 HEVC 视频 | 若舷窗外用视频素材，格式要注意 |
| **开启高清 UI 渲染** | **需核实**：Compose 界面在模拟器上是否分辨率不足，影响视觉判断 |

## 3. 与真机的体验差异（只能看流程，不能评观感）

| 差异 | 说明 |
| --- | --- |
| **分辨率** | 模拟器 **2K**，低于真机 → **评分项「界面视觉 15 分」不能在模拟器上评估** |
| **FOV** | 模拟器 FOV 小于真机 → 可视范围偏小 |
| **视觉效果** | 面板大小 / 距离感与真机不同（视觉误差 + 观察距离 + 硬件差异） |
| **注视点渲染** | 模拟器不可用 |
| **眼手交互的 Z 轴** | 手模**不能沿 Z 轴移动**，只能移动摄像机来等效 → **垂直方向的抓取/推动手感无法验证** |
| 手势交互 | 后续计划支持键盘模拟手势，当前待确认 |

## 4. 结论纪律

每条空间相关结论必须标三档之一：

- `模拟器已验证` —— 流程通、逻辑对，**不代表**观感与性能达标
- `真机已验证` —— 初选后借到 Space Pro 才能写
- `未验证` —— 尚未跑过

**禁止**：把模拟器帧率、发热、分辨率感受写成参赛材料（评分要求真机表现）。

## 5. 本项目哪些步骤能在模拟器完成

| 步（见 README 第 3 节） | 模拟器能否验 | 说明 |
| --- | --- | --- |
| 0 装 Android Studio + JDK 17 | — | 前置 |
| 1 Spatial WindowContainer 模板建工程 | ✅ | 模板能跑起来就算过 |
| 2 填 SDK 版本 | ✅ | 构建成功 |
| 3 `Stage` + 过渡手感 | ❌ **已取消** | 沉浸度**代码层走不通**（C5/C6），产品决定不做，见 ADR-0004 |
| 4 `sense` 空间网格 | ✅ **模拟器已可用** | `MeshTrackingManager` 实测拿到 **69 锚点 / 68941 顶点 / 78388 三角形**，语义含 `WALL / FLOOR / CEILING / DOOR / WINDOW`（§6.2）。网格来自环境预设场景，精度高于真机 SLAM |
| 5 最小宇宙生成 + 量面数帧率 | ❌ **面数可量，帧率不可** | 帧率跑在 PC 上，与 Space Pro 无关 |
| 6 多窗口 | ✅ | 评分硬指标，容器行为可验 |

> **补充（2026-10-30 晚）**：环境系统能不能加自定义场景已调研，结论是**不能**；
> 但**不需要**加 —— 环境自带空间网格，直接扫即可。房间几何由
> `RoomScan.fromMesh()` 从网格算出，见 [`ADR-0005`](ADR-0005-emulator-environment-and-test-room.md)。

## 6. 实测记录（2026-10-30，模拟器 + `com.spacetraveler`）

工程从 `template/planar_window_container` 生成，AGP 8.8.2 / Kotlin 2.0.0 / Spatial BOM 6.1.9。

| # | 结论 | 档位 |
| --- | --- | --- |
| C1 | 模板生成的工程**原样构建成功**，装到模拟器能起 | `模拟器已验证` || C2 | `WindowContainer` 与 `Stage` **可共存**：一个默认容器 + 一个 `openStage` 的 Stage | `模拟器已验证` |
| C3 | `Compose` UI 在模拟器渲染**字体模糊但可读**，布局判断可用 | `模拟器已验证`（观感不可评） |
| C4 | `PortalComponent` / `MeshResource` **不需要 `.bundle`** 也能建 | `模拟器已验证`（未出画面——见 V5） |
| C5 | `StageImmersionManagerImpl` 在 Kotlin 元数据里是 **`internal`**，应用层无法调用 | `模拟器已验证`（编译期拦截） |
| C6 | `openStage` **没有 immersion 参数**，`bundle` 只是原样透传的元数据 | `模拟器已验证`（查签名） |
| C7 | **模拟器截图不可用**：Built-in Screen 带 `FLAG_SECURE`，`adb screencap` / `screencap -d 2` 全是黑图；VR 合成层也不在 Android display 里 | `模拟器已验证` |
| C8 | `MeshResource` + `UnlitMaterial` + `TextureResource.create(Bitmap)` 可在应用层全程序化构造，**零 `.bundle` 依赖** | `模拟器已验证`（编译 + 实体创建日志） |
| C9 | **平面检测在 Spatial 模式下真的给数据**：`PlaneTrackingManager` 拿到 **57 个平面**，含 `VERTICAL/WALL`、`HORIZONTAL_UPWARD/FLOOR`、`VERTICAL/DOOR`、`VERTICAL/WINDOW` 等语义 | `模拟器已验证`（见 §6.2） |
| C10 | 平面数据**到达有延迟**，`start()` 后立刻取会是 **0**。同一份代码先得 `count=0`、后得 `count=57` | `模拟器已验证`（见 §6.2） |
| C11 | `adb shell screencap -p` **能截到空间内容**（2064×2208），与 C7 冲突，见 §6.3 | `模拟器已验证` |
| C12 | **`screencap` 在新构建上复现成功**（2026-10-31）：2064 × 2208 / 4.39 MB，采样 `190,191,181` 等与房间材质吻合。**截图可用于视觉回归**，不要再引用 C7 | `模拟器已验证` |
| C13 | **鼠标无法命中 3D 实体**：指针事件是 `kind=Unknown, z=0.0, target=null`（2D 触摸），因此 `detectSpatialDragGesture` 的 `targetEntity` 恒为 `null`，`InteractableComponent` 形同虚设 | `模拟器已验证`（日志）；未找到替代输入方式，见 §7 |
| C14 | `CollisionComponent` + `InteractableComponent` **能建、不崩**（PBR 材质同理）；但「抓住实体拖动」**一次都没跑到** | 仅验证构造（`模拟器已验证`），交互未验证 |
| C15 | **模拟器从不给手柄位姿，因此没有手柄射线**。唯一一次 `CTRL-PROBE: supportState=SUPPORTED, start=SUCCESS` 的样本里 `left=null right=null`；其余各次为 `DEVICE_NOT_SUPPORTED / PENDING`。手柄键位映射的是**宿主键盘键码**（`controller_settings.ini` 实测 `LcGrip='E'`、`RC_A=32`），`adb shell input keyevent` 注入与宿主真实按键都**不产生任何指针事件**（`pointer` 日志零条） | `模拟器已验证` |

> C5/C6 直接导致「不做沉浸度」这个产品决策，见 [ADR-0004](ADR-0004-stage-immersion-and-singleton.md)。
> 详细过程与截图路径见 [`../handover/handoff-2026-10-30.md`](../handover/handoff-2026-10-30.md)。

### 6.1 截图：能截，但要挑对通道（C7 已被 C12 推翻）

**结论**：`adb shell screencap -p` 能拿到**空间内容的像素**（2064×2208），可以用来做像素级回归。
统一入口是项目里的 `tools/emulator/shot.py`，流程与坑见
[`.cursor/skills/emulator-screenshot/SKILL.md`](../../.cursor/skills/emulator-screenshot/SKILL.md)：

```powershell
python tools/emulator/shot.py out.png                        # 单帧
python tools/emulator/shot.py out.png --burst 8 --hide-panels # 连拍取证
python tools/emulator/shot.py --diff a.png b.png             # A/B 逐块求差
```

四条要记住的（2026-11-04 实测，见 KB C38–C41）：

| 项 | 事实 |
| --- | --- |
| 宿主抓窗口 | `ImageGrab` / `CopyFromScreen` = **白屏**；只有 `PrintWindow` + `PW_RENDERFULLCONTENT` 能出图，且只有窗口尺寸 |
| `screencap --spatial` | **本机不支持**（`unrecognized option`），别照抄 pico-cli 的实现 |
| 模拟器自带 API | `adb emu screenrecord screenshot <宿主绝对目录>` 可用，内容与 adb 同帧 |
| 空间层不一定进图 | KB C20：单张截图**不能**用来断言"没渲染出来"，必须连拍或前后对比 |

**不要**再把黑图当成"应用没渲染"的证据（KB C21：先做 2D 首页对照）。

### 6.2 模拟器的「环境系统」到底是什么（2026-10-30 新增，解掉 §7 第 1 条）

PICO Emulator 里那套房间场景，实现是一个 **system priv-app**：

```
/system/priv-app/ScenarioProvider/ScenarioProvider.apk   ← Unity 应用
进程名 com.pxr.scenarioprovider，跑一个 VirtualDisplayService
```

它做三件事：渲染模拟场景、算光照 IBL、**把该场景的 mesh / 平面信息导给应用**。
日志里能直接看到这条链路：

```
[ScenarioProvider] Scene ID changed from 0 to 2, switching scene to Prefabs/LivingroomDay
[ScenarioProvider] SceneMeshBehaviour, GetSceneMeshInfos end, meshLod=High, validCount=69
[ScenarioProvider] SceneMeshBehaviour, GetScenePlaneInfos end, rotation=180, validCount=97
[ScenarioProvider] Set Scene mesh and plane Infos, size=69/69/69/97
```

**内置场景是写死的**，只有这几个 prefab（Day/Night 各一）：

```
Prefabs/BedroomDay      Prefabs/BedroomNight
Prefabs/LivingroomDay   Prefabs/LivingroomNight
Prefabs/MesumDay        Prefabs/MesumNight      （"Mesum" 是 SceneProvider 自己的拼写）
```

**不能加自定义场景**。理由（不是猜的）：

- prefab 路径是编译进 Unity asset bundle 的常量，`global-metadata.dat` 里没有
  `StreamingAssets` / 外部 `.bundle` 加载入口；
- 该 APK 是 `sharedUserId=android.uid.system` 的 priv-app，重打包会破坏平台签名；
- 场景选择由系统下发 Scene ID 驱动，应用层没有暴露入口。

> 所以「往模拟器环境系统里塞一个立方体房间」这条路是**堵死的**。
> **但这不需要走**：环境本身导出空间网格，直接扫就是那间屋的真实几何（见 §6.3）。

**但平面数据是真的可用**——这是本次最重要的修正：

| 项 | 实测 |
| --- | --- |
| 是否给平面 | ✅ `count=57`（LivingroomDay 场景），另一次采样 `count=97` |
| 语义 | `VERTICAL/WALL`、`VERTICAL/DOOR`、`VERTICAL/WINDOW`、`VERTICAL/CABINET`、`HORIZONTAL_UPWARD/FLOOR`、`HORIZONTAL_UPWARD/CEILING`、`HORIZONTAL_DOWNWARD/BED`、`.../TABLE`、`.../CHAIR` |
| 到达时间 | 首次非空约 **1~8 s**，随场景冷启动浮动 |
| 陷阱 | `start()` 后立刻 `loadAllAnchors()` 稳定返回 **0**。**必须轮询**，否则会得出"模拟器不支持平面"的错误结论 |

对应代码：`universe/adapter/PlaneProbe.kt`（轮询到非空，上限 15 s）。

### 6.2.1 空间网格同样可用（2026-10-30 晚实测）

平面的**上游数据**就是网格。`MeshTrackingManager` 在模拟器上能拿到完整几何：

```
MESH-PROBE: state=RUNNING waited=2000ms anchors=69 vertices=68941 triangles=78388
MESH-PROBE: dominant semantics -> UNKNOWN=36 LAMP=6 CABINET=5 CHAIR=4 PLANT=3
             WALL_ART=3 FLOOR=2 DOOR=2 WINDOW=2 TABLE=2 CEILING=1 SOFA=1 SCREEN=1 WALL=1
```

| 项 | 实测 |
| --- | --- |
| 是否给网格 | ✅ 69 个 `MeshAnchor`，共 68941 顶点 / 78388 三角形 |
| 语义粒度 | **按顶点**：一个 320 顶点的柜子锚点给 320 个 `CABINET` → 判性质要看**主导语义** |
| 结构分布 | 整套房的墙几乎都在**同一个 `WALL` 锚点**里（只有 1 个 WALL 锚点） |
| 坐标系 | `MeshAnchor.vertices` 是**锚点局部坐标**，必须 `position + q.rotate(v × scale)` 变换；场景整体还带约 160° 的 Y 轴旋转 |
| 地板 | 含原点的 FLOOR 锚点实测 **14.62 × 10.90 m**（这个场景是一大片开放空间） |
| 陷阱 | 与平面一致：`start()` 后立刻取是 0，必须轮询 |

> 官方示例 `PICO-Spatial-SDK-Samples` 的 Spatial Mesh 标注"需要 PICO OS 6 真机"，
> 但那是说**真实环境扫描**要真机；模拟器的**预设场景**同样通过这条 API 导出网格，实测可用。

对应代码：`universe/adapter/MeshProbe.kt`（探针）、`room/MeshRoomScan.kt`（网格 → 墙面）。

### 6.3 C7 需要修正：截图是能拿到的

同一台模拟器上 `adb shell screencap -p /sdcard/x.png` 得到 **2064×2208** 的画面，
采样点颜色与场景里 `UnlitMaterial` 的 `setBaseColor` **逐通道吻合**：

| 采样点 | 实测 RGB | 对照 |
| --- | --- | --- |
| 画面中部 | `107,112,122` | `WALL_COLOR = (0.42, 0.44, 0.48)` × 255 |
| 画面上部 | `50,54,58` | `CEILING_COLOR = (0.20, 0.21, 0.23)` × 255 |

**修正后的结论**：`screencap` 能拿到**空间内容的像素**，可以用来做像素级回归
（比"人眼看"可自动化）。C7 里"三者全黑"的结论只在**当时那种取值方式**下成立，
后续要用截图做验证时先按本节复现一次，不要直接引用 C7。

## 7. 未核实

| # | 项 | 影响 |
| --- | --- | --- |
| ~~1~~ | ~~空间网格模拟用的是**预设房间**还是可自定义~~ | **已查清（2026-10-30）**：预设房间（Bedroom / Livingroom / Museum × Day/Night），**不可自定义**；但平面数据真会送到应用。见 §6.2 |
| 2 | 「不支持高清 UI 渲染」对 Compose 布局的具体表现 | 决定 UI 评审能否在模拟器做 |
| ~~3~~ | ~~模拟器实际内存占用~~ | **已实测（2026-10-30）**：qemu ≈ 3.5 GB，应用 PSS ≈ 221 MB。真实门槛是 `memoryCheckFloorGb=15`，本机 15.77 GB **过线并能 boot**。见 [`../handover/environment-setup.md`](../handover/environment-setup.md) |
| 4 | 视频/音频素材的播放行为 | 舷窗外若用视频要提前确认 |
| 5 | **虚拟装置的持久化位置**（玩家摆放的操作台重启后是否回原位） | 决定摆件系统用 `sense` 锚点还是自家坐标系；模拟器未必模拟锚点持久化 |
| ~~6~~ | ~~**模拟器有没有能产生 3D 射线/手柄输入的开关**（C13 的替代路径）~~ | **已查清（2026-10-31）**：开关有，但**没用**。左栏有「手柄按键模式」（`keyboard_button`）与控制器键位映射页，官方也确有「手柄模式」；问题是**模拟器从不输出手柄位姿**（C15）——`SUPPORTED` 状态下 `left/right` 仍为 `null`。没有位姿就没有射线，`targetedEntity` 恒为 `null`。**结论：抓取拖动只能等真机**（`cockpit-systems.md` V12） |
| 7 | 舷窗玻璃 PBR 在**无光源**的 Stage 里实际渲染成什么样 | 决定窗框自发光兜底（0.06）够不够；不够就整体回退 Unlit（`cockpit-systems.md` V13） |

## 8. 来源

- PICO 官方《什么是 PICO Emulator》（Spatial 文档族）
- PICO 官方《了解 PICO Emulator 与真机的差异》（Spatial 文档族）
- 入口：`https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt`
