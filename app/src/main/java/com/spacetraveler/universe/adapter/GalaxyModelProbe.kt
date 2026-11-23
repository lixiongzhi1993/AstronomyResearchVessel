package com.spacetraveler.universe.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.galaxy.GalaxyBake
import com.spacetraveler.galaxy.GalaxyCloudBuilder
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.galaxyDiskPropertiesOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * P2 的一次性视觉探针：把 [GalaxyModelRig] 建出来的星系 3D 模型摆在眼睛正前方。
 *
 * ## 它验的是什么
 *
 * P2 的两件事只有在设备上才看得出来：
 *
 * 1. **建得出来** —— `MeshResource.createWithMeshModel` 接受"一个 mesh 里既有盘面四边形
 *    又有 6 k 个星点四边形"这种混合几何，且 `BlendingMode.ADD` + 不写深度能把它们叠出
 *    "底盘发光 + 星点发亮"的效果（JVM 只能验顶点数值，验不了渲染）。
 * 2. **对得上** —— 点云投影（`createGalaxyModelMeshModel`）与烘进底盘的相机倾角
 *    （`GalaxyBake.cameraFor` 的 `axisRatio`）是两条独立推导，必须**像素级重合**：
 *    盘面里的旋臂与星点云要落在同一处。错开时一眼就能看出来（星点浮在盘外）。
 *
 * ## 为什么按"贴脸距离"摆
 *
 * 盘面张角约 60°，铺满视野 —— 这是跃迁末尾"完全贴脸"那一帧的样子，
 * 也是这套几何**最容易被看穿**的观察距离（星点四边形的边长与底盘像素都放大到极限）。
 * **距离必须 < 房间进深**（实测 1.2 m 可用，5 m 会被真实墙网格挡住，见 `PROBE_DISTANCE_M`）。
 *
 * ## 开关
 *
 * `UniverseStage` 的 `GALAXY_MODEL_PROBE_ATTACHED`。验完把开关改回 `false`：
 * 建一件要 0.5–1.0 s（`createWithMeshModel`），不能留在产品路径上。
 */
suspend fun SpatialViewContent.runGalaxyModelProbe(
    eyeWorldM: Vector3,
    /**
     * 底盘走不走着色器（`true` = 不烘贴片）。
     *
     * 走这条路时 [measureBakeCost] 也不跑：烘底盘的耗时已经没有意义了，
     * 而这个探针会顺手烘 32²/64²/128² 三张，加起来十几秒。
     */
    useShaderDisk: Boolean = false,
) {
    Log.i(
        TAG_GALAXY_PROBE,
        "GALAXY-MODEL-PROBE: 开始（眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z})，" +
            "底盘=${if (useShaderDisk) "着色器（不烘贴片）" else "CPU 烘 128²" }）",
    )

    // 配方与底盘烘焙都是纯 CPU：放到后台线程，别把启动期的主线程占满
    val parameters = GalaxyParameters.milkyWay(PROBE_RECIPE_SEED)
    val plate = if (useShaderDisk) {
        null
    } else {
        withContext(Dispatchers.Default) {
            measureBakeCost(parameters)
            GalaxyBake.impostor(parameters, PROBE_PLATE_SIZE_PX, supersample = 1).plate
        }
    }

    val cloud = withContext(Dispatchers.Default) {
        GalaxyCloudBuilder.build(parameters).also {
            Log.i(TAG_GALAXY_PROBE, "GALAXY-MODEL-PROBE: 点云 ${it.stars.size} 星")
        }
    }

    val rig = GalaxyModelView(this, universeWorld = null, useShaderDisk = useShaderDisk)
    val report = rig.show(
        cloud = cloud,
        plate = plate,
        diskProperties = if (useShaderDisk) {
            galaxyDiskPropertiesOf(parameters, PROBE_AXIS_RATIO)
        } else {
            null
        },
        diskRadiusM = PROBE_DISK_RADIUS_M,
        axisRatio = PROBE_AXIS_RATIO,
    )
    if (report == null) {
        Log.w(TAG_GALAXY_PROBE, "GALAXY-MODEL-PROBE: 建件失败，画面里不会有模型（看上面那条 GALAXY-MODEL 警告）")
        return
    }
    // 交给调试指令 `galaxy model on|off`：同一进程里前后切显隐，两张截图只差模型本身
    galaxyModelProbe = rig
    galaxyModelProbeCenterM = Vector3(
        eyeWorldM.x,
        eyeWorldM.y + PROBE_EYE_HEIGHT_COMPENSATION_M,
        eyeWorldM.z - PROBE_DISTANCE_M,
    )
    // 摆在眼睛正前方（Stage 的 −Z 是眼睛默认朝向，与其它探针的摆法一致），盘面正对观察者
    rig.placeAt(
        centerM = galaxyModelProbeCenterM!!,
        towardViewerM = Vector3(0f, 0f, 1f),
    )
    Log.i(
        TAG_GALAXY_PROBE,
        "GALAXY-MODEL-PROBE: 已就位（中心=眼位 −Z ${PROBE_DISTANCE_M} m，" +
            "盘半径 ${PROBE_DISK_RADIUS_M} m，轴比 $PROBE_AXIS_RATIO，" +
            "盘面缺失=${rig.diskMissing}）→ " +
            "判据：旋臂里的星点必须落在底盘亮带上，不能浮在盘外",
    )
}

