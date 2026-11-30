package com.spacetraveler.debug.command

import com.spacetraveler.autopilot.RoutePlan
import com.spacetraveler.flight.FlightAxis
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.hud.HudPointerSource
import com.spacetraveler.settings.AppLanguage
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.TabletTextScale
import com.spacetraveler.universe.adapter.formatChartDistance
import com.spacetraveler.window.activity.WindowActivityTier
import com.spacetraveler.window.pages.PortholePage
import java.util.Locale

/**
 * 一条可以在**运行时**下发的调试指令。
 *
 * ## 为什么需要它
 *
 * `debug/DebugSwitches.kt` 里的开关是编译期常量：改一次要重编 + 重装（本项目完整构建
 * 分钟级），而「摆位 → 看一眼 → 调参数再看一眼」这类验证每轮都要改好几个数值，
 * 于是验证被构建时间卡死。本指令由局域网调试通道（[DebugCommandServer]）下发，
 * 在**帧循环里**执行，不改包、不重启。
 *
 * ## 为什么指令是纯数据
 *
 * 本文件与 [DebugCommandParser] 不 import `android.*`、不 import PICO SDK，
 * 所以解析逻辑可以在 JVM 单测里逐条锁住。执行放在组合根 `PortholeEditorHost` ——
 * 只有它知道船位、档位与场景，别的模块没有写这些状态的资格（单一写者）。
 */
sealed interface DebugCommand {

    /**
     * 把飞船摆到**某颗行星近旁**，船头对着它。
     *
     * @param halfAngleDegrees 期望的**物理**半角（度）：船位由 `d = R / sinθ` 反解，
     *   所以这个数就是"行星在窗外有多大"。取 (0, 89.9]。
     * @param planetIndex 行星下标；`null` = 自动挑半长轴最大（最外侧）那颗
     */
    data class PlaceNearPlanet(
        val halfAngleDegrees: Double,
        val planetIndex: Int? = null,
    ) : DebugCommand

    /**
     * 把飞船摆到**某颗卫星近旁**，船头对着它（`moon <半角> [卫星下标]`）。
     *
     * 与 [PlaceNearPlanet] 的区别只有"天体从哪来"：卫星中心是"母行星中心 + 绕母行星偏移"
     * （`SystemSkyFromCruise.moonsWithCentersLocalAu`），半径走 `PlanetLanding` 的卫星入口。
     * 摆位之后同样进入超巡，所以 T1 球面代理 / T2 曲壳带 / 触地刷回全部走产品分支 ——
     * "卫星可着陆"这句话必须能靠这条指令当场验证，而不是靠推理。
     *
     * @param halfAngleDegrees 期望的**物理**半角（度），船位由 `d = R / sinθ` 反解
     * @param moonIndex 卫星下标（与 `PlanetarySystem.moons` 同一顺序）；`null` = 第一颗
     */
    data class PlaceNearMoon(
        val halfAngleDegrees: Double,
        val moonIndex: Int? = null,
    ) : DebugCommand

    /**
     * 把飞船摆到**某颗行星表面上方指定高度**处，船头对着它（`land <高度m> [行星下标]`）。
     *
     * 与 [PlaceNearPlanet] 的差别只有入参：这条直接给"离表面高度（米）"，执行端反解
     * 物理半角 `θ = asin(R/(R+h))` 后走同一条摆位。贴地高度（9 m）对应的半角 ≈ 89.9999°，
     * 超过 `planet` 的半角上限 [DebugCommandParser.MAX_HALF_ANGLE_DEG]（89.9°），
     * 所以必须单独一条指令，不能复用它那套半角校验。
     *
     * @param altitudeM 离**最低带表面**的高度（米，> 0）；9 m 是设计里"悬停"的验收点
     * @param planetIndex 行星下标；`null` = 自动挑半长轴最大（最外侧）那颗
     * @param latitudeDeg 落点纬度（度，−90..90）；`null` = 用 [com.spacetraveler.debug.DEBUG_LAND_LATITUDE_DEG]
     * @param longitudeDeg 落点经度（度，**已归一化到 [0, 360)**：解析端把 −180…180 与 0…360 都收，
     *   统一成读数口径）；`null` = 用 [com.spacetraveler.debug.DEBUG_LAND_LONGITUDE_DEG]
     */
    data class PlaceAtSurface(
        val altitudeM: Double,
        val planetIndex: Int? = null,
        /**
         * 落点纬度（度）。`null` = 用编译期默认值。
         *
         * 为什么要能指定：不同落点是**不同验据** —— 撒哈拉的沙色与太平洋的深蓝
         * 在同一条途径下必须来自真实反照率，而不是高度色板碰巧给出的颜色。
         * 只验一个点时，"途径生效"与"色板碰巧像"分不开（见 `docs/changes/` 的对比方案）。
         */
        val latitudeDeg: Double? = null,
        /** 落点经度（度，向东为正）。`null` = 用编译期默认值。 */
        val longitudeDeg: Double? = null,
    ) : DebugCommand

    /**
     * 把上一次贴地摆位的**当地太阳高度角**改成 [phaseDegrees] 并重新摆位（`sun phase <度>|auto`）。
     *
     * ## 为什么要有这条
     *
     * 合成调试行星的落点固定在系内局部 −Z，实测那一侧 `太阳·地法线 = −0.24`
     * （太阳在地平线以下 14°）⇒ 直射项 `max(0, n·l)` 恒为 0，地面只剩均匀环境光，
     * **任何地形起伏都看不出来**（BUG-0123 §16.3）。没有日面机位就没法评估贴地观感。
     *
     * ## 为什么是"转落点"而不是"改太阳方向"
     *
     * 天空、大气穹顶、舱内平行光、地形 Lambert 全部从 `SkyBody.sunDirectionStage` 出来。
     * 只改着色器里的太阳方向会让"夜晚的天空 + 白天的地面"出现在同一帧里；
     * 把船沿行星球面转到指定相位，四者自动一致，且不动任何产品解算。
     *
     * @param phaseDegrees 期望的当地太阳高度角（度，−90…+90；+90 = 正午直射）；
     *   `null` = 回到真实几何（落点固定在局部 −Z）
     */
    data class SetSunPhase(val phaseDegrees: Double? = null) : DebugCommand

    /**
     * 换地形**生成途径**（`relief <标识>`）。
     *
     * ## 为什么需要运行时切换
     *
     * 负责人 2026-11-20：「增加一条根据天体表面贴图做地形生成的新增途径，后续需要多条
     * 生成途径效果做交叉对比，甚至混合使用。」`DEBUG_TERRAIN_RELIEF` 是编译期常量，
     * 每换一次途径要重装一次包（约 1 分钟）—— 而对比要的是**同一机位、同一太阳高度、
     * 同一时刻**的三帧，靠"重装后重新摆位"凑出的三帧里，高度/姿态/云都会变。
     * 有了这条指令，三帧之间只改途径这一个变量。
     *
     * ## 只对 [com.spacetraveler.debug.DEBUG_TERRAIN_RELIEF_BODIES] 里的天体生效
     *
     * 其余天体保持程序化：真实高程数据只有一份地球，给十颗行星套同一份 DEM 会让它们
     * 长成同一片非洲（见 `terrainReliefFor`）。
     *
     * @param reliefId 途径标识：`procedural` / `earth-dem` / `blend:<程序化>:<真实>`
     *   （见 `surface/terrainReliefOf`）。解析层已经拒绝格式错的值，所以这里不再兜底。
     */
    data class SetTerrainRelief(val reliefId: String) : DebugCommand

    /**
     * 改近景视差（R1）的**深度倍率**（`surface relief <倍率>|on|off`，2026-11-29）。
     *
     * ## 为什么必须是运行期指令
     *
     * 要证明"视差本身起了作用"，除它以外的一切都得逐位相同：同一机位、同一种子、
     * 同一太阳相位。而编译期常量每改一次都要重打 bundle + 重装，摆位跟着重跑 ——
     * 2026-11-29 实测**同一构建**连拍两张，近景带均值 175.8 / 189.1，机位没能复现，
     * 跨构建的 A/B 差值里混着机位差（`BUG-0220` 的同一类问题）。
     *
     * 这条指令只写**一个** uniform（端口 31），不重建网格、不重新上传几何，下一帧生效。
     *
     * @param scale 深度倍率（0–2）：0 = 位移与自阴影都早退（基准帧），1 = 标准深度，
     *   2 = 两倍深度（超出现象学范围，只用于看"过头"长什么样）；`null` = 只读当前值
     */
    data class SetTerrainReliefDepth(val scale: Float? = null) : DebugCommand

    /**
     * 改照片细节贴图（T4）的混合权重（`surface texture <权重>|on|off`，2026-11-29）。
     *
     * 与 [SetTerrainReliefDepth] 同一条纪律：贴图是常量资产、UV 只随块锚点定，
     * 所以"有贴图 / 没贴图"的差别可以**在同一机位**上只改这一个 uniform 做 A/B。
     * 权重 0 时片元里的 `texWeight > 0.002` 不成立 ⇒ 与 T4 之前的画面逐位相同。
     *
     * @param weight 混合权重（0–1）：0 = 关（基准帧），1 = 全强度（产品值）；`null` = 只读当前值
     */
    data class SetTerrainDetailTextureMix(val weight: Float? = null) : DebugCommand

    /**
     * 改照片细节贴图**宏观层**的强度（`surface macro <强度>|on|off`，2026-11-29）。
     *
     * 宏观层与细节层是同一张图的两次取样：细节层 3 m 一格（近处像不像土），
     * 宏观层 ≈11 m 一格（30 m 外有没有网格）。分开可测，才能说清"是哪一层起了作用"。
     *
     * @param strength 强度（0–1）：0 = 只剩细节层（与加宏观层之前逐位相同），
     *   产品值见 [`GroundDetailTextures.MACRO_STRENGTH`]；`null` = 只读当前值
     */
    data class SetTerrainDetailMacroStrength(val strength: Float? = null) : DebugCommand

    /**
     * 切换地形**载体路径**（`terrain path ring|tiled`，`SURF-12`）。
     *
     * 环带（`ring`）是现行 4 环 × 3×3 = 36 槽；瓦片流（`tiled`）是立方球四叉树 + 屏幕空间误差，
     * 64 槽。两条路径的槽位数不同 ⇒ 切换要**重建整片地形**（新的 `TerrainSurfaceRig`），
     * 代价约数秒（占位网格逐帧建）。不是"改一个数立刻生效"。
     *
     * @param tiled `true` = 瓦片流；`false` = 环带
     */
    data class SetTerrainPath(val tiled: Boolean) : DebugCommand

    /**
     * 打一行瓦片流读数（`terrain status`）：计划叶数 / 覆盖 / 误差 / 失衡 / 槽位占用。
     *
     * 判据全在这一行里：覆盖应等于地平距、失衡应接近 0、槽位占用应爬到叶数。
     * 环带路径下返回环带的读数（说明当前不是瓦片流）。
     */
    data object TerrainStatus : DebugCommand

    /**
     * 切换地表**云层实现**（`cloud gpu on|off`，`SURF-13`）。
     *
     * | 值 | 实现 | 网格 | 云边 |
     * | --- | --- | --- | --- |
     * | `off`（默认） | CPU 烘顶点色（`CloudDomeShading`） | 2 k 顶点球 | 2.8° 直线边 |
     * | `on` | GPU 片元 8 + 2 步体积步进 | 单位球 + `ShaderGraphMaterial` | 逐像素 |
     *
     * 与地形路径不同，这一条**下一帧就生效**：两份云都是世界级一份的实体，
     * 只切可见性，不重建地形。两条**不能同屏**（会叠成双倍亮度）。
     *
     * @param enabled `true` = GPU 片元步进；`false` = CPU 烘顶点色
     */
    data class SetCloudGpu(val enabled: Boolean) : DebugCommand

    /**
     * 写 GPU 云的调试档（`cloud debug <n>`，`SURF-13`）。
     *
     * 0 正常 / 1 纯品红（0/1 出图判据）/ 2 首层密度灰度 / 3 透射率灰度 / 4 相函数灰度。
     * 品红档能把"材质没加载 / 实体没挂上"与"云算错了"分开 —— 那是唯一不靠猜的判据。
     *
     * @param mode 档位（解析层已限制在 0–4）
     */
    data class SetCloudGpuDebug(val mode: Float) : DebugCommand

    /**
     * 顶替行星云量（`cloud coverage <0..1>` / `cloud coverage off`，2026-11-28 标定用）。
     *
     * 只改"喂给着色器的云量"，不改产品数据：用来在同一次安装、同一机位扫
     * "云量 → 云面积 / 云像素亮度"曲线（详见 [com.spacetraveler.debug.DebugSwitches.cloudCoverageOverride]）。
     *
     * @param coverage 0..1 的云量；`null` = 恢复用行星自己的云量
     */
    data class SetCloudCoverage(val coverage: Float?) : DebugCommand

    /**
     * 冻结 / 恢复 GPU 云的演化时间（`cloud freeze on|off` / `cloud freeze <秒>`）。
     *
     * 用途：让"开云 / 关云"与"改前 / 改后"两组截图看**同一片云**。云场随风漂移约
     * 19 m/s，6.4 km 天气格 5 分钟走完一格，不冻结时两次测量之间云会换掉一大片
     * （2026-11-28 实测中位亮度 234 → 190，见 [com.spacetraveler.debug.DebugSwitches.cloudEvolutionFrozen]）。
     *
     * @param frozen true = 冻结，false = 恢复实时演化
     * @param seconds 冻结到哪一刻（秒）；null = 打开开关那一刻的值
     */
    data class SetCloudEvolutionFreeze(val frozen: Boolean, val seconds: Float?) : DebugCommand

    /** 打一行 GPU 云读数（`cloud status`）：实现 / 参数 / 实体是否在画。 */
    data object CloudStatus : DebugCommand

    /**
     * 把飞船摆到**中心天体正前方** [distanceAu] 处（到站视角：星球在窗中央）。
     *
     * @param distanceAu 观测距离（AU）：决定中心天体的物理张角
     */
    data class PlaceNearCenterBody(val distanceAu: Double) : DebugCommand

    /**
     * 把飞船摆到**中心天体表面**正前方（`surface` 指令）。
     *
     * @param altitudeM 离地高度（米）；`null` = 产品刷回临界高度（复现"贴着脸看恒星"那一帧），
     *   给值时用于验收"恒星 / 中子星 / 白矮星能停在指定高度"（P2-B7）
     */
    data class PlaceAtCenterBodySurface(val altitudeM: Double? = null) : DebugCommand

    /**
     * 把飞船摆到**到站位置**：主星在 +Z、距离按"主星半角 = [halfAngleDegrees]"反解。
     *
     * 与 [PlaceNearCenterBody] 的区别：这条会**写系内船位并进入超巡**，
     * 所以轨道弧、逃逸圈、行星球面代理全部按产品分支刷新；前者只挂天体层。
     *
     * @param halfAngleDegrees 到站时主星的显示半角（度）；产品到站值是 14°
     */
    data class PlaceAtArrival(val halfAngleDegrees: Double) : DebugCommand

    /**
     * 直达**黑洞测试行星系**（`BlackHoleTestSystem`，`bh` 指令）。
     *
     * 阶段 3 的验证床：黑洞中心 + 绕转中子星 + 绕转白矮星。与 [PlaceAtArrival] 一样
     * 进入系内超巡（船位摆到黑洞到站距），之后每一帧走产品分支，可以飞到伴生天体旁。
     *
     * 只由这条调试指令跳转：不进星图 / 不污染真实导航（见 `BlackHoleTestSystem`）。
     */
    data object ArriveBlackHoleTest : DebugCommand

    /**
     * 直接换档。
     *
     * 注意：档位状态机的真值仍在 `FlightSession`，这里走的是它的公开入口
     * （与 `SURFACE-GATE` 强制降档同一条），不会绕过"降档归零速度"等既有规则。
     */
    data class SetTier(val tier: ThrottleTier) : DebugCommand

    /**
     * **锁死**档位（1 类，`tier lock <档位>`）：只有控制指令能再改它。
     *
     * 停用：按杆位 / 速度自动判档、逼近调度（含自动降速）、跃迁途中按距离降档、
     * 跃迁途中按住拉杆降档。保留：贴地干扰强制退超巡、抵达 / 航点降档、退出跃迁回超巡
     * 这几条**物理安全出口**（理由见 [com.spacetraveler.flight.TierControlMode]）。
     *
     * @param tier 要锁定的档位
     */
    data class LockTier(val tier: ThrottleTier) : DebugCommand

    /**
     * **设定但允许系统覆盖**档位（2 类，`tier hold <档位>`）。
     *
     * 指令值作为起点立即生效，之后系统状态控制器照常可以覆盖（例如靠近目标时
     * 自动降速降档、跃迁途中按距离降档）。
     *
     * @param tier 要设定的档位
     */
    data class HoldTier(val tier: ThrottleTier) : DebugCommand

    /** 解除档位覆盖（`tier auto`）：回到按杆位 / 速度自动判档（不动当前档位）。 */
    data object ClearTierOverride : DebugCommand

