# 实测结论清单（带编号，可直接引用）

- 来源项目：`E:\SpaceTraveler`（C1–C15 编号与该项目 `docs/architecture/PICO-emulator-capability.md` 一致）
- 扩充：C16–C19 为本库 2026-10-31 新增
- 通用规则：**引用某条结论时带上编号**（如「见 KB C15」），便于追溯和纠错

> ⚠️ `E:\CivilizationSandbox` 有一份自己的编号（Unity 技术栈，支持面不同）。
> 两个项目的 C 编号**不通用**，跨项目引用请用「项目名 + 编号」。

---

## 1. 环境与构建

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| **C1** | 模板生成的工程**原样构建成功**，装到模拟器能起 | `模拟器已验证` | 首次跑通即验证 |
| **C16** | 启动必须设 `ANDROID_AVD_HOME` / `ANDROID_SDK_ROOT` / `ANDROID_HOME`，否则 `Unknown AVD name [Pico]` | `模拟器已验证` | 见 [02-environment.md](02-environment.md) §3 |
| **C17** | 快照损坏 → `Kill self because of LowMemory.`，App 在 12–24 s 被杀；`-no-snapshot-load` 冷启动可恢复 | `模拟器已验证` | 见 [02-environment.md](02-environment.md) §4 |
| **C18** | 应用堆上限约 4 GB；4096×2048 级贴图会 OOM 并触发低内存杀手 | `模拟器已验证` | 详见 C13/C14 相关记录 |
| **C30** | **空间渲染资源池在应用进程结束后不会立刻归还，反复快速重启能把它逼到耗尽**：连续「装包 → 进 Stage → force-stop → 再进 Stage」几轮后，`SPR-ServerResourceMemoryManager` 报 `Usage: 1130.97 MB / Available: 18.11 MB`，应用在 `TextureResource.create` 里抛 `ResourceLoadingException{NO_MEMORY}`（4K 银河带贴图名义 33 MB、含 mipmap 约 43 MB，直接注册失败）。**但池子会回收**：停手不再重启约 10 min 后，同一次开机内申请 128 MB 仍然成功（余量 > 213 MB）→ 早先「force-stop 永不归还」的说法已修正为**回收有滞后**。`/proc/meminfo` 始终正常（`MemAvailable` 600 MB+），是**两套独立内存账本**（Android 堆 vs 空间渲染池） | `模拟器已验证`（2026-11-01，SpaceTraveler；含 2026-11-01 复测修正） | 排查：`adb logcat -d | Select-String "ServerResourceMemoryManager"` 看 `Available` 与 `OutOfMemory`。**应用侧无法清池**：池子在系统服务 `com.pico.spatial.runtime`（pid 1282）里，SDK 没有池级清理 API，`am force-stop com.pico.spatial.runtime` 是空操作（pid 不变），`kill` 需 root 而 production build `adb root` 直接报错。**恢复手段只有冷启动**（`adb emu kill` + 原命令行重启；项目侧脚本 `tools/emulator/restart-clean.ps1`）。**注意：带快照恢复的"冷启动"清不掉**——快照含 `com.pico.spatial.runtime` 的进程映像，池子占用一起还原（实测带快照重启后首次注册 4K 贴图仍失败 `Available 18.72MB`；改 `-no-snapshot-load -no-snapshot-save` 后首次即成功）。应用侧唯一有效的动作是**用完 `close()`**（不关一定占着），并避免重复建（换贴图不关旧图 = 每次 33/134 MB；Compose content lambda 每次重组重注册 = 每次 33 MB） |
| **C36** | **天球/闪光壳半径提到 2000 m 会在模拟器上触发进程自杀**：日志 `PORTHOLE-SPACE: … 天球半径=2000.00m` / `背景闪光壳已装上 半径=1840.00m` 后约数秒出现 `SPC-…-SpatialInstance: Kill self because of LowMemory.`，`ActivityManager: Process com.spacetraveler has died`。无 Java `FATAL EXCEPTION` 栈。与 C30 同属空间资源账本压力，但是**单次进 Stage 的大几何**而非反复重启。产品默认半径须保持 10 m 量级；2 km / 60 km 只走 debug 探针 | `模拟器已验证`（2026-11-03，SpaceTraveler） | 证据：pid 31012 日志末行即 LowMemory kill。**连带现象（同日复测）**：半径回退到 10 m 后若不做无快照冷启，立刻重装仍会在 ~20 s 内被杀，日志变成 `Error[NO_MEMORY, Required 128.00MB, 15.07MB of remaining memory]`（C30 池耗尽残留）；`tools/emulator/restart-clean.ps1` 后再进 Stage 日志为 `天球半径=10.00m` / `闪光壳…9.20m`，存活 >90 s 无 `Kill self`。**未测**：真机能否扛 2 km |

---

