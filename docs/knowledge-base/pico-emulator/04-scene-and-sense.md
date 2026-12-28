# 模拟器的环境系统与空间感知数据

- 核实时间：2026-10-30 ~ 2026-10-31
- 结论档位：除标注外均为 `模拟器已验证`
- 相关：[01-capability.md](01-capability.md)、[06-api-surface.md](06-api-surface.md)

---

## 0. 一句话结论

**模拟器里的「那间房」是写死的；但它是真的带几何的，直接用 `sense` 扫就行。**
不要自建环境、不要自己在应用里再画一遍墙。

---

## 1. 「环境」是两层，别混为一谈

看到的房间画面，和 `sense` 给的数据，来自**两套不同的东西**：

| 层 | 实体 | 负责什么 | 证据 |
| --- | --- | --- | --- |
| **A. 画面** | `emulator/resources/` 下的 `Toren1BD.obj` / `.mtl` / `Toren1BD_Main.png` / `Toren1BD_Decor.png` / `Toren1BD.posters` | 透视里**看到**的地板、墙、海报 | `posters` 里写着 `poster wall / size 2 2 / position -0.807 0.320 5.316` |
| **B. 数据** | `/system/priv-app/ScenarioProvider/ScenarioProvider.apk`（Unity，包名 `com.pxr.scenarioprovider`，跑 `VirtualDisplayService`） | 给应用下发 **mesh + 平面** | 日志 `switching scene to Prefabs/LivingroomDay`、`Set Scene mesh and plane Infos, size=69/69/69/97` |

A 层的模型名在宿主程序里**是硬编码的**（整个 SDK 目录里 `Toren1BD` 只出现在那几个资源文件自身中，
没有任何二进制引用它）。所以「换一张假透视贴图」不可行。

---

## 2. 内置场景（写死，不可增删）

```
Prefabs/BedroomDay        Prefabs/BedroomNight
Prefabs/LivingroomDay     Prefabs/LivingroomNight
Prefabs/MesumDay          Prefabs/MesumNight      ← "Mesum" 是它自己的拼写（Museum）
```

由系统下发的 Scene ID 驱动（日志 `Scene ID changed from 1 to 2`），
应用层没有切换入口，只能由模拟器左侧栏的 **Scene** 按钮切。

### 2.1 为什么不能加自己的场景

| 想法 | 结论 | 依据 |
| --- | --- | --- |
| 往 `ScenarioProvider` 加第 7 个 prefab | ❌ | prefab 编译进 Unity 的 `assets/bin/Data`，没有外部加载入口 |
| 重打包 `ScenarioProvider.apk` | ❌ | 清单 `sharedUserId=android.uid.system`，必须厂商平台签名 |
| `setprop sys.pxr.emulator.sceneid` | ❌ | 只决定「选哪一档」，档位枚举在 APK 内；release build 拒绝 `adb root` |
| 在模拟器里多放一个虚拟场景模型 | ❌ | 宿主按固定名 `Toren1BD` 加载，没有场景清单 |
| 让 PICO OS 的「环境」多一项 | ❌ | 环境资产是系统级资源，选择界面在 `com.picovr.settings` |

**结论**：想在「更小的房间 / 更大的房间 / 带斜屋顶」上测，只能等真机。
模拟器只能验「流程通不通」，验不了「真实房间能不能识别」。

---

## 3. 空间网格：可用，而且很完整

官方文档里 `MeshTrackingManager` 是公开能力，但官方 Spatial Mesh 示例标注「需要 PICO OS 6 真机」，
所以「模拟器是否真的给网格」必须实测。**结果：给**（2026-10-30，状态 `RUNNING`）。
2026-11-14 升到模拟器 6.2.1 / SDK 6.2.8 之后，没拿到运行时权限 `com.picovr.permission.SPATIAL_DATA` 时，应用侧会停在 `PAUSED`，而场景网格服务仍在写 48 个锚点（[05-observed-limits.md](05-observed-limits.md) **C65**）。授权之后同一条 `loadAllAnchors` 在 1–3 s 内给出这 48 个锚点（**C66**）。6.1 没有这条权限。

