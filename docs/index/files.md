# 文件索引

> **人写，脚本校验**：`python tools/index/build_index.py --check` 要求
> `app/src` 下每个 `.kt` 在这里都有一行，且探针列不能是 `TODO`。
> 新增 / 删除 / 改名文件时**必须**同步本表（这是"维护索引"任务的必做项）。
>
> 一行 = 文件 + **语义探针**（想不起文件名时会去搜的词）+ 一句话职责。
> 函数级探针不在这里 —— 在 [`symbols.md`](symbols.md)（自动生成）。

## `app` · 入口

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/Main.kt` | 入口, 容器声明, stage id, 启动 intent, 全部窗口 | 应用所有空间容器的声明入口与启动参数常量 |

## `content` · 房间内界面与 Stage 场景

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/content/HomePage.kt` | 默认窗口, 房间界面, 2d 窗口, 启动页, 可调试 | 房间里的默认 2D 窗口与其启动路由 |
| `app/src/main/java/com/spacetraveler/content/UniverseStage.kt` | 舱内场景, stage, 穹顶, 材质, 首帧, 相机, 帧探针, 慢帧, 帧间隔, 帧体 | Stage 舱内场景：房间网格、穹顶、材质与首帧装配；**帧耗时探针**（≥50 ms 才打 `FRAME:`、1 Hz 限流，区分"我们慢"与"等引擎"） |

## `debug` · 调试开关与探针

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/debug/ControllerProbe.kt` | 手柄, 控制器, 追踪, 探针, 输入设备 | 手柄追踪能力探针：设备到底给不给手柄位姿 |
| `app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt` | 调试开关, 验证开关, 时间表, 一键验证, 置回, 开局恒星, 致密中心 | 全部调试开关的总闸（验证完必须置回 false） |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommand.kt` | 调试指令, 摆位, 朝向, 档位, 面板显隐, 平板点按, 纯数据, 视线侧, 假设眼位, 强制侧, 资源读数, res | 可在运行时下发的调试指令（sealed，纯数据、不碰 SDK；含 `porthole side` / `side back\|room` / `force` / `res`） |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandParser.kt` | 指令语法, 文本解析, 帮助文本, 拒绝原因, 纯函数, porthole side, porthole force, render gaze, 注视分区 on/off, 半角越界拒绝, res status, res reset | 文本 → 指令的唯一解析处（可 JVM 单测，不抛异常）；`res` 只认 status / reset，`render gaze` 的半角越界直接拒绝，不悄悄钳制 |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandInbox.kt` | 跨线程, 队列, 回执, 超时, 单写者 | 网络线程与帧循环的交界：投递 + 有限等待执行结果 |
| `app/src/main/java/com/spacetraveler/debug/command/DebugCommandServer.kt` | 局域网, HTTP, 8766, 仅可调试包, 守护线程 | 手写最小 HTTP 服务：把 `GET /cmd` 转成队列里的指令 |
| `app/src/main/java/com/spacetraveler/debug/perf/ProcessResourceMonitor.kt` | 资源读数, 单核百分比, 整机均摊, 热线程, PSS, RSS, 峰值, GPU 厂商节点不可用, 每秒采样, 只可调试包 | 应用内资源监视器：每秒读 `/proc/self/stat` 增量算 CPU，`Debug.MemoryInfo` + `/proc/self/status` 算内存，线程级统计每 5 个窗口一次；`res` 指令与日志共用同一份快照 |
| `app/src/main/java/com/spacetraveler/debug/perf/FrameBudgetMeter.kt` | 帧间隔, 帧体耗时, 环形缓冲, p95, 最长一帧, 帧率, 零阻塞 | 最近 240 帧的间隔 / 帧体统计：正常帧也能拿到帧率（`FRAME:` 日志只在慢帧时打），`res` 与慢帧日志之外共用 |

## `design` · 平板视觉

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/design/DesignTokens.kt` | 设计 token, 配色, 字号, 间距, 圆角 | 平板的颜色 / 字号 / 间距常量表 |
| `app/src/main/java/com/spacetraveler/design/DesignWidgets.kt` | 通用控件, 按钮样式, 卡片, 分割线 | 平板复用的按钮 / 卡片 / 标签外观 |

## `flight` · 飞行域

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/flight/AccelerationModel.kt` | 加速度, 线性斜坡, 刹车, 参照量程, 到目标归零, 跟手 | 加速度式操控的唯一实现：杆位 = 速度上限 + 加速度 |
| `app/src/main/java/com/spacetraveler/flight/FlightControl.kt` | 输入契约, 离散操作, 连续轴, 推力杆, 全停, 合并, 只能向前, 输入归零 | 驾驶的对外契约：操作枚举、轴枚举、输入快照与合并状态机 |
| `app/src/main/java/com/spacetraveler/flight/FlightDynamics.kt` | 积分, 六自由度, 局部轴, 位置累加, 帧率无关 | 飞行动力学纯函数：姿态与速度的唯一积分实现 |
| `app/src/main/java/com/spacetraveler/flight/FlightQuat.kt` | 四元数, 姿态, 旋转, 旋转轴, 局部欧拉, 归一化, 插值, 最短弧 | 单位四元数（纯 Kotlin）：船体姿态、旋转轴提取、slerp |
| `app/src/main/java/com/spacetraveler/flight/FlightSession.kt` | 会话, 唯一所有者, 档位接线, 跃迁接线, tick, 挂起迁移, 自动对准, 停靠姿态, 抵达队列, 到站零速, 空中退出, 虚空层级, 越过目标, 捕获窗口冻结, 重锁, 缓变转向, 落点预告, 天体就绪 | 一次驾驶会话：飞行状态唯一所有者，推进档位与跃迁时间线；到站减速则停靠、没减速则越过、半路退出留在虚空；退出窗口内冻结升档与航程 |
| `app/src/main/java/com/spacetraveler/flight/FlightState.kt` | 状态, 速度分解, 姿态, 位置, 船体坐标, 舱室标定, 天球旋转, 只读导出, 不变式 | 飞行状态与船体坐标速度分解（km/s）；姿态拆成 `modelAttitude`（Δ，船↔舱）+ `skyRotation`（R，天球↔舱），`shipAttitude`（A = R⁻¹Δ）只读导出 |
| `app/src/main/java/com/spacetraveler/flight/PadShaping.kt` | 轮盘, 死区, 径向曲线, 摇杆 | 虚拟摇杆整形：死区 + 径向幂曲线 |
| `app/src/main/java/com/spacetraveler/flight/ShakeModel.kt` | 抖动, 震动, 幅频, abcdef, 包络, 启停, 换挡, 降落, 跃迁退出 | 座舱抖动的分级参数、波形与运行期状态机；四个配方含跃迁退出的 AC |
| `app/src/main/java/com/spacetraveler/flight/SpeedReading.kt` | 读数, 单位, 科学计数, 光速, 格式化 | 按档位把速度格式化成玩家可读的数值 + 单位 |
| `app/src/main/java/com/spacetraveler/flight/ThrottleTier.kt` | 档位, 量程, 滑块映射, 对数, 光年, 后退, 跨越层级, 速度上限, 200 km/s, 档间跳变 | 五档定义、档内滑块映射与单位换算；上限一律取旧值 1/10，档间允许速度跳变 |
| `app/src/main/java/com/spacetraveler/flight/TierController.kt` | 档位状态机, 越界档, 按住升档, 降档, 充能请求 | 何时升 / 降档：越界档 + 速度 97% + 按住 1.8 s |

## `hud` · 虚拟信息面板（屏幕外箭头已于 2026-11-06 移到导航球）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/hud/HudPanelSpec.kt` | 摆位, 右前方, 仰角, 阻尼, 张角, 退化兜底 | 面板摆位 / 跟随的纯函数：+25° −8° 1.15 m、指数阻尼 τ=0.12 s、方位角只在水平面 |
| `app/src/main/java/com/spacetraveler/hud/HudSnapshot.kt` | 恒 5 行, 分区, 缺数据破折号, 告警色, 半角量化 | 遥测 + 面板专属读数 → 可直接画 / 直接打印的五行快照 |
| `app/src/main/java/com/spacetraveler/hud/HudPanelRasterizer.kt` | 位图, 纯黑底, 等宽数字, 缩字号截断, 收起图标 | 把快照画成 640×360 位图（CPU Canvas，不碰 SDK） |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudPanelAdapter.kt` | 加法四边形, 换贴图, 先绑后关, 贴图所有权 | 场景里的一块 HUD 面板实体：位图上传 + 写 Transform |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudMeshFactory.kt` | 网格共用, 加法混合, 不写深度, 关色调映射 | HUD 的两张网格与唯一材质配方（每种失败各对应一种穿帮） |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudSolidQuadEntity.kt` | 无贴图四边形, 纯色加法, 只换基色, 门框竖线, 方形光效 | 不带贴图的纯色加法四边形：门框竖线与传送门方形光效共用，每帧只改姿态与颜色 |
| `app/src/main/java/com/spacetraveler/hud/adapter/HudDeckCropMesh.kt` | UV 窗口, 裁剪而非缩放, 左右两张网格, 换网格模型, 门框 | 面板滑入竖线时的贴图窗口：预建左右两张四边形，运行期只换 UV（不新建网格） |
| `app/src/main/java/com/spacetraveler/hud/HudGaze.kt` | 视线求交, 归一化 uv, 背对不命中, 停留计时, 换行清零, 滑块抓取, 宽限, 不自激振荡, 图标判定共用 | 注视 → 面板上的一点（归一化 uv），以及"注视停留 / 抓滑块 / 指图标"三个状态机的入口 |
| `app/src/main/java/com/spacetraveler/hud/HudPanelLayout.kt` | 像素排版, 归一化矩形, 命中切行, 滑块带, 行星行, 与光栅化同源 | 面板贴图像素布局 ↔ 归一化矩形的唯一换算处，行 / 滑块 / 行星区的命中判定 |
| `app/src/main/java/com/spacetraveler/hud/adapter/ControllerRaySource.kt` | 手柄射线, 扳机, 触发点击, 适配层, 右手, 静态占位位姿, 降级注视 | 右手柄位姿 → 一条 `HudPointer`，并把扳机记成待消费点击；唯一 import 手柄 SDK 的地方 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckContent.kt` | 四面板内容, 五条读数不丢, 可锁定行, 目标 id, 占位行, 告警色 | 把整组快照拆成四块面板内容：可锁定性挂在行上，缺数据写 `—` |
| `app/src/main/java/com/spacetraveler/hud/HudDeckInput.kt` | 指向, 命中判定, 中央球抓取, 拖动锚点, 自动收起, 点击语义, 仰角偏移, 收起图标命中, 落点换回世界点 | 指向类型 + 命中判定（先球、再收起图标、后四块面板）+ 抓球 / 自动收起 / 行停留 / 点击四个状态机 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckLayout.kt` | 单块排版, 行高, 归一化矩形, 命中切行, 与光栅化同源 | 单块 640×288 面板的像素排版 ↔ 归一化落点，以及落点切行 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckRasterizer.kt` | 四面板贴图, 640 × 288, 球渐变, 128², 4Hz 上传, 指向光点, 内点外环 | 把一块面板内容画成 640×288 位图、中央球的 128² 径向渐变，以及手柄落点的点 + 环光点 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckSpec.kt` | 四面板布局, 槽位几何, 朝眼倾斜, 中央球姿态, 定位核心, 整组旋转, 光标角直径 0.7°, 兜底 1.15 m | 四面板槽位几何、每块朝眼的姿态、中央球（未抓取跟整组 / 拖动跟指针 / 松手回中下方）与指向光标的尺寸、整组旋转与角度折回 |
| `app/src/main/java/com/spacetraveler/hud/HudPointerCursor.kt` | 光点, 准星, 落点, 角直径, 兜底深度, 是否命中 | 手柄指向光标的一次摆位（Stage 坐标，米）：贴命中点，尺寸按 0.7° 角直径随距离换算 |
| `app/src/main/java/com/spacetraveler/hud/HudDeckPortal.kt` | 传送门, 门框竖线, 滑入滑出, 时间轴反算, 贴图窗口裁剪, 方形光效, 竖线变灰, 反向连续, startReveal, 亮度不回跳 | 四面板开合的纯逻辑：阶段机、露出比例（可中途反向，从反向那一刻的实际露出继续）、竖线姿态与亮/灰插值、只有伸出时才有的方形光效 |

## `math` · 纯数学

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/math/Vec3.kt` | 向量, 三维, 归一化, 叉乘, 点积 | 三维向量（纯 Kotlin，米），零 SDK 依赖 |