## 2. 容器与渲染

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| **C2** | `WindowContainer` 与 `Stage` **可共存**：一个默认容器 + 一个 `openStage` 的 Stage | `模拟器已验证` | |
| **C3** | Compose UI 在模拟器渲染**字体模糊但可读**，布局判断可用 | `模拟器已验证`（观感不可评） | 不能拿它做清晰度验收 |
| **C4** | `PortalComponent` / `MeshResource` **不需要 `.bundle`** 也能建 | `模拟器已验证`（当时未出画面） | |
| **C5** | `StageImmersionManagerImpl` 在 Kotlin 元数据里是 **`internal`**，应用层无法调用 | `模拟器已验证`（编译期拦截） | 自己封装迁移逻辑 |
| **C6** | `openStage` **没有 immersion 参数**，`bundle` 只是原样透传的元数据 | `模拟器已验证`（查签名） | 别指望一次 open 就定住 immersion |
| **C8** | `MeshResource` + `UnlitMaterial` + `TextureResource.create(Bitmap)` 可在应用层全程序化构造，**零 `.bundle` 依赖** | `模拟器已验证`（编译 + 实体创建日志） | 程序化美术的可行性依据 |
| **C32** | **`AttachmentPanel` 注入的 `LocalDensity` 是 2.0**（`fontScale` 1.0），但面板像素面只按声明的 dp 数分配，同时 `LocalPhysicalLengthConverter` 按 **1 dp = 0.8 mm** 反推物理尺寸。三者不一致的后果：**Compose 排版空间只有声明尺寸的一半**（760×520 dp 的面板 → 380×260 dp 布局），**每个 dp 物理上放大一倍**（1.6 mm），字号/行高全部"虚胖"一倍 | `模拟器已验证`（2026-11-01，SpaceTraveler 平板） | 证据：`PANEL-SIZE: 主屏 px=760x520 dp=760.0x520.0 density=1.0` 与修复前 `FLIGHT-UI: density=2.0 fontScale=1.0 caption=18px rowTitle=22px` 对照；`TABLET: 屏幕物理尺寸 60.8 x 41.6 cm` 证明 px↔米 换算与 density 无关。**影响**：任何把 Compose 贴到空间面板上的应用都会遇到"字大得离谱、内容装不下"，且把 dp 逐个腰斩只能缓解一半（布局空间还是一半）。**修法**：在面板内容内 `CompositionLocalProvider(LocalDensity provides Density(1f, 1f))`，一处生效、连 SDK 自带控件一起回到 1 dp = 0.8 mm。**未测**：真机上面板注入的 density 是否也是 2.0（模拟器实测，真机待验） |
| **C31** | **Stage 里的 Compose 帧循环在头姿静止时约 1 Hz**（不是 60）：`withFrameNanos` 每帧 `dt ≈ 1 s`。被 `FlightDynamics.MAX_STEP_SECONDS = 0.1 s` 截断后，**模拟时间只走墙钟的约 10%** —— 任何"按时间"设计的加速 / 倒计时看起来都会慢 10 倍 | `模拟器已验证`（2026-11-01，SpaceTraveler 驾驶台） | 证据三条互相印证：①`FLIGHT-INPUT` 心跳阈值 0.5 s，实际每 **1.0 s** 墙钟打一行；②同一次运行里速度按 **τ≈5.5 s** 逼近目标，而代码 `SPEED_RESPONSE_SECONDS = 0.55`（正好 10×，与 0.1 s 截断吻合）；③把 `dt` 放大 3 倍后，12 "模拟秒"用 3.97 s 墙钟走完（≈1 帧/秒、每帧 `dt≈1.0 s`）。**影响**：等 N 秒的行为（速度爬满一档、M3 的 3 s 充能 / 10 s 退出倒计时）**不能用墙钟等**；调试钩子应按 `MAX_STEP_SECONDS` 切子步放大模拟时间，或直接注入显式 `dt`。**补充（2026-11-01 第二轮）**：按需渲染的触发**不止头姿**——画面里有持续变化的内容（HUD 读数 / 档位 / 网格替换）时帧率会升到约 **15 fps**（`FLIGHT-TIER` 相邻两档间隔 60–70 ms 墙钟，`STAR-DUST` 日志 2 s 一行按墙钟精确对齐）。所以 C31 的「模拟时间只走 10%」只在**画面完全静止**时成立；有动画时 dt≈0.06 s，低于 0.1 s 截断阈值，模拟时间与墙钟基本 1:1。**未测**：真机上按需渲染的触发条件是否相同。**官方成因（2026-11-02 补）**：官方文档写明「HMD 几乎静止 + 无交互输入 + 无内容更新时，引擎为降低功耗可能进入低帧率模式」，即本条 1 Hz 是**系统的省电策略**而非应用写得慢；C31 补充里「有持续变化内容时升到约 15 fps」正好落在该条件的反面。整理见 [`../pico-spatial-runtime/02-emulator.md`](../pico-spatial-runtime/02-emulator.md) §5 |