/**
 * 探针模型句柄：让调试指令 `galaxy model on|off` 能切它的显隐。
 *
 * ## 为什么允许一个模块级变量
 *
 * 模型由 `initial` 建一次、之后**不再重建**（一次建件 0.5–1.0 s），
 * 而指令来自另一条链路（调试端口 → `PortholeEditorHost`），中间没有可传参的路径。
 * 这是**调试探针专用**的句柄：产品路径没有它（`DEBUG_GALAXY_MODEL_PROBE = false` 时
 * [runGalaxyModelProbe] 根本不会被调用，这里永远是 null）。
 *
 * 不做通用注册表：只有一个探针，多一层抽象只会让"东西在哪"更难查。
 */
private var galaxyModelProbe: GalaxyModelView? = null

/** 模型中心（Stage 坐标，米）：状态行要能回答"它到底摆在哪"。 */
private var galaxyModelProbeCenterM: Vector3? = null

/**
 * `galaxy model [on|off]` 的处理：切显隐或打一行状态。
 *
 * @param visible `true` 显示、`false` 隐藏、`null` = 只读状态
 * @return 一行给人看的结果（探针没建时会说清原因）
 */
fun galaxyModelProbeLine(visible: Boolean?): String {
    val rig = galaxyModelProbe
        ?: return "GALAXY: 探针模型不存在（需要 DEBUG_GALAXY_MODEL_PROBE = true 并重启应用）"
    if (visible != null) {
        rig.setVisible(visible)
        Log.i(TAG_GALAXY_PROBE, "GALAXY-MODEL-PROBE: 显隐 -> ${if (visible) "显示" else "隐藏"}")
    }
    val center = galaxyModelProbeCenterM
    val where = if (center == null) "未摆位" else "(${center.x}, ${center.y}, ${center.z}) m"
    return "GALAXY: 模型已建（${rig.isBuilt}）中心=$where 距眼=${PROBE_DISTANCE_M} m 盘半径=${PROBE_DISK_RADIUS_M} m 轴比=$PROBE_AXIS_RATIO"
}