## `navigation` · 姿态→天球 / 星尘 / HUD

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/navigation/FlightTelemetry.kt` | hud, 遥测, 快照, 读数, 跃迁面板, 升档进度, 已抵达小节, 仅前进提示, 重锁文案 | 驾驶 HUD 的一次性快照：数值→文本，界面只负责画 |
| `app/src/main/java/com/spacetraveler/navigation/SkyFlightRig.kt` | 天球, 姿态, 抖动, 旋转写反, 初始姿态, 水平正放, 银心, 大舷窗, 只读姿态导出 | 把 `skyRotation`（R）接到窗外天球的唯一转换处（抖动只叠在 R 上），与舷窗无关；开局 `Δ₀ = I`、`A₀ = 银心方向`、`R₀ = A₀⁻¹`（"窗外正前方是银心"与"模型水平正放"同时成立） |
| `app/src/main/java/com/spacetraveler/navigation/StarDustField.kt` | 星尘, Stage场, 孔径视锥, 立体角预算, 逐粒子, `ω×p`, 长度档, 静止不可见, 重生均匀, 按预算抽窗, 世界粒子数, 条数恒等于预算, 外周 10 赫兹, STAR_DUST_PERIPHERAL_INTERVAL_SECONDS, 调试单位窗 id | 一份 Stage 尘埃场：粒子只养在各窗孔径视锥的并集里；**重生按预算加权抽窗、沿视锥全长均匀**；每窗烘出条数 = 该窗预算；外周窗的重烘间隔常量（0.1 s）也在这里 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustRig.kt` | 多窗星尘, 一份世界场, 逐窗残余, 轮转重烘, Delta标脏, 倾斜吸附, 孔径随眼动, 窗缩放标脏, 流向投影, 帧内顺序, 烘后取残余, `framesNow`, 一顿一顿, 休眠窗剔除, 唤醒强制标脏, 预热, 外周降频, 10 赫兹, 逐窗重烘计数, `bakeCountOf`, peripheralWindowFlags, 逐窗状态按 windowId, `trackedWindowIds`, 删窗重排, 新窗标脏 | 驱动一份 `StarDustField`；`Δ`/窗位姿/眼睛位置/孔径尺寸变化整表标脏；每帧最多一扇；**残余必须在 `takeBake` 之后用 `framesNow()` 取**；休眠窗从轮转里剔除但不清时钟，唤醒那一帧强制标脏（预热）；外周窗（B 档）的 `due` 门槛放宽到 10 Hz，条数与方向不变；**逐窗状态按 `windowId` 对齐**（删窗 / 挪窗不再串状态） |
| `app/src/main/java/com/spacetraveler/navigation/StarDustStreak.kt` | 星尘光条, 尾+头, 窗面局部坐标, 亮度, 渲染契约 | 模型层输出给渲染层的一条光条（尾 / 头 / 亮度），坐标是窗面局部米 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustLengthTable.kt` | 长度档, 5 档离散, 长度单位, 每升一档加一阶, 星点, 截断高斯, 出生分位, 分层抽样, 档内速度比例, 对数归一 | 星尘拖尾长度阶梯表（纯函数）：速度档 → 基准阶梯（亚光速 5 档 0.30 m、每升一档 +0.30 m）、档内速度比例 → 5 档出现概率、分位 → 长度档 |
| `app/src/main/java/com/spacetraveler/navigation/SkyProfile.kt` | 剖面, 照片档, 虚空档, 星点开关, 深空亮度, 层级判据 | 窗外那片天属于哪一档剖面，以及这一档该开哪些层 |
| `app/src/main/java/com/spacetraveler/navigation/NavigationList.kt` | 导航行, 顺序照抄不重排, 按 id 锁定, 距离文本, 锁定读数 | 平板导航页的行成型：顺序与锁定判据（id 而非下标） |

## `platform` · SDK 适配层

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/platform/DeviceStatus.kt` | 电量, wifi, 信号, 快照, 中立类型 | 设备状态中立快照（不含 SDK 类型） |
| `app/src/main/java/com/spacetraveler/platform/DefaultContainerName.kt` | 容器名, 反射, 默认窗口, 收起面板, 截图取证 | 反射读平台的默认窗口容器名（无参重载收不到默认窗口，见 KB 06 §2.2） |
| `app/src/main/java/com/spacetraveler/platform/DeviceStatusMonitor.kt` | 订阅, 电量, wifi, 广播, 平台适配 | 电量与 WiFi 的平台适配层，产出中立快照 |
| `app/src/main/java/com/spacetraveler/platform/EmulatorRuntime.kt` | 模拟器判定, 强信号, ranchu, 指纹, 默认档, 误判方向 | 判断运行环境是不是模拟器：决定默认画质档用 2K 还是 4K（宁可漏判，不误判真机） |
| `app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt` | activity, 启动, 空间应用 | 宿主 Activity（极薄，只做启动） |
| `app/src/main/java/com/spacetraveler/platform/PerfTrace.kt` | perfetto, 切片, 逐帧耗时, atrace, 埋点, 编译期开关, 帧切片, FrameSectionRecorder, 慢帧明细 | 帧内子步骤的 Perfetto 切片包装（编译期开关 + 泛型返回值）；`FrameSectionRecorder` 自计时累加每帧各切片耗时，供慢帧日志列出最贵 5 段 |
| `app/src/main/java/com/spacetraveler/platform/QuatMath.kt` | 四元数, 几何, 对齐, 旋转向量, 最小值 | 空间几何小工具（四元数、方向对齐、把方向向量按四元数旋转） |
| `app/src/main/java/com/spacetraveler/platform/SpatialApplication.kt` | application, 初始化, 生命周期 | Application 子类：进程级初始化 |
| `app/src/main/java/com/spacetraveler/platform/VectorBridge.kt` | 向量桥, vec3, vector3, 转换, 唯一 | Vec3 与 SDK Vector3 之间的唯一定义转换处 |

## `room` · 空间感知

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/room/RoomScan.kt` | 墙, 墙皮补丁, 吸附, 选墙, 扫描结果, 落点 | 房间扫描结果：墙面、墙皮补丁、选墙与落点吸附 |
| `app/src/main/java/com/spacetraveler/room/HorizontalSurface.kt` | 水平面, 地板, 天花板, 承载面 | 一块水平承载面的类型与几何 |
| `app/src/main/java/com/spacetraveler/room/adapter/MeshRoomScan.kt` | 网格, 墙面提取, 聚类, 地板矩形 | 从空间网格提取墙面 / 地板矩形 |
| `app/src/main/java/com/spacetraveler/room/adapter/PlaneHorizontalSurfaces.kt` | 平面锚点, 地板, 天花板, 水平 | 从平面锚点取水平承载面 |
| `app/src/main/java/com/spacetraveler/room/adapter/RoomScanSources.kt` | 数据来源, 轮询, 超时, 降级, 网格, 平面 | 房间扫描的数据来源与超时 / 降级策略 |

## `settings` · 系统设置

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/settings/SkyQualitySettings.kt` | 画质, 4k, 8k, 持久化, 唯一写者 | 星空画质档位：唯一写者 + 持久化 |

## `surface` · 天体表面（S0 起）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/surface/BodyScale.kt` | 真实半径, 尺度, 张角, 地平距, 球面下垂, 反算高度, 唯一真值, body scale, radius | 天体真实尺度与几何派生量的唯一真值（纯数据 + 纯函数） |
| `app/src/main/java/com/spacetraveler/surface/SurfaceBand.kt` | 分带, 五带, 张角选带, 回滞, 抖动, 落地高度, 交叉淡入, 换带, band, hysteresis | 五带定义、无回滞选带规则、带回滞的换带选择器 |
| `app/src/main/java/com/spacetraveler/surface/probe/TerrainMeshBudgetProbe.kt` | 地形预算, 顶点预算, replace 耗时, create 耗时, 环网格, 槽位, 预建, s0 探针 | 地形网格的资源预算探针：`create` / `replace` 随顶点数的耗时与 8 环连建 |

## `tablet` · 平板终端

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt` | 头姿, 位置, 朝向, 采样, 延迟 | 头姿采样源（位置 + 前向），供平板摆放用 |
| `app/src/main/java/com/spacetraveler/tablet/PointerProbe.kt` | 拖拽没反应, 指针事件, 起拖门槛, touchSlop, 只读探针 | 只读指针探针：分辨「事件没进 Compose / 没越过起拖门槛 / 轴值算错」三层 |
| `app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt` | 组合根, 帧循环, 装配, 抖动接线, 星尘驱动, 钻取, 抵达展示, 空中退出清空, 预加载天体, 开局恒星, 触地悬停, T2 接管, HUD 组合根, 指向光标, hud ray, 导航球装配, 窗外侧注入, nav portal, 视线侧, 背面玻璃, 船头, 世界速度, 注视方向平滑, gazeSmoother, 注视分区灌入, 外周标记, render gaze, 逐窗重烘读数, 眼位可信采样, activityPoseSample, 兜底眼位, 头姿缺失 | 舷窗编辑系统的组合根：装配全部模块并驱动帧循环；近域岩质行星的触地判定与 5 m 悬停、T2 接管阈值、HUD 实体（面板 / 球 / 图标 / 光标）与指向链路、导航球的房间侧 + 窗外侧双渲染、舷窗按眼位分侧（房间侧星空 / 背面玻璃）也在这里接线；**判档前先平滑注视方向、判档前一帧灌注视分区设置**，两张标记表分别喂 `PortholeSpace` 与 `StarDustRig`；判档的眼位 / 前向来自**一次**采样并带可信标记，不可信时不喂平滑器（BUG-0054） |
| `app/src/main/java/com/spacetraveler/tablet/SettingsTablet.kt` | 设置平板, 壳体 GLB, 面板挂载, 两倍缩放补偿, 异步加载, 盒体降级 | 玩家眼前的设置平板实体：程序化 GLB 机身（加载失败降级回盒体）、2 倍渲染补偿、把 Compose 面板挂成它的子实体并留 1 mm 悬浮 |
| `app/src/main/java/com/spacetraveler/tablet/TabletAttachmentProbe.kt` | 探针, 挂载, attachment, 面板 | 验证 Compose 内容能否挂到 Stage 实体上 |
| `app/src/main/java/com/spacetraveler/tablet/TabletDensity.kt` | density, dp, 像素, 修正, 虚胖 | 空间面板内的密度覆盖（1 dp = 1 面板像素 = 0.8 mm） |
| `app/src/main/java/com/spacetraveler/tablet/TabletPlacement.kt` | 摆放, 位置, 朝向, 玩家附近, 纯数据 | 平板背板该摆在哪、朝哪 |
| `app/src/main/java/com/spacetraveler/tablet/TabletShell.kt` | 平板外壳, 导航, 路由, 装配 | 平板界面装配层：主屏 ⇄ 各应用 |
| `app/src/main/java/com/spacetraveler/tablet/TabletShellState.kt` | 路由, 状态机, 主页, 应用页, 返回 | 平板当前层级（主屏 / 某应用内）的状态机 |
| `app/src/main/java/com/spacetraveler/tablet/TabletTerminalLink.kt` | 跨容器, 请求通道, 打开平板, 刷新位置 | 「打开平板终端」的跨容器请求通道 |
| `app/src/main/java/com/spacetraveler/tablet/settings/SettingsAppScreen.kt` | 设置页, 齿轮, 画质切换 | 系统设置页（齿轮图标） |
| `app/src/main/java/com/spacetraveler/tablet/navigation/NavigationAppScreen.kt` | 导航页, 本系天体列表, 点行锁定, 解除锁定, 指南针图标 | 平板「导航」页：列本系天体、按 id 锁定 / 解锁 |
| `app/src/main/java/com/spacetraveler/tablet/ui/AppIconTile.kt` | 图标, 磁贴, 图案, 网格 | 应用图标磁贴与占位图案 |
| `app/src/main/java/com/spacetraveler/tablet/ui/HomeStatusBar.kt` | 状态条, 电量, wifi, 顶栏 | 主屏顶部状态条（位置身份 + 真实电量 / WiFi） |
| `app/src/main/java/com/spacetraveler/tablet/ui/TabletApps.kt` | 应用清单, 已安装, 应用 id | 平板上已安装的应用清单 |
| `app/src/main/java/com/spacetraveler/tablet/ui/TabletHomeScreen.kt` | 主屏, 桌面, 图标网格, 壁纸 | 平板主屏（壁纸 + 状态条 + 图标网格） |
| `app/src/main/java/com/spacetraveler/tablet/ui/TabletSizeProbe.kt` | 尺寸探针, 像素, dp, 日志 | 把界面实际像素尺寸打进日志的探针修饰符 |
| `app/src/main/java/com/spacetraveler/tablet/flight/AxisSlider.kt` | 滑块, 外部值, 拖拽, 回中, 一维 | 通用一维滑块（支持外部值驱动） |
| `app/src/main/java/com/spacetraveler/tablet/flight/ControlGeometry.kt` | 像素, 归一化, 控件几何, 死区 | 像素 → 归一化值的换算（可单测） |
| `app/src/main/java/com/spacetraveler/tablet/flight/FlightAppScreen.kt` | 驾驶台, 三列布局, 档位梯, 推力杆, hud, 升档进度, 已抵达, 仅前进提示 | 驾驶台界面：轮盘 / 滑块 / 档位梯 / 跃迁面板 / HUD |
| `app/src/main/java/com/spacetraveler/tablet/flight/StickPad.kt` | 轮盘, 摇杆, 指针, 回中动画 | 二维轮盘控件（拖拽 + 回中动画） |
| `app/src/main/java/com/spacetraveler/tablet/flight/ThrottleZoneRail.kt` | 色带, 分区, 越界, 降档, 推力杆 | 推力杆旁边的行程色带（哪一段是后退 / 行程 / 越界） |

## `universe` · 宇宙内容

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/universe/CelestialDirection.kt` | 赤经, 赤纬, 方向, 天球, 纯 kotlin | 赤道坐标 → 天球单位方向 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyCatalog.kt` | 深空, 星表, ngc, abell, 类型, 形态, 表面亮度, 红移, 加载 | 深空星表加载与类型 / 形态分类（OpenNGC + Abell） |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyMesh.kt` | 深空渲染, 公告板, 亮度, 星等, 一次 draw call | 把深空天体画成一个 mesh |
| `app/src/main/java/com/spacetraveler/universe/DeepSkySighting.kt` | 视线, 最近天体, 描述, 检索, 目标 | 视线前方最近深空天体的检索与描述 |
| `app/src/main/java/com/spacetraveler/universe/GalacticAim.kt` | 银道, 银经, 银纬, 银心, 坐标变换 | 银道坐标 → Stage 方向；初始船头对准银心 |
| `app/src/main/java/com/spacetraveler/universe/HomeGalaxy.kt` | 开局, 银河系, 母星系, 层级 id, 照片档自洽 | 开局所在的星系（银河系）的 id 与显示名：让"照片档"与"我在哪个星系"不再矛盾 |
| `app/src/main/java/com/spacetraveler/universe/MeshProbe.kt` | 网格探针, sense, 环境网格, 结论 | 空间网格探针：设备给不给环境网格 |
| `app/src/main/java/com/spacetraveler/universe/MilkyWayPanorama.kt` | 银河, 全景, eso, 贴图, 运行期切换 | 真实银河全景的加载与运行期切换 |
| `app/src/main/java/com/spacetraveler/universe/PlaneProbe.kt` | 平面探针, 墙面检测, sense | 平面追踪探针 |
| `app/src/main/java/com/spacetraveler/universe/PlanetModel.kt` | 半径反查, 质量, 表面重力, 平衡温度, 雪线, 宜居带, 退化区 | 行星物理量的纯函数：半径 → 质量 → 重力，轨道 → 平衡温度，雪线与宜居带 |
| `app/src/main/java/com/spacetraveler/universe/PlanetOccurrence.kt` | 行星数, 泊松, 周期抽样, 半径档, 反照率, 类型边界 | 行星的统计形状：几颗、周期、半径档、类型与反照率边界 |
| `app/src/main/java/com/spacetraveler/universe/PlanetarySystem.kt` | 行星系, 确定性, 开普勒, 周期抽样, 雪线, 宜居带, 种子 | 确定性行星系生成（质量链 / 周期→轨道 / 行星派生量） |
| `app/src/main/java/com/spacetraveler/universe/PlanetLanding.kt` | 行星降落, 表面类别, 最低带, 云顶, 冰巨, AU 半径, 唯一入口 | 生成侧行星 → 表面类别 / 天体尺度 / 降落视觉档 / 最低带 AU 半径的唯一映射 |
| `app/src/main/java/com/spacetraveler/universe/PortalMaterialProbe.kt` | portal, 材质, 探针, 可达性 | PortalMaterial 可达性探针 |
| `app/src/main/java/com/spacetraveler/universe/PortalShapeProbe.kt` | portal, 凹多边形, 自定义轮廓, 探针 | PortalComponent 能否挂非凸轮廓的探针 |
| `app/src/main/java/com/spacetraveler/universe/PortalWorldShareProbe.kt` | portal, 共享世界, 多窗同世界, 多岛网格, 窗面掩码, 探针 | 探针：多个 Portal 引用同一个 PortalWorld 能否各自出图；单个网格的两块不相连岛能否只出图在岛内 |
| `app/src/main/java/com/spacetraveler/universe/PortholeSpace.kt` | 舷窗宇宙, 世界工厂, 星空球, 星尘层, 天体层, 天球朝向, 中心天体球, 吸积盘贴图, 抵达逼近, 图层补建, 失败自愈, 超巡压缩, 行星代理, SphereProxy, T1, 曲壳带窗面, 接管阈值, 世界附加层, 后建补挂, 删世界, 摘引用, 注销, PortalMaterial 转 global, dispose 释放, 休眠窗, 跳过跟眼, dormant, 共用天球网格, 共享 MeshResource, 分帧打点, 共用宇宙世界, SharedUniverseWorld, SkyRig, worldRigs, windowId 取键, 引用计数, openWindowCount, pumpSkyLayers, 分割图层建网格, 图层分帧, 外周窗标记, setPeripheralWindows, peripheralWindowFlags, 轻量星点世界级, 可见性唯一写者, 幂等收敛, `surfaceRasterDecision`, 休眠整扇跳过, 曲壳带读数, 静默失败 | 「窗外那个宇宙」的工厂：**全场景唯一**的 `SharedUniverseWorld`（锚 Stage 原点，被 N 个 Portal 面引用，`openWindowCount` 归零才销毁），窗口只登记 `SkyRig`；超巡每帧径向压缩真球；行星半角≥12°挂 T1 球面代理；T2 窗面贴图按保角径上限接管同一颗天体；建好的世界回调 `UniverseWorldDecorator` 让别的层往里挂实体，删窗时对称地摘掉引用（BUG-0027）；共享窗面 `PortalMaterial` 转 global 由 `dispose` 释放（BUG-0030）；休眠窗按 `windowId` 判、跳过天球跟眼 / 星尘摆位 / **曲壳带光栅化**；**星空球网格全场景共用一份**（BUG-0049 Phase 1）；**三份图层由 `pumpSkyLayers()` 每帧建一份**（Phase 1.5）；星点 / 晕圈 / 轻量星点三层的可见性只有 `applyWorldContentTier` 一个写者（幂等） |
| `app/src/main/java/com/spacetraveler/universe/PortholeSpec.kt` | 名义尺寸, 窗宽, 窗高, 窗台, 星空球半径 | 舷窗的名义规格常量（选墙与落点用） |
| `app/src/main/java/com/spacetraveler/universe/ProceduralUniverse.kt` | 程序化宇宙, 星系团, 锚点, 目标表, 抖动, 天体列表 | 语义宇宙骨架：真实锚点 + 程序化成员 → 跃迁目标表；目标 → 行星系 → 天体列表 |
| `app/src/main/java/com/spacetraveler/universe/ResourcePoolProbe.kt` | 资源池, 内存, 贴图, 归还, 探针 | 渲染资源池容量与归还的探针 |
| `app/src/main/java/com/spacetraveler/universe/SkyPanoramaQuality.kt` | 画质档, 4k, 8k, 贴图路径 | 星空全景质量档定义 |
| `app/src/main/java/com/spacetraveler/universe/StarCatalog.kt` | 星表, 恒星, 赤经, 星等, 距离, 光谱型, 加载 | 恒星数据与星表加载（含距离 / 光谱型的解码） |
| `app/src/main/java/com/spacetraveler/universe/StarDustMesh.kt` | 星尘网格, 拖尾几何, 光条, 梯形宽度, 加法混合, 角宽, 现算包围盒, 一次性烘焙, `starDustBoundingBox`, 外扩余量, 最小半跨 | 星尘光条的顶点生成（固定 1.2 m、梯形宽度、包围盒按这一批顶点现算，只在眼睛挪远时重烘） |
| `app/src/main/java/com/spacetraveler/universe/Starfield.kt` | 星空球, 半径, 构造参数, 共用网格, mesh 入参, 所有权 | 星空球的构造参数；`createStarfieldEntity` 可传入已建好的球网格（多窗共用一份，所有权归调用方） |
| `app/src/main/java/com/spacetraveler/universe/StarGlareTexture.kt` | 光晕, 晕圈, 贴图, 径向衰减, 程序化 | 星点晕圈与拖尾贴图的程序化生成 |
| `app/src/main/java/com/spacetraveler/universe/StarMapTexture.kt` | 星空贴图, 等距圆柱, 4k, 8k, 银河带 | 由真实星表生成等距圆柱星空贴图 |
| `app/src/main/java/com/spacetraveler/universe/StarPointMesh.kt` | 星点, 几何四边形, 星等, 亮度, 角尺寸 | 用几何四边形画星点（角尺寸 / 亮度按星等） |
| `app/src/main/java/com/spacetraveler/universe/StellarModel.kt` | 质量抽样, 初始质量函数, 光度, 有效温度, 光谱标签 | 恒星纯函数链：质量 → 光度 → 半径 → 有效温度 → 光谱标签 |
| `app/src/main/java/com/spacetraveler/universe/WarpTarget.kt` | 跃迁目标, 层级, 地址, 距离 | 可跃迁目标的层级与数据结构 |
| `app/src/main/java/com/spacetraveler/universe/VoidGalaxyMesh.kt` | 成员星系, 四边形, 单次绘制, 图集格, 包围盒原点 | 把虚空档的成员星系画成一个 mesh、一次 draw call 的四边形 |
| `app/src/main/java/com/spacetraveler/universe/VoidSkyBackdrop.kt` | 纯黑底, 1×1 贴图, 复用, 换绑 | 虚空档的纯黑天空底：一张 1×1 黑色贴图 |
| `app/src/main/java/com/spacetraveler/universe/VoidSkyLayout.kt` | 团内视角, 14-52度, 半角递减, 方位抖动, 同团复现 | 虚空档的天图：团成员星系摊在四周的环带上 |