```
MESH-PROBE: state=RUNNING waited=2000ms anchors=69 vertices=68941 triangles=78388
MESH-PROBE: dominant semantics -> UNKNOWN=36 LAMP=6 CABINET=5 CHAIR=4 PLANT=3
             WALL_ART=3 FLOOR=2 DOOR=2 WINDOW=2 TABLE=2 CEILING=1 SOFA=1 SCREEN=1 WALL=1
```

| 项 | 实测值 | 说明 |
| --- | --- | --- |
| anchor（子网格）数 | **69**（另一场景 48） | 按物体切块，不是一个整块 mesh |
| 顶点 / 三角面 | 约 **69k / 78k** | 一整个客厅的量级 |
| 就绪耗时 | 约 **2000 ms** | 启动后不能假设「立刻有」 |
| 语义标签 | `FLOOR / CEILING / WALL / TABLE / CHAIR / SOFA / CABINET / PLANT / LAMP / DOOR / WINDOW / WALL_ART / SCREEN` | 有大量 `UNKNOWN`（占一半以上） |

⚠️ **锚点数在不同会话里会变**（69 / 48 都出现过）。原因是场景不同或网格刷新程度不同，
**不是 bug**。写文档时不要写死一个数。

### 3.1 网格的三条硬限制

| 限制 | 说明 | 应对 |
| --- | --- | --- |
| **只在头显约 5 m 内** | 超出半径不加载 | 大空间要应用自己记录/拼接 |
| **不持久化** | 退出即失效 | 扫完自己存（JSON/二进制），下次先读存档再开 Provider |
| **只有近场精度够** | 远处面片稀疏 | 舱壁贴合只做近场 |

### 3.2 网格数据的三个坑（结构化程度超出预期）

| 坑 | 实测 | 应对 |
| --- | --- | --- |
| **语义是按顶点给的** | 一个 320 顶点的柜子锚点给 320 个 `CABINET`；一个锚点内部语义可能混杂 | 判性质看**主导语义**（该锚点内出现最多的标签） |
| **整面墙可能只在一个锚点里** | 整套房只有 1 个 `WALL` 锚点 | 不能假设「一个锚点 = 一面墙」 |
| **顶点是锚点局部坐标** | `MeshAnchor.vertices` 不是 Stage 坐标；场景整体还带约 **160° 的 Y 轴旋转** | 必须做 `position + q.rotate(v × scale)`，并核对整体朝向 |

地板锚点实测 **14.62 × 10.90 m**（LivingroomDay 是一片开放空间，比家用客厅大）。
做舱壁尺寸设计时不要按「普通客厅 4×5 m」估算。

---

## 4. 平面检测：也可用，而且带物体语义

- 实测一次拿到 **57 个平面**（另一次采样 97，随场景/冷启动浮动）。
- 首次非空要 **1~8 s**；`start()` 后立刻取**稳定返回 0**。
- 语义是「方向 / 类别」两段式：

```
VERTICAL/WALL      VERTICAL/DOOR      VERTICAL/WINDOW    VERTICAL/CABINET
HORIZONTAL_UPWARD/FLOOR     HORIZONTAL_UPWARD/CEILING
HORIZONTAL_DOWNWARD/BED     .../TABLE   .../CHAIR
```

即：**平面比网格更容易直接判断用途**（网格里 `WALL` 只有一个锚点，平面里墙是多个面）。

### 4.1 什么时候用哪个

| 目的 | 首选 | 理由 |
| --- | --- | --- |
| 贴合整面墙 / 整个房间轮廓 | **空间网格** | 有真实形状，能贴合 |
| 找「一个水平的可放置面」 | 平面检测 | 直接给朝向与边界，判断简单 |
| 记住某个装饰物的位置 | 空间锚点 | 持久化，重启可恢复 |

> 平面与网格是**同一份上游数据的两层抽象**，不是两套独立数据。
> 所以两者都会「启动后延迟到达」，都要轮询。

### 4.2 平面锚点的朝向约定（实测，与直觉不一致）