    /**
     * `shipops status`：打一行**飞船操作接口**（`ShipOperations`）的读数。
     *
     * 与 `surface where` 的区别：这里报的是契约层的判定——停靠态下哪些意图会被拒，
     * 用来在模拟器上核对"日志说的闸门"与"真的拦得住"是不是同一件事
     * （审查 `module-gap-audit-2026-11-22` #6）。
     */
    data object ShipOpsStatus : DebugCommand

    /**
     * `shipops tier <档位>`：**经 `ShipOperations` 契约**请求一次档位。
     *
     * 为什么不复用 `tier`：那条指令直接写 `FlightSession` 的状态，属于调试后门，
     * 用来验契约闸就是错的对象。停靠态下这条应当被拒、档位不变。
     *
     * @param tier 要请求的档位
     */
    data class ShipOpsTier(val tier: ThrottleTier) : DebugCommand

    /**
     * `shipops abort`：**经 `ShipOperations` 契约**请求中止地表接近。
     *
     * 停靠态应当被拒（离开停靠只有起飞），且不得留下"阶段 `DOCKED` + 模式 `FLIGHT`"的矛盾状态。
     */
    data object ShipOpsAbort : DebugCommand

    /**
     * 按**名称或 id**在可导航目标里查找（`target find <查询>`），只读不改。
     *
     * 搜索范围：本系天体（`FlightSession.systemBodyList()`，与平板导航页同一张表）+
     * 星图跃迁目标（`WarpTargeting.targets`）。匹配规则：id 精确、名称精确、
     * 或**不区分大小写的子串**（按匹配强度排序，最多列 10 条）。
     *
     * @param query 名称 / id / 其中一段
     */
    data class TargetFind(val query: String) : DebugCommand

    /**
     * 按名称或 id **锁定**目标（`target lock <查询>`），与平板点击 / `warp lock` 同一条
     * 产品入口 `lockNavigationTarget`：相位不对（对齐 / 充能 / 跃迁中）照样被拒。
     *
     * 多条候选命中时不猜：回执里列出候选，要求给更精确的查询（避免"锁错天体还看不出来"）。
     *
     * @param query 名称 / id / 其中一段
     */
    data class TargetLock(val query: String) : DebugCommand

    /**
     * 解算当前船头与目标的夹角（`target angle [名称|id]`）。
     *
     * 不给查询时用**当前锁定的目标**。读数：夹角（度）、目标在船体坐标系里的方位 / 俯仰
     * （相对航向的左右 / 上下偏了多少）、距离。夹角 0° = 正对目标。
     *
     * @param query 名称 / id；`null` = 当前锁定目标
     */
    data class TargetAngle(val query: String? = null) : DebugCommand

    /**
     * 读取**天体表面位置与姿态**（`surface where`）：纬度 / 经度 / 离地高度 /
     * 航向 / 俯仰 / 翻滚。
     *
     * 读数口径见 `navigation/SurfaceGeo`（叙事北极 = 天体固定系 `+Y`、本初子午线 = `+Z`）
     * 与 `navigation/SurfaceAttitude`（航向 0 = 当地北、顺时针为正）。
     */
    data object SurfaceWhere : DebugCommand

    /**
     * **解算并执行**天体表面姿态（`surface attitude <航向°> <俯仰°> [翻滚°]`）。
     *
     * 解算：由航向 / 俯仰 / 翻滚构造当地 ENU 里的船体三轴 → 折成天球姿态 `A` → 直接写到
     * `FlightSession`（与 `turn` 同一条写 `A` 的路径）。执行后 `surface where` 必须读回
     * 同一组角度（JVM 用例双向锁住），否则说明"用哪套北"又漂了。
     *
     * @param headingDegrees 航向（度，0 = 当地北、+90 = 东、顺时针为正）
     * @param pitchDegrees 俯仰（度，正 = 抬头；绝对值 > 89.99 时按 89.99 执行）
     * @param rollDegrees 翻滚（度，正 = 右滚）
     */
    data class SurfaceAttitudeCommand(
        val headingDegrees: Double,
        val pitchDegrees: Double,
        val rollDegrees: Double,
    ) : DebugCommand

    /**
     * 设置推力杆位置（`0..1`，本档速度目标）。
     *
     * 不用 `setThrottle`：那是油门**倍率**，与杆位是两个不同的量
     * （见 `FlightControl.setThrottleLever` 的注释）。调试要的是"杆推到哪"。
     */
    data class SetThrottleLever(val position: Float) : DebugCommand

    /**
     * 相对当前**天球**姿态转一个角度（船体局部轴）。
     *
     * 与飞行输入同一条数学路径（`A * fromLocalEuler(...)`），
     * 所以"正偏航 = 右转"的符号与操纵一致。
     *
     * 写的是 `A`（⇒ 只改 `R`，`Δ` 不动）：模型在房间里不转、窗外星空扫过去。
     * 这正是"转身看逃逸圈是否进圈"那条验收要走的路径（ADR-0015 §4.6）。
     *
     * @param yawDegrees 偏航（度），正 = 右转
     * @param pitchDegrees 俯仰（度），正 = 抬头
     * @param rollDegrees 翻滚（度），正 = 右翻滚
     */
    data class Turn(
        val yawDegrees: Float,
        val pitchDegrees: Float,
        val rollDegrees: Float = 0f,
    ) : DebugCommand

    /**
     * 把船头**绝对**对准某个已在窗外的东西。
     *
     * @param target 对准什么（见 [FaceTarget]）
     * @param bodyIndex 仅 [FaceTarget.BODY] 用：`arrivedBodies` 里的下标
     *   （0 = 中心天体，1 起是行星）；`null` = 第一颗行星
     * @param viaWindow `true` = 对准的是**面积最大舷窗的窗外法线**而不是船头：
     *   解出"这颗天体的中心正好落在这扇窗中线"的姿态。取证摆位用 ——
     *   外部视角要看行星时，船头对着它并不代表窗里能看到它（窗法线与船头差几十度）。
     */
    data class Face(
        val target: FaceTarget,
        val bodyIndex: Int? = null,
        val viaWindow: Boolean = false,
    ) : DebugCommand

    /** 打一行当前状态（档位 / 速度 / 船位 / 干扰 / 逃逸锥 / 天体数），不改任何东西。 */
    data object Status : DebugCommand

    /**
     * 飞行追踪日志（`log [on|off|status|reset]`）。
     *
     * 它与产品日志是**两条通道**：产品日志一直在打，追踪通道默认关闭，
     * 只有调试者显式打开后才按会话时钟与计数输出跃迁 / 天空球 / 换挡 / 导航球坐标。
     * 探针位置见 [`docs/design/flight-trace.md`](../../../../../../docs/design/flight-trace.md)。
     *
     * @param action 开 / 关 / 读状态 / 清计数
     */
    data class SetTraceLog(val action: TraceLogAction) : DebugCommand

    /**
     * 设置追踪通道掩码（`log all` / `log only flow,land`）。
     *
     * @param channels `null` = 全部通道；非空 = 只输出这些通道（空集合由解析器拒绝）
     */
    data class SetTraceChannels(val channels: Set<String>?) : DebugCommand

    /**
     * 打一行 **T0 圆面图集** 的每槽统计（覆盖像素 / 实体像素 / 均色 / 行对比），不改任何东西。
     *
     * 验收 B1「四类圆面肉眼可分、各槽位都有像素」时用：空间层截图不可靠（KB C20），
     * 而"槽位分对了但烘出来是同一颗灰球"在截图上很难判。这行给出可判定的数字。
     */
    data object DiscAtlasStatus : DebugCommand

    /**
     * 收起 / 恢复**默认窗口容器**（房间里那张 2D 首页面板）。
     *
     * 截图取证时它是最大的干扰：面板悬在玩家正前方约 1.5 m，会把 Stage 的窗内观感挡掉
     * （KB 06 §7.2 同一现象）。所以给它一个运行期开关，不必为了拍一张干净的场景图重装包。
     */
    data class SetHomePanelVisible(val visible: Boolean) : DebugCommand

    /**
     * 收起 / 召唤**Stage 里的模拟平板**。
     *
     * 收起 = 把背板（含它下面挂着的 Compose 面板）搬到视野外的空处；
     * 不销毁实体 —— 面板一旦被摘掉，平台的 `attachments` 按 key 重建时机很难预测，
     * 而调试要的是"随时能收能放"。
     */
    data class SetTabletVisible(val visible: Boolean) : DebugCommand

    /** 模拟点平板主屏上的应用图标（或回主屏）。 */
    data class OpenTabletApp(val app: TabletAppTarget) : DebugCommand

    /**
     * 模拟在舷窗应用里切页。
     *
     * 与真实点击走同一个入口（[TabletShellState.showPortholePage]），
     * 所以"不在舷窗应用里时会忽略"这条规则也一起生效。
     */
    data class ShowTabletPage(val page: PortholePage) : DebugCommand

    /** 模拟按平板导航栏的「返回」（应用子页 → 概览 → 主屏）。 */
    data object TabletBack : DebugCommand

    /** 模拟按驾驶台上的红色「全停」（与点击同一条 `FlightControl.press(STOP)`）。 */
    data object TabletStop : DebugCommand

    /**
     * 模拟推平板上的轮盘 / 翻滚条（与界面同一条 `FlightControl.setAxis`）。
     *
     * @param axis 轴（见 [FlightAxis]）
     * @param value `-1..1`；超出会被夹紧
     */
    data class TabletAxis(val axis: FlightAxis, val value: Float) : DebugCommand

    /** 打一行平板状态（层级 / 页面 / 背板是否可见）。 */
    data object TabletStatus : DebugCommand

    /**
     * 整块显示 / 隐藏**虚拟信息面板**（HUD）。
     *
     * `show` 一律回到**展开态**并让出隐藏位；`hide` 是"整块不画"，
     * 用于拍干净的场景图。玩家日常用不到它 —— 日常是 [SetHudExpanded]（收成图标）。
     *
     * @param visible `true` = 展开并显示
     */
    data class SetHudVisible(val visible: Boolean) : DebugCommand

    /**
     * 展开 / 收起（只剩中间那个 3° 图标）。
     *
     * 收起态图标可以**注视图标 0.4 s 重新展开**，这条指令是不靠头动也能验证那条链路的入口。
     *
     * @param expanded `true` = 展开
     */
    data class SetHudExpanded(val expanded: Boolean) : DebugCommand

    /**
     * 直接设面板方位角（度，Stage 绝对方位：0 = 正前方、+90 = 右手边）。
     *
     * 与"注视野方位滑块"写的是同一个状态，所以这条指令可以用来验证滑块拖动的结果
     * （模拟器没有注视通道，KB C13）。
     *
     * @param degrees 方位角，钳到 ±180°
     */
    data class SetHudAzimuth(val degrees: Float) : DebugCommand

    /**
     * 临时改面板**仰角**（度，正 = 抬高面板）。
     *
     * ## 为什么产品固定 −8° 还要一条指令
     *
     * 模拟器给的头姿是水平直视，−8° 的仰角让水平视线从面板上边缘之上掠过
     * （实测差 4 cm）。注视链路（行命中 / 停留锁定 / 图标展开）就一条都验不到。
     * 这条指令把面板临时抬到水平视线能打中的位置，验完 `hud elevation -8` 复原。
     * **不持久**：重启应用回到 [com.spacetraveler.hud.HudPanelSpec.ELEVATION_DEGREES]。
     *
     * @param degrees 仰角（度），钳到 ±60°
     */
    data class SetHudElevation(val degrees: Float) : DebugCommand

    /** 翻转面板可见性（展开 ⇄ 收起为图标 ⇄ 整块隐藏，三态轮换）。 */
    data object HudToggle : DebugCommand

    /**
     * 选"谁在指"：自动 / 只认注视 / 只认手柄。
     *
     * 为什么需要：模拟器会给右手柄一个**静态占位位姿**（2026-11-04 实测），
     * 自动模式下手柄射线永远压过注视，注视链路（行星行停留、图标展开、抓球）在模拟器上
     * 就验不到了。`hud pointer gaze` 把射线挡掉，让注视回到默认通道。
     *
     * @param source 来源（见 [com.spacetraveler.hud.HudPointerSource]）
     */
    data class SetHudPointerSource(val source: HudPointerSource) : DebugCommand

    /**
     * 注入一条**假的手柄射线**（`hud ray <方位°> <仰角°>` / `hud ray off`，**调试用**）。
     *
     * ## 为什么需要
     *
     * 模拟器的右手柄是**静态占位位姿**（KB C37）：射线方位固定 ≈ +38°、仰角 −11.5°，
     * 鼠标 / 键盘都改不动它。于是"指着某个面板 / 图标"这件事在模拟器上**没法用手做**，
     * 收起态的图标（方位 0°、仰角 −20°）就永远指不到 —— 验不了"指向图标展开"。
     *
     * 这条指令让帧循环用一条任意方向的射线**替代**手柄射线（注视判定不受影响，
     * 输入与命中本来就拆开了）。它只改"谁在指"，不改命中逻辑，所以验的是真链路。
     *
     * @param azimuthDegrees 方位角（度，0 = Stage 正前方、+90 = 右手边）；`null` = 关掉注入
     * @param elevationDegrees 仰角（度，正 = 上）；[azimuthDegrees] 为 `null` 时忽略
     */
    data class SetHudRay(
        val azimuthDegrees: Float?,
        val elevationDegrees: Float?,
    ) : DebugCommand

    /**
     * 松开正在被拖动的中央球（`hud release`）。
     *
     * ## 为什么需要一条显式的调试出口
     *
     * 抓球是一条"会话"（抓住 → 拖动 → 放开），而放开的**产品手势**是扳机 / 松开握持。
     * 模拟器不给握持事件、扳机也没接注入通道，所以没有这条指令时，
     * 模拟器上被抓球粘住就只能发 `hud azimuth` 这种"副作用刚好会复位"的指令
     * （BUG-0022 的现场）。
     *
     * @see com.spacetraveler.hud.HudDeckHubGrab
     */
    data object ReleaseHudGrab : DebugCommand

    /** 打一行 HUD 状态（展开态 / 方位 / 注视命中 / 行星行 / 箭头数 / 最近一次内容）。 */
    data object HudStatus : DebugCommand

    /**
     * 打一行**全息地形盘**状态（是否已建立 / 盘心位置 / 是不是调试取证位）。
     *
     * 盘面是"悬在座舱里的读数面"，只在离地 200 m 以下、且下方有解析地形时可见；
     * 模拟器里看不到时，先发这条确认它到底建没建、摆在哪。
     */
    data object LandingDiskStatus : DebugCommand

    /**
     * 把全息地形盘搬到**视线正中**或搬回产品位（`hologram center|default`，**调试取证用**）。
     *
     * ## 为什么需要
     *
     * 产品位 `(0, 1.25, −0.62)` 在眼高 1.6 m 的视线下方约 29°，靠"低头"看全；
     * 而模拟器的头姿是固定的水平直视，也没有相机位姿 API（KB C11 / C22）——
     * 于是这个盘在模拟器截图里永远落在可视区下缘之外，只能靠一条指令把它抬到中央。
     *
     * @param centered `true` = 搬到 `(0, 1.6, −0.62)`；`false` = 回到 `(0, 1.25, −0.62)`
     */
    data class CenterLandingDisk(val centered: Boolean) : DebugCommand

    /**
     * 打一行**降落模式**读数（模式 / 地板高度 / 是否锁存 / 是否在自动下降 / 判定 / 离地）。
     *
     * ## 为什么需要
     *
     * [SurfaceContactMode] 有两个模式，而"现在在哪一个"只由驾驶台的「降落」按钮改写。
     * 模拟器既没有可靠的 3D 点击注入，也没法低头看全息盘，所以只看画面分不清
     * "没进降落模式"与"进了但地板没生效"。这一行把两者分开。
     */
    data object LandingModeStatus : DebugCommand

    /**
     * 进自动降落（`landing start`）：切 `SurfaceContactMode.LANDING`，沿径向沉到 5 m 悬停。
     *
     * 与驾驶台「降落」按钮走**同一条**代码路径（`PortholeEditorHost.requestLanding`），
     * 不是第二份实现。存在这条指令的唯一理由：模拟器上无法点 3D 驾驶台按钮，
     * 而 5 m 悬停是**唯一**会穿过 T3 地形门槛（地球 87.2 m）的产品路径。
     */
    data object StartLanding : DebugCommand

    /**
     * 取消自动降落（`landing cancel`）：切回 `SurfaceContactMode.FLIGHT`，地板回到 100 m。
     *
     * 已经在 5 m 锁存住的情况不走这条 —— 那要靠"背对天体 + 杆位 ≥ 0.60"起飞
     * （[com.spacetraveler.surface.LandingHold]）。
     */
    data object CancelLanding : DebugCommand

    /**
     * 起飞（`landing takeoff`）：与驾驶台「起飞」按钮调**同一个**
     * `PortholeEditorHost.requestTakeoff`。
     *
     * 与 [CancelLanding] 的区别是**语义**：cancel 只是"放弃还没落地的接近"，
     * takeoff 是"从 5 m 停靠里离开"—— 它会把控制器推到 `TAKEOFF` 并升到 100 m。
     * 模拟器点不到驾驶台按钮，所以这条路必须能从指令进来。
     */
    data object TakeoffLanding : DebugCommand