| **C38** | **同一帧内为多扇舷窗各建一套宇宙世界（星空球 + 星点 + 星尘）会把主线程卡到 5 s 输入超时 → ANR → 进程被结束**：6 扇窗的 debug 构建启动后，`stabd` 记录 `Input dispatching timed out（SpatialStubActivity is not responding，Waited 5000ms for FocusEvent(hasFocus=false)）`，主线程栈停在 `spatial-sdk-foundation…MeshResource.createSphere` ← `createStarfieldEntity` ← `PortholeSpace.createUniverseWorld` ← `StarPortholeUniverse.createWorldAt`；ANR 后约 20 s，`ActivityManager: Killing …(adj 0): user request after error`（无 `FATAL EXCEPTION`，crash buffer 干净） | `模拟器已验证`（2026-11-05，SpaceTraveler 六扇舷窗） | 证据：`/data/anr/anr_2026-11-05-09-46-04-332`、`…-09-48-37-283` 两份同 subject；只有前窗时的 `anr_2026-11-05-07-35-51-205` 也是同一 subject，故**不是多窗独有**，但窗数 1→6 把余量吃光。**影响**：模拟器上无法用「装多扇窗后等 20 s 再发调试指令」的方式做观感取证——进程活不到那时候（`DEBUG-CMD` 能确认指令已排队，但下一帧就没了）。**修法方向**：把「建世界」摊到多帧（每帧最多一扇），不是减少窗数；真机 release 是否触发**未测**。**2026-11-06 补测**：①冷启动（`-no-snapshot-load`，`MemAvailable` 1.58 GB）后仍在**第 5 扇窗**建世界时 ANR 被杀，说明不是内存余量问题、冷启不能绕过；②`settings put global hide_error_dialogs 1` **不能**避免被杀——kill 原因仍是 `user request after error`，出手的是空间运行时而不是那个对话框（别再试这条）；③同一次复现里主线程栈可以停在别的位置（`PhysicsMaterialResource` ← `attachSettingsTablet`），故「哪一行」不固定，**判据只看 ANR subject + 时间窗**。**2026-11-06 20:40 补测（bugreport 取栈）**：一天内 **15 份** ANR（12:12–20:38）**subject 完全相同**；逐份读主线程栈，热点**只有两类、都在 `PortholeScene.sync` 同一条同步链上**：① `MeshResource.createSphere` ← `createStarfieldEntity` ← `PortholeSpace.createUniverseWorld`；② `MeshResource.createWithMeshModel` ← `PortholeSurface.createOrNull/createSolidOrNull` ← `PortholeVisual.updateFace/updateBand` ← `PortholeVisual.update`。耗时是**窗口数量 × 单窗原生建网格**：暖机实测**95–190 ms/窗**（6 窗 ≈0.9 s），冷启动/宿主负载高时单次可达秒级、6 窗叠加 >11 s。`dumpsys activity lastanr` 另给出 `launchCount=1 lastLaunchTime=-14s303ms` ⇒ 是**启动那一段**触发，不是运行久了才卡。`/data/anr` 无 root 读不到，取栈必须 `adb bugreport`（内含 `FS/data/anr/anr_*`）。**修法补充**：A 摊到多帧（原方向）之外还有 B 跨窗共享 `MeshResource`、C 懒建；单窗也曾单独超时，故 A 单独实施不保证清零 |

| **C35** | **一次「批量写 ECS」在模拟器上约 3 ms**：同一帧内连做 5 个 setter（3 个 `setQuaternion` + 2 个 `setBaseColor`，分属 3 个实体）的切片耗时中位约 **2–3 ms**，p99 约 7.4 ms，最大 12 ms；**跳过不写的帧同一段只有 ~20 µs**。也就是说"每帧写一次 ECS"在 60 fps 下等于**每帧固定 3 ms**（约 18% 的帧预算），而这只换来 0.0028° 的旋转变化 | `模拟器已验证`（2026-11-02，SpaceTraveler；`atrace -a com.spacetraveler -t 3 sched gfx view` 抓应用自埋切片 `ST/starAnimation` 统计 180 帧） | 证据：180 个样本里 **144 个 < 50 µs**（跳过）、**30 个 > 200 µs**（真正写入），写入段合计 91.8 ms ⇒ 单次约 3.0 ms。**这条给「官方经验 `only-submit-materially-changed-ecs-values`」补上了单价**：官方只说高频写有成本，没给数字。**附带结论（同一批数据）**：节流到"目标 12 Hz"后实测是 **10.0 Hz**（写入间隔中位 99.9 ms）—— 因为写入只能落在帧边界，60 fps 下 5 帧（83.3 ms）略低于阈值、被推到第 6 帧。所以「12 Hz」应理解为**上限**，实际值是 `ceil(1/12 ÷ 帧间隔)` 帧。**未核实**：真机上这个单价是否同量级（IPC 成本应与渲染分辨率无关，但没测过）；`atrace` 期间实测帧率 60.3 fps，与 C31 的「~15 fps」不同，怀疑抓 trace 时系统不进入省电低帧率模式 |
| **C48** | **模拟器上"app 的 CPU / 内存 / GPU"三个量只有前两个能在设备内直接量，GPU 只能量宿主整机**。①GPU：`ranchu`/`goldfish` **没有** `/sys/class/kgsl`、`/sys/kernel/gpu` 等厂商负载节点（`ls` 为空），`dumpsys gfxinfo` 对空间应用是 0 帧（C43）；能用的口径只有宿主 Windows 性能计数器 `\GPU Engine(*)\Utilization Percentage` 里 `pid_<qemu pid>_…_engtype_3d` 的占比。②内存：应用进程的 `Debug.MemoryInfo` 与 `/proc/self/status` 可读，但 `summary.graphics` / `dumpsys meminfo` 的 `Graphics` **都是 0** —— 空间渲染的 GPU 资源记在 `com.pico.spatial.runtime`（实测 PSS **798 MB**，其中 Ashmem 273 MB、Native 138 MB），不是应用进程。③CPU：`/proc/self/stat` 的 `utime+stime` 增量 ÷ 墙钟窗口是准的（100% = 一个核） | `模拟器已验证`（2026-11-09，SpaceTraveler 6.1.9 太阳系开局、6 扇舷窗、冷启动后） | 实测基线：**59 fps** 稳态时应用 **57% 单核（4 核均摊 14%）**，其中主线程 33%、JIT 线程池 9%、HeapTaskDaemon 5%、`ST-Schedule-1` 4%；应用 PSS **278 MB**（Native 58 MB、Java 22 MB）、RSS **634 MB**；宿主 qemu 进程 CPU 10.8%（24 逻辑核）、3D 引擎 **3.8–6.5%（均值 5.2%）**。**注意**：①宿主 3D 数字是"模拟器整机"，含系统 UI 与空间运行时，**不是 app 独占**；②应用内每 1 s 枚举一次 `/proc/self/task/<tid>` 会让采样线程自己吃到单核约 4%，只能每 5 s 采一次；③这个基线是 **debug 包 + 模拟器 GPU**，不能当真机预算。实现见项目 `debug/perf/ProcessResourceMonitor.kt` 与 `res` 指令 |

---