| 事实 | 证据 | 档位 | 影响 |
| --- | --- | --- | --- |
| `PlaneAnchor.transform.quaternion` **不是这个平面自己的朝向**，而是整栋房子的朝向：墙、床、桌、天花板共 **57 个平面的四元数完全相同** | 逐锚点打印 `q.rotate(X/Y/Z)`：恒为 `X≈(0.49,0,0.87)`、`Y=(0,1,0)`、`Z≈(-0.87,0,0.49)` | `模拟器已验证`（2026-10-31，SDK 6.1.9） | 不能靠 `quaternion` 得到"这面墙朝哪儿"；**水平面的面内两轴是局部 X 与局部 Z**（局部 Y 恒为世界竖直） |
| `boundingBoxSize.x` 沿局部 X、`.y` 沿局部 **Z**（对水平面而言"高"也在水平面内） | 同上；`HORIZONTAL_UPWARD/FLOOR size=4.92x2.91` 与同房间地板尺寸一致 | `模拟器已验证` | 用包围盒重建水平面时，第二维要乘局部 Z 轴，乘局部 Y 会把所有水平面判成"非水平" |
| 判"是不是水平面"只能看 **语义 + 局部 X/Z 轴的 `|y|`** | 按"局部 X/Y 是面内轴"写过一版，结果天花板、地板全部被拒（补齐到 0 块）；改成 X/Z 后 1 次轮询就拿到天花板 | `模拟器已验证` | 语义里还会混进 `VERTICAL/CEILING`（那是墙），必须再用几何过滤 |
| 空间**网格没有天花板几何**：48 个锚点里只有 1 块地板，`CEILING` 锚点不存在 | `MESH-SCAN: ... walls=13 horizontal=1`（只有 `floor@...`） | `模拟器已验证` | 要装"天窗/地窗"必须**两条数据源合用**：网格给墙与地板，平面检测补天花板 |

---

## 5. 语义标签的取值范围

| 数据源 | 语义粒度 | 覆盖率 | 能否直接当判据 |
| --- | --- | --- | --- |
| **平面** | 方向 + 物体类别 | 较好（墙/门/窗/柜/床/桌/椅都能认） | ✅ 优先用 |
| **网格** | 逐顶点物体类别 | **一半以上是 `UNKNOWN`** | ❌ 只能做辅助加权 |

**推论**：

1. 想「找墙」，先看平面；网格的 `WALL` 标签可能只覆盖很少的锚点。
2. 网格判性质要用**主导语义**，不要用「含某个标签就算」。
3. 不要写「靠语义标签识别出墙」这种单一判据——墙的标签可能缺失，
   几何（法线方向）必须作为主判据。

---

## 6. 官方文档与实测的差异

| 项 | 官方说法 | 实测 |
| --- | --- | --- |
| Spatial Mesh 示例 | 标注「需要 PICO OS 6 真机」 | 模拟器**可用** |
| 场景标定 | 未说模拟器是否可运行 | 模拟器有场景数据（假房间），可用 |
| 网格持久化 | 明确不持久 | 一致 |

**差异的处理原则**：以实测为准，但在文档里保留官方原文，方便下次核对是否版本变化。

---

### 6.1 静置网格读取与主线程耗时

2026-12-25，PICO Spatial SDK 6.2.8，StRoom1225 模拟器。房间静置时仍有网格更新通知。把 `MeshTrackingManager.loadAllAnchors()` 的发起位置切到 `Dispatchers.Default` 后，两段独立的 53 秒跟踪中，帧末返回后 AndroidUI 累计运行至少 20 ms 的 13 和 12 个间隔仍全部与全量读取重叠。应单独确认完成回调和主线程占用。发起调用的线程不足以推断完成回调线程。通知间隔和开销只代表本次模拟环境。见[实验及限制](../../testing/room-low-1225/report.md)。

## 7. 来源

- 《空间网格》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_环境感知（混合现实）_空间网格.md>
- 《空间锚点》 <https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_环境感知（混合现实）_空间锚点.md>
- 本机实测日志：`MESH-PROBE` / `PLANE-PROBE` 标签