    /**
     * 取证悬停（`landing hover <米>`）：把船**停在**指定离地高度，不下降、不摆平、不漂移。
     *
     * ## 为什么需要它
     *
     * 87 m 是**旧版**（40 km 视距上限）地球 T2（GPU 曲壳窗面）与 T3（地形块）的换层边界
     * （`SurfaceDrawDistance.canUseTerrainBand`：`k·D(h) ≤ 上限`）。2026-11-30 上限抬到
     * 100 km 后该边界移到 **545 m**，悬停高度上限随之抬到 800 m。
     * 验收口径是"同一落点、边界上下各一帧逐像素比"。
     * 产品路径里**没有**任何状态能把船停在边界上：
     * `land` 在 `FLIGHT` 被 100 m 地板挡回、`landing start` 的下降段一路穿过边界、
     * `landing takeoff` 0.4 s 就冲过去（见 [BUG-0154](../bugs/BUG-0154-low-altitude-window-shows-sky-only.md) §10.7.4）。
     *
     * ## 边界（与 `.cursor/rules/first-principles.mdc` §四 对齐）
     *
     * - 只改"摆在哪个高度"：升降仍走 `ReactionSpeedLaw`，每帧只推进该走的距离，**不瞬移**；
     * - 不绕判据：限速、视界、停靠锁存、起飞解锁全部照旧；
     * - 只在接近流程进行中可用（先 `landing start`），停靠态要先 `landing takeoff`；
     * - 高度钳到 `[5 m, 800 m]`（停靠高度到**换层边界之上**，见 [HOVER_MAX_ALTITUDE_M]）。
     *
     * 撤出只有两条路：再发一条 `landing hover <新高度>`（在原地改目标），
     * 或 `landing cancel`（整条接近流程作废、回飞行模式）。没有单独的 `off`
     * —— 一条指令只表达一个状态，避免"off 之后回到哪个阶段"变成第二个隐含参数。
     *
     * 不要与 `route start` 同时用：悬停时 `surfacePhase` 仍非 `IDLE`，
     * 航线的下降段会一直等下去、120 s 后按 `DESCENT_TIMEOUT` 跳过该航点。
     *
     * 实现见 [com.spacetraveler.autopilot.SurfaceApproach.hoverAt]。
     *
     * @param altitudeM 目标离地高度（米）
     */
    data class HoverSurface(val altitudeM: Double) : DebugCommand

    /**
     * 打一行**航线执行读数**（`route status`）。
     *
     * 一行里给全：是否在跑 / 执行阶段 / 第几航点 / 当前天体 / 跳过数。
     * 视频录制时靠它判断"现在是摆位、下降还是已停靠"，不用看画面猜。
     */
    data object RouteStatus : DebugCommand

    /**
     * 停止航线（`route stop`）：清掉执行器；正在下降则一并取消接近。
     *
     * 与 [TakeoffLanding] 无关：stop 是"不要这条航线了"，已经在 5 m 停靠时**不会**
     * 自动起飞（停靠态由产品 `SurfaceApproach` 持有，必须显式 `landing takeoff`）。
     */
    data object StopRoute : DebugCommand

    /**
     * 启动一条航线（`route start <航点;航点>`）。
     *
     * ## 本轮范围（2026-11-22）
     *
     * 这是**调试用最小执行器**：每个航点由组合根摆到该坐标上空 150 m，
     * 再走产品 `SurfaceApproach` 自动降落；停靠后自动起飞去下一点。
     * **不做**真实系内巡航、不做跨系航线规划 —— 见 `docs/design/autopilot.md` §4。
     *
     * ## 航点文本
     *
     * 与 [RoutePlan.encode] 同格式，段间用 `;` 连成一行（因为调试通道按行分隔指令）：
     * ```
     * route start LAND|谷神星|0|0;LAND|地球|30.5|114.3
     * ```
     * `bodyLabel` 必须是**当前行星系里某颗行星的中文名**（组合根按名查下标）。
     *
     * @param plan 已解析好的航线；空航线一启动即结束
     */
    data class StartRoute(val plan: RoutePlan) : DebugCommand

    /**
     * 打一行**航线草稿**读数（`route draft`）。
     *
     * 给出草稿航点数、逐项列表与执行读数；与 [RouteStatus] 分开：那个只看"跑得怎么样"，
     * 这个还要看"编进了什么"，排查"加了却没存上 / 加错了天体"时看这一行。
     */
    data object RouteDraftStatus : DebugCommand

    /**
     * 往草稿里加一个航点（`route add <名称|id>`）。
     *
     * 走与导航页「加入锁定目标」**同一个**组合根方法：模拟器点不到 3D 面板按钮
     * （KB C13），这条指令是按钮的替身，不是另一条实现路径。
     *
     * @param query 本系天体的显示名或 id（精确匹配；带空格的名字整段传进来）
     */
    data class AddRouteWaypoint(val query: String) : DebugCommand

    /**
     * 从草稿里移除一个航点（`route remove <序号>`）。
     *
     * @param number 显示序号（从 1 开始，与导航页行号一致）
     */
    data class RemoveRouteWaypoint(val number: Int) : DebugCommand

    /** 清空航线草稿（`route clear`）：连同存档一起清掉，下次启动回空草稿。 */
    data object ClearRouteDraft : DebugCommand

    /**
     * 启动**草稿**里的航线（`route start` 不带参数）。
     *
     * 与导航页「开始航线」同一个组合根方法：校验用的也是本会话的星体表。
     * 想现场试一条不落盘的航线，用带参数的 [StartRoute]。
     */
    data object StartDraftRoute : DebugCommand

    /**
     * 设"目标可见范围"（`nav target visible <度>`，**半角**）。
     *
     * 与平板设置页写的是同一个状态（[com.spacetraveler.settings.NavSphereSettings]），
     * 所以这条指令验的是"可见区变大之后箭头真的消失了"这条链路，而不是另一份配置。
     *
     * @param halfAngleDegrees 目标可见半角（度），由设置对象吸附并钳制到 5.2–60
     */
    data class SetNavTargetVisibleRange(val halfAngleDegrees: Float) : DebugCommand

    /**
     * 开 / 关可见范围预览圆（`nav target preview on|off`）。
     *
     * 预览圆本来只在平板拖滑块时显示；模拟器上没法"按住滑块再看球面"
     * （截图与触摸是两条通道），所以给一个显式开关，让这条圆可以被单独截图取证。
     *
     * @param active `true` = 显示预览圆
     */
    data class SetNavTargetPreview(val active: Boolean) : DebugCommand

    /**
     * 设导航球半径（`nav radius <米>`）。
     *
     * 与平板设置页写的是同一个状态（[com.spacetraveler.settings.NavSphereSettings]），
     * 所以这条指令验的就是"改半径之后线看起来一样粗"这条链路，而不是另一份配置。
     *
     * @param radiusM 目标半径（米），由设置对象钳制到 0.5–6 m
     */
    data class SetNavSphereRadius(val radiusM: Float) : DebugCommand

    /**
     * 开 / 关导航球的**窗外侧镜像**（`nav portal <on|off>`）。
     *
     * ## 为什么需要这条
     *
     * "球面线条透过舷窗能看见"这件事**只能靠 A/B 判定**：房间侧的线条在墙外也会画
     * （真实墙皮不参与深度遮挡），所以截图里出现一条黄线并不能说明窗外侧生效了。
     * 关掉镜像再拍一张，两次的差异才是窗外侧那一份的贡献。
     *
     * @param enabled `true` = 允许在每扇舷窗的 Portal 世界里画同一颗球
     */
    data class SetNavPortalMirror(val enabled: Boolean) : DebugCommand

    /**
     * 显隐贴地天空的**云穹顶**（`sky cloud <on|off>`）。
     *
     * 为什么需要：云穹顶是透明面片，站在房间里的截图很难用肉眼判"云到底画出来没有"——
     * 判据只能是**同一机位的 A/B 逐块差**（`shot.py --diff`）。没有这个开关就只能改代码重装。
     *
     * @param visible `true` = 正常显示（产品行为）
     */
    data class SetCloudDomeVisible(val visible: Boolean) : DebugCommand

    /**
     * 单独开关贴地天空的**云团粒子层**（`sky puffs <on|off>`）。
     *
     * 为什么与 [SetCloudDomeVisible] 分开：混合方案有两层（底云穹顶 + 粒子云团），
     * "云到底画出来没有"与"粒子的软边有没有盖住底云的方块"是两个判据。
     * 一个总开关只能 A/B 到"整片云有没有"，分不开是哪一层在起作用。取证方式同样是
     * 同一机位 A/B 逐块差（`shot.py --diff`）。
     *
     * @param visible `true` = 正常显示（产品行为）
     */
    data class SetCloudPuffsVisible(val visible: Boolean) : DebugCommand

    /**
     * 单独开关**空气透视层**（`sky air <on|off>`，`AirDomeMesh`）。
     *
     * 为什么单独一层：这一层的核心契约是"空白天区逐像素不变"（代数恒等，
     * 见 `AerialPerspective` 文件头）。要证这条，必须在**没有云的方向**上做 A/B，
     * 差值应当只有远处云的洗淡量、晴空处为 0。用 `sky cloud off` 连带关掉它，
     * 得到的差值里混着云本身，分不出恒等性是否成立。
     *
     * @param visible `true` = 正常显示（产品行为）
     */
    data class SetAirDomeVisible(val visible: Boolean) : DebugCommand

    /**
     * 单独开关导航球**球面线条**（`nav lines on|off|auto`，见 BUG-0162）。
     *
     * 与 `hud hide` 分开的理由：录制要"收起 2D 面板但保留准星 / 逃逸圈"，
     * 一个总开关让"画面干净"与"导航球可验收"互斥。
     *
     * @param visible `true` / `false` = 强制开 / 关；`null` = 跟随 `hudPanelHidden`
     */
    data class SetNavLinesVisible(val visible: Boolean?) : DebugCommand

    /**
     * 显示 / 隐藏飞船标定物（`nav anchor show|hide`）。
     *
     * 隐藏时**同时不可抓**（负责人要求："只有显示状态下才能抓握"）——
     * 这条在组合根的抓握判据里落地，不在渲染层。
     *
     * @param visible `true` = 显示
     */
    data class SetNavAnchorVisible(val visible: Boolean) : DebugCommand

    /**
     * 把标定物摆到玩家正前方（`nav anchor place [前向米]`）。
     *
     * 摆位只改**位置**，不改姿态（姿态恒等于飞船姿态）。高度由默认摆位规则给出
     * （眼高下方 0.28 m），这样无需真机也能验"球心在模型上"。
     *
     * @param forwardM 前向距离（米）；`null` = 默认 0.8 m
     */
    data class PlaceNavAnchor(val forwardM: Float?) : DebugCommand