## `warp` · 跃迁

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/warp/WarpTargeting.kt` | 捕获锥, 兜底锥, 确认锥, 层级优先级, 所在层级, 锁定, 恒星系旁, 按类别检索 | 目标捕获（8° 瞄准 + 60° 兜底）与飞船所在层级判定 |
| `app/src/main/java/com/spacetraveler/warp/WarpTransit.kt` | 时间线, 充能, 退出窗口, 两道门, 距离匹配, 闩住, 相位, 一次性事件, 越过标记, 换瞄准, 等待天体加载 | 跃迁时间线状态机（对齐 / 充能 / 跃迁 / 抵达 / 错过）：目标就绪 + 还欠飞行时间两道门，之后锁存 10 秒退出窗口，窗口内拉杆即抵达 |

## `window` · 舷窗系统

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/main/java/com/spacetraveler/window/demo/FlightViewportLayout.kt` | 观察窗, 切角矩形, 兜底, 采样点 | 旧的整墙观察窗布局（采样点不足时兜底） |
| `app/src/main/java/com/spacetraveler/window/demo/MarkedWallViewport.kt` | 整墙, 标点, 凸包, 船头, 视场 | 按墙的实际可用范围撒点取凸包当舷窗轮廓 |
| `app/src/main/java/com/spacetraveler/window/demo/MultiPortholeLayout.kt` | 多窗, 测试布局, 摆放, 五向观察窗, 后墙, 天花板, 地面, 尺寸适中, 六向取证 | 往注册表里摆贴墙舷窗：`installObservationPortholes` 装后 / 左 / 右 / 顶 / 底五扇尺寸适中的观察窗（默认房间布置），`installMultiPortholeLayout` 再补前墙做六向形状对照（调试开关）|
| `app/src/main/java/com/spacetraveler/window/demo/WallMarkerOutline.kt` | 采样规则, 网格撒点, 覆盖率, 凸包, 纯 kotlin | 标点整墙窗的采样规则 |
| `app/src/main/java/com/spacetraveler/window/editing/PortholeEditorState.kt` | 编辑状态, 选中, 预览, 聚合 | 舷窗编辑器的状态聚合 |
| `app/src/main/java/com/spacetraveler/window/editing/PortholeTexts.kt` | 文案, 中文, 页面文字 | 编辑器全部中文文案集中处 |
| `app/src/main/java/com/spacetraveler/window/model/PortholeModel.kt` | 模型, 平面标识, 承载面 | 墙面平面标识与承载面数据模型 |
| `app/src/main/java/com/spacetraveler/window/pages/CopyPage.kt` | 复制窗, 真实窗, 虚拟窗 | 复制真实窗成可编辑的虚拟窗 |
| `app/src/main/java/com/spacetraveler/window/pages/FramePage.kt` | 边框, 粗细, 颜色, 样式 | 边框样式页（粗细三档 × 颜色四选） |
| `app/src/main/java/com/spacetraveler/window/pages/ListPage.kt` | 全部舷窗, 列表, 选中 | 全部舷窗列表页 |
| `app/src/main/java/com/spacetraveler/window/pages/OverviewPage.kt` | 概览, 卡片, 入口 | 概览页：当前对象 + 五个入口 |
| `app/src/main/java/com/spacetraveler/window/pages/PageFormat.kt` | 格式化, 参数区间, 共用映射 | 页面共用的语义映射与参数区间 |
| `app/src/main/java/com/spacetraveler/window/pages/PageScaffold.kt` | 骨架, 预览块, 滑块, 空状态 | 六个页面共用的排版零件 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholeApp.kt` | 页面装配, 分发, 过渡页, 扫描中 | 舷窗应用的页面装配与分发 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholePage.kt` | 单页, 容器 | 舷窗单个页面的容器 |
| `app/src/main/java/com/spacetraveler/window/pages/PortholePreview.kt` | 预览, 小窗, 缩略 | 页面里的舷窗预览块 |
| `app/src/main/java/com/spacetraveler/window/pages/SavePage.kt` | 保存, 融合, 状态迁移 | 保存与融合页 |
| `app/src/main/java/com/spacetraveler/window/pages/ShapePage.kt` | 形状, 图元, 尺寸, 旋转, 新建, 叠加 | 形状与尺寸页 |
| `app/src/main/java/com/spacetraveler/window/probe/MeshRebuildProbe.kt` | 网格重建, 开销, 探针, 内存回收 | 反复重建 MeshResource 的代价与旧资源回收探针 |
| `app/src/main/java/com/spacetraveler/window/probe/PortholeRenderProbe.kt` | 渲染探针, 轮廓, 虚拟墙, 真实墙 | 渲染层是否把自定义轮廓画出来的探针 |
| `app/src/main/java/com/spacetraveler/window/render/FrameMaterialPalette.kt` | 窗框材质, 提示色, 金属度 | 舷窗窗面与窗框的材质配色 |
| `app/src/main/java/com/spacetraveler/window/render/PlaneFrame.kt` | 平面坐标, 世界坐标, 换算 | 一面墙的「平面坐标 ↔ Stage 世界坐标」换算器 |
| `app/src/main/java/com/spacetraveler/window/activity/WindowActivityCulling.kt` | 活跃度, 三档, 视锥, R 度, 立体余量, 双眼余量, 迟滞, 窗矩形最近点, 夹角, 注视分区, 平滑方向输入, 锥成员资格复用, 0.4 秒停留, updateConfig, nowSeconds, 眼位可信闸门, 不可信不判档, 分级停用 | 窗活跃度分级的纯函数与判档器：夹角按窗矩形最近点算（正前方射线打中窗面即 0°，再夹到边界、兜底四角），上限 = 半 FOV + R + 双眼余量；C 档进出用 3° 角度余量，A/B 边界**复用 `GazeConeMembership`**（±2° + 0.4 s 停留，每帧推进、休眠也推进）；`shouldEvaluateActivityTiers` 在眼位不可信时整条停用判档（宁可全 A 档）；不认识 SDK 类型 |
| `app/src/main/java/com/spacetraveler/window/activity/WorldContentTier.kt` | 世界内容档, 整层降配, 进 LIGHT 要 1 秒停留, 回 FULL 当帧, 全休眠不降, 时钟回拨兜底, 星点可见性判定, 两套星点不同时可见, 幂等收敛, 轻量层未就绪退回全量 | 世界级内容档的门控与可见性判定（纯逻辑）：六扇窗共用一份星空之后，星点与晕圈只能整层降 —— 无 A 档窗且有 B 档窗连续 1.0 s 才降 `LIGHT`，A 档窗出现当帧回 `FULL`；`skyLayerVisibility` 是三层可见性的**唯一**判定（补建 / 虚空档切换都靠它收敛） |
| `app/src/main/java/com/spacetraveler/window/render/PortholeBuildQueue.kt` | 分帧建窗, 待建队列, 先进先出, 同 id 留最新, 删窗丢弃, 摊到多帧, ANR | 待建舷窗的排队器（BUG-0049 修法 A）：`sync` 只排队，`pumpPendingBuilds` 逐帧建；纯数据、可 JVM 单测 |
| `app/src/main/java/com/spacetraveler/window/render/PortholeScene.kt` | 场景映射, 实体树, 注册表, 视线侧, 有符号距离, 消抖, 强制侧, 活跃度判档, 休眠窗集合, dormantWindowIds, 分帧建窗, 预算 8ms, 待建数, 共用世界引用, 注视分区, gazeHalfAngleDeg, 平滑注视方向, peripheralWindowIds, 眼位不可信, 分级停用, 全部 A 档, 未判, eyeTrusted | 把注册表映射成场景实体树；按眼位判每扇窗"从哪一侧看"（2 cm 消抖）；每帧按**平滑后的注视方向**判活跃度档，只在进出档那一帧写 ECS；眼位不可信时整条不判档、全部按 A 档并打降级日志（强制档绕过）；新建 / 重建的窗排队由 `pumpPendingBuilds` 逐帧推进；**休眠判据是 `windowId`（世界共用后不能按实体判）**；删窗时只有最后一扇引用者才移除共用世界实体 |
| `app/src/main/java/com/spacetraveler/window/render/PortholeSurface.kt` | 面网格, 原地换形状, 窗面, 只切可见性, 几何不重建, 换材质返回成功, 写入失败可重试 | 可原地换形状的平面网格（含只切可见性、不动几何的开关）；换材质返回是否成功，供调用方决定是否更新缓存键（BUG-0030） |
| `app/src/main/java/com/spacetraveler/window/render/PortholeVisual.kt` | 实体组, 窗面, 窗框, 轮廓线, 控制点, 背面玻璃, 分侧呈现, 单面换材质, Portal 开关, 材质键, 写入成功才记账, toGlobal, 自有材质释放 | 一扇舷窗在场景里的整套实体；房间侧由 Portal 画星空，背面把同一块窗面换成玻璃材质并关掉 Portal（不另建网格）；材质键只在写入成功后更新，自有材质转 global 并在 destroy 释放（BUG-0030） |
| `app/src/main/java/com/spacetraveler/window/render/RealPortholeUniverse.kt` | 真实舷窗, 场景能力, 注入, 删世界, removeWorld, 更新视口, 窗被缩放, windowId 取键 | 真实舷窗需要的场景能力接口（建世 / 更新窗面视口 / 删世三向，后两者默认空实现以兼容既有实现）；**三向都以 `windowId` 为键**（共用世界后多扇窗拿到同一个 `Entity`） |
| `app/src/main/java/com/spacetraveler/window/render/RoomSurfaceFrames.kt` | 承载面, 方位, 墙, 地板, 天花板 | 能承载舷窗的面的方位 |
| `app/src/main/java/com/spacetraveler/window/session/MergePlanner.kt` | 融合, 合并, 计划, 消耗 | 一次「融合保存」的完整计划 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeEditSession.kt` | 编辑会话, 状态机, 确认, 复制 | 舷窗编辑会话状态机 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegion.kt` | 区域, 多边形, 占用 | 一扇舷窗占用的区域集合 |
| `app/src/main/java/com/spacetraveler/window/session/PortholeRegistry.kt` | 注册表, 唯一写者, 增删 | 全部舷窗的唯一写者 |
| `app/src/main/java/com/spacetraveler/window/shape/ConvexHull.kt` | 凸包, 共线, 逆时针 | 点集的严格凸包（不含共线点） |
| `app/src/main/java/com/spacetraveler/window/shape/PlaneGeometry.kt` | 平面点, 二维向量, 容差 | 平面点与几何容差 |
| `app/src/main/java/com/spacetraveler/window/shape/PolygonUnion.kt` | 并集, 外轮廓, 重叠, 退化 | 多边形并集与外轮廓提取 |
| `app/src/main/java/com/spacetraveler/window/shape/PortholeSolid.kt` | 实体窗框, 厚度, 三角网格 | 有厚度的实体窗框生成 |
| `app/src/main/java/com/spacetraveler/window/shape/Shape2D.kt` | 图元, 正多边形, 圆, 椭圆, 标点 | 可拼叠的二维图元 |
| `app/src/main/java/com/spacetraveler/window/shape/Triangulation.kt` | 三角化, 耳切法 | 简单多边形的耳切三角化 |