## 3. 截图与视觉取证

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| ~~C7~~ | ~~截图不可用（`FLAG_SECURE` + VR 合成层不在 Android display）~~ | **已被 C12 取代** | 不要再引用 |
| **C11** | `adb shell screencap -p` **能截到空间内容**（2064×2208） | `模拟器已验证` | |
| **C12** | 新构建上复现成功：2064×2208 / 4.39 MB，采样 `190,191,181` 等与房间材质吻合。**截图可用于视觉回归** | `模拟器已验证` | 先复现一次再依赖 |
| **C19** | 宿主侧 `CopyFromScreen` 可能拿到全白/黑（被 GPU 合成层挡住）；**Windows UI Automation 能稳定读到控件树**（`LeftToolWindow.mainWidget.controller_button` 等） | `模拟器已验证` | 宿主自动化优先用 UIA，不要靠截屏找控件 |
| **C20** | 空间层**不是每次都进截图**：静态场景下连拍 10 张，通常只有 1–2 张含 3D 内容，其余是黑帧或旧帧；场景**持续更新时**命中率明显提高但仍不稳定 | `模拟器已验证` | 视觉取证必须「连拍 + 按颜色掩膜筛帧」，不能拿单张截图断言"没渲染出来"；判「有没有画出来」时优先用掩膜命中数，而不是看某一帧 |
| **C22** | 同一时刻下，`adb shell screencap` 与模拟器"截图"按钮产出的帧**逐像素一致**（2064×2208，128 px 分块共 272 块，平均绝对差 0 块超阈值） | `模拟器已验证`（2026-10-31 14:50 复核） | 结论只覆盖"两者一致"，**未推翻 C20**（C20 说的是同一通道连拍命中率低）。用途：视觉回归可以只走 adb，不必加 UI 自动化点按钮 |
| **C21** | 截图可能**整屏全黑**（连 2D 窗口一起黑），与"空间层没进图"是两种不同故障：此时 12/12 连拍掩膜命中数全为 0，切换回默认 2D 窗口后依然全黑 | `模拟器已验证`（2026-10-31 13:39） | 遇到全黑先做**对照实验**（截一次 2D 首页）。对照也黑 = 采样通道本身不可用，不要再调场景代码；此时视觉结论一律记「未验证」，只能靠日志判读 |
| **C24** | **真实照片位图**（ESO 银河全景 JPEG 解码成 ARGB_8888，2048×1024）**可以**被 `TextureResource.create` 成功注册 | `模拟器已验证`（2026-10-31 15:46，冷启动后 `MemAvailable` 1.4 GB） | 同一次运行日志里既无 `INVALID_CONTENT` 也无"回退程序化"记录。此前同一素材报 `Client register texture resource failed` 的那次，模拟器 `SwapFree` 仅 2.3 MB —— **"注册失败＝位图格式问题"这个推断不成立**，但"失败是否由内存压力导致"仍记为**未核实**（需要再来一次低内存复现才算） |
| **C33** | **空间面板里的 Compose 文本能被 `uiautomator dump` 整段读出来**（不需要截图、不受 C20/C21 全黑影响）：面板上的"HUD 三行 + 档位梯 + 跃迁面板"全部以 `text="…"` 节点出现，可用来验证**文案、数值格式、控件是否被画出来** | `模拟器已验证`（2026-11-01，SpaceTraveler 驾驶台平板） | 命令：`adb shell uiautomator dump /sdcard/ui.xml` + `adb pull`。证据：一次 dump 里读到 `140 kly/s` / `航程 1800 亿 ly` / `抵达倒计时 1.6 s` / `1.5 亿 ly · 偏 0.33°`。**两个注意**：①同一份面板内容会出现**两遍**（节点树重复），解析要按 `text` 去重；②只给文本与层级，**没有位置 / 尺寸 / 是否被裁切**——"布局没重叠、没有顶出可视区"仍然只能靠截图或人工看 |
| **C38** | **本机 `screencap` 不认 `--spatial`**：`adb shell screencap --spatial --size 1024x1024 -p /sdcard/x.png` 报 `screencap: unrecognized option '--spatial'`，随后打出 AOSP 版 usage（只支持 `-a/-d/-p/--hint-for-seamless`）。`screencap -d 2` 也报 `Display Id '2' is not valid`，`screencap -a` 与默认单屏产出的文件字节数完全相同 | `模拟器已验证`（2026-11-04，Emulator 6.1.0 / build 2609020103） | **`pico-cli capture screenshot --spatial` 的底层命令在这台模拟器上跑不通**（那是真机 / 新版镜像的通道）。别再照抄，见 [`../references/official-docs.md`](../references/official-docs.md) §2.2 第 6 条（该条「能否真出图」现已改为：模拟器上不支持） |
| **C39** | **模拟器自带截图 API 可用**：`adb emu screenrecord screenshot <目录>` 返回 `OK` 并在宿主目录落一张 `Screenshot_<epoch>.png`，尺寸 **2064×2208**，内容与 `adb shell screencap -p` 同帧（逐像素平均差 **0.19/255**、最大 34） | `模拟器已验证`（2026-11-04） | 两个必须知道的坑：①**目录必须是宿主绝对路径且已存在**——相对路径、或不存在的目录都**静默失败**（返回 `OK`，不产文件）；②文件名由模拟器决定，调用方只能"取目录里最新的那张" |
| **C40** | **宿主抓窗口：`ImageGrab`/`CopyFromScreen` 不可用，`PrintWindow` 可用**。同一时刻同一窗口：`ImageGrab` 拿到均值 **243/255、方差 27** 的近白图；`PrintWindow(hwnd, dc, PW_RENDERFULLCONTENT=2)` 拿到均值约 130 的真画面。窗口客户区只有 **682×761**（DPI 缩放后的窗口尺寸），远低于设备 2064×2208 | `模拟器已验证`（2026-11-04） | 用途区分：取证/视觉回归一律走 adb（C11/C12）；只有"adb 不通"或"要连模拟器工具栏一起看"时才用 `PrintWindow`，且**不能拿它的分辨率当设备分辨率证据**。这也解释了 C19「宿主截屏全白」：缺的是 `PW_RENDERFULLCONTENT`，不是"GPU 层完全抓不到" |
| **C41** | **模拟器没有可用的相机 / 头显位姿设置 API**。①`adb emu help` 36 条控制台命令里没有任何 XR / 相机 / 位姿命令，`adb emu qemu monitor` 返回 `QEMU support no longer available`；②官方模拟器四篇文档均无视角设置；③模拟器窗口底部工具栏确实有 `camera_pitch_button` / `camera_rotation_button` / `horizontal_pan_button` / `vertical_pan_button` / `camera_reset_button`（Windows UIA 可点到、可 Toggle），但**打开它们 + 宿主鼠标拖拽 / 悬停 + W/S 按键后，画面逐像素不变（差 = 0.0）**，应用侧眼位读数也不变（`porthole side` 恒 4.60 m） | `模拟器已验证`（2026-11-04，SpaceTraveler） | 能力确实在，但没对外暴露：`qemu-system-x86_64.exe` 里存在 `xr_emulator_proto`（`XrOptions` / `RotationRadian` / `Translation` / `Velocity` / `AngularVelocity`）与 `XrDeviceModel::setXrHeadRotation|setXrHeadMovement|setXrHeadVelocity|setXrHeadAngularVelocity|sendXrViewportControlMode`，字段名 `xr_head_rotation` / `xr_head_movement` / `xr_viewport_mode` / `xr_input_mode` / `xr_environment_mode` / `xr_screen_recenter` / `xr_options` / `xr_service` —— 走的是**前端 ↔ QEMU 的私有 qemud 链路**，控制台与 gRPC 都没开口。**唯一沾边的自动化手段**是 `adb emu automation record/play <file>`（录制/回放设备状态宏），未实测 |
| **C43** | **宿主机上模拟器窗口被遮挡 / 最小化时，整个 XR 运行时掉到 2–4 fps，`screencap` 会拿到黑帧**。同一份代码、同一台机器，把窗口调到前台前后：`PxrMetric` `FPS=2–4/60`（`FrmTime` 仍有 75–92 ms、`Stuck=1–2`，即"没在画"而不是"算不动"）→ `FPS=54–57/60`、`Stuck=0`；应用侧 `withFrameNanos` 的帧间隔从**固定 1000 ms** 回到 33 ms；截图从"下半部逐块均值 = 0"变成正常画面 | `模拟器已验证`（2026-11-07，SpaceTraveler 6 扇舷窗） | 证据：`FRAME: 间隔=1000 ms 帧体=12 ms（在等引擎 / 渲染）` 连打十几行；`adb logcat -d -b events` 里 `am_anr` 为 0（**不是**应用卡死）。判据：`x-win32` 侧 `Get-Process qemu-system-x86_64` 的窗口存在但 `SetForegroundWindow` 前 `PxrMetric` 就是 2–4 fps。**影响**：①性能与帧率结论**必须**在窗口前台时测，否则会得出"我们卡到 1 fps"的错误结论（本项目已因此作废过一轮读数）；②截图黑帧除了 C20/C21 的两个原因，还多这一条；③`dumpsys gfxinfo` 对空间应用给 `Total frames rendered: 0` + `50th percentile: 4950ms`，**不能当帧时间证据**。**未测**：真机上是否有类似的省电降帧。**2026-11-07 复核（第二次独立观测）**：`MRService:: VSTLatency FrameTime` 是被遮挡时的直接读数 —— 被遮挡 **997–1000 ms**，把 qemu 窗口 `ShowWindow(SW_RESTORE)` + `SetForegroundWindow` 后 **22–24 ms**（同一条命令序列里应用侧星尘重烘计数 2 s 内 +37 次，≈18/s）。恢复窗口后 `minimize`（`ShowWindow(h,6)`）**没有**再次掉帧，说明触发条件是"被别的窗口盖住 / 未在前台"，最小化不一定复现；判据仍以 `VSTLatency FrameTime` 为准，不要用"我最小化了"当降帧条件 |