    /**
     * 直接设标定物的 Stage 坐标（`nav anchor pos <x> <y> <z>`）。
     *
     * 用于精确复现某个位置（例如"把它挪到侧面 1.5 m 看球面线条是否仍然朝船头"）。
     *
     * @param xM Stage `+X`（米，右）
     * @param yM Stage `+Y`（米，上）
     * @param zM Stage `+Z`（米，后；正前方是 −Z）
     */
    data class SetNavAnchorPosition(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 设**模型（标定物）在房间里**的姿态（`nav anchor rot <方位°> <俯仰°> <滚转°>`）。
     *
     * 三个角度就是 `nav status` 里报的 `模型Δ=` 那三个（方位 0 = 房间正前方、+90 = 右手边；
     * 俯仰正 = 抬头；滚转与飞行域的 roll 同号）。
     *
     * 2026-11-04（ADR-0015）起写的是 **`Δ`**（`FlightSession.setModelAttitude`）：
     * 模型与导航球准星会转，**窗外星空不动** —— 它是"抓握标定"的等价操作。
     * 想转船头看窗外，用 `turn`（写 `R`）。
     */
    data class SetNavAnchorRotation(
        val azimuthDegrees: Float,
        val pitchDegrees: Float,
        val rollDegrees: Float,
    ) : DebugCommand

    /**
     * 强制开始拖动标定物（`nav anchor grab`，**调试用**）。
     *
     * 模拟器的右手柄是静态占位位姿、也不派发握持事件（KB C37），没有这条入口
     * 就永远验不到 6DoF 拖动。抓到之后可用 `hud ray <方位> <仰角>` 注入新指向，
     * 逐步验证"换指向 → 模型跟着平移 + 旋转"。
     */
    data object GrabNavAnchor : DebugCommand

    /** 结束拖动并写回姿态（`nav anchor release`）；同时清掉调试握持覆盖。 */
    data object ReleaseNavAnchor : DebugCommand

    /**
     * 把准星对准一个 Stage 世界点（`nav aim <x> <y> <z>`）。
     *
     * ## 为什么需要这条
     *
     * "球面线条透过舷窗能看见"要靠 **A/B 截图**判定，而 A/B 的前提是准星**正好落在窗口里**。
     * 手算姿态角既慢又不准（准星在球面上，眼睛不在球心，差一个锚点偏移就有几度误差），
     * 所以这里直接解"让眼睛看到准星落在目标点方向上"的那条姿态。
     *
     * 解的是 `anchor + R·f` 与 `eye→target` 共线：
     * `f = (t·ŵ − (anchor − eye)) / R`，`t` 取二次方程的大根（球面远侧交点）。
     *
     * @param xM 目标点 Stage `+X`（米，右）
     * @param yM 目标点 Stage `+Y`（米，上）
     * @param zM 目标点 Stage `+Z`（米，后；正前方是 −Z）
     */
    data class AimNavReticleAtPoint(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 把准星对准**面积最大**舷窗的窗心（`nav aim window`）。
     *
     * 窗心取自 `PortholeScene.viewportSnapshot()`，与窗内画面用的是同一个视口，
     * 所以"对准窗心"就等于"准星出现在窗口正中"。多窗时取半宽×半高最大的那扇
     * （整墙风挡），避免 Map 插入序里的"第一扇"其实是观察小窗。
     */
    data object AimNavReticleAtWindow : DebugCommand

    /**
     * 把锚点模型船头对齐**面积最大**舷窗的窗外法线（`nav face window`）。
     *
     * 与 [AimNavReticleAtWindow] 不同：那里解的是"眼睛看准星落在窗心"；
     * 这里写的是 `Δ = facing(−normal)`，机头垂直穿出玻璃 —— 正对大舷窗看星尘用。
     * `模型偏离窗口` 仍是相对房间 −Z 的夹角，正对斜墙时可以非零，属正常。
     */
    data object FaceNavAnchorAtLargestWindow : DebugCommand

    /** 打一行导航球状态（半径 / 模型可见性 / 标定位置 / 船体三轴 / 逃逸圈 / 抓握）。 */
    data object NavStatus : DebugCommand

    /**
     * 按**下标**锁定本系星体（`nav lock <下标>`），下标与 `systemBodyList()` 同一顺序
     * （0 = 中心天体，1..N = 行星按半长轴升序，卫星排在**所有行星之后**）。
     *
     * ## 为什么需要这个入口
     *
     * 产品路径只能人工在平板导航页点一行才能锁定，而"锁定后几何是否每帧刷新"
     * （BUG-0063）这类缺陷必须**锁住一颗行星再让船移动**才能观察。
     * 没有脚本入口就只能靠人眼盯着导航球猜，回归没法跑。
     *
     * 只走 [com.spacetraveler.tablet.PortholeEditorHost.lockNavigationTarget] 同一条产品入口：
     * 相位不对（对齐 / 充能 / 跃迁中）照样拒绝，不绕过任何规则。
     *
     * @param bodyIndex 星体表下标；越界时命令返回"失败：下标越界"
     */
    data class LockSystemBody(val bodyIndex: Int) : DebugCommand

    /**
     * 打印**当前锁定天体**在行星系里的位置，以及它是否落在自己的轨道上（`nav orbit`）。
     *
     * ## 为什么需要这条探针
     *
     * 窗外位置（`SystemSkyFromCruise` 的确定性方位角）与轨道线（`SystemOrbitRings`
     * 的半长轴）是两段独立代码。改动其中一边、另一边没跟上时，画面现象是
     * "黄线从行星旁边空过去"——但只看截图分不清是点错了还是线错了。
     * 这条指令把画面用的位置与轨道定义当场对账（残差以 AU / 米给出）。
     *
     * 质量相近的多星系统里位置按"以主星为圆心"摆（`PlanetarySystem` 的已知近似），
     * 此时不判定、只说明原因（负责人 2026-11-26 允许这种情况不画轨道）。
     *
     * 只读：不改锁定、不改船位、不写任何状态。
     */
    data object ProbeLockedBodyOrbit : DebugCommand

    /**
     * 打印**光球轮廓 vs 日冕内缘**的接缝读数（`star seam`）。
     *
     * ## 为什么需要这条探针
     *
     * 负责人 2026-11-26 贴出照片：近看时圆面外有一圈黑色边界。这条缝的宽度只有
     * 圆面半径的 1% 量级（25° 圆面上约 4 px），截图里量不准、也算不出来 ——
     * 它取决于两层各自按**自己深度**做的透视修正是否抵消了板子的 2% 前移。
     *
     * 这条指令把"轮廓的视半径"与"日冕内缘的视半径"当场对账，正数 = 压进去
     * （有重叠、不会有黑边），负数 = 落到轮廓外（一定有黑边）。纯只读。
     */
    data object StarSeam : DebugCommand

    /**
     * 按**星图目标 id** 锁定一个跃迁目标（`warp lock <id>`）。
     *
     * ## 为什么需要它
     *
     * 真实跃迁的入口是"平板星图里点一个光点"，而模拟器上**点不中星图里的点**
     * （空间面板拖不动、头姿固定，见 KB C13 / C34），于是
     * 「锁定 → 对齐 → 充能 → 逐档跃迁 → 抵近降档 → 换天」这条链路
     * 只能靠人手动点，回归无法重复。这条指令绕过点击，直接调用与平板
     * **同一个** [com.spacetraveler.flight.FlightSession.lockTarget]。
     *
     * 不绕过任何规则：相位不对（对齐 / 充能 / 跃迁中）由 `FlightSession` 自己拒绝；
     * 目标 id 不存在时命令返回失败，不会偷偷造一个假目标。
     *
     * @param targetId 星图目标 id（`WarpTargeting.targets` 里的 `id`，例如 `galaxy:home`）
     */
    data class WarpLock(val targetId: String) : DebugCommand

    /**
     * 打一行"舷窗从哪一侧看"（`porthole side`）。
     *
     * 真实贴墙舷窗在房间侧显示 Portal 星空、在背面显示透明玻璃；这条读数把
     * "判定成哪一侧 / 现在显示的是哪块面"变成可核对的文本，不必靠截图猜。
     */
    data object PortholeSideStatus : DebugCommand

    /**
     * 打一行舷窗清单（`porthole list`）：每扇窗的 id / 状态 / 所在墙面 / 重心 / 存档概况。
     *
     * 为什么需要它：缺口 #1 的验收是"重启后窗数与位置一致"。没有清单就只能靠截图数窗户，
     * 而截图既读不出墙面的平面 id，也看不出"这扇窗到底吸附着还是悬浮"。
     * 这条读数把重启前后各打一遍即可逐项对比。
     */
    data object PortholeListStatus : DebugCommand

    /**
     * 撤销一步舷窗编辑（`porthole undo`）。
     *
     * 与平板「保存与融合」页的「撤销」按钮走同一条代码（`PortholeEditSession.undo`），
     * 回执写明还剩几步可撤销 —— 模拟器上逐条对比"撤销前后 list 一致"就是验收判据。
     */
    data object PortholeUndo : DebugCommand

    /**
     * 重做一步被撤销的舷窗编辑（`porthole redo`）。
     *
     * 与「重做」按钮同一条代码；没有可重做的步骤时回执说明，不改任何状态。
     */
    data object PortholeRedo : DebugCommand

    /**
     * 连续往当前编辑中的虚拟舷窗上叠 [count] 块图元（`porthole stack <n>`）。
     *
     * 与平板「叠加一块」按钮走同一条代码（`PortholeEditorState.addShapeToCurrent`），
     * 因此同样经过落点夹取与数量上限。回执带"实际加了几块 / 当前图元数 / 最后一句话"，
     * 模拟器上就可以逐条核对缺口 #31 的两个判据（叠到上限不越界、不无限叠加）。
     *
     * 没有编辑中的窗时会按「新建一扇」建一扇（与按钮同一行为），所以它能独立完成取证。
     *
     * @param count 叠加次数（1..[com.spacetraveler.debug.command.MAX_PORTHOLE_STACK]）
     */
    data class PortholeStack(val count: Int) : DebugCommand

    /**
     * 沿墙面平移一扇窗（`porthole move <id> <dxM> <dyM>`）。
     *
     * 差值而不是绝对坐标：平板按钮按步长走，差值语义与产品路径同一条代码
     * （`PortholeEditSession.moveWindow`）。重心走出墙面会脱离墙面（D10），回执会写明。
     *
     * @param id 舷窗 id
     * @param deltaXM 沿墙面 `x`（右）的位移（米）
     * @param deltaYM 沿墙面 `y`（上）的位移（米）
     */
    data class PortholeMove(val id: Long, val deltaXM: Float, val deltaYM: Float) : DebugCommand

    /**
     * 把一扇窗换到指定方位的承载面（`porthole attach <id> <front|back|left|right|floor|ceiling>`）。
     *
     * 落点 = 原重心夹进目标墙（留 5 cm 边距），与平板「换墙」按钮同一条规则。
     *
     * @param id 舷窗 id
     * @param wallKind 承载面方位（大写枚举名：FRONT / BACK / LEFT / RIGHT / FLOOR / CEILING）
     */
    data class PortholeAttach(val id: Long, val wallKind: String) : DebugCommand

    /**
     * 删除一扇窗（`porthole delete <id>`），**真实窗也可以**。
     *
     * @param id 舷窗 id
     */
    data class PortholeDelete(val id: Long) : DebugCommand

    /**
     * 立刻把当前布置落盘（`porthole save`），不等 1 s 节流。
     *
     * 用途：验"重启回读"时必须保证改动真的写下去了；等节流再杀进程会读到旧存档。
     */
    data object PortholeSaveNow : DebugCommand

    /**
     * 清掉落盘的布置（`porthole clear`），下次启动回默认布置。
     *
     * 只清存档、不动当前注册表：当前这轮还能继续用，重启后才回到"首次启动"的样子。
     */
    data object PortholeClearSave : DebugCommand

    /**
     * 打一行房间扫描读数（`room status`）：四态 / 墙数 / 来源 / 失败理由。
     *
     * 缺口 #3 的验收是"断开网格时进无墙态并可重试，不永久正在扫描"。这条读数把
     * "到底是哪个态、为什么"变成可核对的文本 —— 截图只能看出界面上有一句话，
     * 分不清是"还在扫"还是"扫完了但没墙"。
     */
    data object RoomScanStatusLine : DebugCommand

    /**
     * 打承载面准入读数（`room surfaces`）：哪些墙 / 地板 / 天花板能装舷窗、被拒的是为什么。
     *
     * 缺口 #32 的验收是"桌面 / 床面不承载、门框上放窗被拒绝、超过 45° 的坡面不算墙"。
     * 筛选发生在领域层的 `HostSurfaceRules`，界面上看不出来 —— 只有把
     * "扫到几块 / 准入几块 / 每块被拒的原因"打出来才能核对。
     */
    data object RoomSurfacesLine : DebugCommand

    /**
     * 重新扫描一次房间（`room retry`），与平板上的「重新扫描」按钮同一条路径。
     *
     * 为什么需要调试入口：失败态要能在模拟器上用一条命令复现，
     * 而不是每次都先想办法把平板按到那一页。
     */
    data object RoomScanRetry : DebugCommand

    /**
     * 切到演示房间（`room demo`），与平板上的「使用演示房间」按钮同一条路径。
     *
     * 演示房间不读不写舷窗存档；读数里来源会显示 `demo://fixed-room`。
     */
    data object RoomScanUseDemo : DebugCommand

    /**
     * 打一行沙盘读数（`starmap status`）。
     *
     * 沙盘的毛病都是**几何**的：模型不在桌上、壳把点云挡住、直径与桌子不一致。
     * 这三件事在截图上分不开（都是一团亮斑），必须把锚点、各构件的局部变换、
     * 可见性、壳不透明度一起打出来才能定位。
     */
    data object StarMapStatus : DebugCommand

    /**
     * 单独显隐沙盘的一层（`starmap layer <层名> on|off`）。
     *
     * 用来做 A/B 取证：关掉壳看光点云在不在、关掉点云看壳长什么样。
     * 只改 `ModelComponent.isVisible`，不动任何状态。
     *
     * @param layer `table` / `ring` / `dots` / `shell` / `ship`
     * @param visible true = 显示
     */
    data class SetStarMapLayerVisible(val layer: String, val visible: Boolean) : DebugCommand

    /**
     * 把整个沙盘搬到 Stage 的某点（`starmap place <x> <y> <z>`）。
     *
     * 摆位要试十几次，而改常量要重新装包；这条指令直接写沙盘根实体的变换。
     *
     * @param xM 沙盘中心 Stage `+X`（米，右）
     * @param yM 沙盘中心 Stage `+Y`（米，上）
     * @param zM 沙盘中心 Stage `+Z`（米，后；正前方是 −Z）
     */
    data class PlaceStarMap(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 直接设定星图视半径（`starmap view <Mpc>`）。
     *
     * 手势缩放无法用 adb 复现。星系层取证要能一步跳到指定视半径，
     * 例如 `starmap view 0.2`（0.40 Mpc 以下是星系层）。
     * 这条不受锁定限制：它是调试入口，不是面板上的缩放按钮。
     *
     * @param viewRadiusMpc 视半径（Mpc）。解析阶段拒绝非正数；过大由状态机夹到开局视半径
     */
    data class SetStarMapViewRadius(val viewRadiusMpc: Double) : DebugCommand

    /**
     * 转动星图（`starmap orbit <偏航°> <俯仰°>`）。
     *
     * 面板上的旋转轮只能靠手指拖，adb 无法复现；而"拖转后光点圆面是否还正对眼睛"
     * 恰恰只有转起来才能验。这条直接调用与面板同一个 [com.spacetraveler.starmap.StarMapControls.orbit]，
     * 增量叠加在当前朝向上，不动焦点与视半径。
     *
     * 俯仰由状态机夹在 ±1.15 弧度内（再大超星系平面会退化成一条线）。
     *
     * @param deltaYawDegrees 方位增量（度），向右拖为正
     * @param deltaPitchDegrees 俯仰增量（度），向上拖为正
     */
    data class OrbitStarMap(val deltaYawDegrees: Double, val deltaPitchDegrees: Double) : DebugCommand

    /**
     * 在星图搜索里打一份候选（`starmap search <查询>`，缺口 #20）。
     *
     * 平板数字键盘无法被 adb 驱动，而"搜一个群能不能命中"必须能一条命令验完：
     * 输出每条候选的 id / 名称 / 距离 / ETA / rank，与平板列表读的是同一个纯函数
     * （[com.spacetraveler.starmap.starMapSearchRows]）。
     *
     * @param query 查询串（纯 PGC / 带前缀 / 完整 id 都行）
     */
    data class StarMapSearchQuery(val query: String) : DebugCommand

    /**
     * 按星图 id / 查询锁定目标（`starmap lock <查询>`，缺口 #20）。
     *
     * 走与平板点击同一个 `lockStarMapTarget`：按需补目标表、锁定、记一条最近访问。
     * 查的是**全量星表**，所以 8 000 条抽样目标表之外的群也能锁。
     *
     * @param query 目标 id，或能唯一命中的 PGC / 前缀
     */
    data class LockStarMapTarget(val query: String) : DebugCommand

    /**
     * 收藏 / 取消收藏一个星图目标（`starmap bookmark <id|PGC>`）。
     *
     * @param idOrPgc 星图 id 或 PGC（PGC 会解析成群这一层）
     */
    data class ToggleStarMapBookmark(val idOrPgc: String) : DebugCommand

    /**
     * 打一份书签 + 最近访问（`starmap nav`）与清空历史（`starmap history clear`）。
     *
     * @param clearHistory `true` = 清空最近访问（不改书签）
     */
    data class StarMapNavStatus(val clearHistory: Boolean = false) : DebugCommand

    /**
     * 星系 3D 模型探针的显隐（`galaxy model [on|off]`）。
     *
     * 只对 `DEBUG_GALAXY_MODEL_PROBE` 打开的调试构建有效：那一轮启动会把模型建好摆在眼前，
     * 这条指令在同一进程里前后切换它，于是两张截图之间**只差模型本身**
     * （曝光、房间、天球都不变），符合 `emulator-screenshot` 技能的 A/B 纪律。
     *
     * @param visible `true` 显示、`false` 隐藏、`null` = 只打一行状态
     */
    data class SetGalaxyModelProbeVisible(val visible: Boolean?) : DebugCommand

    /**
     * 平移星系探针（`galaxy model shift <dy> [dz]`，单位米，Stage 坐标）。
     *
     * ## 为什么必须有（2026-11-16）
     *
     * 模拟器**不提供头显位姿**（KB C41），应用侧 `currentEyePositionM()` 只能退回常量
     * `(0, 1.6, 0)`，而模拟器真实视点比这个常量高一截（实测约 0.4 m，与 KB C51
     * 「按常量摆的家具整体下沉 0.39 m」同源）。于是"眼位 −Z 1.2 m"摆出来的探针
     * 落在画面下半部，盘心直接出视野 —— 看着像"着色器没画出盘"。
     *
     * 每调一次位置重装一次包要一分钟，所以把"抬头 / 前后挪"做成运行期指令：
     * 同一进程里挪、同一进程里截图，然后按实测值写回探针常量。
     *
     * @param deltaYM 竖直平移（米，+ 向上；模拟器上用它把盘心挪回画面中心）
     * @param deltaZM 前后平移（米，+ 朝观察者；`null` = 不动）
     */
    data class ShiftGalaxyModelProbe(val deltaYM: Float, val deltaZM: Float? = null) : DebugCommand

    /**
     * GPU 行星表面探针的体检指令（`surface gpu [on|off|debug <0-9>|preset <near|far|gas>|product on|off]`）。
     *
     * 显隐 / 预置只对 `DEBUG_PLANET_SURFACE_PROBE` 打开的调试构建有效（探针本身要那个开关
     * 才会建出来）；`product` 与 `debug` 对**产品舷窗**也生效 —— 产品窗面与探针是两块
     * 四边形、两套参数，窗面自己的问题只能在自己的端口值上体检（2026-11-18 T2 发白）。
     *
     * ## 为什么是运行期指令而不是重装
     *
     * 31 个端口的取值、三种足迹 / 视距组合、9 个调试档要在**同一进程**里逐个对拍：
     * 两次启动之间房间亮度与曝光都会变，任何"前后两张截图比颜色"的结论都不成立
     * （`emulator-screenshot` 技能的 A/B 纪律）。而每重装一次要一分钟。
     *
     * @param visible `true` 显示、`false` 隐藏、`null` = 不改
     * @param debugMode 0 正常 / 1 高度灰度 / 2 法线色 / 3 天空 / 4 纯品红 /
     *   5 参数体检 / 6 太阳方向 / 7 云量 / 8 命中距离 / 9 陆地细节；`null` = 不改
     * @param preset `near`（近地曲壳带）/ `far`（整颗行星）/ `gas`（气巨）；`null` = 不改
     */
    data class TunePlanetSurfaceProbe(
        val visible: Boolean? = null,
        val debugMode: Float? = null,
        val preset: String? = null,
        /**
         * 产品路径（舷窗 T2 窗面）要不要用 GPU 着色器；`null` = 不动。
         *
         * 这一项与探针无关：它切的是**真实舷窗**那一块，用来在同一进程里做
         * GPU / CPU 的 A/B（同一视点、同一颗星，只换画法）。
         */
        val product: Boolean? = null,
        /**
         * 天球圆面外圈临边光晕要不要显示；`null` = 不动。
         *
         * 与 [product] 同一个定位：同帧 A/B 用（加法层和圆面里的临边大气在剪影处相接，
         * 好不好只能开开关关对比）。
         */
        val halo: Boolean? = null,
    ) : DebugCommand

    /**
     * 星系**底盘着色器**的运行期体检（`galaxy disk blend <add|opaque|alpha>` / `galaxy disk debug <0-3>`）。
     *
     * 只在 `DEBUG_GALAXY_MODEL_PROBE = true` 的调试构建里有效：那一轮启动会建好
     * 一块着色器底盘摆在眼前，这条指令改它的混合方式或调试档，同一进程里就能
     * 把"着色器算错"与"混合把颜色乘没了"分开（每档重装一次包要两分钟）。
     *
     * @param blend 混合方式（`add` / `opaque` / `alpha`）；`null` = 不动
     * @param debugMode 着色器调试档（0–3）；`null` = 不动
     */
    data class TuneGalaxyDiskShader(val blend: String? = null, val debugMode: Float? = null) : DebugCommand

    /**
     * 距离测试图（`galaxy chart [on|off]`）：一次建件、四块等张角不同距离的板。
     *
     * ## 它验的是 `approach-pacing-and-sky-follow.md` §3.4 的三条开工条件
     *
     * 1. 天球是 `OPAQUE + depthWrite=false` 的 10 m 球，理论上挡不住它后面的模型 ——
     *    但"不写深度 + 加法混合"的实际绘制顺序只能看画面：板在 30 m / 300 m / 6 km 上，
     *    只要画出来就说明这一步成立；被吞掉就说明需求 1b 必须退回贴片方案；
     * 2. **远平面**：6 km 那块板是否还在，决定"缩到 <1 px ≈ 6 km"这条数能不能用；
     * 3. 包围盒：整件按实际顶点给包围盒（含 6 km 的横向偏移），被视锥剔除会表现为"什么都没画"。
     *
     * 为什么要有 5 m 那块白板：它是**对照组**（在 10 m 天球内）。它不出现就说明探针本身
     * 没进渲染，后面三块的结论全部作废 —— 没有对照的 A/B 在截图取证里是最常见的误判源。
     *
     * @param visible `true` 建（首次）/ 显示、`false` 隐藏、`null` = 只打一行状态
     * @param distancesM 自定义距离表（米）：空 = 用默认四块；非空 = **重建**成这套距离
     */
    data class ShowGalaxyDistanceChart(
        val visible: Boolean?,
        val distancesM: List<Float> = emptyList(),
    ) : DebugCommand

    /**
     * 深度精度图卡（`surface depth [on|off] [distance <m>]`）：V3 探针的那一半，要**画出来**才会说话。
     *
     * ## 它回答什么
     *
     * 地面段要同时画 0.1 m 与 40 km（深度比 4×10⁵）时，平台的深度缓冲**还分不分得清前后**。
     * `DepthPrecisionModel` 已把三种编码的"应该值"算出来了（24 位定点 / 普通 float 在 40 km 处
     * 一个深度单位 ≈ 954 m，reversed-Z ≈ 2 mm）—— 但平台用哪一种没有 API 可查，只能看画面。
     *
     * ## 判据
     *
     * 一屏画**一个距离**的三格（间隔 0.1 / 1 / 10 m），每格是"远块红 + 近块蓝（缩到 0.88）"：
     * - 格心**蓝** ⇒ 这个间隔分得清；
     * - 格心**红** ⇒ 分不清（深度测试 `LESS` 相等即失败，先画的远块留下）。
     *
     * 为什么一屏一档：4 档距离同屏要 38° 纵向，而窗孔半角只有约 9°，外面那几格会被窗框切掉，
     * 读到的"没画出来"是假象。
     *
     * ## 为什么必须有 1 km 这一档
     *
     * 它是**对照**：连 1 km 都判不出 10 m 间隔，说明不是精度问题，而是深度测试 / 写深度根本没开
     * （这时任何"能分辨"的读数都不可信）。
     *
     * @param visible `true` 建（首次）/ 显示、`false` 隐藏、`null` = 只打一行状态
     * @param distanceM 这一屏的距离（米，> 0）；`null` = 用当前值（首次默认 1 km）
     * @param nearBehind `true` = 把蓝块退到**红块后面**（判据方向反过来）。
     *   **这是深度测试本身的对照**：正常摆法下"格心蓝"既可能是"分辨得出"，
     *   也可能是"深度测试根本没在跑"（后画的后赢）。把蓝块摆到后面之后，
     *   **只有深度测试真的在跑才会变成红**；仍然是蓝就说明深度测试没生效，
     *   那时正常摆法的一屏蓝读数全部作废。
     * @param hostInRoom `true` = 只挂在房间容器上（不迁进宇宙世界）：用来分层判定
     *   "深度测试是在 Portal 那条渲染路径上失效，还是根本没开"。`null` = 沿用当前。
     * @param separationM 覆盖三格的间隔（米）：`null` = 用 0.1 / 1 / 10 m 三档。
     *   `0` = 三格都完全共面 —— **判 `LESS` / `LEQUAL` 的唯一判据**
     *   （`LESS` ⇒ 后画的近块被丢弃 ⇒ 格心红；`LEQUAL` ⇒ 后画的赢 ⇒ 格心蓝）。
     *   给正数则三格同值，用来二分"这一档距离上多小的间隔还分辨得开"。
     */
    data class ShowDepthPrecisionChart(
        val visible: Boolean?,
        val distanceM: Float? = null,
        val nearBehind: Boolean? = null,
        val hostInRoom: Boolean? = null,
        val separationM: Float? = null,
    ) : DebugCommand

    /**
     * 毫米档读数（`surface mm [distance <米>] [cos <入射余弦>] [angle <毫弧度>] [gap]`）。
     *
     * ## 它回答什么
     *
     * 毫米档的三条规则都是算术（`surface/MillimeterTier.kt`）：薄壳该让多少、哪一层该被拒绝、
     * 多大尺度的起伏在某个距离上还有 1 px。这里把它们变成一行可核对的读数，
     * 免得每次都要翻文档重算 —— 而且算错的后果是"某处偶尔闪"，肉眼很难归因。
     *
     * ## 为什么输入是显式参数
     *
     * 不读当前眼位 / 窗位：同一读数在两次下发之间必须可比（截图 A/B 的纪律），
     * 而眼位在真机上一直在动、在模拟器里恒为 0（KB C58）。三个参数不给时按
     * "档半径 / 正对 / 1 mrad"取值，读数里会把用到的值写出来。
     *
     * @param distanceM 考察距离（米，> 0）；`null` = 档半径 30 m
     * @param incidenceCosine 视线与地表法线的入射余弦，`(0, 1]`；`null` = 1（正对）
     * @param angularTexelRad 一个像素的张角（弧度，> 0）；`null` = 1e-3（约 1 mrad/px）
     * @param placementOnly `true` = 只回薄壳落位与"该不该画"（`gap` 子指令），不打整段状态
     * @param usedNormalOffsetMm 某个具体薄壳**实际用的**法线让位（毫米）；给了就在回执末尾
     *   追加一行"合规 / 让位不足 / 应拒绝"的审计（`used` 子指令）
     */
    data class ShowMillimeterTier(
        val distanceM: Double? = null,
        val incidenceCosine: Double? = null,
        val angularTexelRad: Double? = null,
        val usedNormalOffsetMm: Double? = null,
        val placementOnly: Boolean = false,
    ) : DebugCommand

    /**
     * T3 流式调度的设备侧驱动探针（`surface pin [run] [alt <米>] [cruise <米>] [frames <n>] [slots <n>]`）。
     *
     * ## 它回答什么
     *
     * `TerrainStreamer` 的调度（选块 / 占槽 / 每帧预算 / 常驻不淘汰）现在只有 JVM 证据：
     * 真实网格能不能被平台接受、`replace` 在设备上要多少毫秒、毫米档常驻在跑满若干帧后
     * 是否真的还在画面上 —— 这三条必须在设备上跑一遍（见 `debug/probe/surface/TerrainStreamProbe`）。
     *
     * ## 为什么输入是显式位姿
     *
     * 模拟器没有着陆路径，相机到不了天体表面；切片 D 的 `terrainRoot` 也还没定型。
     * 所以位姿是参数（默认 9 m 悬停 / 305 m 巡航），实体保持不可见 ——
     * 回执只对"调度 / 槽位 / 上传成本"负责，**不主张画面**。
     *
     * @param run `true` = 起一次（异步）；`false` = 打最近一次回执
     * @param hoverAltitudeM 悬停段高度（米）；`null` = 9 m
     * @param cruiseAltitudeM 巡航段高度（米）；`null` = 305 m
     * @param framesPerPhase 每段帧数；`null` = 90
     * @param slotCapacity 槽位数；`null` = 9（四环 36 块装不进 9 槽，顺带验槽位裁剪）
     */
    data class ShowTerrainPinning(
        val run: Boolean = false,
        val hoverAltitudeM: Double? = null,
        val cruiseAltitudeM: Double? = null,
        val framesPerPhase: Int? = null,
        val slotCapacity: Int? = null,
    ) : DebugCommand

    /**
     * 换地形自阴影的地平线图数据源（`horizon [0..90|off|bake]`）。
     *
     * ## 为什么是运行期指令
     *
     * 取证判据（`docs/design/terrain-horizon-shadow.md` §7 B1/B7）要求**同一机位**的两张图：
     * 一张无遮挡（基准）、一张全遮挡（整片变暗）。如果靠改代码重装，两张图之间机位、
     * 太阳相位、建造状态全变了，差值就不再是"阴影项"的贡献。
     *
     * ## 语义
     *
     * | 入参 | 画面 |
     * | --- | --- |
     * | `90` | 全遮挡（只剩环境光）—— B1 的"暗帧" |
     * | `0` | 无遮挡（阴影项恒 1）—— B1 / B7 的"基准帧" |
     * | `null` | 产品行为：按 512 m 位移阈值真烘地平线图 |
     *
     * @param elevationDeg 常量仰角（0–90 度）；`null` = 真烘焙
     */
    data class SetTerrainHorizon(val elevationDeg: Float?) : DebugCommand

    /** 读地形自阴影的状态（`horizon`）：模式 / 上次烘焙耗时 / 图中心序号 / 绑定张数。 */
    data object ShowTerrainHorizon : DebugCommand

    /**
     * 读**两条天空圈**的轴向与它们各自被施加的天球旋转（`ring [status]`）。
     *
     * 只读，不改任何状态。存在的理由：这两条圈的轴在**巡航 / 到站系**里算
     * （`SystemSkyFromCruise.stageDirectionOf`），而贴地时天球被
     * `PortholeSpace.setGroundSkyOrientation` 换成
     * `R_ground = StageFromENU ∘ ENUFromBody ∘ BodyFromSky`；
     * 若两者不是同一个坐标系，圈就会被多转一层。只读一行同时打印
     * 「基准轴 / 施加旋转后的轴 / 与当地天顶的点积」，才能把
     * 「轴算错了」与「画的地方错了」分开（2026-11-19 排查用）。
     */
    data object RingStatus : DebugCommand

    /**
     * 设置平板字号档位（`textscale small|standard|large`）。
     *
     * 走的是平板「设置 → 显示与文字」同一个写路径（[com.spacetraveler.settings.TabletTextScaleSettings]），
     * 所以它能当"点击是否生效"的对照：指令改完平板读数跟着变，说明写入与重组都通；
     * 不跟着变，问题就在界面而不是设置。
     *
     * @param scale 目标档位
     */
    data class SetTabletTextScale(val scale: TabletTextScale) : DebugCommand

    /** 读平板字号档位（`textscale` / `textscale status`）。 */
    data object ShowTabletTextScale : DebugCommand

    /**
     * 设置界面语言（`locale zh|en`）。
     *
     * 走的是平板「设置 → 语言」同一个写路径（[com.spacetraveler.settings.AppLanguageSettings]）：
     * 指令改完界面文案跟着变，说明写入与重组都通；不跟着变，问题在界面而不是设置。
     *
     * @param language 目标语言
     */
    data class SetAppLanguage(val language: AppLanguage) : DebugCommand

    /** 读界面语言（`locale` / `locale status`）。 */
    data object ShowAppLanguage : DebugCommand

    /**
     * 天体世界视界圈是否绘制（`ring horizon on|off`）。
     *
     * **只关画线**：界内限速与强制退跃迁 / 超巡不受影响（`WorldHorizonRingSettings` 的注释）。
     *
     * @param visible `true` = 画线
     */
    data class SetHorizonRingVisible(val visible: Boolean) : DebugCommand

    /**
     * 应用画质预设（`preset flow|standard|fine`）。
     *
     * 与设置页点预设有**同一条**写路径（写星空贴图 + 注视分区两项），不存自己的状态。
     *
     * @param preset 目标档位
     */
    data class ApplyGraphicsPreset(val preset: GraphicsPreset) : DebugCommand

    /** 读当前推导出来的画质预设（`preset` / `preset status`）。 */
    data object ShowGraphicsPreset : DebugCommand

    /**
     * 播放一次**逼近演示**（`galaxy approach [星系id] [倍率]`）。
     *
     * 为什么需要它：真实逼近要求"船头转进 2° 锥 → 对齐 → 充能 → 逐档跃迁 → 10 s 窗口"，
     * 而模拟器的空间面板与头姿都拖不动（KB C13 / C34）—— 六段边界与"模型到底画出来没有"
     * 就永远进不了窗口期，只能靠肉眼等运气。
     *
     * 演示用的是**同一套** [com.spacetraveler.warp.WarpApproachTimeline] +
     * [com.spacetraveler.universe.adapter.WarpApproachRig]，只把时钟从跃迁窗口换成墙钟；
     * 也不提交换天（那是真抵达才该发生的事）。
     *
     * @param galaxyId 要贴脸的星系 id；`null` = 借当前锁定目标的星系，再没有就用占位 id
     * @param speed 时钟倍率：`1.0` = 真实 10 s，`0.5` = 放慢一倍便于逐段截图
     */
    data class PlayGalaxyApproachDemo(val galaxyId: String?, val speed: Double) : DebugCommand

/** 停止逼近演示（`galaxy approach off`），立即隐藏模型并清掉白闪。 */
object StopGalaxyApproachDemo : DebugCommand

/**
 * 播放一次**星系离别演示**（`galaxy leave [星系id] [倍率]`）。
 *
 * 为什么需要它：真实离别要求"先把船开进星系内部，再跃迁出去（空中退出 / 落到团内虚空）"，
 * 而模拟器的空间面板拖不动（KB C13）—— 5 s 的退远表演与"模型到底缩到几个像素"
 * 就没法分开验。
 *
 * 演示驱动的是**同一套** [com.spacetraveler.warp.GalaxyDepartureTimeline] +
 * [com.spacetraveler.universe.adapter.GalaxyDepartureRig]，只把时钟换成倍率可控的帧累加，
 * 并把窗外切成虚空档（离别的画面就是"黑底上一颗退远的星系"）。
 *
 * @param galaxyId 要离别的那颗星系；`null` = 当前所在星系，再没有就用占位 id
 * @param speed 时钟倍率：`1.0` = 真实 5 s，`0.5` = 放慢一倍便于逐帧截图
 * @param holdSeconds 把表演时钟**钉在**某一秒（取证用：模拟器连续截图往往整段冻结，
 *   KB C20；`null` = 正常推进）
 */
data class PlayGalaxyDepartureDemo(
    val galaxyId: String?,
    val speed: Double,
    val holdSeconds: Double? = null,
) : DebugCommand

/** 停止离别演示（`galaxy leave off`），立即隐藏模型。 */
object StopGalaxyDepartureDemo : DebugCommand

/**
 * 打印「盘外边界」读数（`galaxy boundary status`）。
 *
 * 读的是组合根那个独立的 `GalacticOdometry`：星系 / 原始半径 / 边界半径 / 是否越界。
 * 它是需求 1b 的产品触发条件 —— 飞到 `1.30 × 盘半径` 之外就把层级退回团内虚空。
 */
data object ShowGalaxyBoundaryStatus : DebugCommand

/**
 * 立即按「飞出盘外」的规则清层级（`galaxy boundary cross`）。
 *
 * **调试用**：真的飞到盘外要几小时（跃迁档上限 4 ly/s，边界在 10–30 kpc），
 * 模拟器上没法等。这条指令不伪造半径读数，只是直接走产品入口
 * `FlightSession.crossGalaxyBoundary()` —— 它后面接的就是离别动画那条链路。
 */
data object CrossGalaxyBoundary : DebugCommand

/**
 * 只烘一次内部天图（`galaxy sky [星系id]`），不换天、不动场景。
 *
 * 为什么要它：天图烘焙平时只在**真实跃迁**的预取 / 换天路径里触发，而模拟器里
 * 走完一次真实跃迁要几十秒对齐 + 充能。这条指令把"烘焙"单独拎出来，
 * 用来验证新积分器的出图与耗时，不会把天球永久换掉。
 *
 * @param galaxyId 要烘的星系 id；`null` = 用一个固定的演示 id
 */
data class BakeGalaxySky(val galaxyId: String?) : DebugCommand

/**
 * 把某个星系的天图**当场判成烘不出来**（`sky fail [星系id]`），用来在模拟器上验失败分支。
 *
 * 为什么要它：[ProceduralSkyFallback] 的失败支路（改黑底）只有在 `GalaxySkyTextureCache`
 * 真的生成失败时才会走到，而生成失败要 OOM / 参数越界才发生 —— 模拟器上无法用普通操作触发。
 * 没有这条注入，"烘不出来不保留上一颗星系的天"就只能是 JVM 单测里的结论。
 *
 * **调试后门**：只改缓存里的失败标记，不碰产品路径；`null` = 用当前已应用的程序化星系。
 *
 * @param galaxyId 要判失败的程序化星系 id；`null` = 当前窗外那颗
 */
data class SkyBakeFail(val galaxyId: String?) : DebugCommand

/**
 * 打一行天球跟随状态（`sky follow status`）。
 *
 * 为什么要它：天球跟随只在**真实跃迁**里推进，而模拟器走完一次跃迁要几十秒。
 * 这条指令把"现在跟到哪、窗外是哪张桶、要不要重烘"直接读出来 —— 没有它，
 * 判断 `SKY-FOLLOW` 是否真的在动只能靠一整套跃迁的日志。
 *
 * 只读，不改任何状态。
 */
object ShowSkyFollowStatus : DebugCommand

/**
 * 当场把窗外切到**程序化档**（`sky procedural`），不等真实跃迁抵达。
 *
 * 与编译开关 `DEBUG_PROCEDURAL_SKY_DEMO` 走同一个函数（`runProceduralSkyDemo`），
 * 区别只是"什么时候触发"：开关在开局、指令在你想看的时候。
 * 为什么需要指令版：验天球跟随时要先有一个能飞的行星系 + 程序化窗外，
 * 走真实跃迁要几十秒且模拟器无法自动输入；改开关意味着每验一次重装一次。
 *
 * 不改飞行状态与落点，只改窗外（含闪光切换）。
 */
object ApplyProceduralSkyProbe : DebugCommand


    /**
     * 假设眼睛在**窗心沿法线偏移**某距离处，问每扇窗会判成哪一侧
     * （`porthole side back [米]` / `porthole side room [米]`）。
     *
     * 为什么需要它：模拟器的头位恒定在 `(0, 1.65, 0)` 且拖鼠标不改位置（KB C34），
     * 所以"走到墙外"这件事在模拟器上**做不到**。这条指令把假设眼位喂给与运行时
     * **同一个**判据函数（`viewedFromRoomSide`，含消抖），用真实窗面位姿算结论，
     * 于是"站到背面会不会换成玻璃"仍然可验，只是验的是判定而不是像素。
     *
     * 用"沿法线偏移"而不是绝对坐标：窗心在哪由房间扫描决定，每次都不一样，
     * 绝对坐标没法预置，偏移量可以。
     *
     * @param normalOffsetM 沿窗面法线的偏移（米）：**正 = 往房间里**，负 = 往房间外
     */
    data class PortholeSideProbe(val normalOffsetM: Float) : DebugCommand

    /**
     * 假设眼睛在某个绝对点，问每扇窗会判成哪一侧（`porthole side <x> <y> <z>`）。
     *
     * 给"我知道自己想去哪儿"的场合用（例如按 `porthole side` 读数里的窗心坐标手算一个点）。
     *
     * @param xM 假设眼位 Stage `+X`（米，右）
     * @param yM 假设眼位 Stage `+Y`（米，上）
     * @param zM 假设眼位 Stage `+Z`（米，后；正前方是 −Z）
     */
    data class PortholeSideProbeAt(val xM: Float, val yM: Float, val zM: Float) : DebugCommand

    /**
     * 强制所有舷窗按某一侧渲染（`porthole force <auto|room|back>`，**调试用**）。
     *
     * 模拟器的头位挪不动（KB C34），"走到墙外"这条分支在模拟器上永远走不到；
     * 这条指令直接跑那条分支（关 Portal + 窗面换玻璃材质），用日志与回读确认
     * "不再是黑片、Portal 已关闭、窗面换成了玻璃"。**它不能替代真机从墙外看进房间的验收。**
     *
     * @param fromRoom `true` = 一律按房间侧（Portal 星空）；`false` = 一律按背面（透明玻璃）；
     *   `null` = 恢复按眼位自动判定
     */
    data class ForcePortholeSide(val fromRoom: Boolean?) : DebugCommand

    /**
     * 打一行「活跃度分级」读数（`render tier status`）。
     *
     * 读数包含：判为活跃的夹角上限（半 FOV + R + 立体余量）、当前是强制档还是自动、
     * 每扇窗的档位与夹角。模拟器头位能拖鼠标改朝向（KB C34），所以转过头就能看到
     * C 档切换 —— 这是验证「视锥 + R 度外停渲染」**判定**的最直接手段。
     */
    data object RenderTierStatus : DebugCommand

    /**
     * 强制所有窗按某一档渲染（`render tier force <a|b|c|auto>`，**调试用**）。
     *
     * 为什么需要它：模拟器里窗的位置是房间扫描决定的，未必正好落在 69° 之外；
     * 强制 C 档让「关 Portal + 换玻璃 + 停星尘重烘 + 停跟眼」这条路径
     * 在模拟器上也能被真正跑一遍。它验的是**代码路径与读数**，
     * 不能替代真机上「转过头看不出跳变」的观感验收。
     *
     * @param tier 目标档位；`null` = 恢复按头朝向自动判
     */
    data class ForceWindowActivityTier(val tier: WindowActivityTier?) : DebugCommand

    /**
     * 让**下一帧**的眼位按"不可信"上报（`render trust drop`，**调试用**），或取消该设置
     * （`render trust ok`）。
     *
     * 为什么需要它：眼位不可信在模拟器上**造不出来** —— 模拟器的头姿一直有效，
     * 所以"单帧毛刺 → 分级停用 → 防抖恢复"这条路径只能靠人工注入。
     * 只作用于下一帧，正好复现真机上最坏的那种"偶发单帧丢失"：
     * 若防抖写反（恢复也立即生效），分级会在两帧内停用再启用，
     * 每次恢复都会重烘 6 份星尘；读数里能直接看到 `眼位=恢复防抖中` 这一段。
     *
     * 它验的是**代码路径与读数**，不能替代真机上"毛刺不引起可见闪动"的观感验收。
     */
    data object DropEyeTrustSample : DebugCommand

    /** 取消 [DropEyeTrustSample] 留下的单帧标记（`render trust ok`）。 */
    data object ClearEyeTrustDrop : DebugCommand

    /**
     * 打一行**渲染分级**读数（`render tiers`）。
     *
     * 与 [RenderGazeStatus] 不是一件事：那个是舷窗活跃度档（A/B/C），
     * 这个是七档渲染目标分级 + 分级装载队列。读数包含模式、主 / 次 / 背景数、
     * 队列状态与帧预算 —— 判"是不是分级在起作用"只看这一行。
     */
    data object RenderTiersStatus : DebugCommand

    /**
     * 打开 / 关闭**渲染分级**（`render tiers on|off`，迁移开关，评审 R18）。
     *
     * @param enabled `true` = 新分级生效；`false` = 完整退回按角径单一判定的旧实现
     */
    data class SetRenderTiers(val enabled: Boolean) : DebugCommand

    /**
     * 打一行注视分区读数（`render gaze`）。
     *
     * 读数包含：注视分区开关 / 半角 / 是否拿到眼动数据 / **平滑后**的注视方向 /
     * 每扇窗的档位与夹角。方向与夹角同时给出来，才能分清"档位不对"是方向错还是阈值错。
     */
    data object RenderGazeStatus : DebugCommand

    /**
     * 打开 / 关闭注视分区（`render gaze on|off`，**调试用**）。
     *
     * 走的是平板设置的同一条写路径（`FoveationSettings`），不是旁路开关 ——
     * 这样"调试能改、界面不能改"这类两套状态的问题不会出现。
     *
     * @param enabled `true` = 按注视方向分 A/B 档
     */
    data class SetGazePartition(val enabled: Boolean) : DebugCommand

    /**
     * 改注视区半角（`render gaze <半角>`，**调试用**）。
     *
     * 半角 = 全角的一半（P/2）。改小 → B 档范围变大（更容易看到降档效果）；
     * 改大 → 接近"不做注视分区"。`FoveationSettings` 会吸附到 0.5° 网格并钳制。
     *
     * @param degrees 目标半角（度）
     */
    data class SetGazeHalfAngle(val degrees: Float) : DebugCommand

    /**
     * 打开 / 关闭「开启虚拟天体」（`virtual on|off`，**调试用**），无参数 = 打一行读数。
     *
     * ## 为什么需要它
     *
     * 「开启虚拟天体」决定**停靠层级**：开着时团 / 星系一定展开出成员，抵达只是航点；
     * 关掉之后才可能停在团 / 星系本身（`WarpDescent.isDockingTerminal`）。
     * 而切换入口只在**平板设置页**，模拟器的空间面板收不到注入事件（KB C13），
     * 于是"60° 停靠构图"这条路径在模拟器上根本走不到 —— 除非先在这里拨一下。
     *
     * 走的是 [com.spacetraveler.settings.UniverseDataSettings.setVirtualBodiesEnabled]
     * 这**同一条写路径**（会写进偏好文件），不是旁路开关；切换只影响下一段锁定 / 跃迁，
     * 已停靠的位置不变（与产品口径一致）。
     *
     * @param enabled `true` = 允许生成物进入目标链；`false` = 只用真实数据（可停在团 / 星系）；
     *   `null` = 只读，不改
     */
    data class SetVirtualBodies(val enabled: Boolean?) : DebugCommand

    /**
     * 打一份**当前场景物体类别与分布**读数（`scene objects`）。
     *
     * ## 它回答什么
     *
     * 容器里**实际存在**哪些类别的实体（网格 / 粒子 / 灯光 / 传送门 / 音频……）、每类多少个、
     * 可见多少个、离眼位最近多远、落在哪几个方位扇区与哪段仰角、以及每类里出现最多的名字。
     * 排查"画面上少了东西"时先用它确认"那个东西到底有没有被实例化"，
     * 再去查它的材质 / 可见性 / 资源 —— 这一步能把问题空间砍掉一半。
     *
     * 只读，不改任何实体。
     */
    data object SceneObjectsStatus : DebugCommand

    /**
     * 开关**按类别打印已实例化物体状态**的周期日志（`scene objects log on|off|<秒>`）。
     *
     * ## 依赖关系（用户口径）
     *
     * 它**依赖** [SceneObjectsStatus] 的分类结果：日志里出现的类别就是 `scene objects`
     * 数出来的那些，**场景里没有实例化的类别一行都不打**。所以"天空没云"这类问题
     * 只需看日志里有没有"粒子"那一项，不必逐帧截图。
     *
     * @param enabled `true` = 开；`false` = 关；`null` = 只读当前状态
     * @param intervalSeconds 打印间隔（秒）；`null` = 沿用当前值（首次默认 2 s）。
     *   下限见 [SCENE_LOG_MIN_INTERVAL_SECONDS]：再快的日志在读的时候反而看不出趋势。
     */
    data class SetSceneObjectLog(val enabled: Boolean?, val intervalSeconds: Float? = null) : DebugCommand

    /** 打一行舱内平行光读数（方向 / 强度 / 颜色 / 是否跟随恒星）。 */
    data object LightStatus : DebugCommand

    /**
     * 直接设舱内平行光的强度（`light intensity <0..200000>` / `light intensity auto`）。
     *
     * ## 为什么需要它
     *
     * 产品值来自 `SystemLightModel.intensityOf`（光度 / 距离），而"这盏灯到底多亮才像
     * 星光"只能靠看截图定。模拟器上每调一次都要重编重装的话，标定要花掉一小时；
     * 这条指令把标定变成"发一条、拍一张"。
     *
     * 单位是引擎的**物理级光度**，不是 0–1 的相对亮度（官方示例用 2000f 打光，
     * 本项目 1 AU 的产品值也是 3000）—— 详见 `SystemLightModel.MAX_INTENSITY` 的注释。
     *
     * @param intensity 强度（引擎光度单位）；`null` = 回到按光度 / 距离自动算
     */
    data class SetSystemLightIntensity(val intensity: Float?) : DebugCommand

    /**
     * 把平行光的方向固定到某个天球方向（`light dir <方位°> <仰角°>`），或恢复跟随恒星。
     *
     * 两个用途：
     * 1. 标定 `DirectionalLightComponent` 的**方向轴向**（局部 +Z 还是 −Z 是照射方向）：
     *    用 `light dir 0 0` 与 `light dir 180 0` 两张截图看窗框哪一侧变亮；
     * 2. 拍"有侧光"的舱内截图，验证 PBR 窗框/玻璃在真实光照下的观感。
     *
     * @param azimuthDegrees 方位角（度，0 = Stage 正前方、+90 = 右手边）；`null` = 跟随恒星
     * @param elevationDegrees 仰角（度，正 = 上）；[azimuthDegrees] 为 `null` 时忽略
     */
    data class SetSystemLightDirection(
        val azimuthDegrees: Float?,
        val elevationDegrees: Float?,
    ) : DebugCommand

    /**
     * 打一份**本进程资源读数**（`res`）。
     *
     * 为什么需要它：模拟器上 `dumpsys gfxinfo` 对空间应用是 0 帧 + 4950 ms（KB C43），
     * 宿主机侧只能拿到整机数字、分不清是不是应用吃的。这条读数来自应用内每秒一次的
     * `/proc` + `Debug.MemoryInfo` 采样，口径见 `debug/perf/ProcessResourceMonitor`：
     * CPU（单核 / 整机 + 热线程）、内存（PSS / RSS / 图形）、帧统计、GPU（有厂商节点时）。
     */
    data object ResourceStatus : DebugCommand

    /** 清空资源监视器的峰值与帧统计（`res reset`），从零开始统计一段新的负载。 */
    data object ResetResourcePeaks : DebugCommand

    /**
     * 把**红移 / 蓝移水幕**相对船头翻 180°（`shear curtain flip|normal`，**调试用**）。
     *
     * ## 为什么需要它
     *
     * 水幕的"前蓝 / 后红"是按**航向**分的：蓝色一片扣在船头 15° 锥里、红色扣在船尾。
     * 舷窗是房间里的固定物，而飞船转向时整片星空会跟着转（`skyRotation`），
     * 于是**模拟器这间房里唯一那扇窗永远朝着航向看** —— 背后那片红幕没有窗口能看见。
     *
     * 这条指令把水幕的朝向整体翻 180°，让同一扇窗看见红幕，用来核对
     * "红色那半片是不是也按 `(1−t²)` 淡出、边缘是不是也破碎"。
     * **它验的是遮挡关系与色表，不能替代真机上"掉头看船尾"的观感验收。**
     *
     * @param flipped `true` = 翻转（船尾那片红幕转到船头方向）；`false` = 恢复常态
     */
    data class SetShearCurtainFlip(val flipped: Boolean) : DebugCommand

    /**
     * 只把**水幕**按某一档画（`shear tier <档位名|auto>`，**调试用**）。
     *
     * ## 为什么不能直接用 `tier`
     *
     * `tier` 改的是真实档位，而跃迁途中档位由速度带决定：实测强制写 `jump_observable`
     * 之后**下一个状态回读就已经退回 `jump_intergalactic`**（档位控制器按速度带重算）。
     * 于是"档越高、边缘越破碎"这条观感在模拟器上根本没法 A/B。
     *
     * 这条指令只覆盖**画水幕用的那个档位**（`WarpRedshiftCurtain.build(tier = ...)`），
     * 不动飞行状态、不动速度、不动真实档位。所以可以停在同一个姿态、同一段星空下，
     * 逐档连拍比较破碎幅度与泼洒长度。
     *
     * @param tier 覆盖用的档位；`null` = 用真实档位（`auto`）
     */
    data class SetShearCurtainTier(val tier: ThrottleTier?) : DebugCommand

    /**
     * 出舱（`egress`）：从舱内 T3 贴地带切到**地表 Stage**（`StageStyle.Full`）。
     *
     * ## 它做什么 / 不做什么
     *
     * 只**发起**一次出舱请求：组合根把本帧的 `SurfaceHandover` 交给 `EgressHandoverLatch`，
     * 再由 Compose 侧执行 `closeStage()` → `openStage(SURFACE_STAGE_ID, Full)`。
     * 不传送、不改船位、不伪造"已经在外面" —— 与 `.cursor/rules/first-principles.mdc` §四
     * 的"自动驾驶不得摆位"同一条纪律。
     *
     * 前置条件由产品路径自己判（必须在 T3 贴地带、交接单自洽），不满足时回执说明缺什么。
     * 存在这条指令的唯一理由：模拟器点不到 3D 舱门，而出舱过渡必须在模拟器上可复现。
     */
    data object EgressToSurface : DebugCommand

    /**
     * 回舱（`board`）：从地表 Stage 切回舱内 Stage（`Mixed`）。
     *
     * 与 [EgressToSurface] 对称：只发起切换请求，座舱重新装配由舱内组合根负责。
     * 玩家没动过，所以不需要任何坐标运算（`docs/design/egress.md` §6）。
     */
    data object BoardShip : DebugCommand

    /**
     * 地表世界的**图层名**（`surface world <层> <on|off>` 用）。
     *
     * 只在出舱后的地表 Stage 生效：那里没有 `PortholeEditorHost`，六层（地形 / 天空穹顶 /
     * 云 / 飞船 / 落点指示器 / 太阳平行光）叠在一起，取证时必须能逐层关掉才知道
     * "这一片白到底是哪一层画的"（`emulator-screenshot` §3 的 A/B 纪律）。
     */
    enum class SurfaceWorldLayer {
        /** 流式地形块（`TerrainSurfaceRig` 的整片地表）。 */
        TERRAIN,

        /** 地面天空穹顶（大气散射那一层，地平线就是它的颜色）。 */
        SKY_DOME,

        /** 云（穹顶 + 云团粒子两层一起）。 */
        CLOUD,

        /** 飞船整机（含接引光柱与出舱口光环）。 */
        SHIP,

        /**
         * 落点指示器（全息移动的弧 + 落点圈）。
         *
         * 单独一层是为了 A/B：弧很细（几十个像素宽），不关图层就分不清"画面变化"
         * 是弧在动还是地形 / 云在流式刷新。
         */
        INDICATOR,

        /**
         * 太阳平行光（地表 Stage 唯一的方向光）。
         *
         * 单独一层是为了回答"这块暗是**没有光**还是**光没照到**"：关掉它
         * 机腹 / 船身背光面会整体变暗（只剩自发光），而开着的截图能看出亮面朝向太阳。
         * 它不影响地形（地形走自己的着色器），只影响 PBR 实体（飞船整机）。
         */
        SUNLIGHT,

        /**
         * 环境光 / IBL（天空半球 + 地面反弹，`StageEnvironmentLightingComponent`）。
         *
         * 与 [SUNLIGHT] 是两条通道，回答的是**另一类**问题：太阳平行光照不到的面
         * （机腹、背光面、夜侧）由它给一个基础亮度。单独一层是为了 A/B 取证
         * "这块暗到底是缺直射光还是缺环境光" —— 只关太阳时机腹不变，就说明方向光
         * 对它没有贡献（2026-11-24 实测：机腹 `10.5/255` 在开关太阳时逐像素相同）。
         */
        AMBIENT,

        /**
         * 空气透视层（`AirDomeMesh`：云前面那段空气，见 `AerialPerspective`）。
         *
         * 单独一层是为了**证明这一层在空白天区上是恒等的**：`air on` / `air off` 在
         * 没有云的方向上必须逐像素相同（代数恒等），只有远云方向才允许有差。
         * 没有这个开关，就只能连带云层一起开关，把两件事混成一个差值。
         */
        AIR,
    }

    /** 读一行地表世界读数（地形块数 / 眼高 / 遮罩阶段 / 图层开关 / 锚点）。 */
    data object SurfaceWorldStatus : DebugCommand

    /**
     * 显隐地表世界的某一层（取证 A/B 用）。
     *
     * @property layer 哪一层
     * @property visible `true` = 显示
     */
    data class SetSurfaceWorldLayer(
        val layer: SurfaceWorldLayer,
        val visible: Boolean,
    ) : DebugCommand

    /**
     * 地表贴地影子的开关 / 浓度（`surface world shadow on|off|strength <f>`）。
     *
     * ## 为什么与 [SetSurfaceWorldLayer] 分开
     *
     * 影子是"两块贴地面片"（人偶 + 飞船），不是一条渲染图层；它还有第二个可调量
     * （浓度系数）。塞进图层枚举会让 `surface world <层> on|off` 的语法多一种特例，
     * 而取证要的恰恰是"语法只有一种解释"。
     *
     * 默认值都为 `null` = 该项不改（只改另一项）。
     *
     * @property visible `true` = 画、`false` = 隐藏；`null` = 不改
     * @property strength 浓度系数（0–2，产品值 1）；`null` = 不改
     * @property probeTint 影子顶点写成品红（取证：判"几何有没有进渲染"）；`null` = 不改
     */
    data class SetGroundShadow(
        val visible: Boolean? = null,
        val strength: Float? = null,
        val probeTint: Boolean? = null,
    ) : DebugCommand

    /**
     * 改环境光的强度指数（`surface world env exponent <f>`）。
     *
     * 平台没有文档说明 `StageEnvironmentLightingComponent` 的 `intensityExponent` 语义，
     * 只能用"同一场景换一个值、逐像素求差"来标定。用途是**标定与调光**，
     * 不是产品开关：产品值仍由 `SurfaceAmbientLightModel.INTENSITY_EXPONENT` 决定。
     *
     * @property exponent 交给平台的强度指数（解析层限制 0…8，超出拒绝）
     */
    data class SetSurfaceAmbientExponent(val exponent: Float) : DebugCommand

    /**
     * 改环境光下半球的**地面反弹份额**（`surface world env bounce <0…1>`）。
     *
     * 为什么要这个入口：机腹法线朝下、理论上只吃下半球，但 2026-11-24 实测机腹的增益
     * 集中在蓝通道（红 `+0.4` / 蓝 `+8.6`），更像是上半球天空色渗进漫反射卷积。
     * 判断"下半球到底有没有在起作用"的唯一办法就是把这一半设成 0 再拍同一组；
     * 做成运行时参数是为了**一次编译扫一串值**，而不是每个值重编译一次。
     *
     * 用途是**分离归属 / 标定**，不是产品开关：产品值仍由
     * `SurfaceAmbientLightModel.GROUND_BOUNCE_SHARE`（0.22）决定，Stage 重建后回到产品值。
     *
     * @property share 下半球辐照占地平线色的份额（解析层限制 0…1，超出拒绝）
     */
    data class SetSurfaceAmbientGroundBounce(val share: Float) : DebugCommand

    /**
     * 地表移动：按"推杆到 [distanceM]"画一次落点指示器（`avatar aim <米>`）。
     *
     * 固定输入而不是伪造状态：推杆量由 [com.spacetraveler.locomotion.Holoport.stickMagnitudeFor]
     * 反算，落点仍由产品路径的 `Holoport.resolveAim` 沿地形采样得出 ——
     * 与 `.cursor/rules/first-principles.mdc` §四"自动驾驶不得摆位"同一条纪律。
     *
     * @property distanceM 期望水平距离（米，0…8；超出由解算层夹取）
     */
    data class AvatarAim(val distanceM: Double) : DebugCommand

    /**
     * 地表移动：设置**摇杆读数**（`avatar stick <0…1> [yaw°]`），下一帧起走产品路径。
     *
     * 与 [AvatarAim] 的区别：那条只画一次弧（探针），这条是**持续的输入**——
     * 形象会朝落点走、推杆变化会重锚、`stick 0` 会触发世界平移（`avatar align`）。
     * 唯一伪造的是摇杆这个量本身，落点 / 行走 / 对齐仍由 `HoloportDriver` 按设计算。
     *
     * @property magnitude 推杆量（0…1；≤ 死区视为松杆）
     * @property yawDegrees 推杆方位覆盖（度，绕 +Y）；`null` = 用头部偏航（产品口径）
     */
    data class AvatarStick(val magnitude: Float, val yawDegrees: Float? = null) : DebugCommand

    /**
     * 地表移动：**调试虚拟位移**（`avatar travel <米> [yaw°]`）。
     *
     * ## 为什么不是产品功能
     *
     * 平台的全景边界是沉浸空间约 1.5 m 的**物理球**（官方 `space-status`：走出球外，
     * 系统切透视 + 显示应用入口），应用无法取消。所以"走出飞船之外取证"只能让**世界动**：
     * 与松杆对齐同一个平移实现，只是距离由指令给。
     *
     * 跳过行走过程（调试摆位），但落点仍要走地形采样、竖直仍接高度场；
     * 只接调试通道，不得被产品路径复用（`first-principles.mdc` §四）。
     *
     * @property distanceM 前进距离（米，> 0；单次上限见解析器 [AVATAR_TRAVEL_MAX_M]）
     * @property yawDegrees 世界方位（度，0 = Stage 正前方、+90 = 右手边）；`null` = 头部偏航
     */
    data class AvatarTravel(
        val distanceM: Double,
        val yawDegrees: Float? = null,
    ) : DebugCommand

    /**
     * 地表移动：把推杆量交回**右手柄摇杆**（`avatar stick live`）。
     *
     * 与 [AvatarStick] 配对：`avatar stick` 会切到调试通道，之后产品输入不再生效；
     * 这条把来源切回去，避免"验完调试忘了交回、真机上推杆没反应"。
     */
    data object AvatarStickLive : DebugCommand

    /**
     * 地表移动：形象**随身隐形光源**的开关（`avatar lamp on|off`）。
     *
     * 这盏灯挂在形象容器下、没有网格，第一人称（身体隐藏）时照常亮：
     * 它替代的是"把全局地面反弹抬得很高"那条做法（2026-11-24 用户反馈）。
     */
    data class SetAvatarLampVisible(val visible: Boolean) : DebugCommand

    /**
     * 地表移动：随身光源的强度（`avatar lamp intensity <f>`，原生量纲）。
     *
     * 平台没有该字段的单位文档，只能现场扫值；范围由
     * [com.spacetraveler.avatar.AvatarLamp.clampIntensity] 夹到 `0…2000`。
     *
     * @property intensity 期望强度（0 = 关灯）
     */
    data class SetAvatarLampIntensity(val intensity: Float) : DebugCommand

    /**
     * 地表移动：请求一次跳跃（`avatar jump`）。
     *
     * 与 `avatar stick` 同一条纪律：只伪造**输入**（按下跳跃键），
     * "能不能跳 / 跳多久 / 落地回哪一档"仍由 `AvatarMotion` 状态机决定。
     */
    data object AvatarJump : DebugCommand

    /** 地表移动：形象本体显隐（`avatar body on|off`，第三人称 A/B 取证用）。 */
    data class SetAvatarBodyVisible(val visible: Boolean) : DebugCommand

    /** 地表移动：收起落点指示器（`avatar aim clear`，相当于松杆）。 */
    data object ClearAvatarAim : DebugCommand

    /** 地表移动：读一行读数（`avatar status`）。 */
    data object AvatarStatus : DebugCommand

    /**
     * 地表移动：**骨架关节可写性探针**（`avatar probe`，`avatar-and-locomotion.md` §7 的 V1）。
     *
     * 只做一次"写一根骨 → 立刻读回 → 还原"，用来决定手势走 IK 还是预烘焙片段；
     * 不改产品状态、不播片段、不影响后续帧的姿态。
     */
    data object AvatarJointProbe : DebugCommand

    /**
     * 地表移动：读**跨帧关节保持探针**的结论（`avatar probe report`）。
     *
     * `avatar probe` 布下探针后要跨约 2 s 的帧窗口才能回答"写进去的关节姿态会不会被动画系统
     * 下一帧盖掉"——这条只读结果，不触发新的写入。
     */
    data object AvatarJointProbeReport : DebugCommand

    /**
     * 地表移动：布下**指定骨 / 指定角度**的跨帧保持探针（`avatar probe hold <骨> <度>`）。
     *
     * 为什么允许换骨和角度：默认的左手 30° 适合数值判据，但"写进去能不能**出画**"要第三人称
     * 看一具会走的形象 —— 那个判据需要一根肉眼明显的骨（头 / 脊椎）和大角度。
     *
     * @property boneName 目标骨节点名（VRM 口径，如 `J_Bip_C_Head`）
     * @property yawDegrees 绕 +Y 的偏航（度）
     */
    data class AvatarJointHold(val boneName: String, val yawDegrees: Float) : DebugCommand
}

/**
 * `log` 指令的四个动作。
 *
 * @property token 指令文本里接受的英文词（也用于 `describe()` 回显）
 */
enum class TraceLogAction(val token: String) {

    /** 打开追踪通道：之后开始输出会话日志并累计计数。 */
    ON("on"),

    /** 关闭追踪通道：关闭前先吐一行汇总。 */
    OFF("off"),

    /** 只读状态：开关 / 会话时长 / 非零计数。 */
    STATUS("status"),

    /** 清空计数（不改开关）。 */
    RESET("reset"),
}

/**
 * 平板上能被"点"到的应用入口。
 *
 * 单独定义而不是直接复用 `TabletRoute`：那是界面层的状态对象，
 * 调试指令是纯数据（不 import Compose），两边各自演进、在组合根里映射一次。
 */
enum class TabletAppTarget {

    /** 主屏（应用图标网格）。 */
    HOME,

    /** 驾驶台（档位 / 推力杆 / 轮盘 / 全停）。 */
    FLIGHT,

    /** 导航（本系天体列表，点一行锁定）。 */
    NAVIGATION,

    /** 舷窗编辑应用。 */
    PORTHOLE,

    /** 系统设置（星空画质）。 */
    SETTINGS,

    /**
     * 操作说明页。
     *
     * 它不是主屏图标：产品路径是「设置 → 操作说明」，这里单列一条是为了
     * 模拟器上能直达（设置页按钮点不到，KB C13）并验「返回退到设置」。
     */
    HELP,
}

/**
 * [DebugCommand.Face] 可以对准的目标。
 *
 * 三个目标都换成"天球方向"之后再构造 `A`：`A·(−Z) = 该方向` ⇒ 目标落在**天球**正前方
 * （姿态 `aligning(FORWARD, 天球方向)`）。
 *
 * 注意它不等于"目标落在窗外正中"：窗内画面由 `R` 决定，`R·c = Δ·(−Z)`（ADR-0015 §2.5）。
 * 只有 `Δ = I` 时两者重合；抓握转过模型之后，"对准"与"落在窗心"就差一个 `Δ`。
 */
enum class FaceTarget {

    /** 本系中心天体（到站时的船头方向）。 */
    CENTER_BODY,

    /** 窗外天体列表里的一颗（0 = 中心天体，1 起是行星）。 */
    BODY,

    /** 逃逸锥轴：背离最近天体的方向。干扰范围外没有锥，退化为"背对主星"。 */
    ESCAPE_AXIS,
}

/**
 * 日志用的一行描述。
 *
 * 单独写而不依赖 `toString()`：`data class` 的默认输出带包名与全限定类名，
 * 日志里读不出来；指令又是按文本下发的，回显成同一种写法最省事。
 *
 * 数值一律 `Locale.US`：日志要能被脚本 grep（`%.2f` 在部分区域设置下会输出逗号小数点）。
 */
fun DebugCommand.describe(): String =
    when (this) {
        is DebugCommand.PlaceNearPlanet ->
            String.format(Locale.US, "planet 半角=%.2f° 行星球=%s", halfAngleDegrees, planetIndex)
        is DebugCommand.PlaceAtSurface ->
            String.format(
                Locale.US,
                "land 高度=%.1fm 行星序=%s%s",
                altitudeM,
                planetIndex,
                if (latitudeDeg != null && longitudeDeg != null) {
                    String.format(Locale.US, " 落点=%.3f°,%.3f°", latitudeDeg, longitudeDeg)
                } else {
                    " 落点=默认"
                },
            )
        is DebugCommand.SetSunPhase ->
            phaseDegrees?.let { String.format(Locale.US, "sun phase %.0f°", it) } ?: "sun phase auto"
        is DebugCommand.SetTerrainRelief -> "relief $reliefId"
        is DebugCommand.SetTerrainReliefDepth ->
            scale?.let { String.format(Locale.US, "surface relief %.2f", it) } ?: "surface relief status"
        is DebugCommand.SetTerrainDetailTextureMix ->
            weight?.let { String.format(Locale.US, "surface texture %.2f", it) } ?: "surface texture status"
        is DebugCommand.SetTerrainDetailMacroStrength ->
            strength?.let { String.format(Locale.US, "surface macro %.2f", it) } ?: "surface macro status"
        is DebugCommand.SetTerrainPath -> "terrain path " + if (tiled) "tiled" else "ring"
        is DebugCommand.TerrainStatus -> "terrain status"
        is DebugCommand.SetCloudGpu -> "cloud gpu " + if (enabled) "on" else "off"
        is DebugCommand.SetCloudGpuDebug -> String.format(Locale.US, "cloud debug %.0f", mode)
        is DebugCommand.SetCloudCoverage ->
            coverage?.let { String.format(Locale.US, "cloud coverage %.2f", it) } ?: "cloud coverage off"
        is DebugCommand.SetCloudEvolutionFreeze ->
            when {
                !frozen -> "cloud freeze off"
                seconds != null -> String.format(Locale.US, "cloud freeze %.1f", seconds)
                else -> "cloud freeze on"
            }
        is DebugCommand.CloudStatus -> "cloud status"
        is DebugCommand.PlaceNearMoon ->
            String.format(Locale.US, "moon 半角=%.2f° 卫星序=%s", halfAngleDegrees, moonIndex)
        is DebugCommand.PlaceNearCenterBody ->
            String.format(Locale.US, "star 距离=%.5fAU", distanceAu)
        is DebugCommand.PlaceAtCenterBodySurface ->
            altitudeM?.let { String.format(Locale.US, "surface 离地=%.1fm", it) } ?: "nearstar"
        is DebugCommand.PlaceAtArrival ->
            String.format(Locale.US, "arrival 主星半角=%.2f°", halfAngleDegrees)
        DebugCommand.ArriveBlackHoleTest -> "bh 黑洞测试行星系"
        is DebugCommand.SetTier -> "tier ${tier.name}"
        is DebugCommand.LockTier -> "tier lock ${tier.name}"
        is DebugCommand.HoldTier -> "tier hold ${tier.name}"
        DebugCommand.ClearTierOverride -> "tier auto"
        DebugCommand.ShipOpsStatus -> "shipops status"
        is DebugCommand.ShipOpsTier -> "shipops tier ${tier.name}"
        DebugCommand.ShipOpsAbort -> "shipops abort"
        is DebugCommand.TargetFind -> "target find ${query}"
        is DebugCommand.TargetLock -> "target lock ${query}"
        is DebugCommand.TargetAngle -> "target angle ${query ?: "（当前锁定）"}"
        DebugCommand.SurfaceWhere -> "surface where"
        is DebugCommand.SurfaceAttitudeCommand -> String.format(
            Locale.US,
            "surface attitude 航向=%.1f° 俯仰=%.1f° 翻滚=%.1f°",
            headingDegrees,
            pitchDegrees,
            rollDegrees,
        )
        is DebugCommand.HoverSurface ->
            String.format(Locale.US, "landing hover %.1fm", altitudeM)
        is DebugCommand.WarpLock -> "warp lock ${targetId}"
        is DebugCommand.SetThrottleLever ->
            String.format(Locale.US, "lever %.2f", position)
        is DebugCommand.Turn ->
            String.format(
                Locale.US,
                "turn 偏航=%.1f° 俯仰=%.1f° 翻滚=%.1f°",
                yawDegrees,
                pitchDegrees,
                rollDegrees,
            )
        is DebugCommand.Face -> "face ${target.name} 下标=$bodyIndex"
        DebugCommand.Status -> "status"
        is DebugCommand.SetTraceLog -> "log ${action.token}"
        is DebugCommand.SetTraceChannels ->
            if (channels == null) "log all" else "log only ${channels.joinToString(separator = ",")}"
        DebugCommand.DiscAtlasStatus -> "disc atlas"
        is DebugCommand.SetHomePanelVisible -> "panel ${if (visible) "show" else "hide"}"
        is DebugCommand.SetTabletVisible -> "tablet ${if (visible) "show" else "hide"}"
        is DebugCommand.OpenTabletApp -> "tablet ${app.name.lowercase(Locale.US)}"
        is DebugCommand.ShowTabletPage ->
            "tablet page ${page.name.lowercase(Locale.US)}（${page.title}）"
        DebugCommand.TabletBack -> "tablet back"
        DebugCommand.TabletStop -> "tablet stop"
        is DebugCommand.TabletAxis ->
            String.format(Locale.US, "tablet axis ${axis.name}=%.2f", value)
        DebugCommand.TabletStatus -> "tablet status"
        is DebugCommand.SetHudVisible -> "hud ${if (visible) "show" else "hide"}"
        is DebugCommand.SetHudExpanded -> "hud ${if (expanded) "expand" else "collapse"}"
        is DebugCommand.SetHudAzimuth ->
            String.format(Locale.US, "hud azimuth %.0f", degrees)
        is DebugCommand.SetHudElevation ->
            String.format(Locale.US, "hud elevation %.0f", degrees)
        DebugCommand.HudToggle -> "hud toggle"
        is DebugCommand.SetHudPointerSource -> "hud pointer ${source.name.lowercase(Locale.US)}"
        is DebugCommand.SetHudRay ->
            if (azimuthDegrees == null) {
                "hud ray off"
            } else {
                String.format(
                    Locale.US,
                    "hud ray 方位=%.0f° 仰角=%.0f°",
                    azimuthDegrees,
                    elevationDegrees ?: 0f,
                )
            }
        DebugCommand.HudStatus -> "hud status"
        DebugCommand.ReleaseHudGrab -> "hud release"
        DebugCommand.LandingDiskStatus -> "hologram status"
        is DebugCommand.CenterLandingDisk ->
            "hologram ${if (centered) "center" else "default"}"
        DebugCommand.LandingModeStatus -> "landing status"
        DebugCommand.StartLanding -> "landing start"
        DebugCommand.CancelLanding -> "landing cancel"
        DebugCommand.TakeoffLanding -> "landing takeoff"
        DebugCommand.RouteStatus -> "route status"
        DebugCommand.StopRoute -> "route stop"
        is DebugCommand.StartRoute ->
            "route start 航点=${plan.waypointCount} 首个=${plan.waypointAt(0)?.bodyLabel ?: "—"}"
        DebugCommand.RouteDraftStatus -> "route draft"
        is DebugCommand.AddRouteWaypoint -> "route add $query"
        is DebugCommand.RemoveRouteWaypoint -> "route remove $number"
        DebugCommand.ClearRouteDraft -> "route clear"
        DebugCommand.StartDraftRoute -> "route start（草稿）"
        DebugCommand.NavStatus -> "nav status"
        is DebugCommand.SetNavLinesVisible ->
            when (visible) {
                true -> "nav lines on"
                false -> "nav lines off"
                null -> "nav lines auto"
            }
        is DebugCommand.LockSystemBody ->
            "nav lock ${bodyIndex}"
        DebugCommand.ProbeLockedBodyOrbit -> "nav orbit"
        DebugCommand.StarSeam -> "star seam"
        is DebugCommand.SetNavSphereRadius ->
            String.format(Locale.US, "nav radius %.2fm", radiusM)
        is DebugCommand.SetNavTargetVisibleRange ->
            String.format(Locale.US, "nav target visible %.1f°", halfAngleDegrees)
        is DebugCommand.SetNavTargetPreview -> "nav target preview ${if (active) "on" else "off"}"
        is DebugCommand.SetNavPortalMirror -> "nav portal ${if (enabled) "on" else "off"}"
        is DebugCommand.SetCloudDomeVisible -> "sky cloud ${if (visible) "on" else "off"}"
        is DebugCommand.SetCloudPuffsVisible -> "sky puffs ${if (visible) "on" else "off"}"
        is DebugCommand.SetAirDomeVisible -> "sky air ${if (visible) "on" else "off"}"
        is DebugCommand.SetNavAnchorVisible -> "nav anchor ${if (visible) "show" else "hide"}"
        is DebugCommand.PlaceNavAnchor ->
            String.format(Locale.US, "nav anchor place 前向=%s", forwardM?.let { "%.2fm".format(Locale.US, it) } ?: "默认")
        is DebugCommand.SetNavAnchorPosition ->
            String.format(Locale.US, "nav anchor pos (%.2f, %.2f, %.2f)", xM, yM, zM)
        is DebugCommand.SetNavAnchorRotation ->
            String.format(
                Locale.US,
                "nav anchor rot 方位=%.1f° 俯仰=%.1f° 滚转=%.1f°",
                azimuthDegrees,
                pitchDegrees,
                rollDegrees,
            )
        DebugCommand.GrabNavAnchor -> "nav anchor grab"
        DebugCommand.ReleaseNavAnchor -> "nav anchor release"
        is DebugCommand.AimNavReticleAtPoint ->
            String.format(Locale.US, "nav aim (%.2f, %.2f, %.2f)", xM, yM, zM)
        DebugCommand.AimNavReticleAtWindow -> "nav aim window"
        DebugCommand.FaceNavAnchorAtLargestWindow -> "nav face window"
        DebugCommand.PortholeSideStatus -> "porthole side"
        DebugCommand.PortholeListStatus -> "porthole list"
        DebugCommand.PortholeUndo -> "porthole undo"
        DebugCommand.PortholeRedo -> "porthole redo"
        is DebugCommand.PortholeStack -> "porthole stack $count"
        is DebugCommand.PortholeMove ->
            String.format(Locale.US, "porthole move #%d (%.3f, %.3f) m", id, deltaXM, deltaYM)
        is DebugCommand.PortholeAttach -> "porthole attach #$id $wallKind"
        is DebugCommand.PortholeDelete -> "porthole delete #$id"
        DebugCommand.PortholeSaveNow -> "porthole save"
        DebugCommand.PortholeClearSave -> "porthole clear"
        DebugCommand.RoomScanStatusLine -> "room status"
        DebugCommand.RoomSurfacesLine -> "room surfaces"
        DebugCommand.RoomScanRetry -> "room retry"
        DebugCommand.RoomScanUseDemo -> "room demo"
        DebugCommand.StarMapStatus -> "starmap status"
        is DebugCommand.SetStarMapLayerVisible ->
            "starmap layer $layer ${if (visible) "on" else "off"}"
        is DebugCommand.PlaceStarMap ->
            String.format(Locale.US, "starmap place (%.2f, %.2f, %.2f)", xM, yM, zM)
        is DebugCommand.SetStarMapViewRadius ->
            String.format(Locale.US, "starmap view %.4f", viewRadiusMpc)
        is DebugCommand.OrbitStarMap ->
            String.format(Locale.US, "starmap orbit (%.1f°, %.1f°)", deltaYawDegrees, deltaPitchDegrees)
        is DebugCommand.StarMapSearchQuery -> "starmap search $query"
        is DebugCommand.LockStarMapTarget -> "starmap lock $query"
        is DebugCommand.ToggleStarMapBookmark -> "starmap bookmark $idOrPgc"
        is DebugCommand.StarMapNavStatus ->
            if (clearHistory) "starmap history clear" else "starmap nav"
        is DebugCommand.SetGalaxyModelProbeVisible ->
            "galaxy model ${when (visible) { true -> "on"; false -> "off"; null -> "status" }}"
        is DebugCommand.ShiftGalaxyModelProbe -> String.format(
            Locale.US,
            "galaxy model shift dy=%.3f%s",
            deltaYM,
            if (deltaZM == null) "" else String.format(Locale.US, " dz=%.3f", deltaZM),
        )
        is DebugCommand.TunePlanetSurfaceProbe -> buildString {
            append("surface gpu")
            visible?.let { append(' ').append(if (it) "on" else "off") }
            product?.let { append(" product ").append(if (it) "on" else "off") }
            halo?.let { append(" halo ").append(if (it) "on" else "off") }
            debugMode?.let { append(" debug ").append(it) }
            preset?.let { append(" preset ").append(it) }
            if (visible == null && debugMode == null && preset == null && product == null && halo == null) {
                append(" status")
            }
        }
        is DebugCommand.TuneGalaxyDiskShader -> buildString {
            append("galaxy disk")
            blend?.let { append(" blend ").append(it) }
            debugMode?.let { append(" debug ").append(it) }
        }
        is DebugCommand.ShowGalaxyDistanceChart ->
            if (distancesM.isEmpty()) {
                "galaxy chart ${when (visible) { true -> "on"; false -> "off"; null -> "status" }}"
            } else {
                "galaxy chart " + distancesM.joinToString(" ") { formatChartDistance(it) }
            }
        is DebugCommand.ShowDepthPrecisionChart -> buildString {
            append("surface depth ")
            if (distanceM != null) append(formatChartDistance(distanceM))
            else append(when (visible) { true -> "on"; false -> "off"; null -> "status" })
            if (nearBehind == true) append(" behind")
            if (hostInRoom == true) append(" room")
            if (separationM != null) append(" sep ${"%.4g".format(Locale.US, separationM)}")
        }
        is DebugCommand.ShowMillimeterTier -> buildString {
            append("surface mm")
            distanceM?.let { append(" distance ").append("%.4g".format(Locale.US, it)) }
            incidenceCosine?.let { append(" cos ").append("%.4g".format(Locale.US, it)) }
            angularTexelRad?.let { append(" angle ").append("%.4g".format(Locale.US, it * 1_000.0)) }
            usedNormalOffsetMm?.let { append(" used ").append("%.4g".format(Locale.US, it)) }
            if (placementOnly) append(" gap")
        }
        is DebugCommand.ShowTerrainPinning -> buildString {
            append("surface pin")
            if (run) append(" run")
            hoverAltitudeM?.let { append(" alt ").append("%.4g".format(Locale.US, it)) }
            cruiseAltitudeM?.let { append(" cruise ").append("%.4g".format(Locale.US, it)) }
            framesPerPhase?.let { append(" frames ").append(it) }
            slotCapacity?.let { append(" slots ").append(it) }
        }
    is DebugCommand.SetTerrainHorizon ->
        if (elevationDeg == null) "horizon bake" else "horizon ${"%.1f".format(Locale.US, elevationDeg)}"
    DebugCommand.ShowTerrainHorizon -> "horizon"
    DebugCommand.RingStatus -> "ring"
    is DebugCommand.SetTabletTextScale -> "textscale ${scale.name.lowercase(Locale.US)}"
    DebugCommand.ShowTabletTextScale -> "textscale status"
    is DebugCommand.SetAppLanguage -> "locale ${language.name.lowercase(Locale.US)}"
    DebugCommand.ShowAppLanguage -> "locale status"
    is DebugCommand.SetHorizonRingVisible -> "ring horizon ${if (visible) "on" else "off"}"
    is DebugCommand.ApplyGraphicsPreset -> "preset ${preset.name.lowercase(Locale.US)}"
    DebugCommand.ShowGraphicsPreset -> "preset status"
    is DebugCommand.PlayGalaxyApproachDemo ->
        "galaxy approach ${galaxyId ?: "当前目标"} ${"%.2f".format(Locale.US, speed)}×"
    DebugCommand.StopGalaxyApproachDemo -> "galaxy approach off"
    is DebugCommand.PlayGalaxyDepartureDemo ->
        "galaxy leave ${galaxyId ?: "当前所在星系"} ${"%.2f".format(Locale.US, speed)}×"
    DebugCommand.StopGalaxyDepartureDemo -> "galaxy leave off"
    DebugCommand.ShowGalaxyBoundaryStatus -> "galaxy boundary status"
    DebugCommand.CrossGalaxyBoundary -> "galaxy boundary cross"
    is DebugCommand.BakeGalaxySky -> "galaxy sky ${galaxyId ?: "演示星系"}"
        DebugCommand.ShowSkyFollowStatus -> "sky follow status"
        DebugCommand.ApplyProceduralSkyProbe -> "sky procedural"
        is DebugCommand.SkyBakeFail -> "sky fail ${galaxyId ?: "当前"}"
        is DebugCommand.PortholeSideProbe ->
            "porthole side 沿法线 ${"%.2f".format(normalOffsetM)} m（正=房间内，负=房间外）"
        is DebugCommand.PortholeSideProbeAt ->
            String.format(Locale.US, "porthole side (%.2f, %.2f, %.2f)", xM, yM, zM)
        is DebugCommand.ForcePortholeSide ->
            "porthole force ${when (fromRoom) { true -> "room"; false -> "back"; null -> "auto" }}"
        is DebugCommand.SetShearCurtainFlip ->
            "shear curtain ${if (flipped) "flip" else "normal"}"
        is DebugCommand.SetShearCurtainTier -> "shear tier ${tier?.name ?: "auto"}"
        DebugCommand.RenderTierStatus -> "render tier"
        is DebugCommand.ForceWindowActivityTier ->
            "render tier force ${tier?.name ?: "auto"}"
        DebugCommand.DropEyeTrustSample -> "render trust drop"
        DebugCommand.ClearEyeTrustDrop -> "render trust ok"
        DebugCommand.RenderGazeStatus -> "render gaze"
        DebugCommand.RenderTiersStatus -> "render tiers"
        is DebugCommand.SetRenderTiers -> "render tiers ${if (enabled) "on" else "off"}"
        is DebugCommand.SetGazePartition -> "render gaze ${if (enabled) "on" else "off"}"
        is DebugCommand.SetGazeHalfAngle -> String.format(Locale.US, "render gaze %.1f°", degrees)
        is DebugCommand.SetVirtualBodies ->
            "虚拟天体 ${when (enabled) { true -> "on"; false -> "off"; null -> "status" }}"
        DebugCommand.LightStatus -> "light status"
        is DebugCommand.SetSystemLightIntensity ->
            intensity?.let { String.format(Locale.US, "light intensity %.2f", it) } ?: "light intensity auto"
        is DebugCommand.SetSystemLightDirection ->
            if (azimuthDegrees == null) {
                "light dir auto"
            } else {
                String.format(
                    Locale.US,
                    "light dir 方位=%.0f° 仰角=%.0f°",
                    azimuthDegrees,
                    elevationDegrees ?: 0f,
                )
            }
        DebugCommand.ResourceStatus -> "res"
        DebugCommand.ResetResourcePeaks -> "res reset"
        DebugCommand.EgressToSurface -> "egress 出舱"
        DebugCommand.BoardShip -> "board 回舱"
        DebugCommand.SurfaceWorldStatus -> "surface world"
        is DebugCommand.SetSurfaceWorldLayer ->
            "surface world ${layer.name.lowercase()} ${if (visible) "on" else "off"}"
        is DebugCommand.SetGroundShadow ->
            buildString {
                append("surface world shadow")
                visible?.let { append(if (it) " on" else " off") }
                strength?.let { append(String.format(Locale.US, " strength %.2f", it)) }
            }
        is DebugCommand.SetSurfaceAmbientExponent ->
            String.format(Locale.US, "surface world env exponent %.2f", exponent)
        is DebugCommand.SetSurfaceAmbientGroundBounce ->
            String.format(Locale.US, "surface world env bounce %.2f", share)
        is DebugCommand.AvatarAim -> "avatar aim ${"%.2f".format(distanceM)}m"
        is DebugCommand.AvatarStick ->
            "avatar stick ${"%.2f".format(magnitude)}" +
                (yawDegrees?.let { " yaw=${"%.1f".format(it)}°" } ?: "")
        is DebugCommand.AvatarTravel ->
            "avatar travel ${"%.2f".format(distanceM)}m" +
                (yawDegrees?.let { " yaw=${"%.1f".format(it)}°" } ?: "")
        DebugCommand.AvatarStickLive -> "avatar stick live"
        is DebugCommand.SetAvatarLampVisible -> "avatar lamp ${if (visible) "on" else "off"}"
        is DebugCommand.SetAvatarLampIntensity ->
            String.format(Locale.US, "avatar lamp intensity %.1f", intensity)
        DebugCommand.ClearAvatarAim -> "avatar aim clear"
        DebugCommand.AvatarJump -> "avatar jump"
        is DebugCommand.SetAvatarBodyVisible -> "avatar body ${if (visible) "on" else "off"}"
        DebugCommand.AvatarStatus -> "avatar status"
        DebugCommand.AvatarJointProbe -> "avatar probe"
        DebugCommand.AvatarJointProbeReport -> "avatar probe report"
        is DebugCommand.AvatarJointHold ->
            "avatar probe hold ${boneName.substringAfterLast('_')} ${"%.0f".format(yawDegrees)}°"
        DebugCommand.SceneObjectsStatus -> "scene objects"
        is DebugCommand.SetSceneObjectLog ->
            when {
                enabled == null -> "scene objects log status"
                !enabled -> "scene objects log off"
                intervalSeconds != null ->
                    String.format(Locale.US, "scene objects log on %.1fs", intervalSeconds)
                else -> "scene objects log on"
            }
    }

/** `scene objects log` 允许的最短间隔（秒）：1 s 已接近人读日志的下限，再短只会淹掉别的通道。 */
internal const val SCENE_LOG_MIN_INTERVAL_SECONDS: Float = 1f

/** `scene objects log` 允许的最长间隔（秒）：60 s 足够看清趋势，又不至于一条都不打。 */
internal const val SCENE_LOG_MAX_INTERVAL_SECONDS: Float = 60f

/** `scene objects log` 首次打开时的默认间隔（秒）：2 s 对上"人眼扫一眼日志再抬头"的节奏。 */
internal const val SCENE_LOG_DEFAULT_INTERVAL_SECONDS: Float = 2f
