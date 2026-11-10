# 知识库变更记录

格式：`日期 | 文件 | 变更`

| 日期 | 文件 | 变更 |
| --- | --- | --- |
| 2026-11-09 | `pico-emulator/05-observed-limits.md` | 新增 **C48**：模拟器上 app 的 **GPU 占用无法在设备内量**（无 kgsl / gpu_busy 节点，`dumpsys gfxinfo` 为 0 帧），只能取宿主 `\GPU Engine(*)\Utilization Percentage` 里 `pid_<qemu>_…_engtype_3d`；**GPU 内存不在应用进程**（`summary.graphics` / `Graphics` 均为 0，记在 `com.pico.spatial.runtime` PSS 798 MB）；CPU 用 `/proc/self/stat` 增量。基线：59 fps 时应用 57% 单核、PSS 278 MB / RSS 634 MB，宿主 3D 引擎 3.8–6.5% |
| 2026-11-08 | `pico-emulator/05-observed-limits.md` | 新增 **C47**：截图里空间内容的**宽高比与真实几何不一致**（竖直方向被压 ≈0.82）—— 同一块平板 GLB 比例 1.444、等比变换，屏上量得 1.75；Compose 面板 1.462，屏上 1.78，两者同系数 ⇒ 是出图通道的偏差，不是实体变换错误。**档位 `未验证`**（未做宿主窗口对照、未测真机）。判"宽高比对不对"要用相对量（壳体 / 面板足迹比），不要用绝对像素比 |
| 2026-11-08 | `pico-emulator/05-observed-limits.md` | 新增 **C45**：`DirectionalLightComponent` 的 `intensity` 是**物理级光度**（官方示例 `2000f`），按 0–1 相对亮度给值（0.22–2.4）在模拟器上开关灯**整帧平均差 0.005**（完全不可见）；照射轴是实体局部 **−Z**（官方原文 "default orientation (0, 0, -1)"）。新增 **C46**：模拟器上开灯/关灯**不能用单帧 A/B 判定** —— 同设置连拍整帧均值 9.6–41.9 抖动（含黑帧），须连拍 ≥5 张、去黑帧取中位数，且不跨批次比较 |
| 2026-11-06 | `pico-emulator/06-api-surface.md` | §7.2 补五条实测：**一个世界可被多个 Portal 引用**（两块窗面各自出图，无异常）；`panelColor`/`backgroundMode` 是**世界级**状态（两块设不同色 → 最终同色）；`SOLID_COLOR` **盖住世界内实体**；窗面网格支持**多岛**（两块不相连、缝隙不出图）；关 Portal 前后的 GPU 成本在模拟器上**无法定档**（宿主 GPU 37.1/41.1/41.8/38.7%，噪声主导）。新增 §6.2：`tracking.eye.EyeTrackingProvider` 在 6.1.9 里**存在**（单个合成眼位），设备是否给数据未核实；Spatial SDK 无 FFR/VRS/LOD/遮挡 API |
| 2026-11-06 | `pico-emulator/05-observed-limits.md` | 补测 **C38**（六窗同帧建宇宙世界 → ANR）：冷启动（`MemAvailable` 1.58 GB）后仍在第 5 扇窗被杀 ⇒ 不是内存余量问题；`hide_error_dialogs=1` **不能**避免被杀（kill 原因仍是 `user request after error`，出手的是空间运行时）；主线程栈可能停在 `PhysicsMaterialResource` 而不是 `MeshResource` ⇒ 判据只看 ANR subject + 时间窗 |
| 2026-11-05 | `pico-emulator/06-api-surface.md` | 更正 §2.1 两行：`LocalStageImmersionManager` **只有读路径**（`currentImmersionLevel` / `addImmersionListener`），不存在公开写入口；「打开后再用 manager 设」是错的，沉浸度只能在**声明 Stage 时**给 `Immersion(default, min, max)` 初值与区间。同一封作用域事实已在 `05-observed-limits.md` C5 记录 |
| 2026-11-04 | `pico-emulator/05-observed-limits.md` | 新增 **C38–C41**（截图与视角）：本机 `screencap` 不认 `--spatial`；`adb emu screenrecord screenshot <绝对目录>` 可用且与 adb 同帧；宿主 `ImageGrab` 白屏但 `PrintWindow(PW_RENDERFULLCONTENT)` 可出图；**模拟器没有可用的相机 / 头显位姿 API**（工具栏相机按钮实测无效，`xr_head_*` 走私有 qemud 链路未暴露）。同步更新 `01-capability.md` 的截图/视角两行与 `references/official-docs.md` 的未核实 #1 |
| 2026-11-04 | `pico-emulator/05-observed-limits.md` | 更正 **C37**：手柄静态占位位姿**不是跨会话恒定值**（同日另一次会话读到方位 −22° / 仰角 −18°，鼠标移动不改变）；并更正「扳机无载荷」——扳机事件确实到达应用（`HUD 松手（扣扳机）` 一分钟 9 次），来源（鼠标点击 / `U` 键）未区分；同日多次会话读到两种占位位姿（−22°/−18°、+14°/−27°） |
| 2026-11-04 | `pico-emulator/05-observed-limits.md` | 新增 **C37** 并更正 **C15**：模拟器在 Spatial 下会给右手柄一个**静态占位位姿**（`right` 非空、`left` 仍 `null`），位姿固定不随输入变化；因此「手柄射线优先」的链路在模拟器上恒压过注视，验注视必须加调试开关 |
| 2026-11-03 | `pico-emulator/06-api-surface.md` | 新增 **§2.2**：`SpatialNavigator` 的无参 `minimize/restore/closeWindowContainer()` 作用于**当前容器**（Stage 里调它收不到默认窗口，且返回 `true` 也不代表生效）；要收具名容器必须用两参重载 + 容器名；默认容器名只能反射读 `SpatialContainerManager.defaultContainerName` |
| 2026-11-03 | `pico-emulator/05-observed-limits.md` | 新增 **C36**：天球半径 2000 m → 模拟器 `Kill self because of LowMemory`；同日补：回退 10 m 后若不冷启清池会被 C30 残留误杀，`restart-clean` 后 10 m 可稳定 >90 s |
| 2026-10-31 | `README.md` | 建库，定目录、引用约定、三档结论纪律、跨项目差异表 |
| 2026-10-31 | `pico-emulator/01-capability.md` | 汇总官方支持/不支持表 + 不能替代真机的清单 + 三个最易踩的边界 |
| 2026-10-31 | `pico-emulator/02-environment.md` | 版本配套（BOM 6.1.9 / Plugin 6.1.1）、启动命令与环境变量、快照损坏的冷启动恢复（实测）、UIA 控件句柄 |
| 2026-10-31 | `pico-emulator/03-input-modes.md` | 眼手/手柄两模式、键位映射表与改法、注入输入三条路全部失败、拖拽为何永不触发、外接手柄的正确用法 |
| 2026-10-31 | `pico-emulator/04-scene-and-sense.md` | 环境两层结构、场景写死不可增删、网格实测数据与三个数据坑、平面语义（修正：平面带物体类别） |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | C1–C15 汇总 + 新增 C16–C19；登记 C7 被 C12 推翻 |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | 真实包路径、容器/沉浸度、像素→米换算、指针与手势、sense、tracking、资源材质、待复核 4 项 |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | 新增 §7.2 `PortalComponent`：窗面支持非凸自定义 mesh（模拟器实测掩膜判定）、组件实例不能复用、`panelColor` 是实验 API、默认窗口容器会挡住正前方探针 |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | 新增 §7.3 `AttachmentPanel`：Compose 能画进 3D 场景，但必须挂在模型实体下；`attachments` 每次重组重跑（加"只登记一次"会让面板被销毁）；面板实体上没有 `AttachmentPanelComponent`；V2 开关为 false 也能画 |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | 新增 §7.4 `MeshResource` 重建开销：`createWithMeshModel` 约 0.5 s/次（最坏 1 s）、`close()` 不省时间、`replaceWithMeshModel` 2.74 ms 且顶点数可变的结论；标注真机绝对耗时未验证 |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | 新增 §7.1.1：`MeshResource.createBox` 的第一参数是**半尺寸**（标定：同屏量背板/屏幕像素比 2.15 → 1.015），并给出可复用的双色掩膜标定法 |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | 新增 C20：空间层不是每次都进截图（静态场景连拍 10 张通常只有 1–2 张有 3D 内容），视觉取证必须连拍 + 颜色掩膜筛帧 |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | 新增 C21：截图可能整屏全黑（含 2D 窗口），与 C20 是两种故障；遇到全黑先做 2D 首页对照实验，对照也黑只能记「未验证」 |
| 2026-11-02 | `pico-emulator/06-api-surface.md` | 新增 §7.4.1：`replaceWithMeshModel` **随顶点数近似线性**（625→9.29 ms、5,329→66.23 ms、37,249→433.13 ms ≈ 11.5 ms/千顶点），2.74 ms 不能外推到程序化大网格；`create` 主要是对象成本（顶点涨 60 倍只涨 1.6 倍）；8 个 5,329 顶点网格连建 7.9 s |
| 2026-10-31 | `pico-emulator/06-api-surface.md` | §7.3 补一条坑：`AttachmentPanel` 登记时把可变状态**值**当参数传进去，面板不会重组（实测一直显示"扫描中"）；必须在内容 lambda 内读状态 |
| 2026-10-31 | `competition/pico-space-program-2026.md` | 赛事事实：赛道、奖金、评分、日程、资格、平台约束 |
| 2026-10-31 | `competition/scoring.md` | 评分拆解、多窗口的理解、投入产出、与模拟器能力的冲突排期 |
| 2026-10-31 | `competition/submission.md` | 提交硬要求、仓库体检清单、倒排期、演示材料、开源加分 |
| 2026-10-31 | `references/official-docs.md` | llms.txt 入口与抓取方法、已验证文档页清单、工具链、版本核对表 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 新增 C33：`uiautomator dump` 能整段读到空间面板里的 Compose 文本（不受截图全黑影响），但没有位置/尺寸，且同一份内容会出现两遍 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` + `06-api-surface.md` | 新增 C34 / §6.1：`HMDTrackingProvider` 在模拟器里能启动、能读数据，但 `position` 恒为 `(0,0,0)`（rotation 有效）；据此不能拿头位当"玩家位置" |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | 新增 C22：`adb screencap` 与模拟器截图按钮逐像素一致（视觉回归可只走 adb）；新增 C23：平面列表顺序每次冷启动可能不同，跨启动视觉 A/B 不可信 |
| 2026-10-31 | （项目端） | `E:\SpaceTraveler` 与 `E:\CivilizationSandbox` 的模拟器/赛事文档头部加本库指针，声明「新结论写这里」 |

---

## 待办（本库）

| # | 项 | 触发条件 |
| --- | --- | --- |
| 1 | 补 `Scene.rayCast` 的准确签名与 `CollisionCastHit` 字段 | 第一次写自定义命中逻辑时 |
| 2 | 补空间锚点持久化 API | 做「摆件重启回原位」时 |
| 3 | 真机第一轮后，把「未验证」项逐条转成 `真机已验证` 或修正 | 拿到 Space Pro 样机 |
| 4 | 核对 §7 未核实 7 项（赛事侧） | 官网更新或收到主办方答复 |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | 新增 C24：真实照片位图（2048×1024 银河全景）可被 `TextureResource.create` 注册；此前失败的那次 swap 已耗尽，「注册失败=格式问题」的推断不成立，内存相关性记为未核实 |
| 2026-10-31 | `pico-emulator/04-scene-and-sense.md` | 新增 §4.2 平面锚点朝向约定（四元数是整栋房子的朝向、水平面面内轴是局部 X/Z、`boundingBoxSize.y` 沿局部 Z）+ 网格没有天花板几何的实测 |
| 2026-10-31 | `pico-emulator/05-observed-limits.md` | 新增 §4 设备状态 C25–C28：Spatial SDK 无电量/WiFi API（查 661 行文档索引 + 本地 aar）；模拟器实测 `dumpsys battery` level=100、`cmd wifi status` RSSI=-50；应用侧只要 `ACCESS_NETWORK_STATE` + `ACCESS_WIFI_STATE`（不需要定位权限）即可读到 -50 → 4 格；`dumpsys battery set level/status` 可让应用实时跟到变化 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 新增 C29：整墙尺寸（约 5.8 × 3.0 m）的 Portal 窗面可用，窗内天球可按姿态每帧变换；证据用「偏航前后截图逐块求差」，并重申 C20 单张截图不足以断言渲染成功 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 新增 C30：空间渲染资源池跨应用重启累积（反复装包/force-stop 几轮后 `Usage 1122 MB / Available 2 MB`），应用在 `TextureResource.create` 抛 `NO_MEMORY` 崩溃；force-stop 不归还、`/proc/meminfo` 正常，只能冷启动模拟器恢复 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 修正 C30：池子**会**回收，只是滞后（停手约 10 min 后余量从 18 MB 涨回 >213 MB，「force-stop 永不归还」不成立）；补「应用侧无法清池」的三条实证（无池级 API / force-stop 空操作 / 无 root），恢复手段仍只有冷启动 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 新增 C31：Stage 内 Compose 帧循环在头姿静止时约 **1 Hz**，`dt≈1 s` 被 `MAX_STEP_SECONDS=0.1` 截断后模拟时间只走墙钟的约 10% —— 三条独立证据（输入日志心跳间隔、速度收敛 τ 差 10 倍、钻取放大 dt 后时间轴对齐）；结论：等 N 秒的行为不能用墙钟验证 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | C30 再补一条：**带快照恢复的冷启动清不掉池子**（快照含 com.pico.spatial.runtime 进程映像，池子占用一起还原）。实测带快照重启首次注册 4K 贴图仍 Available 18.72MB 失败，`-no-snapshot-load -no-snapshot-save` 后首次即成功；并记入「Compose content lambda 每次重组重注册贴图 = 每次 33 MB」这一类应用侧泄漏 |
| 2026-11-01 | `pico-emulator/03-input-modes.md` | 新增 §3.1：`adb shell input swipe` **打不到** `AttachmentPanel` 的 Compose 拖拽（`FLIGHT-INPUT` 日志注入 3 次后轴值不变）；宿主鼠标拖拽有效。结论：面板手势在模拟器只能人工验，像素→轴值这段要抽成纯函数进 JVM 单测 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 新增 C32：`AttachmentPanel` 注入的 `LocalDensity` 是 **2.0**，而面板像素面按声明的 dp 数分配、物理尺寸按 1 dp = 0.8 mm 换算 —— 导致排版空间只剩一半、每个 dp 物理放大一倍（字号/行高全部虚胖一倍）。修法是面板内覆盖 `Density(1f, 1f)` |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 修正 C34：`HMDTrackingProvider` 的位置**不是恒为零** —— `start()` 后第一次读是 `(0,0,0)` 占位，约 1 s 后同一会话逐秒读到 `(0.00, 1.65, 0.00)`（站立眼高）；`rotation` 基本静止（`forward ≈ (0,-0.12,-0.99)`，拖动宿主鼠标不改）。结论：用头位摆放必须「零值当无数据 + 等真实值到了再摆一次」；模拟器里「当前视角」≈恒定 −Z，能用它摆正前方的物体，但不能用它验证「转头跟随」 |
| 2026-11-01 | `pico-emulator/05-observed-limits.md` | 补充 C31：按需渲染**不只由头姿触发** —— 画面里有持续变化的内容（HUD / 档位 / 网格替换）时帧率升到约 **15 fps**（`FLIGHT-TIER` 相邻两档墙钟间隔 60–70 ms），`dt≈0.06 s` 低于 0.1 s 截断阈值，模拟时间与墙钟基本 1:1；「只走 10%」只在画面完全静止时成立 |
| 2026-11-01 | `pico-emulator/03-input-modes.md` | 新增 §3.2：Stage 打开后 `adb input tap` 打不到默认窗口（display 0 顶层变成 SpatialStubActivity）；同一坐标在 Stage 未打开时有效。另记 `SpatialNavigator.openStage` 对已存在的 Stage 返回 **Allowed**（只把它重新聚焦，容器 id 不变），不是 NotAllowed |
| 2026-11-02 | `references/official-docs.md` | 新增 §2.2 `pico-cli` 实测事实：官方 npm 包 0.6.1、本机未装；`emulator list` **只扫 `~/.pico/avd`**（不认 `ANDROID_AVD_HOME`，认不到现有 AVD）；未 setup 时 `doctor` FAILED（退出码 3）；`capture screenshot --spatial` 底层就是 **`adb shell screencap --spatial --size WxH`**，可脱离 CLI 单独用，是 C20 的候选解法；遥测默认开。未核实：spatial screencap 能否真出图 |
| 2026-11-02 | `pico-emulator/02-environment.md` | **修正旧结论**：SDK Platform 原记「35 / 36」，实测只有 **35**（无 36）；新增 §1.3「本机有两份 SDK 目录」——构建用 `E:\AndroidDev\sdk`（有 android-35 + sources），模拟器用 `E:\AndroidDev\pico-sdk`（platforms 只有 android-34）。据此查清 `pico-cli doctor` 报「缺 Platform 35」是 `ANDROID_HOME` 指错目录的**假阳性**，不是真的缺 |
| 2026-11-02 | **新目录** `pico-spatial-runtime/` | 建立第六个知识域：官方的**运行时架构 / 性能预算 / 经验库**（`pico-cli knowledge pull` 拉到的 agent-vault **6.1 / spatial**，1289 文件 187 MB）。含 `00-index` `01-architecture` `02-emulator` `03-performance-budget` `04-official-experience` `05-toolchain` 六篇。**全部标 `官方文档（未实测）`**，与 `pico-emulator/` 的实测结论分工见 `README.md` §2.5 |
| 2026-11-02 | `pico-spatial-runtime/03-performance-budget.md` | 收入官方硬数字：面数 **Shared 175k / Full 350k**、DrawCall **Shared ≤80 / Full ≤90**、蒙皮模型 ≤15、单模型骨骼 ≤72 / 每顶点 ≤4 权重、纹理 2048² ≈16 MB、场景三档表、GPU/CPU 负载归属表；并收全两进程 Trace/Counter 名称表（含 `frameDrop` 只在 Perfetto 可见、`adb shell setprop debug.sprt.fps.log 1` 前置） |
| 2026-11-02 | `pico-spatial-runtime/02-emulator.md` | **解释清 C31 的成因**：官方原文「HMD 几乎静止 + 无交互输入 + 无内容更新时，引擎可能进入低帧率模式」→ C31 的 1 Hz 是**省电策略**，不是应用写得慢；C31 补充里「有持续变化内容时升到约 15 fps」正好落在该条件的反面。另收 UI 调试 **9 种模式**（其中「容器裁切」用黄色高亮标出被裁部分，可替代 C20 的低命中率抓帧）、与真机差异全表（FOV 小于真机 / 注视点渲染不可用 / SpatialML / 8K 与 HEVC 视频 / 高清 UI 渲染均不支持） |
| 2026-11-02 | `pico-spatial-runtime/04-official-experience.md` | 提炼官方 **32 条经验**（官方自己标 `draft` + `confidence: medium`，故明确声明「官方认可的假设，不是实测结论」），分七类并逐条映射到本项目：每帧写 ECS（`StarLayer.applyLayout`）、Compose 每帧写状态、`MAX_STEP_SECONDS` 截断的正当性、日冕/日珥的 overdraw、`MeshInstancesResource`、Volumetric 边界三态、4K 银河贴图与 `C30` 资源池的关系 |
| 2026-11-02 | `pico-spatial-runtime/05-toolchain.md` | 语料安装位置与更新法：实体在 **`E:\PicoKnowledge\pico-sdk`**，用 **NTFS 目录联接**把 `%LOCALAPPDATA%\PICO\sdk` 指回 E 盘（`knowledge pull` 不听 `--projectRoot` 决定语料落点，只决定 `.pico-env.json`）；含检索命令、引用写法、五条「不要做」 |
| 2026-11-02 | `README.md` | 目录表加 `pico-spatial-runtime/00-index.md` 一行；新增 §2.5「实测与官方设计是两套文件，不要混」，并登记「官方手部追踪 vs C15 手柄位姿」这一组**看起来冲突其实不冲突**的先例 |
| 2026-11-02 | `pico-emulator/05-observed-limits.md` | 新增 C35：**一次批量写 ECS 约 3 ms**（切片 `ST/starAnimation`，180 帧里 30 帧真写、合计 91.8 ms ⇒ 3.0 ms/次；跳过帧 ~20 µs）。给官方经验 `only-submit-materially-changed-ecs-values` 补上单价；附带记录「目标 12 Hz 实测 10.0 Hz」是因为写入只能落在帧边界（60 fps 下 5 帧略低于阈值→第 6 帧），所以 12 Hz 是上限不是实测值 |
| 2026-11-05 | `pico-emulator/05-observed-limits.md` | 新增 C38：**同帧为多扇舷窗各建一套宇宙世界会把主线程卡到 5 s 输入超时 → ANR → 约 20 s 后 `user request after error` 杀进程**。证据是两份同 subject 的 ANR（6 窗）＋ 只有前窗时 07:35 的同类 ANR（说明不是多窗独有，但窗数 1→6 吃光余量），主线程栈停在 `MeshResource.createSphere` ← `createStarfieldEntity` ← `createUniverseWorld`。影响：模拟器上「装多窗 → 等稳定 → 发调试指令」的取证路子走不通；修法方向是把建世界摊到多帧，不是减少窗数 |
| 2026-11-06 | `pico-emulator/05-observed-limits.md` | 新增 C42：**Stage 房间里没有墙 / 天花板的虚拟几何**，房间侧虚拟物体唯一会被**舷窗 Portal 窗面**（不透明，实测离眼 3.2–4.7 m）挡住；挂进 Portal 世界的镜像实体本身稳定。证据是 SpaceTraveler BUG-0047 的五组零改动 A/B。影响：①别假设「在墙外就会被遮」；②同一个标记若拆成「窗孔内走 Portal 世界镜像 / 窗孔外走房间侧」两条路径，边界必然整块闪 |
| 2026-11-06 | `pico-emulator/02-environment.md` | 新增 4.5：**「整个模拟器窗口卡死」≠ 应用卡死**，四步判据（logcat --pid 有输出 / kill -3 能 dump / /data/anr 无新文件 / Watchdog lastRenderTime 在涨）＋ 宿主可用内存 ≤1 GB 即定性；db emu kill 可能回 OK 却不退，必须 Stop-Process -Force。实测冷启动后余量只回到 1.1 GB，这套操作只解决当次 |
| 2026-11-06 | `pico-emulator/02-environment.md` | 新增 4.6：**宿主内存清理实测收益** —— 判据看 Committed Bytes / Commit Limit 而不是可用内存；gradlew --stop 释放 1.84 GB，关豆包 + Steam 释放 2.6 GB，而**全部 127 个服务仅占 0.79 GB**（可安全禁用项 0.15–0.25 GB）⇒ 省内存先关应用、别先动服务；**不要为「提高模拟器内存」调大 hw.ramSize**（guest RAM 1:1 吃宿主内存） |
| 2026-11-06 | `pico-emulator/05-observed-limits.md` | C38 补测：一天 15 份 ANR subject 全同，主线程热点只有两类且都在 `PortholeScene.sync`（`createSphere` ← `createStarfieldEntity`；`createWithMeshModel` ← `PortholeSurface` ← `PortholeVisual.update`）；暖机 95–190 ms/窗、冷启动 6 窗 >11 s；`dumpsys activity lastanr` 显示 `launchCount=1` 14 s 内超时 ⇒ 启动期问题。取栈必须 `adb bugreport`（`/data/anr` 无 root 不可读）。修法补 B（跨窗共享网格）/C（懒建），并指出单窗也可能单独超时 |
| 2026-11-06 | `pico-emulator/06-api-surface.md` | 新增 §7.1.2：**一份 `MeshResource` 可以被多个 `ModelEntity` 共用**（6 扇舷窗共用一份 10 m 星空球，建球耗时 445–973 ms → 0–36 ms，渲染正常）；`close()` 由创建者关一次，材质不能共用（不透明度是材质级）。档位：模拟器已验证 |
| 2026-11-07 | `pico-emulator/05-observed-limits.md` | 新增 C43：**宿主机上模拟器窗口被遮挡 / 最小化时，整个 XR 运行时掉到 2-4 fps，screencap 拿到黑帧**（PxrMetric FPS=2-4/60 且 FrmTime 仍有 75-92 ms；应用侧 withFrameNanos 固定 1000 ms 才回调一次；窗口调前台后回到 54-57 fps / 33 ms）。影响：性能与帧率结论必须在窗口前台时测；截图黑帧除 C20/C21 外多这一条原因；dumpsys gfxinfo 对空间应用是 0 帧 + 4950 ms，不能当帧时间证据 |
| 2026-11-07 | `pico-emulator/05-observed-limits.md` | C43 复核（第二次独立观测）：被遮挡时 `MRService:: VSTLatency FrameTime` = **997–1000 ms**，`ShowWindow(SW_RESTORE)` + `SetForegroundWindow` 后 **22–24 ms**（同一时段应用侧星尘重烘 2 s +37 次）；反过来 `ShowWindow(h,6)` 最小化**没有**再触发降帧 ⇒ 触发条件是「被别的窗口盖住 / 不在前台」，最小化不必然复现，判据只认 `VSTLatency FrameTime`。用途：这是一条可直接当帧率证据的系统日志，比 `dumpsys gfxinfo`（C43 已注明对它无效）可靠 |
| 2026-11-07 | `pico-emulator/05-observed-limits.md` | 新增 C44：**`PortalComponent.allowClipping` 默认为 `true`，而这块裁剪平面只对竖直朝向的窗切对边** —— 水平朝向的窗（法线 `|n.y|≈1`，朝下的地板窗 / 朝上天花板窗）切在反侧，把 Portal 世界的**近场内容整层剔掉**（0.8–8.5 m 粒子条、窗外 1.5 m 的实体球都不画），只剩最外层 10 m 背景球 ⇒ 窗内"有画面但完全静止"。红探针 A/B（同机同摆位、飞行档）：裁剪开整帧红像素 **0** / 关 **35,716**；正面大窗开/关差 0.494 / 1,587 px 低于两帧噪声地板 0.527 / 1,839 px。影响：①数据层读数与"Portal 已开 / 显示背景"两条判据都是绿的，无法暴露此问题；②竖直窗不受影响，只在水平 / 斜向窗暴露；③Portal 世界若只有背景 + 粒子（无 Stage 侧几何），直接关掉即可，不会透出房间。未测：真机、斜向窗逐扇隔离 |