| **C44** | **`PortalComponent.allowClipping` 默认 `true` 会在窗面放一块裁剪平面，而这块平面只对"竖直朝向"的窗切对边**：对**水平朝向**的窗（法线 `\|n.y\| ≈ 1`，朝下的地板窗 / 朝上的天花板窗）它切在**反侧**，把 Portal 世界里的**近场内容整层剔掉** —— 0.8–8.5 m 的粒子条、摆在窗外 1.5 m 的实体球**一个都不画**，只剩最外层的 10 m 背景球。表现是"窗内只有一幅完全静止的背景，没有任何动效" | `模拟器已验证`（2026-11-07，SpaceTraveler 六扇舷窗） | 红探针 A/B（同一台机、同一摆位，粒子材质固定纯红，飞行档）：**裁剪=开（平台默认）整帧红像素 0**；**裁剪=关 35,716**。侧副作用：正面大窗窗区内开/关的逐像素差（0.494 / 1,587 px）**低于**同设置两帧的噪声地板（0.527 / 1,839 px）。**为什么坑很深**：①数据层读数一切正常（"已装上 N 条"），看不出任何异常；②判据"窗内显示背景 / Portal 已开"一直通过 —— 背景球是最不容易出错的一层；③竖直窗不受影响，所以只在水平窗或斜向窗上暴露。**修法**：Portal 世界只装背景 + 粒子、没有需要被窗框挡住的 Stage 侧几何时，直接 `allowClipping = false`（关掉不会让房间 / 墙透进来，因为那些几何不在这个世界里）。**未测**：真机上的表现；斜向窗是否同因（只做过整帧对比，没逐扇隔离） |
| **C45** | **`DirectionalLightComponent` 的 `intensity` 是"物理级光度"，不是 0–1 的相对亮度**；**照射轴是实体自身局部 `−Z`**（不是 `+Z`）。按"相对亮度"给 `0.22–2.4` 在模拟器上**开关这盏灯整帧逐像素平均差 0.005**（等于完全不可见）；官方《动态光照》示例给立方体打光用的是 `DirectionalLightComponent(Color4.WHITE, 2000f)` | `模拟器已验证`（2026-11-08，SpaceTraveler 舱内平行光） | 证据：①强度 0 vs 1.2 两张截图 `shot.py --diff` → 平均差 0.005 / 最大 2；②用调试指令扫强度：200 才有可见变化、1000 以上画面基本饱和；③官方原文（`agent-vault/spatial/documentation/spatial-sdk_rendering_dynamic-lighting.md`）：「The position and orientation of the light are determined by the transform of the entity it is added to, **with the default orientation being (0, 0, -1)**」。**影响**：任何把光源强度当"0–1 调参"的写法都会静默失效（不报错、不警告）；产品值按 1 AU ≈ 2000 定，近星饱和上限 4000。**未测**：真机上这张曝光曲线是否同量级 |
| **C46** | **模拟器上"开灯 / 关灯"不能用单帧 A/B 判定**：同一设置连拍 6 张，整帧均值在 **9.6–41.9** 之间跳（含 `mean < 4` 的纯黑帧，即 C20/C21），受光带（画面中部）在 0–79 之间跳；把两种设置各拍 5–6 张取**中位数**后，仍能看到"中间带 13–27 个灰阶"的系统差异，但换一组又会反号 ⇒ **单帧判据不可用** | `模拟器已验证`（2026-11-08，SpaceTraveler 舱内平行光 / 恒星方向切换） | 证据：`L0/L200/L1000` 与 `dir90/dir270` 两组实验的逐帧 `band` 均值表；剔除 `mean < 12` 的黑帧后中位数仍随采集批次漂移。**做法**：①先 `panel hide` + `tablet hide` 固定构图；②每档连拍 ≥ 5 张、丢掉黑帧、取逐像素中位数；③比较**同一批**内的两组（不要跨批次），并同时看空间分布（真光照应集中在有法线的表面上，曝光变化会整帧同向）；④结论写 `未验证` 除非差异显著大于同档噪声。**未核实**：漂移里有自动曝光、还是只有采帧时机差异