/**
 * `galaxy model shift <dy> [dz]` 的处理：把探针整体上/下、前/后挪，并重新摆位。
 *
 * ## 为什么需要运行期平移（2026-11-16 实测）
 *
 * 模拟器不提供头显位姿（KB C41），`currentEyePositionM()` 只能退回常量 `(0, 1.6, 0)`，
 * 而模拟器真实视点比这个常量高约 0.4 m（与 KB C51「按常量摆的家具整体下沉 0.39 m」同源）。
 * 结果："眼位 −Z 1.2 m" 摆出来的盘心落在画面下半部、直接出视野，看上去像"着色器没画盘"。
 *
 * 挪完不动常量、也不保存 —— 这条指令只用于**同进程取证**，验证完按实测值改
 * [PROBE_EYE_HEIGHT_COMPENSATION_M]。
 *
 * @param deltaYM 竖直平移（米，+ 向上）
 * @param deltaZM 前后平移（米，+ 朝观察者）
 * @return 一行给人看的结果（含平移后的中心）
 */
fun galaxyModelProbeShiftLine(deltaYM: Float, deltaZM: Float?): String {
    val rig = galaxyModelProbe
        ?: return "GALAXY: 探针模型不存在（需要 DEBUG_GALAXY_MODEL_PROBE = true 并重启应用）"
    val base = galaxyModelProbeCenterM
        ?: return "GALAXY: 探针还没摆位（等 `已就位` 日志）"
    val next = Vector3(base.x, base.y + deltaYM, base.z + (deltaZM ?: 0f))
    galaxyModelProbeCenterM = next
    rig.placeAt(centerM = next, towardViewerM = Vector3(0f, 0f, 1f))
    Log.i(
        TAG_GALAXY_PROBE,
        "GALAXY-MODEL-PROBE: 平移 dy=$deltaYM dz=${deltaZM ?: 0f} → 中心=(${next.x}, ${next.y}, ${next.z}) m",
    )
    return "GALAXY: 探针中心=(${next.x}, ${next.y}, ${next.z}) m"
}

/**
 * `galaxy disk [blend <add|opaque|alpha>] [debug <0-3>]` 的处理。
 *
 * 存在的理由只有一个：底盘第一次上机**完全没画出来**时，要能把"着色器算错"与
 * "混合把颜色乘没了"分开，而每试一档重装一次包要两分钟。参数走这条链路之后，
 * 同一进程里拨一档、截一张，A/B 只差这一档。
 *
 * @param blend 混合方式（`null` = 不动）
 * @param debugMode 着色器调试档（`null` = 不动）
 * @return 一行给人看的结果
 */
fun galaxyDiskDiagnosticsLine(blend: String?, debugMode: Float?): String {
    val rig = galaxyModelProbe
        ?: return "GALAXY: 探针模型不存在（需要 DEBUG_GALAXY_MODEL_PROBE = true 并重启应用）"
    val results = mutableListOf<String>()
    if (blend != null) {
        val written = rig.setDiskBlending(blend)
        results += if (written) "混合=$blend" else "混合=$blend（写失败：底盘不存在或不认得这个模式）"
    }
    if (debugMode != null) {
        val written = rig.setDiskDebugMode(debugMode)
        results += if (written) "debugMode=$debugMode" else "debugMode=$debugMode（写失败：底盘不存在）"
    }
    return if (results.isEmpty()) {
        "GALAXY: disk 需要参数（`blend add|opaque|alpha` 或 `debug 0-3`）"
    } else {
        "GALAXY: " + results.joinToString(" ")
    }
}

/**
 * 量出手上的设备**烘一张底盘要多久**，并打一行日志。
 *
 * ## 为什么要专门量（2026-11-15 模拟器实测）
 *
 * 256² 一张要 **79 426 ms**，而同一参数在 JVM 上只要 594 ms —— 差 130 倍。
 * 逼近时间线原打算"光斑遮挡期在后台烘海报图"，按这个数根本烘不完。
 * 所以每次动烘焙尺寸前先跑这一行，别凭 JVM 的数字做决策。
 *
 * 低成本档先量、贵的最后量：中途放弃时至少拿到曲线的低端。
 */
private fun measureBakeCost(parameters: GalaxyParameters) {
    for (size in BAKE_COST_SAMPLE_SIZES_PX) {
        val result = GalaxyBake.impostor(parameters, size, supersample = 1)
        Log.i(TAG_GALAXY_PROBE, "GALAXY-MODEL-PROBE: 烘焙成本 ${size}² = ${result.millis} ms")
    }
}

