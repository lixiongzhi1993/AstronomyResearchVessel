# ADR-0030：热点逻辑要不要改写成 C++

- 状态：**已决策（2026-11-27）：不整体迁移**；只保留 §7 的单内核试点门槛。**本轮只做可行性分析，未改一行代码。**
- 触发：负责人提出「Kotlin 效率似乎较低，能否把复杂逻辑 / 性能占用高的代码改用 C++」
- 相关：[ADR-0029](ADR-0029-starmap-mesh-build-offload.md)、
  [`docs/knowledge-base/pico-emulator/06-api-surface.md`](../knowledge-base/pico-emulator/06-api-surface.md) §4.0.5 / §7.4.1、
  [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 20 次
- 规则依据：`first-principles.mdc`（原则 1 → 2 → 3）、`modular-decoupling.mdc`（禁止为未来抽象）、
  `research-before-decide.mdc`（结论落文档）、`gpu-dual-path.mdc`（逐像素工作优先走 GPU）

---

## 1. 结论（先给答案）

**不建议把复杂逻辑整体改写成 C++。** 三条理由，按证据强度排序：

1. **实测热点不在 Kotlin 算术，而在平台原生调用与对象分配。** 星图跨档 919–1284 ms 里，
   `replaceWithMeshModel`（SDK 内部原生上传）占 43–101 ms，其余是"建点 + 建顶点"的
   **分配与对象化**；把它搬后台 + 去掉重复哈希（都还是 Kotlin）后，主线程帧体最大已降到 33 ms。
   同一段业务，改语言最多省"生成"那一半，省不掉 SDK 那一半。
2. **SDK 的网格入口是 `List<Vector3>` / `List<Color4>`**（见 §3.2 API 原文）。
   C++ 算完仍须在 JVM 侧造出上万个对象交给 SDK，这一层按 API 现状无法绕过 ⇒ C++ 的收益上限被卡住。
3. **落地成本直接打穿本项目的验证与工程约定**：模拟器是 **x86_64**，当前只打 `arm64-v8a`；
   NDK / CMake 未安装；4300+ 条 JVM 单测是主要安全网。详见 §5。

**该做的替代路径（已有实证）**：同语言改平铺数组 → 后台化 → 逐像素/逐顶点的工作走 GPU 着色器。
这三条已经解决过本项目**所有**量级 ≥ 40 ms 的热点（§4.2）。

---

## 2. 判断口径：什么叫"Kotlin 效率低"

先把"效率"拆成四个互不相同的量，否则讨论会滑成语言偏好：

| 量 | 含义 | 本项目当前读数 | 改 C++ 能不能动它 |
| --- | --- | --- | --- |
| A. 主线程帧时间 | 一帧里同步花掉的时间 | 帧体均 **18–21 ms**、最大 **33 ms**（`ST/starMap` 3–12 ms） | 只能动其中"本项目自己算"的那部分 |
| B. 单次重建时长 | 一次跨档 / 一次建槽 | 生成 79–273 ms（**后台**）+ 上传 43–101 ms（主线程） | 能省前者，省不了后者 |
| C. 平台资源调用 | `createWithMeshModel` / `replaceWithMeshModel` | **≈ 0.5 s / 次**、**11.5 ms / 1000 顶点** | **不能**：那是 SDK 原生引擎内部 |
| D. CPU 占用 / 功耗 | 后台线程吃多少核 | 巡航空闲时单核 ~20% | 能动（后台计算变快） |

**关键**：A 与 B 已经由 ADR-0029 的后台化解决；C 是语言无关的原生调用；D 是唯一还留给
C++ 的空间，但它不在 `first-principles.mdc` 的三条优先级里（没有功耗预算，也没有发热投诉）。

---

## 3. 平台与工具链事实（决定可行性，不是风格问题）

### 3.1 本项目现在没有任何原生代码

| 事实 | 证据 | 档位 |
| --- | --- | --- |
| 无 `externalNativeBuild` / `CMakeLists.txt` / `.cpp` / `System.loadLibrary` | 全仓检索为空；`app/build.gradle.kts` 只有 `abiFilters.add("arm64-v8a")` | 已核实（静态） |
| debug APK 的 `lib/` 只有 1 个第三方 `.so`（`libandroidx.graphics.path.so`） | 解包 `app-debug.apk`：`lib_entries=1` | 已核实（静态） |
| 本机 SDK **没有** NDK、没有 CMake | `E:\AndroidDev\sdk` 下只有 `build-tools / cmdline-tools / emulator / platform-tools / platforms / sources / extras` | 已核实（2026-11-27） |
| 模拟器 ABI 是 **x86_64** | `adb shell getprop ro.product.cpu.abi` → `x86_64`；`abilist` → `arm64-v8a,x86_64` | 已核实（2026-11-27） |

**后果**：一旦引入 `.so` 且只打 `arm64-v8a`，**模拟器加载失败**——而模拟器是本项目当前
唯一的运行期验证通道（真机验证仍为 `未验证`）。要保住这条通道，必须同时出 `x86_64`：
两条 ABI、两份机器码、NEON/SSE 两套向量路径，构建时间与回归面都翻倍。

### 3.2 SDK 的网格入口是对象列表，不是裸缓冲

官方 API 原文（`docs/pico-cli-corpus/.../api-reference/com.pico.spatial.core.ecs.resource.md`）：

```kotlin
class MeshModel @JvmOverloads constructor(
    val positions: List<Vector3>,
    val triangleIndices: List<Int>,
    val normals: List<Vector3>? = null,
    val tangents: List<Vector4>? = null,
    val uv0: List<Vector2>? = null, val uv1: List<Vector2>? = null,
    val colors: List<Color4>? = null
)
```

`MeshModel` 内部确实落成 `FloatArray`（KB 06 §4.0.5 的字节码核实），但**公开入口只收对象列表**。
所以"原生算顶点"必然要付两次代价：

1. JNI 把 `float[]` 传回 JVM（拷贝，12k 顶点 × 3 分量 ≈ 144 KB/次）；
2. 为了构造 `MeshModel`，把这 144 KB 再拆成 **12k 个 `Vector3` + 12k 个 `Color4`**（堆对象）。

当前 Kotlin 代码**已经在付第 2 笔**（`StarMapSandboxMesh.buildDotMeshModel` 里逐顶点 `Vector3(...)`）。
C++ 只能消掉第 1 笔之前的那段算术，**第 2 笔一分不少**。这就是"收益上限"的来源。

### 3.3 更大的两笔开销本来就在原生层

| 调用 | 实测 | 语言能不能改 |
| --- | --- | --- |
| `MeshResource.createWithMeshModel` | **≈ 0.5 s / 次**（36 槽冷建 ≈ 十几秒，最终靠分帧闸门摊开） | 不能，SDK 原生 |
| `replaceWithMeshModel` | **11.5 ms / 1000 顶点**（12k 顶点 → 43–101 ms） | 不能，SDK 原生 |

C++ 写进同一套 API 还是这两笔。**把"Kotlin 慢"当结论，会去优化唯一不缺的那一段。**

---

## 4. 实测证据：热点到底花在哪

### 4.1 星图跨档（最近一次，最完整的一次拆解）

| 阶段 | 读数 | 归属 |
| --- | --- | --- |
| 修复前单帧 | **919–1284 ms**（`ST/starMap`） | 主线程，同步生成 + 上传 |
| 修复后：生成 | **79–273 ms** | `Dispatchers.Default`（后台） |
| 修复后：上传 | **43–101 ms** | 主线程 `replaceWithMeshModel`（平台） |
| 修复后帧体 | **最大 33 ms**，`ST/starMap` 3–12 ms，`am_anr` 0 | 模拟器已验证 |

其中 919–1284 → 79–273 的下降，**原因是去掉了 `sortedBy { fnv1a64("dot/$key") }` 的重复求值**
（约 120 万次字符串拼接），不是换了语言。同一轮里换语言得不到这个结果：慢在重复劳动。

### 4.2 本项目已解决的大热点，全部不是靠 C++

| 热点 | 原代价 | 采用的解法 | 结果 |
| --- | --- | --- | --- |
| 云层 CPU 光栅 | 43–51 ms/帧（覆盖率升高时 51） | 搬进着色器 | 每帧 CPU 归零 |
| 地表 CPU 光栅 `t2Raster` | **136 ms/帧**（整帧 193 ms） | 搬进着色器（地貌五槽） | 该机位不再出现 `t2Raster` |
| 银河图集烘焙 | 26 格 × 64 px × 2 倍超采样 ≈ **15 s** | 离线烘焙成入库资产（393 KB） | 运行时读一次 |
| HUD 七张贴图 | `ST/updateHud` **4985 ms**（首帧） | 搬后台 | 15–36 ms |
| 地形 36 槽首装 | 36 × 0.5 s | 分帧闸门（100 ms/帧） | 合计 1081–2383 ms 摊开，`am_anr` 0 |
| 星图点云 | 919–1284 ms | 去重哈希 + 后台 | 79–273 + 43–101 ms |

规律很清楚：**要么减少重复计算，要么搬后台，要么搬 GPU。** 三条都不需要 NDK。

### 4.3 宿主微基准（只用来判断量级，不能当设备结论）

用与 `buildDotMeshModel` 同形的负载（38 053 组筛选 + 3 000 点 × 4 顶点展开 + 平铺写出）：

| 变体 | 宿主耗时（best of 15） |
| --- | --- |
| Java/JVM 平铺 `float[]` | **0.27 ms** |
| Java/JVM 对象风（每点 new 小对象） | **0.35–0.49 ms** |
| C++ `-O2` 平铺 | **0.06–0.07 ms** |
| `ArrayList<Float>` 攒 3132×8 再 `toFloatArray` | **0.39 ms** |
| 同上改 `FloatArray` 直写 | **0.074 ms**（≈ 5×） |

档位：**未验证**（宿主 x86_64 / Java 21 / g++ 16.1，非 ART、非真机；只用于量级判断）。

两个可用的推论：

1. 算术内核本身是**亚毫秒**量级。设备上这段业务实测 79–273 ms，说明成本不在浮点运算，
   而在**逐点分配（`ChartVector`、`Vector3`、`Color4`、`ArrayList<Float>` 装箱）+ 对象化 + 模拟器调度**。
   （这是推断，§6 给了把它坐实的三条探针。）
2. 同样的"去分配"收益，`FloatArray` 直写就能拿，**不需要跨语言**；5× 的差距来自装箱，不来自 JIT。

---

## 5. 改 C++ 的落地成本（本项目口径，不是通用讨论）

| 项 | 具体代价 | 依据 |
| --- | --- | --- |
| 工具链 | 装 NDK + CMake（约 1–2 GB），破坏"整包搬机器即可离线开发"的现状 | 本机 SDK 无 ndk/cmake；`docs/handover/portable-dev-environment.md` |
| ABI | 必须同时出 `arm64-v8a` + `x86_64`，否则模拟器加载失败 | §3.1 实测 |
| 数据边界 | 每次重建额外一次 `float[]` 拷贝；仍要造 12k `Vector3` + 12k `Color4` | §3.2 API 原文 |
| 测试 | 现有安全网是 4300+ 条 JVM 纯函数测试（`--check`/BDD 均按此设计）；原生内核要另建宿主构建 + JNI 装载才能进测试，等于第二套测试管线 | `bug-knowledge-base.mdc`、`maintain-index.mdc` |
| 调试 | 原生崩溃是进程级；本项目定位手段是 `logcat` + `FRAME` 明细 + 调试指令，原生栈接入要多一轮 | `docs/architecture/debug-command-channel.md` |
| 构建回合 | 每改一行要过 CMake + 双 ABI；当前单测回合已是数分钟级 | 交接文档里的构建耗时 |
| 合规 | 16 KB 页对齐等原生打包要求（Android 15 起；PICO OS 6 是否强制 **未核实**） | 未核实 |

估算（**未验证**）：NDK 接入 + 双 ABI + CI 约 1–2 人日；每移植一个内核按原实现 2–4 倍工时；
原生测试骨架约 1 周。**这些成本换来的上限，是 §3.3 里两笔原生调用之外的那一小段。**

---

## 6. 候选清单：逐个判"值不值得"

| # | 模块 | 现状成本 | 在主线程？ | C++ 理论收益 | 判决 |
| --- | --- | --- | --- | --- | --- |
| 1 | 星图点云 / 体积雾生成 | 79–273 ms/次 | 否（已后台） | 中（省分配），但**帧时间收益为 0** | **先改 Kotlin `FloatArray`**；C++ 不做 |
| 2 | 地形块网格（625 顶点 × 多层噪声） | 后台生成；每槽 ~30 ms 主要是 `createWithMeshModel` | 否 | 低（算术占比小） | 不改 |
| 3 | 云层 CPU 光栅（兜底路径） | 43–51 ms/帧 | 是 | 高但不够（51→30 ms 仍超预算） | 正解是 GPU，**已做** |
| 4 | 地表 `t2Raster` | 136 ms/帧 | 是 | 同上 | **已由着色器取代** |
| 5 | 星尘网格重建 | 2.74 ms 均 / 12.25 ms 最坏，40 Hz 轮转 | 是 | 中低（仍被 `replaceWithMeshModel` 卡住） | 不改 |
| 6 | 银河图集 / 黑洞透镜烘焙 | 秒级 | 否 / 离线 | 中 | **已离线化成资产** |
| 7 | HUD 贴图 | 首帧 4985 ms → 15–36 ms | 否（已后台） | 低 | 不改 |
| 8 | 轨道环 / 轨道路径 | 7–24 ms（降采样后） | 是 | 中低 | 先降采样，不改语言 |

**没有一项**满足"主线程 + ≥ 4 ms/帧 + 纯数值 + 无法 GPU 化"这四条同时成立。

---

## 7. 什么时候才允许开 C++（门槛，不满足就不许动）

必须**同时**满足，且每一条都要有读数：

1. 该内核在**真机**上单次 ≥ **4 ms**，且位于**主线程帧路径**（后台再慢也不换语言，只影响功耗）；
2. 已做完"同语言去分配"（`FloatArray` 直写、去掉逐点 `ChartVector`/`Vector3` 临时对象），复测仍超预算；
3. 无法改成 GPU 着色器（或已证明 GPU 路径不可用，按 `gpu-dual-path.mdc` 记录降级原因）；
4. 内核是纯数值、无 SDK 类型、输入输出都是 `FloatArray`（跨 JNI 只传裸缓冲，不传对象）。

试点形态（满足上述条件后）：

- 领域层接口不变，只在适配层加 `expect/actual` 或 `HotKernel` 接口，**组合根一处选择**实现；
- 原生侧只做纯函数，宿主构建 + JVM 测试双跑，判定"同输入同输出、逐位一致"；
- 同时出 `arm64-v8a` 与 `x86_64`，否则模拟器通道断掉；
- 失败即回退 Kotlin 实现，日志写明退了什么（与 `gpu-dual-path.mdc` 同一条纪律）。

**先决条件**：先把 §6 的三条探针加上（生成 / `MeshModel` 构造 / `replaceWithMeshModel` 分开计时），
证明"生成"这一段在设备上确实 ≥ 4 ms/帧且是主线程。没有这三个数，任何语言迁移都是凭感觉。

---

## 8. 建议的执行顺序（若要继续优化性能）

1. **P1 先补测量**：星图重建与地形建槽各加三段计时（生成 / 构造 / 上传），一轮模拟器即可。
2. **P2 同语言去分配**：`StarMapPointCloud.PendingDots` 的 `ArrayList<Float>` → 预分配 `FloatArray`；
   逐点 `ChartVector` 临时量 → 标量展开。预期重建时长再降一档，代价是几十行改动、零工具链成本。
3. **P3 仍超预算再看 GPU**：逐顶点工作本项目已有 bundle 着色器通道（已验证"无光照常量色"这一形态）。
4. **P4 只有 §7 四条全中，才做 C++ 试点**，且只做一个内核。

---

## 9. 不采纳的方案（留档，避免下次重开）

| 方案 | 为什么不做 |
| --- | --- |
| 把领域层 / 大部分业务逻辑整体改成 C++ | 违反 `modular-decoupling.mdc` 的依赖方向；SDK 类型仍在 JVM 侧，边界要转两遍 |
| 只把 `MeshModel` 构造搬进 C++ | 入口是 `List<Vector3>`，搬过去仍要造同样的对象，等于多一次 JNI 往返 |
| 为"以后可能要快"先搭 NDK 骨架 | 规则明确禁止为未出现的第二个实现先抽象 |
| 用 C++ 替换 `replaceWithMeshModel` 路径 | 那本来就是 SDK 原生，没有替换入口 |
| 上 `RenderScript` / 第三方 JNI 数学库 | 前者已废弃；后者不解决 §3.2 的对象化上限 |

---

## 10. 未覆盖 / 未验证

- **设备侧"生成 vs 构造 vs 上传"的精确拆分**：未打点，本 ADR 的归属判断是"总量 - 已测上传"推出来的，
  档位 `未验证`。§8 P1 就是补它。
- **Kotlin 平铺化后能降到多少**：未实施、未实测。
- **ART 与 `-O2` 原生在同一内核上的真实倍率**：只有宿主微基准（`未验证`），没有真机读数。
- **PICO OS 6 对 16 KB 页对齐 / 原生库打包的具体要求**：未核实（不影响本轮结论：连 NDK 都还没接）。
- **功耗 / 发热收益**：无预算、无测量，不作为决策依据。