| **C47** | **截图里空间内容的宽高比与真实几何不一致（竖直方向被压，≈0.82）**：同一块平板，glTF `accessors` 量得 0.624 × 0.432 m（比例 **1.444**）、实体变换是**等比** `scale`，屏上量得 **897 × 512 px（1.75）**；Compose 面板声明 760 × 520 dp = 60.8 × 41.6 cm（**1.462**），屏上 UI 区 **877 × 492 px（1.78）**。两者被同一个系数压 ⇒ 不是平板实体的问题，而是空间层出图时的等比偏差 | **未验证**（2026-11-08，SpaceTraveler 设置平板；只在模拟器截图通道上观测到） | 量法：UI 用 `#10151F`/`#19212F` 精确色掩膜取包围盒；壳体用**紧贴 UI 的四条银色边框**（左 824–833、右 1712–1720、上 1032–1042、下 1534–1540，亮度 220–247）反推，避开"算阴影"的宽松 diff（宽松 diff 会多算 350 px）。**为什么必须先记住这条**：按截图量宽高比会得出"平板被拉长 / 模型尺寸错了"的错误结论，进而去改 GLB 或加非等比缩放 —— 实际几何是对的。**未核实**：①是否只发生在截图通道（`screencap` / `screenrecord` 同帧，见 C22，所以要么两者都错、要么真错，**未做宿主窗口对照**）；②是否与 2064×2208 这块近似方形面板的非方形像素有关；③真机上是否同样（**未测**）。**判据**：要判断"物体的宽高比对不对"，拿**相对量**（例如壳体 / 面板的屏上足迹比）而不是绝对 PX 比 |

---