/**
 * 量成本用的边长梯度（像素）。
 *
 * 32 / 64 / 128 三点足够判断"随像素线性还是超线性"，也足够外推 256² 以上。
 * 不测 512² 以上：那张要几分钟，启动期量它只会让探针本身变得不可用。
 */
private val BAKE_COST_SAMPLE_SIZES_PX = intArrayOf(32, 64, 128)

/** 探针日志标签（与全局 TAG 一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GALAXY_PROBE = "SpaceTraveler"

/** 探针用固定种子：同一台设备每次看到同一个星系，截图可比。 */
private const val PROBE_RECIPE_SEED = 20261115L

/**
 * 底盘贴片边长（像素）。
 *
 * 先按 128² 验：模拟器实测 256² 要 79 s（见 [measureBakeCost]），128² 落在几十秒内，
 * 仍然只在探针里付得起。P3 的产品路径要么更小、要么改成**构建期预烘**（结论见
 * `docs/design/galaxy-model-and-approach.md`）。
 */
private const val PROBE_PLATE_SIZE_PX = 128

/** 盘半径渲染尺寸（米）：贴脸时这一盘要铺满整扇舷窗。 */
/**
 * 探针摆位距离（米）。
 *
 * **必须近**：2026-11-16 实测，摆在 5 m 处整件模型落在真实卧室扫描网格的墙**后面**
 * （房间进深只有 4.6 m 上下），画面里只剩窗洞里漏出来的亮核 —— 看上去像"没画出来"，
 * 实际是被墙挡了。`SurfaceShaderProbe` 也是同一个教训（KB 06 §4.0.4.1 第 3 条坑：
 * 摆在 1.75 m 就被墙挡掉）。
 */
private const val PROBE_DISTANCE_M = 1.2f

/**
 * 眼高补偿（米）：把探针从"应用认为的眼位"抬到**模拟器真实视点**。
 *
 * ## 为什么必须补偿（2026-11-16 实测标定）
 *
 * 模拟器不给头显位姿（KB C41），`currentEyePositionM()` 退回常量 `(0, 1.6, 0)`，
 * 而模拟器真实视点比它高约 0.4 m（与 KB C51「按常量摆的家具整体下沉 0.39 m」同源）。
 * 不补偿时：盘心落在画面下半部、直接出画（实测四边形上边 y≈733、中心 y≈1667，
 * 屏幕中线是 1104），看上去像"着色器根本没画出盘"。
 *
 * 标定方法：`galaxy model shift <dy>` 在同一进程里往上挪，直到四边形在屏幕上
 * 变成近似正方形且盘心压住屏幕中线 —— 实测 `dy = 0.45` 时四边形量到
 * 1920 × 1712 px、椭圆轴比 0.458（配方 0.45），因此取 0.45。
 *
 * 真机有真实位姿，这 0.45 m 会把探针略微抬高 —— 探针只在调试构建里存在
 * （`DEBUG_GALAXY_MODEL_PROBE`），抬 0.45 m 仍然完整在视野内，不影响判读。
 */
private const val PROBE_EYE_HEIGHT_COMPENSATION_M = 0.45f

/**
 * 盘半径（米）：**从 5 m 挪到 1.2 m 之后必须按张角等比缩**，
 * 否则 3 m 半径在 1.2 m 处张角 136°，整块板贴到脸上、看不到旋臂。
 * 0.7 m 在 1.2 m 处张角 ≈ 60°，与原来"铺满视野"的观感一致。
 */
private const val PROBE_DISK_RADIUS_M = 0.7f

/**
 * 盘面倾角（短轴 / 长轴）。
 *
 * `0.45` ≈ 与盘面成 63° 的斜视：既看得到旋臂的椭圆压扁（验倾角是否对齐投影），
 * 又看得到盘的厚度方向（验星点在 Z 上确实撑开，而不是全贴在盘面上）。
 */
private const val PROBE_AXIS_RATIO = 0.45