## 测试（`app/src/test`）

| 文件 | 关键词探针 | 一句话职责 |
| --- | --- | --- |
| `app/src/test/java/com/spacetraveler/flight/FlightDynamicsTest.kt` | 动力学单测, 斜坡, 刹车, 步长一致, 2 秒转角区间 | 飞行动力学：线性斜坡、行程越远越猛、刹车、步长无关、满行程转角在设计窗口内 |
| `app/src/test/java/com/spacetraveler/flight/DualFrameTest.kt` | 双帧单测, 不变式, Δ 不变, R 不变, 逃逸夹角, 星尘朝向, 静止亮度 | Δ / R / A 三个旋转的不变式锁（I1–I6）：转向不改 Δ、标定不改 R、星尘参考系是 Δ |
| `app/src/test/java/com/spacetraveler/debug/command/DebugCommandParserTest.kt` | 指令语法, 面板显隐, 平板点按, 轴限幅, 拒绝原因, hud ray 注入, render gaze, 半角越界, on/off, res 只读与清零 | 调试指令解析的回归锁（越界 / 参数缺失 / 未知子命令都返回可读拒绝），含 `res` 的无参数查询与 `reset` 分支 |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionTierTest.kt` | 接线单测, 档位, 升档节奏, 全停, 按住进度 | 档位状态机与飞行会话的接线（含升档节奏窗口） |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionWarpTest.kt` | 跃迁接线, 捕获, 充能, 倒计时, 抵达, 停靠, 自动对准, 越过目标, overshoot, 窗口内拉杆, 虚空退出, 到站减速 | M3 接线：捕获 → 对齐 → 充能 → 入档 → 倒计时 → 抵达停靠 / 没减速越过 / 拉杆停虚空 |
| `app/src/test/java/com/spacetraveler/flight/PadShapingTest.kt` | 轮盘单测, 死区, 曲线 | 轮盘整形（死区 + 径向曲线） |
| `app/src/test/java/com/spacetraveler/flight/ShakeModelTest.kt` | 抖动单测, 分级, 包络, 波形, 启停边沿 | 座舱抖动模型（分级 / 包络 / 波形 / 状态机） |
| `app/src/test/java/com/spacetraveler/flight/SpeedReadingTest.kt` | 读数单测, 单位, 量级 | 速度读数格式化 |
| `app/src/test/java/com/spacetraveler/flight/ThrottleTierTest.kt` | 档位单测, 映射, 量程 | 档位定义与档内滑块映射 |
| `app/src/test/java/com/spacetraveler/flight/TierControllerTest.kt` | 状态机单测, 升档条件, 降档, 充能 | 档位迁移规则 |
| `app/src/test/java/com/spacetraveler/math/Vec3Test.kt` | 向量单测, 点积, 叉乘 | Vec3 基础运算 |
| `app/src/test/java/com/spacetraveler/navigation/SkyFlightRigTest.kt` | 天球方向单测, 写反, 抖动, 银心, 初始姿态水平正放, 安装基准, 画面等价 | 天球旋转方向（写反整个飞行体验就是反的）+ 开局姿态水平正放与"窗外正前方仍是银心"的等价性 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustFieldTest.kt` | 星尘单测, Stage流向, 亮度, 长度档, 回收, 窗裁剪上限 | P1 世界场不变量：流向 / 亮度 / 档位长度 / 前窗裁剪 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRigTest.kt` | 多窗单测, 流向投影, Delta标脏, 侧窗翻滚上下, 残转轴, 烘完残余为零, 条数恒定, 重生聚簇回归 | P1 跨窗：`Δ` 脏刷新 / 侧窗纯滚无前后 / 残转轴 / 烘序与重生分布的回归锁 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustApertureCoherenceTest.kt` | 孔径预算单测, 残移限幅, 残转限幅, 插队重烘, 不连庄, 掉帧星尘消失, BUG-0055 | BUG-0055 的回归锁：任意掉帧时长下残移不得越出孔径预算，且顶到预算的窗要插队重烘 |
| `app/src/test/java/com/spacetraveler/navigation/SkyProfileTest.kt` | 剖面判据, 层级映射, 亮度倍数, 星点开关, 回归锁 | 哪一层该用哪一档窗外剖面的回归锁 |
| `app/src/test/java/com/spacetraveler/platform/WifiSignalLevelTest.kt` | wifi 单测, 阈值, 格数 | WiFi 信号格数的阈值表 |
| `app/src/test/java/com/spacetraveler/platform/EmulatorRuntimeTest.kt` | 模拟器判定, 回归锁, 误判方向, ranchu, 真机特征 | 模拟器判定只认强信号的回归锁（判错会把"4K 默认"悄悄改掉） |
| `app/src/test/java/com/spacetraveler/room/RoomScanSnapTest.kt` | 吸附单测, 墙, 落点 | 舷窗吸附到墙上的几何 |
| `app/src/test/java/com/spacetraveler/tablet/TabletPlacementTest.kt` | 摆放单测, 玩家附近, 朝向 | 平板摆到玩家附近的几何 |
| `app/src/test/java/com/spacetraveler/tablet/TabletShellStateTest.kt` | 路由单测, 状态机, 返回 | 平板导航状态机 |
| `app/src/test/java/com/spacetraveler/tablet/flight/ControlGeometryTest.kt` | 控件几何单测, 像素, 归一化 | 像素 → 归一化值 |
| `app/src/test/java/com/spacetraveler/universe/GalacticAimTest.kt` | 银道单测, 银心, 自检 | 银道坐标换算自检 |
| `app/src/test/java/com/spacetraveler/universe/PlanetModelTest.kt` | 反查, 退化区, 重力, 温度, 缩放 | 行星物理量的核验（退化区必须拒绝反查） |
| `app/src/test/java/com/spacetraveler/universe/PlanetOccurrenceTest.kt` | 行星数分布, 周期范围, 半径档, 边界 | 行星统计形状的区间断言 |
| `app/src/test/java/com/spacetraveler/universe/PlanetarySystemTest.kt` | 行星系单测, 同种子, 周期, 天体列表 | 行星系生成器与天体列表链路 |
| `app/src/test/java/com/spacetraveler/universe/ProceduralUniverseTest.kt` | 宇宙单测, 锚点, 确定性, 目标表 | 语义宇宙骨架 |
| `app/src/test/java/com/spacetraveler/universe/StarGlareShapeTest.kt` | 光晕单测, 曲线, 亮度, 拖尾形状 | 星点晕圈曲线与亮度映射 |
| `app/src/test/java/com/spacetraveler/universe/StellarModelTest.kt` | 定标点, 跳变, 单调, 分布占比, 截断 | 恒星质量链的定标点与分布断言 |
| `app/src/test/java/com/spacetraveler/warp/WarpTargetingTest.kt` | 捕获单测, 锥角, 兜底, 层级优先级 | 目标捕获（8° 瞄准 / 60° 兜底 / 60° 确认 / 层级） |
| `app/src/test/java/com/spacetraveler/warp/WarpTransitTest.kt` | 时间线单测, 充能, 倒计时 | 跃迁时间线 |
| `app/src/test/java/com/spacetraveler/window/demo/WallMarkerOutlineTest.kt` | 采样单测, 凸包, 覆盖率 | 整墙标点采样与轮廓 |
| `app/src/test/java/com/spacetraveler/window/editing/PortholeEditorStateTest.kt` | 编辑状态单测, 预览 | 编辑状态聚合 |
| `app/src/test/java/com/spacetraveler/window/editing/PortholeTextsTest.kt` | 文案单测, 完整性 | 中文文案完整性 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeRenderGeometryTest.kt` | 渲染契约单测, 几何, 零 sdk | 渲染层依赖的纯几何契约 |
| `app/src/test/java/com/spacetraveler/window/session/MergePlannerTest.kt` | 融合单测, 计划 | 融合规划器 |
| `app/src/test/java/com/spacetraveler/window/session/PortholeEditSessionTest.kt` | 编辑会话单测, 状态 | 编辑会话状态机 |
| `app/src/test/java/com/spacetraveler/window/activity/WindowActivityCullingTest.kt` | 活跃度单测, 最近点夹角, 全景窗夹零, 迟滞, 阈值边界, 进锥立刻, 0.4 秒才出, 睡醒不带旧状态, 换参数清历史 | 窗活跃度判档：正前/侧/后、大窗覆盖视野夹到 0°、69° 边界与 3° 迟滞；A/B 边界按 `GazeConeMembership`（进锥立刻、出锥 0.4 s、睡醒不带旧状态、换半角清历史） |
| `app/src/test/java/com/spacetraveler/window/shape/FrameBandTest.kt` | 边框带单测, 三角化 | 边框带与三角化 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionRobustnessTest.kt` | 并集稳健性, 退化, 近相切 | 拖动时近相切构型的回归 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTangencyTest.kt` | 并集相切, 稳健性 | 近似相切构型的回归 |
| `app/src/test/java/com/spacetraveler/window/shape/PolygonUnionTest.kt` | 并集单测, 外轮廓 | 并集与外轮廓 |
| `app/src/test/java/com/spacetraveler/window/shape/PortholeSolidTest.kt` | 实体窗框单测, 厚度 | 实体窗框几何 |
| `app/src/test/java/com/spacetraveler/window/shape/Shape2DTest.kt` | 图元单测, 正多边形, 椭圆, 凸包 | 三类图元的几何 |
| `app/src/main/java/com/spacetraveler/tablet/PanelDrag.kt` | 拖拽 · 手势 · 滑动手感 · touchSlop · 触屏 · 面板 | 面板内**自己实现的拖拽手势**：绕开平台 64px 的 `touchSlop`，用 4px 阈值与绝对坐标。 |
| `app/src/test/java/com/spacetraveler/flight/AccelerationModelTest.kt` | 斜坡 · 精度 · ULP · 浮点 · 重标定 · 减速 · flight | 锁定加速度斜坡的数值精度：超大速度下步长会不会被浮点吞掉、到位是否精确、减速是否用满行程。 |
| `app/src/test/java/com/spacetraveler/navigation/FlightTelemetryTest.kt` | 负读数, 倒退负号, 合速度, HUD 读数 | 驾驶 HUD 读数的符号与文本单测 |
| `app/src/test/java/com/spacetraveler/flight/FlightQuatSlerpTest.kt` | 姿态插值, 最短弧, 自动对准, 四元数, 进度截断 | 对准跃迁目标用的四元数插值（最短弧 / 单位化 / 进度截断） |
| `app/src/main/java/com/spacetraveler/universe/SkyLayerDrawStyle.kt` | 混合方式, 绘制顺序, 不透明队列, 加法层, 深度写入, 实体, alpha over, 半透明 | 每个星空图层用哪种混合 / 是否写深度（可被单测断言）；天体是实体所以用 alpha over，星点是光所以用加法 |
| `app/src/main/java/com/spacetraveler/universe/SkyLayerRadii.kt` | 球半径, 星点层, 晕圈, 深空层, 共面闪烁 | 各星空图层的球半径比例（星点必须在背景球之内） |
| `app/src/test/java/com/spacetraveler/universe/SkyLayerDrawStyleTest.kt` | 绘制策略回归, 背景不透明, 加法层, 整层消失 | 星空绘制策略的回归锁（星星消失的成因之一） |
| `app/src/test/java/com/spacetraveler/universe/SkyLayerVisibilityTest.kt` | 星点可见性回归, 球半径, 星等阈值, 全天覆盖 | 星点层看得见的前置条件（成因之二：几何半径） |
| `app/src/main/java/com/spacetraveler/universe/BodyImpostorMesh.kt` | 天体网格, 公告板, 四边形, 顶点色, 一次 draw call, 光晕倍数, 包围盒 | 把天体列表建成一个 mesh 的四边形（四边形放大到视半径的 2.6 倍，圆面只占中间） |
| `app/src/main/java/com/spacetraveler/universe/SkyBody.kt` | 天体, 半角, 顶点色, 天体类型, 中心天体, 天球方向 | 窗外几何天体的纯数据（方向 + 半角 + 颜色 + 类型）；`isSystemCenter` 是"能不能走真球与逼近"的唯一判据 |
| `app/src/main/java/com/spacetraveler/universe/SystemSkyLayout.kt` | 角距, 方位角, 半角下限, 排布, 显示约定, 观测距离 | 把行星系摊成窗外的天体列表（角位置是显示约定，不是轨道相位） |
| `app/src/test/java/com/spacetraveler/universe/SystemSkyLayoutTest.kt` | 天体层回归, 主星居中, 角距在窗内, 半角下限, 可复算 | 天体层的回归锁（主星居中 / 角距不出窗 / 角半径不小于下限） |
| `app/src/main/java/com/spacetraveler/universe/GalacticSkyLayout.kt` | 团核心, 成员星系, 核球, 成员恒星系, 旋涡与椭圆, 到站画面 | 把**星系 / 星系团**摊成窗外的天体列表（核心 + 成员，角位置是显示约定） |
| `app/src/main/java/com/spacetraveler/universe/SkySpherical.kt` | 切平面基, 偏角, 方位角, 等距分布, 极点退化 | 天球排布的球面小工具（两级布局共用的切基 / 偏角 / 方位 / 等分） |
| `app/src/test/java/com/spacetraveler/universe/GalacticSkyLayoutTest.kt` | 天体层回归, 核心居中, 角距区间, 成员数, 可复算 | 星系 / 星系团天体层的回归锁（核心居中 / 成员不出窗 / 可复算） |
| `app/src/main/java/com/spacetraveler/flight/ArrivalRecord.kt` | 抵达记录, 停靠姿态, 速度归零, 船头余弦, 帧末误读, 空中退出, 清天体层 | 退出跃迁的两条记录：抵达（目标 + 到站那一刻的停靠姿态）与空中退出（没到目标、停在虚空）；两者对窗外的作用相反。 |
| `app/src/main/java/com/spacetraveler/navigation/LocationChain.kt` | 所在层级, 四级链条, 占位符, 恒星名, 缺级显示 | 驾驶台顶部"我在哪"的四级链条（星系团 / 星系 / 行星系 / 星体，缺级写 `-`） |
| `app/src/test/java/com/spacetraveler/navigation/LocationChainTest.kt` | 链条回归, 缺级占位, 恒星命名, 深空全缺 | 四级链条的四种形态回归（齐全 / 缺一级 / 缺两级 / 全缺） |
| `app/src/main/java/com/spacetraveler/universe/SystemBodyTargets.kt` | 星体目标, 恒星方向, 行星轨道, AU 折算, 与渲染同源, 轨道弧目标, 方位角同源 | 把一个行星系摊成可锁定的恒星 / 行星目标（方向与天空渲染同源，锁上就是对准看到的点），并给出导航层要画的轨道弧目标 |
| `app/src/main/java/com/spacetraveler/warp/SystemBodyTargeting.kt` | 星体锁定, 8度视锥, 不回落宽锥, 转开即解锁 | 系统内星体的锁定：只认 8° 视锥、不回落宽锥（船头转开就能改锁上一级结构） |
| `app/src/test/java/com/spacetraveler/flight/FlightSessionBodyLockTest.kt` | 分层锁定回归, 升档释放, 到站换表, 星体优先 | "锁定目标按速度层级分类"的回归锁（低两档锁星体 / 跃迁档只能锁结构） |
| `app/src/test/java/com/spacetraveler/universe/SystemBodyTargetsTest.kt` | 恒星占位, 行星角距, 轨道半径, AU 转光年 | 星体目标构造的回归锁（恒星居中 / 行星方向 / 轨道半径换算） |
| `app/src/main/java/com/spacetraveler/universe/SystemCenter.kt` | 中心天体类型, 中子星, 黑洞, 光度, 质量光度, 吸积盘, 确定性抽样 | 行星系**中心天体**的类型与物理量（恒星 / 中子星 / 黑洞共用一套半径、温度、光度模型）。 |
| `app/src/main/java/com/spacetraveler/warp/WarpLanding.kt` | 落点解算, 边缘交汇, 外圈成员, 航向夹角, 掠入距离, 引力海绵, 虚空退出, 层级截断 | 退出跃迁的两条路：**抵达**取路径与结构边缘交汇处的行星系（中心天体旁 `0.05–0.3 AU`）；**半路退出**只算虚空层级。 |
| `app/src/test/java/com/spacetraveler/universe/SystemCenterTest.kt` | 中心天体回归, 黑洞视界, 中子星半径, 光度单调, 同种子同结果 | 中心天体类型与物理量的回归锁（视界远小于落点距 / 光度随质量单调 / 可复算）。 |
| `app/src/test/java/com/spacetraveler/warp/WarpLandingTest.kt` | 落点回归, 必在边缘, 必贴天体, 航向敏感, 空中退出, 层级截断 | 落点解算的回归锁（抵达落在边缘圈 / 半路退出不落点 / 层级按档位截断 / 换航向换落点）。 |
| `app/src/main/java/com/spacetraveler/universe/BodyImpostorTexture.kt` | 天体圆面, 临边昏暗, 外发光, 光晕倍数, 贴图缓存, 实体圆面, 覆盖度, alpha 通道, 抗锯齿, 超采样, 锯齿 | 天体（恒星 / 行星）的**圆面 + 发光**贴图；不能复用星点晕圈那张点状 PSF 贴图，否则到站后只看得见一个亮点。**加法圆面**把亮度写 RGB、alpha 恒 1；**实体圆面**把覆盖度写 alpha（256²、4×4 超采样、过渡带以物理半径为中心），配 alpha over 才不会半透明或切方块 |
| `app/src/test/java/com/spacetraveler/universe/BodyImpostorShapeTest.kt` | 圆面亮度, 光晕衰减, 单调不增, 四边形倍数, 视半径 | 锁住"天体圆面必须占满物理半径"（贴图退化成点状光斑时先失败） |
| `app/src/test/java/com/spacetraveler/universe/CatalogDecodeTest.kt` | 星表解码, 手写字节, 哨兵值, 形态码, 面亮度, 红移, 魔数 | 星表二进制格式（`STC2` / `DSC3`）的字节级解码回归锁（错位不会崩，只会解出假值） |
| `app/src/test/java/com/spacetraveler/surface/BodyScaleTest.kt` | 尺度回归, 张角, 地平距, 球面下垂, 半径档表, 反算高度 | 真实尺度几何事实锁：地球 5 m 看 7.98 km、20 km 处下垂 31 m、四档半径地平距 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceBandSelectorTest.kt` | 分带回归, 回滞, 抖动, 落地高度, 大跳, 边界归属 | 分带与回滞的行为锁（进入/退出不对称、抖动不换带、一次大跳按阈值逐带判定） |
| `app/src/test/java/com/spacetraveler/surface/LandingVisualProfileTest.kt` | 云顶语义, 位移开关, 参考壳, 最低带, 分派 | 降落视觉档的半径 / 云顶 / 位移行为锁 |
| `app/src/test/java/com/spacetraveler/surface/GazeConeLodTest.kt` | 锥判定, 回滞, 最短停留, 退化向量, 重置 | 注视锥判定与成员资格状态机的行为锁 |
| `app/src/test/java/com/spacetraveler/surface/GazeConeFrameTest.kt` | 锥轴坐标系, 窗法线, 逐窗判定, 船头跨系 | 注视锥锥轴的坐标系回归锁（窗法线随转向变化、船头当轴把偏航角放大一倍） |
| `app/src/test/java/com/spacetraveler/surface/SphereProxyBandShellTest.kt` | 条带壳, 纬度镜像, 极区赤道, 单位球, 光照 | 气巨 T1 条带代理的几何与顶点色回归锁 |
| `app/src/main/java/com/spacetraveler/math/DoubleVec3.kt` | 双精度, 单位向量, 正交系, 米, 坐标系, 判零, 地球半径 ulp | 三维向量（纯 Kotlin 双精度）：地表量级下唯一不会在 1 m 处跳台阶的向量类型 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SphereProxyAdapter.kt` | SDK 适配, MeshModel, MeshResource, UnlitMaterial, 单位球包围盒, 基色白, 领域层隔离 | `surface` 域唯一碰 SDK 的地方：把纯数据网格交给平台、建材质与包围盒 |
| `app/src/main/java/com/spacetraveler/surface/SeededNoise.kt` | 值噪声, fBm, ridged, splitmix64, 种子复现, 格点插值, smoothstep | 确定性哈希与三维噪声基元：同种子同宇宙，供高度场与着色采样 |
| `app/src/main/java/com/spacetraveler/surface/SphereProxy.kt` | 球面代理, icosphere, 细分级别, 相位基, 角径, sin, 大陆层采样, 换带, 条带壳 | T1 球面代理：单位球几何、相位基、`sin(θ)×距离` 角径换算与带限顶点色（岩质位移 / 气巨条带） |
| `app/src/main/java/com/spacetraveler/surface/GazeConeLod.kt` | 注视锥, 半角, 回滞, 最短停留, 逐窗, 窗法线, 安全降级 | 注视锥的纯判定与成员资格状态机（角度、进入/退出回滞、最短停留） |
| `app/src/main/java/com/spacetraveler/surface/LandingVisualProfile.kt` | 降落视觉档, 云顶, 光球, 吸积盘, 位移开关, 最低带半径 | 按天体几何形态给出「停在哪个半径 / 有没有位移 / 用哪套画法」的降落视觉档 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceColorizer.kt` | 生物群系, 顶点色, Lambert, 环境光, 距离雾, 天空色, 海陆, 雪线 | 把光照与大气烘成顶点色：无雾无着色器的平台下唯一的明暗与收边手段 |
| `app/src/main/java/com/spacetraveler/surface/TerrainChunkKey.kt` | 立方球, 六面, 四叉树, 块地址, 块边长, 子块, 面接缝, 稳定键 | 地形块的稳定地址与立方球方向映射：卸载重载得到同一块 |
| `app/src/main/java/com/spacetraveler/surface/TerrainChunkMesh.kt` | 625 顶点, 1152 三角形, 网格数据, 裙边, 绕向校正, 块内相对坐标, 接缝 | 一组地形块的顶点 / 法线 / 顶点色 / 裙边生成（不碰 SDK） |
| `app/src/main/java/com/spacetraveler/surface/TerrainHeightField.kt` | 高度函数, 三层频率, 大陆, 山脊, 带限, 解析法线, 振幅上界, 纯函数 | 地表高度与法线的唯一来源：同方向同高度、与 LOD 和缓存无关 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceContact.kt` | 触地, 悬停, 离地, 位移扫掠, 穿山, 双精度, 落地可达, 5 米 | 解析高度场的接触判定：沿本帧位移扫掠取最小离地、刷到 5 m 悬停距离（纯函数） |
| `app/src/test/java/com/spacetraveler/surface/SphereProxyTest.kt` | 球面回归, 单位球, 顶点数, 绕向朝外, 相位正交, 角径 tan, 带限配色, 弓高 | 球面代理的视觉事实锁：形状是球、朝外可见、角径不缩水、配色不成花斑 |
| `app/src/test/java/com/spacetraveler/surface/TerrainChunkKeyTest.kt` | 地址回归, 面接缝, 级别表, 块边长, 子块覆盖, 派生种子, 越界拒绝 | 块地址事实锁：跨面接缝方向一致、级别表数值、父子块互逆 |
| `app/src/test/java/com/spacetraveler/surface/TerrainChunkMeshTest.kt` | 网格回归, 顶点数, 裙边计数, 共享边重合, 曲率 sag, 绕向, 雾化, 间距 | 地形网格几何事实锁：规模、接缝逐位重合、按真球面下垂 |
| `app/src/test/java/com/spacetraveler/surface/TerrainHeightFieldTest.kt` | 高度回归, 可复现, 振幅上界, 不同种子, 法线单位, 极点, 频率恒定 | 高度场纯函数性质锁：同向同高、有界、法线处处有限、与半径无关 |
| `app/src/main/java/com/spacetraveler/math/Icosphere.kt` | icosphere, 二十面体细分, 顶点数, 边长弧度, 边中点复用, 裂缝, 共用球 | 均匀细分球的几何与统计：地形球面代理与星体光球共用一份，顶点数可核预算 |
| `app/src/main/java/com/spacetraveler/math/LinearRgb.kt` | 线性RGB, 颜色, 数乘, 插值, 保持色相, 亮度归一, 雾 | 线性空间颜色类型：乘法调光、插值、按亮度缩放且不偏色，领域层不碰 SDK 颜色 |
| `app/src/main/java/com/spacetraveler/math/SeededNoise.kt` | 值噪声, fBm, ridged, splitmix64, 种子复现, 格点插值, smoothstep | 确定性哈希与三维噪声基元：同种子同宇宙，供高度场、岩层与星面米粒采样 |
| `app/src/main/java/com/spacetraveler/star/adapter/StarAdapter.kt` | 星体适配, MeshModel, 光球不透明, 写深度, 加法发光, 日冕贴图, 日珥贴图, 吸积盘贴图, 1024 | 星域唯一碰 SDK 的地方：建三层网格与材质，程序化生成日冕 / 日珥 / 吸积盘贴图 |
| `app/src/main/java/com/spacetraveler/star/adapter/StarLayer.kt` | 三层装配, 光球球, 日冕板, 日珥弧, 日珥开关, 光晕基色, 正对摄像机, 每帧重摆, 自转, 脉动, 逼近进度, 定位眼, 冻结视差 | 把光球 + 光晕 + 日珥装成实体树：每帧按天球方向重摆位置、把光晕板法线转向眼睛，并按秒推进自转、脉动与抵达逼近（只改距离，不重建网格） |
| `app/src/main/java/com/spacetraveler/star/StarAppearance.kt` | 外观输入, 基色, 种子, 米粒幅度, 黑子覆盖, 0.35 | 一颗恒星“长什么样”的四个输入：色调、表面种子、米粒幅度、黑子覆盖率 |
| `app/src/main/java/com/spacetraveler/star/StarAnimationCadence.kt` | 节流, 12hz, 写频, binder, 自转跳步, 边界容差 | 星体自转与脉动写 ECS 的频率判定（12 Hz；只降写频，不改动画速度） |
| `app/src/main/java/com/spacetraveler/star/StarCorona.kt` | 日冕, 冕流, 谐波, 极坐标贴图, 贴边亮环, 日珥弧, 抛物线, 两端淡出, 0.45 | 日冕与日珥的程序化强度函数：角向谐波条纹、贴边亮环、拱形耀斑弧 |
| `app/src/main/java/com/spacetraveler/star/StarLayerLayout.kt` | 层布局, 天球方向, 放置, 贴在天空上, 视线法线, tan角径, 恒定半径, 定位眼, 日冕板边长, 前移偏移, 日珥板块, 单位圆 | 星体各层的几何换算**与放置**：天球方向经船姿态旋转后定位置、光晕板法线对准摄像机、按眼睛距离算半径（抵达时半径恒定、只有距离变） |
| `app/src/main/java/com/spacetraveler/star/StarPhotosphere.kt` | 光球着色, 临边昏暗, 二次律, 米粒组织, 带限fBm, 黑子, 阈值化, 频率4 | 光球顶点色：临边昏暗 + 带限米粒 + 黑子压暗，全部烘进顶点不逐帧重算 |
| `app/src/main/java/com/spacetraveler/star/StarApproach.kt` | 逼近时间线, 半径恒定, 距离插值, 三次缓出, 起点距离, 远平面封顶, 到站角径 | 抵达逼近的**时间线**：光球半径恒定，只有"眼睛到天体中心的距离"从起点单调收到到站，角径由 `atan(R/d)` 派生 |
| `app/src/main/java/com/spacetraveler/star/StarSphereMesh.kt` | 光球网格, 顶点色烘焙, 公告板, 合并板, UV矩形, 单精度, 单位球 | 星体纯网格数据：L5 光球与公告板批次（含逐板 UV、旋转与镜像） |
| `app/src/test/java/com/spacetraveler/star/StarCoronaTest.kt` | 日冕回归, 圆面内为零, 边界归零, 角向条纹, 同种子, 日珥淡出 | 日冕 / 日珥强度函数的回归锁：只卡形状与边界，不卡具体纹素 |
| `app/src/test/java/com/spacetraveler/star/StarAnimationCadenceTest.kt` | 节流回归, 写频, 90帧, 时间倒退, 浮点边界, 性能契约 | 星体动画写频不会被改回逐帧的回归锁（视觉上看不出来的退化只能用单测钉住） |
| `app/src/test/java/com/spacetraveler/star/StarLayerLayoutTest.kt` | 布局回归, 角径, tan, 日冕对齐, 日珥落点, 单位圆, 同种子 | 星体层几何的回归锁：角径按 tan 算、日冕板与圆面对齐、日珥布局可复现 |
| `app/src/test/java/com/spacetraveler/star/StarApproachTest.kt` | 逼近回归, 逐帧角径一致, 单调下降, 封顶分支, 参数拒绝 | 抵达逼近时间线的回归锁：角径与旧三次缓出逐帧一致（<1e-9）、距离单调、越界夹取不产生 NaN |
| `app/src/test/java/com/spacetraveler/star/StarPhotosphereTest.kt` | 光球回归, 临边三成, 单调, 带限跳变, 混叠对照, 黑子只压暗 | 光球着色的回归锁：临边曲线、米粒带宽不超顶点间距、黑子只压暗 |
| `app/src/test/java/com/spacetraveler/star/StarVisualPreviewTest.kt` | 离线预览, CPU光栅化, PNG, 顶点色插值, 舷窗视角, 变体A/B, 临时工具 | 无头显时的观感判据：用同一批纯函数在 JVM 上画出舷窗里的恒星并存成 PNG |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyAppearance.kt` | 形态, 表面亮度, 图集格, de Vaucouleurs, 旋臂, 星团颗粒 | 深空天体的**外观规则**：用星表里的形态 / 表面亮度决定"它画成什么样"。 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyAtlas.kt` | 图集, 单行32格, 烘图, 椭圆, 棒旋, 行星状星云 | 把 [deepSkyTileIntensity] 定义的 32 种形态烘成**一张单行图集**。 |
| `app/src/main/java/com/spacetraveler/universe/SkyBackdropCover.kt` | 闪光壳, 加法球壳, 盖满窗面, 不透明度, 0.92R | 背景切换用的**闪光壳**：一层盖满整个窗外视野的加法球壳。 |
| `app/src/main/java/com/spacetraveler/universe/SkyBackdropTransition.kt` | 五态, 抬盖, 揭盖, 等资产, 超时放弃, 换剖面 | 天空背景「换剖面」的**五态切换机**（纯逻辑，无 SDK 依赖，可单测）。 |
| `app/src/main/java/com/spacetraveler/universe/SkyEyeAnchor.kt` | 球心, 跟眼, 量化, 1cm, 包住判据, 翻转 | 天球「跟眼」策略：把窗外那颗天球的**球心**钉在玩家眼睛上，并且控制写入频率。 |
| `app/src/main/java/com/spacetraveler/universe/StarColor.kt` | 普朗克, CIE1931, 黑体, 色温, 星色 | 恒星颜色的**物理链路**：普朗克黑体谱 × CIE 1931 配色函数 → sRGB。 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAppearanceTest.kt` | 形态格, 表面亮度修正, 单测 | 深空天体外观规则的单元测试。 |
| `app/src/test/java/com/spacetraveler/universe/VoidGalaxyMeshTest.kt` | 顶点数, 朝球心, 图集格, 包围盒原点, 回归锁 | 虚空星系四边形建得对不对的回归锁 |
| `app/src/test/java/com/spacetraveler/universe/VoidSkyLayoutTest.kt` | 角距区间, 半角下限, 确定性, 两两不重叠, 回归锁 | 虚空档天图摊得对不对的回归锁 |
| `app/src/test/java/com/spacetraveler/universe/SkyBackdropTransitionTest.kt` | 盖满才换, 只换一次, 超时放弃, 时长, 回归锁 | 「换天空背景」五态切换机的回归锁（Stage B）。 |
| `app/src/test/java/com/spacetraveler/universe/SkyEyeAnchorTest.kt` | 量化, 1cm, 包住判据, 翻转, 回归锁 | 「天球跟着眼睛走」的数值回归锁（Stage A）。 |
| `app/src/test/java/com/spacetraveler/universe/StarColorTest.kt` | 黑体, CIE, 色温单调, 单测 | 恒星颜色（普朗克 × CIE 1931）的单元测试。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyModel.kt` | 视线积分, 密度场, 消光, 红化, 星等, 亮度锚点, Leinert, 显示伽马, 星族颜色, 核球 | 程序化天空的物理内核：恒星密度 + 尘埃沿视线积分，给出面亮度、颜色与 A_V。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyParameters.kt` | 种子派生, 形态, 螺距角, 标长, 标高, 观察点, 旋臂振幅, 尘埃洞 | 程序化天空的输入参数：星系形态 + 观察者在盘内的位置，全部由 `galaxyId` 派生。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyTexture.kt` | 等距柱面, 包络, 双线性, 分形噪声, 贴图, 两级分辨率, 天图 | 把视线积分烘成赤道等距柱面贴图：低分辨率包络放大 + 4 阶球面值噪声。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySkyTextureCache.kt` | 后台烘焙, 缓存, 单线程, 预烘, 淘汰, 失败不重试, galaxyId | 程序化天图的后台生成与按星系缓存，供组合根每帧轮询。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxySkyModelTest.kt` | 锚点, 银心, 银极, 容差, 消光, 颜色范围, NaN, 显示亮度, 单测 | 程序化天空物理内核的回归锁：Leinert 锚点、消光关系、有限性与显示映射。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxySkyParametersTest.kt` | 确定性, 种子, 观察点, 椭圆无旋臂, 螺距角区间, 尺度为正, 单测 | 程序化天空参数派生的回归锁：同种子可复算、形态自洽、观察点落在薄盘内。 |
| `app/src/main/java/com/spacetraveler/universe/NebulaSpectrum.kt` | 发射线, Hα, O III, S II, 高斯展宽, 连续谱, CIE 色度, 星云配色 | 星云的**显示色**：按发射线的波长与相对强度积分出 CIE 色度，而不是按类型手挑一个 tint。 |
| `app/src/test/java/com/spacetraveler/universe/NebulaSpectrumTest.kt` | 粉紫, 青绿, 血红, 蓝白, 色距, 归一化, 缓存, 顶点色, 回归锁 | 星云颜色（发射线谱 → CIE 色度）的回归锁。 |
| `app/src/main/java/com/spacetraveler/universe/DeepSkyTileColor.kt` | 烘色, 逐像素色度, 顶点色只给亮度, 共用格不烘色, 星团格, 星系格 | 图集里每一格**该是什么颜色**：把"形状"与"配色"接到同一份规则上。 |
| `app/src/main/java/com/spacetraveler/universe/GalaxySpectrum.kt` | 恒星族, 核球偏红, 旋臂偏蓝, HII 结, 4800K, 12000K, 老星, 年轻星, 单位亮度归一化 | 星系的**恒星族配色**：核球偏红、旋臂偏蓝、HII 结偏粉。 |
| `app/src/test/java/com/spacetraveler/testing/PngWriter.kt` | png 导出, 无 awt, 预览图, 共享测试设施, 单测写文件 | 单测共用：写 8 位 RGB PNG（不依赖 AWT），供预览测试导出图片 |
| `app/src/test/java/com/spacetraveler/universe/DeepSkyAtlasPreviewTest.kt` | 图集预览, 导出 png, 32 格, 环境变量开关, 人眼判据 | 把深空形态图集**用产品同一批纯函数**重演成一张 PNG，供人眼判断配色。 |
| `app/src/test/java/com/spacetraveler/universe/GalaxySpectrumTest.kt` | 核球比旋臂红, 团块稀疏, 分项之和, 烘色判定, 椭圆整格同色, 回归锁 | 星系颜色（恒星族 → CIE 色度）的回归锁。 |
| `app/src/main/java/com/spacetraveler/star/AccretionRing.kt` | 吸积盘, 光子环, 阴影内部为零, 多普勒不对称, 板归一化半径, 盘面衰减 | 黑洞的**吸积盘亮环**强度函数：阴影内为 0、光子环压在光球轮廓（0.45）、环外盘面衰减 + 一侧更亮。 |
| `app/src/main/java/com/spacetraveler/universe/CenterBodySurface.kt` | 中心天体表面, 平滑高温面, 近黑阴影, 日珥开关, 光晕基色, 类型到表面 | 中心天体（恒星 / 中子星 / 黑洞）该画什么表面：光球 / 平滑高温面 / 吸积盘阴影，以及日珥与光晕色。 |
| `app/src/test/java/com/spacetraveler/star/AccretionRingTest.kt` | 阴影无亮, 环压轮廓, 边界归零, 内亮外暗, 多普勒, 种子可复算, 回归锁 | 吸积盘形状的回归锁：黑洞不能变成"套了呼拉圈的灰盘"。 |
| `app/src/test/java/com/spacetraveler/universe/CenterBodySurfaceTest.kt` | 三类中心天体, 阴影中性, 阴影与盘温无关, 日珥关闭, 行星不走真球, 回归锁 | 中心天体表面参数的回归锁：不能画出"长着米粒的黑洞"或"会喷火的中子星"。 |
| `app/src/main/java/com/spacetraveler/navigation/SystemCruiseState.kt` | 超巡, 船位, AU, 积分, 主星 | 行星系内超巡语义船位（相对主星，AU） |
| `app/src/main/java/com/spacetraveler/navigation/SystemSkyFromCruise.kt` | 船位, 半角, 方向, 黄道, 重算, 双精度球心 | 由船位把行星系摊成窗外 SkyBody；另给双精度球心（1 AU 处 Float 会抖 9 km） |
| `app/src/main/java/com/spacetraveler/universe/ArrivalBodyPreload.kt` | 预加载, 后台, 落点, 门控, Ready | 跃迁抵达前落点天体后台预加载 |
| `app/src/main/java/com/spacetraveler/warp/WarpExitBeacon.kt` | 信标, 光斑, 像素, 退出窗口 | 跃迁 10 秒窗口期目标信标时间线 |
| `app/src/test/java/com/spacetraveler/navigation/SystemCruiseStateTest.kt` | 超巡, 船位, 积分, 单测 | 系内超巡船位积分回归 |
| `app/src/test/java/com/spacetraveler/navigation/SystemSkyFromCruiseTest.kt` | 半角, 靠近, 单调, 单测 | 朝主星飞时半角增大 |
| `app/src/test/java/com/spacetraveler/universe/ArrivalBodyPreloadTest.kt` | 预加载, 门控, Idle, 单测 | 后台预加载门控语义 |
| `app/src/test/java/com/spacetraveler/warp/WarpExitBeaconTest.kt` | 信标, 半角, 亮度, 单测 | 退出信标进度→半角/亮度 |
| `app/src/main/java/com/spacetraveler/warp/WarpSkyHandoff.kt` | 换天, 窗口, impostor, 预烘, 提交 | 跃迁途中天空交接决策（纯数据） |
| `app/src/test/java/com/spacetraveler/warp/WarpSkyHandoffTest.kt` | 换天, 窗口, impostor, 单测 | 天空交接：窗口提交与途中 impostor |
| `app/src/main/java/com/spacetraveler/universe/CelestialDepthCompression.kt` | 径向压缩, 角径保真, 超巡, 对数壳, nearLimit, 语义AU, 眼外钳制, 穿模, 保真上限, 接管阈值 | AU 语义距 → 舷窗渲染距+半径；大半角时钳制半径禁止眼进球内；给出球面代理的保角径上限（T2 接管点） |
| `app/src/test/java/com/spacetraveler/universe/CelestialDepthCompressionTest.kt` | 径向压缩, 角径, C1, 单调, 眼外钳制, 保真上限, 27.7 度, 角径回收, 单测 | 锁定压缩角径保真、近限导数连续与眼外钳制；保角径上限与超限后的角径回收 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceProximity.kt` | 逼停, 刷回, 强制退超巡, 亚光速, 表面间隙, 近域, 全体可降落, 干扰范围, 升档锁, 145 度, 半角, 回滞, 退出壳, 双精度刷回, 触地可达, 跃迁档也退, JUMP_SYSTEM, 逃逸锥, 背对天体, 60 度 | 近域语义球壳：穿模刷回、天体半角 72.5° 强制压到亚光速（任何高于亚光速的档，含跃迁）、退到 60° 才解锁升档；背对天体 60° 全角内放行升档；双精度入口供 5 m 级判定使用 |
| `app/src/main/java/com/spacetraveler/surface/EscapeConeGuide.kt` | 逃逸圈, 虚线圆, 干扰范围, 导航辅助线, 天球圆, 采样 | 干扰范围逃逸圈的纯几何：以背离天体方向为轴、半角 30° 的虚线圆采样（128 段、2 开 2 空） |
| `app/src/test/java/com/spacetraveler/surface/EscapeConeGuideTest.kt` | 逃逸圈, 虚线, 角半径, 采样, 单测 | 虚线圈几何锁：所有采样落在给定角半径上、段数 64、退化轴不抛异常 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceProximityTest.kt` | 逼停, 刷回, 强制退超巡, 表面间隙, 跃迁档也退, 干扰压档, 单测 | 近域逼停 / 强制降档 / 刷回行为锁；干扰时非亚光速档必须压下来 |
| `app/src/main/java/com/spacetraveler/math/MutableLinearRgb.kt` | 可变色, 线性 rgb, 逐纹素输出, 复用容器 | 逐纹素着色循环里的可变线性 RGB 容器（避免每个像素新建对象） |
| `app/src/main/java/com/spacetraveler/math/MutableVec3.kt` | 可变向量, 三个 double, 复用载体, 避免分配 | 热循环里"函数要返回三个 double"时的复用载体（避免每次分配） |
| `app/src/main/java/com/spacetraveler/star/PhotosphereSurfacePainter.kt` | 恒星光球, t2 曲壳, 临边昏暗, 带限米粒, 不画黑子 | T2 曲壳带的恒星光球着色器：贴近恒星时窗外是一整片光球 |
| `app/src/main/java/com/spacetraveler/surface/adapter/SurfaceViewAdapter.kt` | t2 适配层, 单位四边形, 贴图上传, 换贴图先挂再关, 显存泄漏 | 把一张 `SurfaceViewImage` 变成场景里的一块四边形（单位网格 + 换贴图） |
| `app/src/main/java/com/spacetraveler/surface/GasGiantSurfacePainter.kt` | 气巨冰巨, t2 曲壳, 纬向条带, 带限涡旋 | T2 曲壳带的气巨 / 冰巨着色器：纬向条带 + 带限涡旋 |
| `app/src/main/java/com/spacetraveler/surface/PlanetSurfaceView.kt` | 表面着色器选择, 岩质, 气巨, 一颗行星 | 一颗行星在 T2 曲壳带里该用哪种表面着色器 |
| `app/src/main/java/com/spacetraveler/surface/SurfaceView.kt` | 窗面位姿, stage 坐标, 米, 中心方向, 天球帧, 天空填充, 地平线以上, 未命中即天空, cosψ, 抗锯齿, 覆盖率羽化, 可见性判据 | 一扇舷窗在 Stage 坐标里的平面位姿（米）、射线–球面求交、"未命中地面就交回着色器填天空"的契约，以及地 / 天边界的两阶段抗锯齿 |
| `app/src/main/java/com/spacetraveler/surface/TerrainSurfacePainter.kt` | 岩质冰质, t2 曲壳, 命中点着色, FastNoiseLite 近景, AtmosphericSky | T2 岩质/冰质着色：高度场 + 近景 albedo + 太阳盘/散射/云天空 |
| `app/src/main/java/com/spacetraveler/universe/SkyFrameGeometry.kt` | 天球帧换算, 唯一换算处, 天体摆位, 窗面反变换, 转向不自转 | 天球坐标 ↔ Stage 坐标的唯一换算处：天体摆位与 T2 窗面投影都走这里 |
| `app/src/test/java/com/spacetraveler/math/SeededNoiseScalarTest.kt` | 标量重载, 向量重载, 逐位相同, 事实锁 | 标量重载与向量重载必须逐位相同的事实锁 |
| `app/src/test/java/com/spacetraveler/star/PhotosphereSurfacePainterTest.kt` | 临边昏暗, 带限米粒, 边界, 事实锁 | 恒星光球着色器的临边昏暗与带限米粒事实锁 |
| `app/src/test/java/com/spacetraveler/surface/GasGiantSurfacePainterTest.kt` | 气巨条带, 带限, 不是岩质, 事实锁 | 气巨 / 冰巨着色器的带限与"不是岩质"事实锁 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceRaycastTest.kt` | 射线求交, 平均球面, 屏幕角转地表角, 事实锁 | 射线与平均球面求交、屏幕角 → 地表角换算的几何事实锁 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceContactTest.kt` | 悬停距离, 穿地, 扫掠, 双精度, 1au 抖动, 水平不误报 | 接触判定行为锁：5 m 悬停、下穿可捕获、横向不误报、1 AU 处 6 m 可分辨 |
| `app/src/test/java/com/spacetraveler/surface/TerrainSkyFillTest.kt` | 地平线以上, 天空填充, 方向性, 无大气透明, 上下半划分 | 贴地窗口地/天划分锁：上半填 AtmosphericSky、无大气透明、太阳方位更亮 |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewAllocationTest.kt` | 每帧分配, 字节上限, 光栅化, 性能契约 | T2 光栅化每帧临时分配的上限（字节） |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewPreviewTest.kt` | 离线预览, 导出 png, 真实输出, 人眼判据 | T2 窗面投影的离线预览：把光栅化的真实输出写成 PNG |
| `app/src/test/java/com/spacetraveler/surface/SurfaceViewRasterizerTest.kt` | 窗面到射线, 贴图取样, 验收事实锁 | 窗面 → 射线 → 贴图像素这条链的验收事实锁 |
| `app/src/test/java/com/spacetraveler/surface/TerrainBandLimitTest.kt` | 带限采样, 纹素高度, 细节层, 不混叠 | 高度场带限采样的契约（按纹素取高、细节层不乱叠） |
| `app/src/test/java/com/spacetraveler/surface/TerrainScalarOverloadTest.kt` | 标量重载, 向量重载, 同一个数, 事实锁 | 高度场标量重载与向量重载必须给出同一个数的事实锁 |
| `app/src/test/java/com/spacetraveler/universe/SkyFrameGeometryTest.kt` | 转向天体移位, 距离角径不变, 窗面反变换, 回归锁 | 天球坐标 ↔ Stage 坐标的行为验收（BDD 场景 + 回归锁） |
| `app/src/test/java/com/spacetraveler/surface/HorizonAntialiasTest.kt` | 抗锯齿, 台阶, 覆盖率, 部分 alpha, 天地分界, 不整体变糊, 直跳 | 抗锯齿行为锁：临边出现覆盖率 alpha、全命中窗口不被改、列内没有 0↔255 直跳 |
| `app/src/main/java/com/spacetraveler/surface/AtmosphericSky.kt` | 太阳盘, Rayleigh, Mie, 卷云, 积云, 曝光 tonemap, opengl_sky, Nishita | 贴地天空色：太阳盘 + 方向性散射 + 云层（opengl_sky MIT 移植，CPU） |
| `app/src/main/java/com/spacetraveler/surface/NearSurfaceDetail.kt` | FastNoiseLite, 域扭曲, Ridged, albedo 乘数, 带限淡出, 近景纹理 | 近景地表 albedo 调制：只改颜色不改高度（ADR-0002 开源噪声底） |
| `app/src/test/java/com/spacetraveler/surface/AtmosphericSkyTest.kt` | 太阳盘更亮, 地平线更亮, 有限非负, 方向性 | 贴地天空：对准太阳更亮、地平线亮于天顶、无 NaN |
| `app/src/test/java/com/spacetraveler/surface/NearSurfaceDetailTest.kt` | 同种子可复现, 远距淡出, 近距对比, FastNoiseLite | 近景 albedo 事实锁：可复现、远距→1、近距有对比 |
| `app/src/test/java/com/spacetraveler/hud/HudPanelSpecTest.kt` | 右前上方, 水平面方位, 正交基, 正上不出 NaN, 帧率无关阻尼 | 面板摆位与跟随阻尼锁：方位 / 距离 / 正交 / 阻尼与帧率无关 |
| `app/src/test/java/com/spacetraveler/hud/HudSnapshotTest.kt` | 恒 5 行, 缺数据破折号, 告警色, 逃逸锥两态 | 面板内容锁：行数不变、缺失写 `—`、干扰转告警色 |
| `app/src/test/java/com/spacetraveler/navigation/NavigationListTest.kt` | 行序照抄, 只按 id 判锁定, 换系统不误锁, 距离文本分档 | 导航页行数据锁：顺序 / 锁定判据 / 距离文本 |
| `app/src/test/java/com/spacetraveler/hud/HudPanelGazeTest.kt` | 射线求交, 背对不命中, 贴脸放弃, 停留 0.6s, 抓取 0.3s, 宽限 0.12s | 注视几何与两个停留状态机的单测（锁定 / 滑块抓取） |
| `app/src/test/java/com/spacetraveler/hud/HudPanelLayoutTest.kt` | 恒 5 行, 滑块带 32px, 3 行行星, 边界留白, 命中不越界 | 面板排版（基础行 / 滑块 / 行星区）与命中判定的单测 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckContentTest.kt` | 内容分配, 行上限, 可锁定行, 缺数据破折号 | 内容拆分的锁：五条读数不丢、行不超限、可锁定行带 id |
| `app/src/test/java/com/spacetraveler/hud/HudDeckInputTest.kt` | 抓球停留, 拖动幂等, 自动收起四块齐, 点击语义, 偏移进命中, 图标手柄命中, 光标角直径, 落点换回世界点, 20 例 | 抓球 / 自动收起 / 点击语义 / 图标命中 / 光标摆位 / 仰角偏移命中的状态机锁 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckSpecTest.kt` | 槽位角度, 中央净空, 贴图比例派生, 球角直径, 球跟整组, 拖动仰角上限, 折回 ±180° | 四面板几何锁：角度、净空、贴图比例派生、球尺寸与球跟整组 / 拖动摆位、角度折回 |
| `app/src/test/java/com/spacetraveler/hud/HudDeckPortalTest.kt` | 收起飞入, 伸出先亮线, 收起无光效, 左右镜像, 外缘钉门框, UV 窗口, 重复触发不重置, 反向连续, 13 例 | 传送门动画锁：阶段时间轴、裁剪几何、竖线颜色、光效只属伸出、重复触发幂等、中途反向不跳变（BUG-0028） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereMesh.kt` | 球面条带, 单位球顶点, 顶点色当亮度, 不碰材质, 索引缓冲 | 导航球的网格生成：球面条带与单位球包围盒（只产 `MeshModel`，不碰实体；标定物已改走 GLB 实体，这里不再生成） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSphereRig.kt` | 三个实体, 准星跟 Δ, 圈按 R, 加色混合, 缩放吃半径, 可见性门, 锚点 GLB 异步加载 | 导航球面 + 锚点模型的实体层（碰 SDK 的地方之一，另一个是 `ShipAnchorModel`）；准星 / 模型写 `modelAttitude`，逃逸圈写 `skyRotation`；锚点模型在 `attach` 时异步加载、`close` 时释放 |
| `app/src/main/java/com/spacetraveler/navsphere/NavAnchorPose.kt` | 飞船锚点, 标定, 6DoF 拖动, 径向距离, 最小旋转, 松手门限 | 飞船锚点（标定物）的位姿与抓握状态机（纯逻辑，可单测） |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereGeometry.kt` | 准星顶点, 虚线圆采样, 中空夹角, 船头在锥内, 三轴角度换算, NaN 兜底, 虚线占空比, 每周期开 2 空 2 | 导航球面上线条的纯几何：准星、逃逸圈（虚实节奏与天球一致）、姿态读数与对齐判定 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereSpec.kt` | 角宽不变, 单位球弦长, 半径钳位, 抓握容差, 球面字号换算, 默认 5 米, 准星 0.15 度 | 第三层虚拟数据的尺寸参数与"角径 ↔ 物理尺寸"换算 |
| `app/src/main/java/com/spacetraveler/settings/NavSphereSettings.kt` | 球半径持久化, 0.5–6 米, 步长吸附, 标定物显隐, 与平板同一条写路径, 默认值版本迁移 | 导航球面的玩家设置：球半径与标定物可见性；默认值变更靠版本键落地，旧安装的旧半径不会顶掉新默认值 |
| `app/src/test/java/com/spacetraveler/navsphere/NavAnchorPoseTest.kt` | 松手后不抓回, 指针离开才重抓, 径向距离不变, 刚体旋转, 追丢不松手, 12 例 | 抓握状态机锁：抓取判据、松手门限、拖动律与刚体性 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereGeometryTest.kt` | 四条臂, 中空夹角, 角宽守恒, 圈落点, 退化轴不 NaN, 角度互逆, 默认 5 米, 准星收细, 占空比, 14 例 | 导航球面几何锁：准星形状、角宽与半径无关、逃逸圈与姿态换算、默认半径、准星尺寸、每周期开段数（BUG-0029） |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/NavSpherePortalLayer.kt` | 窗外侧, 每扇窗一份, 球心减窗心, 共用网格材质, 窗挪就跟着挪, 可见性去重, 圈按 R | 导航球在每扇舷窗 Portal 世界里的那一份：让超出房间的球面线条透过舷窗可见，共用房间侧的网格与材质；逃逸圈同样按 `skyRotation` 摆 |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereRenderState.kt` | 一帧的态, 半径, 舱室标定, 天球旋转, 圈轴, 圈在锥内, 线条总开关, 两端同源, 两类信息两个旋转 | 一帧导航球要画成什么样（只含渲染需要的东西，不含"谁写它"）：准星用 `modelAttitude`（Δ），世界标记用 `skyRotation`（R）；房间侧与窗外侧读同一份 |
| `app/src/main/java/com/spacetraveler/universe/UniverseWorldDecorator.kt` | 舷窗世界建好就回调, 挂实体, 注销, undecorate, 不反向依赖, 后建的世界补挂 | 「宇宙世界的附加层」：每建好一个舷窗 Portal 世界就往里挂一次实体、世界被删时对称注销，让舷窗模块不认识具体功能层（BUG-0027） |
| `app/src/test/java/com/spacetraveler/window/render/PortholeFaceSideTest.kt` | 视线侧, 消抖 2 cm, 抖动序列, 边界归属, 房间侧, 背面玻璃, 5 例 | 舷窗"从哪一侧看"的判定契约（纯函数）：按法线符号分侧、窗面附近抖动不换侧、越过消抖带必须换、回程对称 |
| `app/src/test/java/com/spacetraveler/window/render/PortholeBuildQueueTest.kt` | 分帧建窗单测, 先进先出, 同 id 最新, 只留存活, 删窗不再建 | 排队语义的 5 条回归锁（BUG-0049 修法 A） |
| `app/src/test/java/com/spacetraveler/window/render/PortholeFaceMaterialKeyTest.kt` | 材质键, 缓存键, 星空键, 玻璃键, 背面, 离墙, 虚拟, 回程不恢复, 休眠键, 4 例 | 窗面材质键的映射锁（纯函数）：房间侧与背面必须算出不同键、背面与离墙共用玻璃键、离墙键与观察侧无关、休眠键等于玻璃键且不等于活跃键（BUG-0030） |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereLayerVisibilityTest.kt` | hud hide, 锚点模型, 可见性, 门控, reticle, escapeRing, 圈的四元数等于天球旋转 | 导航球三层可见性门控的锁（BUG-0025）：`hud hide` 不能藏锚点模型；圈必须按 `skyRotation` 摆（BUG-0034） |
| `app/src/test/java/com/spacetraveler/navigation/StarDustLengthTableTest.kt` | 长度档, 五档等距, 三分之一, 升档加一阶, 概率单调, 分位比例, 档内对数, 非法输入 | 星尘长度阶梯表的锁：亚光速 5 档必须 0.30 m、每升一档 +0.30 m、1 档是星点、概率随速度单调且不退化、分位抽样比例误差 <1% |
| `app/src/test/java/com/spacetraveler/navigation/StarDustDirectionSenseTest.kt` | 方向感锁, L1, L2, L3, 残转轴, 同轴同号, BUG-0039 | 复现 #3 强制锁：叉积符号 / 残转轴=`−Δω̂` / 星尘与星空同向 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustForwardVisibilityTest.kt` | 纯前进, 光条数, 裁剪球, BUG-0040 | 纯前进 ≥2 s 前窗光条不得塌缩 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRealRoomForwardVisibilityTest.kt` | 真实房间, 窗距, 走廊远端, BUG-0041, 视锥, 每条都在孔径内 | 真实房间尺度：整墙窗条数 ≥ 预算、4.58 m 外 0.5 m 舷窗拿到下限 40、每条头端都在孔径视锥内 |
| `app/src/main/java/com/spacetraveler/navigation/StarDustAperture.kt` | 孔径视锥, 立体角, 球面度, 条数预算, 密度, Van Oosterom, 眼到窗面, 矩形近似, 视锥内重生, 贴玻璃, 离眼半径上限, 深度带, 斜视放大, `depthBandM`, `maxRadiusM` | 一扇舷窗对当前眼睛张开的四棱锥：立体角解析式 → 条数预算 → 视锥判定（深度带 + 离眼半径上限）→ 视锥内均匀采样 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustApertureTest.kt` | 立体角, 解析解对表, 距离平方, 偏轴, 贴脸, 背面, 预算单调, 上下限, 视锥判据, 重生点活锁 | 孔径与预算的纯函数锁：Ω 对解析解、1/d²、偏轴衰减、预算夹紧与单调、只收穿孔射线、重生点必在自身视锥内 |
| `app/src/test/java/com/spacetraveler/navigation/StarDustObliqueApertureTest.kt` | 斜视, 贴墙, 小舷窗, 小角度, 看不到星尘, 半径上限, 包围盒越界, 绕窗移动, BUG-0042 | 斜视小舷窗的结构性回归锁：49 眼位不空、头部在孔径视锥内、离眼 ≤ 8.5 m、包围盒半跨不发散、正视风挡预算不变、远窗硬边界 |
| `app/src/main/java/com/spacetraveler/navsphere/NavTargetMarking.kt` | 目标标记, 权重, 角度项, 距离项, 对数归一, 强锁 21, 六档亮度, 并列按 id, 可见区不画箭头, 正后方指正上方, 光点距离档 | 目标标记的**纯逻辑**：天球方向 → 船体方向，角距 / 方位角，三项权重与分档，光点距离亮度档（不 import SDK，可直接单测） |
| `app/src/main/java/com/spacetraveler/navsphere/NavSphereTargetGeometry.kt` | 指向箭头三角, 球面弧长反解方位, 光圈加内盘, 顶点色当亮度, 可见范围预览圆, 单位球占位细带, 半宽除 sin 仍是度 | 目标标记的**几何**：箭头（船体坐标、环带）、光点（天球坐标、光圈 + 内盘）、可见范围预览圆（绕船头的圆），全部带顶点色 |
| `app/src/main/java/com/spacetraveler/tablet/settings/SettingSlider.kt` | 面板滑块, 连续量, 步长吸附, 按下即预览, 松手结束, 自绘轨道与把手, 绕开系统 slop | 设置页的滑条：按值域与步长吸附，`onDragStateChange` 让调用方在"按住"期间显示预览 |
| `app/src/test/java/com/spacetraveler/navsphere/NavTargetMarkingTest.kt` | 权重三项, 并列同档, 前五档凑满, 第六档 3/5, 可见半角边界, 正后方 178 度, 光点六档, 20 例 | 目标标记逻辑锁：权重公式、`1,2,2,2,3` 分档例子、可见范围判定、正后方退化、光点距离档 |
| `app/src/test/java/com/spacetraveler/navsphere/NavSphereTargetGeometryTest.kt` | 箭头在环带内, 尖端朝外, 宽窄与方位无关, 第六档缩 0.6, 光点外径贴合准星中空, 第六档无内盘, 预览圆极角等于半角, 14 例 | 目标标记几何锁：箭头落在 3.2–5.2° 环带、尺寸档位、光点外圈与内盘半径、预览圆半径等于可见半角 |
| `app/src/main/java/com/spacetraveler/navsphere/RibbonRefreshPolicy.kt` | 换页判定, 空集只隐藏, 不换网格, 方位与已烘值比, 0.75 度, 最短差值, 接缝, 光点距离档 | 球面细带网格的**换页判定**（箭头 / 光点 / 可见范围预览圆共用）：空集只 `HIDE`、方位与"已烘进网格的真实值"比、±180° 按最短差值归一（BUG-0047） |
| `app/src/test/java/com/spacetraveler/navsphere/RibbonRefreshPolicyTest.kt` | 空集零重建, 抖动不重建, 0.74 度, 接缝取最短, 距离档变化, 18 例 | 换页判定的锁（BUG-0047）：空集永不产生网格替换、0.74° 抖动不重建、接缝两侧按最短差值、光点只在距离档变时重建 |
| `app/src/main/java/com/spacetraveler/navsphere/adapter/ShipAnchorModel.kt` | 异步加载, loadSuspend, asset 协议, 等比缩放, 子树显隐, glTF 网格在子节点, 释放 destroy, 降级不抛 | 锚点模型的 **GLB 资源层**：`loadSuspend` 异步加载、缩放 / 位姿写入、整棵子树显隐、销毁释放（失败只打日志，球面照旧） |
| `app/src/main/java/com/spacetraveler/navsphere/ShipAnchorModelSpec.kt` | 长度轴 +X, 机头在哪端, 右乘 Ry90, 等比 0.095, 9.5 cm 口径, 减半即体积 1/8, 资产事实要重量 | 锚点模型（`assets/starship/shipfly.glb`）的**尺度与朝向**规格：资产 `+X` 机头 → 船体 `−Z` 的修正角、1 m → 9.5 cm 的等比缩放，纯数学不碰 SDK |
| `app/src/test/java/com/spacetraveler/navsphere/ShipAnchorModelSpecTest.kt` | 机头朝前, +Y 不变, 任意复合姿态同源, 缩放后 9.5 cm, 减半体积 1/8, 6 例 | 锚点模型朝向与尺度的锁：`Δ·Ry·(+X)` 必须等于 `Δ·(−Z)`、复合同态、缩放后全长 9.5 cm、体积按 scale³ 走 |
| `app/src/main/java/com/spacetraveler/settings/FoveationSettings.kt` | 注视分区开关, 注视区半角 5–30 度, 步长 0.5, 默认关, 先吸附再钳制, 眼动 15↔12 度, 与调试同一条写路径, 持久化 | 分级渲染的玩家设置：注视分区开关（默认关）与注视区半角 P/2；眼动可用时只把"仍是 15° 默认值"的降到 12° |
| `app/src/main/java/com/spacetraveler/window/activity/GazeDirectionSmoother.kt` | 注视方向, 一阶低通, 200 毫秒, 按角度插值, 角速度均匀, 帧卡顿吸附, 坏输入不污染历史 | 注视方向平滑器（纯逻辑）：`α = 1 − e^(−dt/τ)`，按 slerp 转 `α × 夹角`，`α ≥ 0.99` 直接吸附 |
| `app/src/test/java/com/spacetraveler/settings/FoveationSettingsTest.kt` | 半角吸附, 0.5 度网格, 5–30 钳制, 非有限值兜底, 纯函数 | 注视区半角吸附与钳制的锁（`FoveationSettings` 里唯一能脱离 Android 测的部分） |
| `app/src/test/java/com/spacetraveler/window/activity/GazeDirectionSmootherTest.kt` | 200 毫秒走完 63, 按角度均匀, 帧卡顿吸附, 首帧吸附, 抖动抑制, 退化向量 | 注视方向平滑器的锁：阶跃响应与 `1−e^(−t/τ)` 一致、nlerp 那版走不到 63% 的回归、退化输入不被放大 |
| `app/src/test/java/com/spacetraveler/window/activity/WorldContentTierGateTest.kt` | 停留 1 秒才降, A 档当帧回 FULL, 重新数停留, 时钟回拨, 全休眠不降, 无外周不降, 无 A 无 B 也不降 | 世界内容档的门控锁：降档要连续 1.0 s、恢复是当帧、停留计时被打断要重数、坏时钟不降档 |
| `app/src/test/java/com/spacetraveler/universe/StarPointMagnitudeLimitTest.kt` | 星等限额 4.0, 顶点数更少, 全量与轻量不相等, 亮度不丢 | 星点限额的锁：限额 4.0 的顶点数必须严格少于 5.0（降档真的少画了东西，不是换了个空网格） |
| `app/src/test/java/com/spacetraveler/navigation/StarDustRigWindowIdentityTest.kt` | 逐窗状态按 id 对齐, 删窗后计数串窗, 同下标换窗, 新窗立刻标脏, 顺序不变不重置 | 星尘逐窗状态的归属锁：删掉中间那扇窗 / 同下标换窗 / 列表顺序不变三种情况下，时钟、脏标记与烘焙计数必须跟着 `windowId` 走 |
| `app/src/test/java/com/spacetraveler/universe/SurfaceRasterThrottleTest.kt` | 曲壳带抽帧判据, 休眠整扇跳过, 首帧必画, 外周双判据, 注视 200 毫秒 | 曲壳带窗面逐窗判据的锁：C 档整扇不画、没贴图必画、外周时间与隔帧并联、注视档按最小间隔 |
| `app/src/test/java/com/spacetraveler/window/activity/WorldContentTierVisibilityTest.kt` | 星点可见性判定, 两套星点不同时可见, 限额层未就绪, 虚空档三层全关, 幂等收敛 | 世界内容档的可见性锁：四档组合（FULL / LIGHT 就绪 / LIGHT 未就绪 / 虚空）＋「两套星点永远不同时可见」的全组合断言 |
| `app/src/test/java/com/spacetraveler/window/activity/WindowActivityEyeTrustTest.kt` | 眼位不可信, 兜底眼位, 零值占位, 不判档, 全 A 档, 默认可信, gazeCount 等于窗数 | 眼位可信闸门的锁：不可信时必须整条停用判档（宁可全 A 档也不关 Portal）；`WindowActivitySummary` 不传该字段时仍视为可信；不可信时 `gazeCount` = 窗数（世界内容档当帧回 FULL） |
| `app/src/main/java/com/spacetraveler/window/activity/EyeTrustGate.kt` | 恢复防抖 0.4 秒, 下降沿立即, 三态, 单帧毛刺, 时钟回拨重数, 零分配纯逻辑 | 判档前的眼位可信闸门：不可信立即停判，恢复判档要连续可信满 0.4 s（中途一帧不可信就重新数满）；初值保守，首次可信也要数满 |
| `app/src/test/java/com/spacetraveler/window/activity/EyeTrustGateTest.kt` | 首帧可信也数满, 下降沿不等, 毛刺重数, 稳态不掉档, 时钟回拨, NaN 时钟, 复位, 时长可注入 | 眼位闸门不对称防抖的锁：两个方向的延迟必须相反（下降沿 0 延迟、上升沿数满），写反了不会崩只会偶发闪一下，所以两个方向都单独钉住 |
| `app/src/main/java/com/spacetraveler/navigation/OrbitRingRefresh.kt` | 轨道线重建, 相对位移千分之零点五, 锁定行星变化, 绝对阈值不成立, 逐条账本, 每帧八条太贵 | 轨道线**要不要重建**的唯一判据：船位相对位移超过一个像素对应的比例、或锁定行星换了，才重建；判定与记账在同一方法里，调用方不许提前记账 |
| `app/src/main/java/com/spacetraveler/navigation/SolarSystemOpening.kt` | 开局位置, 轨道外侧, 黄道面上方七十AU, 水平半径七十AU, 船头朝太阳, 绕太阳的椭圆, 海王星外侧, 确定性相位 | 开局摆位：太阳系里、水平半径 70 AU（海王星轨道外侧）、黄道面上方 70 AU、船头朝太阳。八条轨道从这里看是绕太阳的闭合曲线，并且穿过各自的行星 |
| `app/src/main/java/com/spacetraveler/navigation/SystemOrbitRings.kt` | 天文尺度投影, 半长轴当半径, 整圈二百四十采样, 常量角宽, 永远穿过行星, 重合归一, 加法叠加饱和, 行星就近高亮, 近弧二分加密, 跨船舷断开 | 把每颗行星的轨道按"船位 + 半长轴"投到天球：整圈闭合、线永远穿过行星本身、线宽是角宽；按"覆盖整圈的条数"做重合归一（同一大圆上的合计亮度 = 一条线），行星附近满亮度、远离压暗，船贴轨道那一段靠二分加密保住行星所在的可见段 |
| `app/src/main/java/com/spacetraveler/universe/OrbitRingMesh.kt` | 一条轨道线, 方向加逐点亮度, 顶点沿切向偏移, 半径乘半角, 锁定更粗更亮, 段长六度兜底, 无贴图加法 | 一条**行星轨道线**的渲染输入与烘网格：方向串 + 逐点亮度 + 颜色 + 半角；顶点偏移取 `R·tan(半角)` ⇒ 屏幕粗细与远近无关 |
| `app/src/main/java/com/spacetraveler/universe/SolarSystem.kt` | 太阳系预设, 手写八行星, 观测半长轴, 太阳 G2V, 中文名, 玩家能核对, 程序化宇宙查得到 | 太阳系样本系统（ID `Sol`）：太阳 + 8 大行星的观测半长轴，是"行星系内导航系统"唯一能被玩家独立核对的数据源 |
| `app/src/test/java/com/spacetraveler/navigation/SystemOrbitRingsTest.kt` | 首尾闭合, 穿过自己的行星, 绕太阳的闭合曲线, 外侧视点, 锁定零点一八度, 贴轨亮度归零, 重合归一, 门控两种触发 | 轨道线投影的回归锁：闭合 / 穿球 / 开局外侧时绕太阳成圈 / 常量角宽 / 贴轨归零 / 内侧重合归一 / 门控只在位移或锁定变化时放行 |
| `app/src/test/java/com/spacetraveler/universe/SolarSystemTest.kt` | 八行星, 半长轴递增, 地球第三, 观测值容差, 派生量, 太阳称号, 宇宙里查得到 | 太阳系样本的数值锁：数值必须符合观测值，否则"以太阳系为样本"这句话就不成立 |
| `app/src/main/java/com/spacetraveler/universe/StarGlare.kt` | 恒星光斑, 视觉适应, 眩光, 光通量守恒, 放大变暗, 交接角, 两眼视差, 色温着色 | 由恒星真实角径与色温算"眼底眩光"（半角 + 颜色 + 亮度），负责远看是平面光源、靠近放大变暗、到 2° 交给 3D 恒星球时归零 |
| `app/src/test/java/com/spacetraveler/universe/StarGlareModelTest.kt` | 眩光单测, 光通量守恒, 单调, 交接归零, 色温偏蓝 | 锁住眩光的守恒 / 单调 / 交接 / 配色四条判据 |
| `app/src/main/java/com/spacetraveler/lighting/SystemLightModel.kt` | 光度级强度, 饱和曲线, 两千量级, 可读性下限, 黑体归一, 光照单位踩坑 | 中央恒星 → 舱内平行光的换算：由光度和船距算强度（饱和曲线 + 可读下限）、由色温算光色（峰值归一），纯函数可脱机单测 |
| `app/src/main/java/com/spacetraveler/lighting/SystemLightRig.kt` | 平行光实体, 照射轴负Z, 实体四元数, 关灯不摘实体, 写入节流, 不随房间重建 | 把中央恒星落成 Stage 世界里的一盏平行光：实体建在内容容器根上（不随舷窗场景重建），方向写实体四元数、亮度按阈值节流写入 |
| `app/src/main/java/com/spacetraveler/universe/PlanetPhase.kt` | 昼夜相位, 晨昏线, 半球法线拟合, 夜面环境底, 光晕不出亮环, 纯函数 | 行星圆面的昼夜相位：按"球面法线 · 恒星方向"算每个顶点的亮度，夜面留 6% 环境底，光晕顶点钳到单位圆防止夜面亮环 |
| `app/src/test/java/com/spacetraveler/lighting/SystemLightModelTest.kt` | 一AU两千, 单调变亮, 上下有界, 色温归一, 退化输入关灯 | 锁住光的四条判据：1 AU 正好半饱和、可读区间内严格单调变亮、两端有界、色温归一与退化兜底 |
| `app/src/test/java/com/spacetraveler/universe/PlanetPhaseTest.kt` | 满相位中心亮, 背光全暗, 半相位二分, 光晕连续, 圆盘顶点数 | 锁住昼夜相位：满相位 / 背光 / 半相位晨昏线 / 光晕连续，以及大行星换极坐标圆盘、小行星仍是四边形 |