## 4. 设备状态（电量 / WiFi）——不是 Spatial SDK 的能力

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| **C25** | **Spatial SDK（BOM 6.1.9）没有电量 / 网络类 API**：官方文档索引（`llms.txt` 661 行）无任何 battery / wifi 条目，本地 `classes.jar` 也无对应类 | 官方文档 + 反查（`未验证` 成分：只查了 Spatial 这一套文档，未逐个翻 Android 侧 PICO 系统文档） | 要读这两项只能走**普通 Android API**（空间应用本身是 Android 应用） |
| **C26** | 模拟器**喂得出真实的值**：`dumpsys battery` → `level=100, scale=100, status=4`；`cmd wifi status` → 连到 `AndroidWifi`、`RSSI: -50`、2.4 GHz | `模拟器已验证`（2026-10-31） | 见下方「可复现命令」 |
| **C27** | 应用侧**只需两条普通权限**就能读到：`ACCESS_NETWORK_STATE` + `ACCESS_WIFI_STATE`；**不需要 `ACCESS_FINE_LOCATION`**（那只在读 SSID/BSSID 时要） | `模拟器已验证`（2026-10-31） | 日志：`DEVICE-STATUS: WiFi rssi=-50 → 4/4 格`。电量连权限都不需要（`ACTION_BATTERY_CHANGED` 是只读系统广播，注册即返回粘性值） |
| **C29** | **整墙尺寸的 Portal 窗面可用**：一块约 5.8 × 3.0 m 的切角四边形窗面（Portal 到独立宇宙世界）在模拟器上正常出内容；窗内整片天球按姿态每帧变换也成立 | `模拟器已验证`（2026-11-01，SpaceTraveler 项目） | 证据：窗面尺寸日志 + 连续两次 `screencap`（偏航约 40° 前后）按 8×6 网格求差，**只有窗所在区域有差异**（右半区平均差 18–67，其余区域 0–4）。**未测**：该尺寸下的帧率、真机表现。注意 C20：单张截图不足以断言"画出来了"，必须做前后对比或连拍掩膜 |
| **C42** | **Stage 房间里没有"墙"的虚拟几何**：房间侧的虚拟物体不会被墙 / 天花板遮挡，真正会写深度并挡住它们的只有**舷窗 Portal 窗面**（不透明，实测离眼 **3.2–4.7 m**，随玩家/窗户位置变）。另外，挂进 Portal 世界的镜像实体本身**稳定**（不会因为"另一台相机"而丢帧） | `模拟器已验证`（2026-11-06，SpaceTraveler / BUG-0047） | 零改动 A/B 五组：①5 m + `nav portal off` → 窗孔内彻底看不见、窗孔外可见（若有墙，窗孔外也该被挡）⇒ 无墙几何；②球心挪到窗外 6 m（房间侧全在窗后，只能看镜像层）→ 稳定不消失 ⇒ 镜像层可靠；③半径 2.0 m（< 眼到窗 3.31 m）→ 稳定；④半径 5.0 m（> 眼到窗）→ 窗孔内闪；⑤缓慢转动 → 位置平滑但标记整块时有时无 ⇒ 不是丢帧。**影响**：①不要假设"在墙外就会被遮"；②一个球面标记的可见性若被拆成「窗孔内 = Portal 世界镜像」「窗孔外 = 房间侧」两条渲染路径，边界处两份覆盖范围不互补，会整块闪 —— 要么只用一条路径（让房间侧不测深度），要么让球面整体落在窗面之前 |
| **C28** | 电量变化**能在应用里实时跟到**：`adb shell dumpsys battery set level 15` / `set status 2` 后，应用日志 1–3 s 内打出 `电量=15%`、`充电=true` | `模拟器已验证`（2026-10-31） | 可用于演示/回归；`scale ≠ 100` 时必须相除，不能把 `level` 直接当百分比 |

**可复现命令**：

```bash
adb shell dumpsys battery                 # level / scale / status
adb shell cmd wifi status                 # RSSI / 频段 / 链路速率
adb shell dumpsys battery set level 15    # 改电量
adb shell dumpsys battery set status 2    # 充电中
adb shell dumpsys battery reset           # 恢复
```

**实现要点**（项目侧 `platform/DeviceStatusMonitor.kt`）：

- 电量：`ContextCompat.registerReceiver(ACTION_BATTERY_CHANGED)` 的返回值就是当前值，不必等第一次变化。
- WiFi：`ConnectivityManager.registerNetworkCallback(TRANSPORT_WIFI)` 拿 `NetworkCapabilities.transportInfo as WifiInfo`；
  同时在打开面板时先读一次 `activeNetwork` 的能力（回调只在"变化"时来，面板可能在联网之后才出现）。
  老路 `WifiManager.connectionInfo.rssi` 作为兜底。
- `stop()` 必须注销广播与网络回调，否则面板销毁后仍在收广播。

---

## 5. 空间感知

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| **C9** | Spatial 模式下**平面检测真的给数据**：`PlaneTrackingManager` 拿到 **57 个平面**，语义含 `VERTICAL/WALL`、`HORIZONTAL_UPWARD/FLOOR`、`VERTICAL/DOOR`、`VERTICAL/WINDOW` 等 | `模拟器已验证` | |
| **C10** | 平面数据**到达有延迟**：`start()` 后立刻取是 **0**；同一份代码先后得 `0` → `57` | `模拟器已验证` | **必须轮询**，否则会误判「模拟器不支持平面」 |
| — | 空间网格可用：69 锚点 / 68941 顶点 / 78388 三角形，语义逐顶点，场景带约 160° Y 旋转 | `模拟器已验证` | 见 [04-scene-and-sense.md](04-scene-and-sense.md) §3 |
| **C23** | **平面列表顺序每次冷启动都可能不同**：同一份代码、同一房间，两次冷启动应用选中的"宿主墙"不同（窗心到原点约 5.5 m 与 1.4 m 的两种位置）。依赖"第一个/最合适竖直面"的逻辑结果会漂 | `模拟器已验证`（2026-10-31） | 由 C10（平面异步到达、顺序不定）推出。影响：跨启动的视觉 A/B 对比不可信，必须**同一进程内**切换实现或**固定宿主墙**再比 |

---

## 6. 交互（结论最「负面」的一组）

| # | 结论 | 档位 | 证据 / 备注 |
| --- | --- | --- | --- |
| **C13** | **鼠标无法命中 3D 实体**：指针事件是 `kind=Unknown, z=0.0, target=null`（2D 触摸）；因此 `detectSpatialDragGesture` 的 `targetEntity` 恒为 `null`，`InteractableComponent` 形同虚设 | `模拟器已验证` | 未找到替代输入方式 |
| **C14** | `CollisionComponent` + `InteractableComponent` **能建、不崩**（PBR 材质同理）；但「抓住实体拖动」**一次都没跑到** | 构造已验证 / 交互未验证 | |
| **C15** | **_（部分更正，见 C37）_ 模拟器从不给手柄位姿，因此没有手柄射线**。唯一 `supportState=SUPPORTED, start=SUCCESS` 的样本里 `left=null right=null`；其余为 `DEVICE_NOT_SUPPORTED / PENDING`。手柄键位映射的是**宿主键盘键码**（`controller_settings.ini` 实测 `LcGrip='E'`、`RC_A=32`）；`adb shell input keyevent` 注入与宿主真实按键都**不产生任何指针事件** | `模拟器已验证` | 抓取拖动只能等真机 |
| **C34** | **`HMDTrackingProvider`「能启动；`start()` 后的第一次读取是零值占位，约 1 s 后给出真实眼高」**：`supportState=SUPPORTED`、`start=SUCCESS`、`state=STARTED`；启动后立刻读 `hmdPose.position` 得到 `(0, 0, 0)`，同一会话里随后逐秒读到的却是 `(0.00, 1.65, 0.00)`（站立眼高）；`rotation` 有值且**基本静止**（`forward ≈ (0, −0.12, −0.99)`，在模拟器窗口里拖动鼠标不改这一行） | `模拟器已验证`（2026-11-01 初次测到零值；同日复测修正） | 日志：`HMD: pos=(0.00, 0.00, 0.00) 不可用（平台零值）…`（`start()` 后 1 ms）与 `HMD-TRACK: pos=(0.00, 1.65, 0.00) forward=(-0.00, -0.12, -0.99)`（其后每秒）。**影响**：①"用头位把物体放到玩家附近"必须把零位置当**无数据**（否则平板落到脚下：实测 `(0, -0.08, -0.75)`）；②不能只读一次就定死，**要等真实值到达再摆一次**；③模拟器里"当前视角"≈恒定 −Z 略俯视，所以按头姿摆位在模拟器上等于"摆到正前方"，可利用但**不能**用它验证"转头后跟随"。**修法**：零值时退回 Stage 原点 + 站立眼高 1.6 m 并挂起一次重摆（SpaceTraveler `tablet/TabletPlacement.kt` + `PortholeEditorHost.placeTabletInFrontOfViewer`）。**未测**：真机头位单位/坐标系是否就是 Stage 坐标、真机转头是否实时更新 |

| **C37** | **模拟器（Spatial / Full Space，手柄模式）会给出右手柄一个**静态占位位姿**，而不是 `null`**：`ControllerTrackingProvider` `supportState=SUPPORTED`、`start=SUCCESS state=STARTED`，随后 `latestData().right` 非空，位姿恒为 起点 `(-0.03, 1.78, -0.00)` m / 方向 `(0.60, -0.20, -0.78)`（方位 ≈ +37.7°、仰角 ≈ −11.5°）；**重启、按键、鼠标都不改变它**，扳机事件仍未验证 | `模拟器已验证`（2026-11-04，SpaceTraveler `CTRL-RAY` 日志，三次冷启动同值） | 日志：`CTRL-RAY: supportState=SUPPORTED` / `CTRL-RAY: start=SUCCESS state=STARTED` / `CTRL-RAY: 右手 起点=(-0.03, 1.78, -0.00) 方向=(0.60, -0.20, -0.78)（按 Stage 坐标解释）`。**影响**：①「手柄射线优先于注视」的产品逻辑在模拟器上会**一直压过注视**——那条静态射线恒指向右下方向的面板，注视链路看起来"坏了"其实是被手柄盖住；②验证注视必须留一个「强制注视」的调试开关（SpaceTraveler：`hud pointer gaze`）；③`null` 分支（拿不到位姿退回注视）在模拟器上**走不到**，只能单测验。**未测**：摇杆事件是否真有载荷；真机位姿是否就是 Stage 坐标。**2026-11-04 更正（同日复测）**：占位位姿**不是跨会话恒定值**——另几次会话分别读到方位 −22° / 仰角 −18° 与方位 +14° / 仰角 −27°（`hud status` 的 `指针方位=…`，起点约 `(-0.03, 1.78, 0)`），同一会话内宿主鼠标移动不改变它；成因未验证（可能是模拟器侧栏的手柄位置/朝向控件被调整过）。**同时更正"扳机无载荷"**：该会话里扳机事件**确实到达应用**（日志 `HUD 松手（扣扳机）` 一分钟内 9 次），但无法区分来自鼠标点击还是 `U` 键 |

**由这三条推出的行动**：

1. 抓取/拖拽的物理验证从模拟器验收清单里**移除**，改为真机项。
2. 输入层与命中逻辑**必须拆开**（输入层只产 `origin + direction`，命中逻辑吃任意射线），
   这样模拟器里可以用测试代码注入射线来验命中算法。
3. 不要再花时间找「让模拟器出射线」的开关——2026-10-31 已确认开关存在但无效。

---

## 7. 已被推翻 / 需要修正的结论

| 编号 | 原结论 | 现状 | 处理 |
| --- | --- | --- | --- |
| C7 | 截图全黑 | C12 复现证明能截到 | **删掉引用**，保留记录说明当时条件不同 |
| C15 | 模拟器从不给手柄位姿（`left`/`right` 恒 `null`） | 2026-11-04 复测：`right` 有值，是**静态占位位姿**；`left` 仍为 `null` | **加 C37 更正**；C15 原行保留并标注，引用时按 C37 说「有静态位姿、无真实输入」 |

> 记录被推翻的结论是刻意的：下一次看到「文档说不行」时，能知道是版本变了还是条件不同。

---

## 8. 怎么加新结论

1. 先在这里给一个编号（顺延 C20、C21…）。
2. 写「结论 / 档位 / 证据」三列，证据要能复现（日志标签、命令、采样值）。
3. 如果推翻了旧结论：不要删旧行，加删除线并在 §6 登记。
4. 同步在 [`CHANGELOG.md`](../CHANGELOG.md) 记一行。
