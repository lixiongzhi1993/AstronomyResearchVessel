package com.spacetraveler.cockpit.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.cockpit.CockpitAttitudeDisplay
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.cockpit.CockpitShellGeometry
import com.spacetraveler.cockpit.CockpitShipPose
import com.spacetraveler.cockpit.CockpitTerrainHex
import com.spacetraveler.cockpit.CockpitWireGeometry
import com.spacetraveler.cockpit.ShellPart
import com.spacetraveler.cockpit.ShipShell
import com.spacetraveler.cockpit.ShipWireframe
import com.spacetraveler.cockpit.WirePart
import com.spacetraveler.landing.LandingDiskGeometry
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos

/**
 * 中央仪表台**两个托盘上的显示件**（左：地形六边形，右：小飞船）。
 *
 * ## 右托盘的小飞船有两种形态，**二选一**
 *
 * | 形态 | 何时 | 观感 |
 * | --- | --- | --- |
 * | **半透明实体壳**（[ShipShell]） | 默认（2026-12-03 用户要求"换成半透明黄色素体模型"） | 有体积，能看出机身 / 机翼 / 机腹 |
 * | 黄色线框（[ShipWireframe]） | 壳体资产读不到 / 解析失败时降级 | 只有轮廓，读不出体积 |
 *
 * 两者共用同一套摆位、缩放基准、机头朝向与起落架髋部，所以降级时模型**不跳位**。
 * 不做"壳 + 线"叠加：线框是 1.5 m 格距聚类出来的近似轮廓，与 4 515 面的精确壳
 * 有 4–9% 的位置差，叠在一起会看到线穿出壳外。
 *
 * ## 挂在哪一层
 *
 * 挂成仪表台装配根的子实体：托盘圆心的局部坐标已经在 [CockpitLayout] 里算成
 * **仪表台根坐标系**（先乘导入缩放、再加落位抬升、最后沿盘面法线抬显示高度）。跟着仪表台一起
 * 被抓握移动 / 转向时，显示件不需要重算位置。
 *
 * ## 材质
 *
 * **地形**：加法混合 + 不写深度 —— 它是"从托盘面浮起来的光"。
 * **飞船壳**：普通透明混合（`TRANSPARENT`）+ 关背面剔除的**反面**（只画朝镜头那层壳）
 * + 不写深度。这样半透明只叠加一次，不会因为前后两层壳叠成一坨。
 *
 * ## 右托盘小飞船的三层旋转
 *
 * | 层 | 谁 | 转什么 |
 * | --- | --- | --- |
 * | 托盘倾斜（`qTilt`） | 本类 | 盘面法线（24.8°）：让"飞船的 +Y"贴住盘面 |
 * | 基础朝向（`qBase`） | 本类 | 机头指向玩家正前方（Stage −Z），不是指向玩家 |
 * | 姿态（`qAttitude`） | 本类 | 由输入合成的俯仰 / 偏航 / 滚转 |
 *
 * 合成顺序 `qTilt · qBase · qAttitude` 不能换：姿态角是**飞船自己的轴**（抬头绕机身横轴），
 * 不是仪表台坐标系的轴。反过来合成会让"抬头"变成"滚转"。
 */
class CockpitConsoleTrays private constructor(
    private val terrainEntity: ModelEntity,
    private val terrainMesh: MeshResource,
    private val terrainMaterial: UnlitMaterial,
    private val shipRoot: Entity?,
    private val hullMesh: MeshResource?,
    private val gearNodes: List<GearNode>,
    private val shipMaterial: UnlitMaterial?,
) {

    /**
     * 一条起落架：线框实体 + 它自己的网格（释放用）。
     *
     * 壳体形态复用同一个结构：`entity` / `mesh` 换成壳的实体与网格，旋转口径不变。
     */
    private class GearNode(
        val entity: Entity,
        val mesh: MeshResource,
    )

    /** 上一次建托盘地形用的内容键：键没变就不重建网格。 */
    private var terrainKey: String? = null

    /** 上一次的地形配色（`true` = 可降落绿）。 */
    private var terrainReady: Boolean? = null

    /** 小飞船当前朝向（弧度，绕托盘竖直轴）：`null` = 还没有小飞船。 */
    private var shipBaseYawRadians: Double? = null

    /** 托盘面倾斜（局部 → 装配根）：显示件的 +Y 贴住盘面法线。 */
    private val tiltQuat: DoubleQuat = CockpitLayout.trayTiltQuat()

    /** 托盘里到底有没有小飞船（资产解析失败时为 `false`，不影响地形）。 */
    val hasShip: Boolean get() = shipBaseYawRadians != null

    /** 机身边数（日志 / 调试指令用；线框形态才有）。 */
    var hullEdgeCount: Int = 0
        private set

    /** 三组起落架的边数合计（线框形态才有）。 */
    var gearEdgeCount: Int = 0
        private set

    /** 机身三角形数（壳体形态才有；线框形态为 0）。 */
    var hullTriangleCount: Int = 0
        private set

    /** 三组起落架的三角形数合计（壳体形态才有）。 */
    var gearTriangleCount: Int = 0
        private set

    /** 当前画的是半透明壳体（`false` = 线框降级形态）。 */
    var isShell: Boolean = false
        private set

    /**
     * 刷新左托盘的地形六边形。
     *
     * @param geometry 由 [CockpitTerrainHex.build] 生成的六边形几何
     * @param ready `true` = 可降落（绿），`false` = 不可（红）
     * @param key 内容键（天体 + 船下方方向）：键不变时只改颜色 / 可见性
     * @return 是否成功显示（`false` = 平台拒绝替换网格，调用方不要每帧重试）
     */
    fun showTerrain(geometry: LandingDiskGeometry.Geometry, ready: Boolean, key: String): Boolean {
        if (geometry.positions.isEmpty()) return false
        if (key != terrainKey) {
            val replaced =
                runCatching { terrainMesh.replaceWithMeshModel(toMeshModel(geometry), terrainBox()) }
                    .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 托盘地形网格替换失败 -> ${it.message}") }
                    .getOrDefault(false)
            if (!replaced) return false
            terrainKey = key
        }
        if (terrainReady != ready) {
            terrainMaterial.setBaseColor(if (ready) READY_COLOR else BLOCKED_COLOR)
            terrainReady = ready
        }
        setVisible(terrainEntity, true)
        return true
    }

    /** 收起左托盘地形（没有解析地形 / 离地太高）。 */
    fun hideTerrain() {
        terrainKey = null
        setVisible(terrainEntity, false)
    }

    /**
     * 推进右托盘的小飞船姿态与起落架。
     *
     * @param angles 显示角（由 [CockpitAttitudeDisplay] 给出）
     * @param deploy `0` = 收起 / `1` = 放下（由 `CockpitGearDisplay` 给出）
     */
    fun applyShip(angles: CockpitAttitudeDisplay.Angles, deploy: Float) {
        val baseYaw = shipBaseYawRadians ?: return
        val root = shipRoot ?: return
        val base = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, baseYaw)
        val attitude = CockpitShipPose.rotation(angles.pitchDegrees, angles.yawDegrees, angles.rollDegrees)
        // 先摆正盘面（qTilt），再在盘面内定机头朝向（qBase），最后叠飞船自己的姿态。
        root.components[TransformComponent::class.java]?.setQuaternion((tiltQuat * base * attitude).toSdkQuat())

        val fold = CockpitShipPose.gearFoldRadians(deploy)
        val foldQuat = DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_X, fold).toSdkQuat()
        for (gear in gearNodes) {
            gear.entity.components[TransformComponent::class.java]?.setQuaternion(foldQuat)
        }
    }

    /** 释放两条托盘显示（先摘实体、再关资源：与舷窗 / 星图同一套顺序，BUG-0091）。 */
    fun close() {
        runCatching { shipRoot?.destroy() }
            .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 小飞船释放失败 -> ${it.message}") }
        runCatching { terrainEntity.destroy() }
            .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 托盘地形释放失败 -> ${it.message}") }
        for (node in gearNodes) {
            runCatching { node.mesh.close() }
                .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 起落架网格释放失败 -> ${it.message}") }
        }
        runCatching { hullMesh?.close() }
        runCatching { terrainMesh.close() }
        runCatching { shipMaterial?.close() }
        runCatching { terrainMaterial.close() }
    }

    private fun setVisible(entity: ModelEntity, visible: Boolean) {
        runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
            .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 可见性设置失败 -> ${it.message}") }
    }

    companion object {

        /**
         * 建两条托盘显示。
         *
         * @param consoleRoot 仪表台装配根（子实体继承它的位置与朝向）
         * @param shell 半透明实体壳（首选）；`null` = 资产不可用
         * @param ship 线框小飞船（[shell] 不可用或建失败时降级用）；`null` = 也不可用
         * @return 句柄；地形占位网格建不出来时返回 `null`
         */
        fun attach(
            consoleRoot: Entity,
            shell: ShipShell?,
            ship: ShipWireframe?,
        ): CockpitConsoleTrays? =
            runCatching {
                    val flat = CockpitTerrainHex.flat(displayRadiusM = CockpitLayout.TERRAIN_HEX_RADIUS_M)
                    val terrainMesh =
                        MeshResource.createWithMeshModel(
                            toMeshModel(flat),
                            terrainBox(),
                            "CockpitTrayTerrain",
                        )
                    val terrainMaterial =
                        UnlitMaterial.create(BlendingMode.ADD).apply {
                            setBaseColor(BLOCKED_COLOR)
                            setCullingMode(MaterialCullingMode.NONE)
                            setDepthWrite(false)
                            // 不测深度：显示件整块**浮在盘面上方**（`TRAY_DISPLAY_LIFT_M` = 30 mm），
                            // 而盘面是**曲面 + 倾斜 24.8°**。早先只抬 4 mm 时（沿法线只有 3.6 mm
                            // 是竖直量）曲面凹陷处（托盘是压暗的浅坑）比这更深 ⇒ 2026-12-03 实测
                            // 整块显示件被盘面按深度咬掉、一个像素都不出。
                            // 抬高之后仍然关深度：显示件永远是"光"，不该被托盘的自阴影或护栏切掉。
                            setDepthTest(false)
                            setApplyToneMapping(false)
                        }
                    val terrainEntity =
                        ModelEntity(mesh = terrainMesh, material = terrainMaterial).apply {
                            setName("CockpitTrayTerrain")
                        }
                    val left = CockpitLayout.leftTrayM()
                    terrainEntity.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(left.x.toFloat(), left.y.toFloat(), left.z.toFloat()))
                        // 盘面朝上：几何是 (东, 北, 高度) 的 XY 面，要转到 XZ 再贴住倾斜的盘面。
                        setQuaternion(CockpitLayout.trayFlatQuat().toSdkQuat())
                        setScaleVector(Vector3(1f, 1f, 1f))
                    }
                    runCatching { terrainEntity.components[ModelComponent::class.java]?.isVisible = false }
                    consoleRoot.addChild(terrainEntity)

                    // 抬升量必须能从日志里读到：它是"浮起来没有"的唯一硬判据（观感量没有别的数字）
                    Log.i(
                        TAG_COCKPIT_TRAYS,
                        "COCKPIT: 托盘显示抬升 ${fmtMm(CockpitLayout.TRAY_DISPLAY_LIFT_M)} mm（沿盘面法线，" +
                            "竖直分量 ${fmtMm(CockpitLayout.TRAY_DISPLAY_LIFT_M * CockpitLayout.trayNormalLocal().y.toFloat())} mm）",
                    )

                    // 半透明壳优先。壳装配失败（网格建不出来）时退回线框，线框也不可用就只留地形。
                    shell?.let { asset ->
                        attachShell(consoleRoot, terrainEntity, terrainMesh, terrainMaterial, asset)
                            ?.let { return@runCatching it }
                        Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 半透明壳装配失败 → 降级到线框")
                    }
                    ship?.let { asset ->
                        attachWire(consoleRoot, terrainEntity, terrainMesh, terrainMaterial, asset)
                            ?.let { return@runCatching it }
                    }
                    Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 没有可用的小飞船资产 → 右托盘留空（地形照常）")
                    CockpitConsoleTrays(
                        terrainEntity = terrainEntity,
                        terrainMesh = terrainMesh,
                        terrainMaterial = terrainMaterial,
                        shipRoot = null,
                        hullMesh = null,
                        gearNodes = emptyList(),
                        shipMaterial = null,
                    )
                }
                .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 托盘显示创建失败 -> ${it.message}") }
                .getOrNull()

        /**
         * 建**半透明实体壳**形态的小飞船（2026-12-03 用户要求）。
         *
         * @return 句柄；机身网格建不出来时返回 `null`（调用方降级到线框）
         */
        private fun attachShell(
            consoleRoot: Entity,
            terrainEntity: ModelEntity,
            terrainMesh: MeshResource,
            terrainMaterial: UnlitMaterial,
            shell: ShipShell,
        ): CockpitConsoleTrays? {
            val material =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(SHELL_COLOR)
                    // 只画朝镜头那一层壳：半透明时背面那层也画会叠成两倍色，读成"实心"
                    setCullingMode(MaterialCullingMode.BACK)
                    setDepthWrite(false)
                    // 2026-12-03 改为**开**深度测试。原来与地形一样关掉（"显示件不测深度"），
                    // 但壳是自己有前后层次的三维体：不测深度时 4 515 个三角形按提交顺序互相覆盖，
                    // 机翼、机身、起落架在同一像素上反复叠色，实测读成"一团黄糊"。
                    // 开测深度后每个像素只留最近的那一层，明暗与轮廓才分得开。
                    // 抬升 30 mm 已经足以避免被盘面按像素咬掉（同一处 2026-12-03 的实测依据）。
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    // 0.35：托盘背景很暗（截图均值 ≈ 70/255），再低就读不出"有个东西在那儿"；
                    // 再高会把盘面图案盖成一片黄，失去"半透明"的语义。
                    setOpacity(SHELL_OPACITY)
                }
            val scale = CockpitLayout.SHIP_SHELL_LENGTH_M.toDouble() / shell.scaleReferenceM
            val root = placeShipRoot("CockpitShipShellRoot", shipBottomM(shell, scale))

            val hullGeometry = CockpitShellGeometry.build(shell.hull, scale)
            val hullMesh =
                createShellMesh("CockpitShipShellHull", hullGeometry, shellBox(shell.hull, scale))
            if (hullMesh == null) {
                runCatching { material.close() }
                return null
            }
            root.addChild(
                ModelEntity(mesh = hullMesh, material = material).apply { setName("CockpitShipShellHull") },
            )

            val gears = ArrayList<GearNode>(shell.gears.size)
            for (gear in shell.gears) {
                val geometry = CockpitShellGeometry.build(gear.part, scale)
                val mesh = createShellMesh("CockpitShipShellGear_${gear.name}", geometry, shellBox(gear.part, scale))
                if (mesh == null) {
                    Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 起落架壳 ${gear.name} 网格为空，跳过")
                    continue
                }
                val entity = ModelEntity(mesh = mesh, material = material).apply {
                    setName("CockpitShipShellGear_${gear.name}")
                }
                entity.components[TransformComponent::class.java]?.apply {
                    // 髋部是折角轴心：腿的网格已经平移到髋部为原点
                    setPosition(hipVector(gear.hipM, scale))
                }
                root.addChild(entity)
                gears.add(GearNode(entity = entity, mesh = mesh))
            }
            consoleRoot.addChild(root)
            Log.i(
                TAG_COCKPIT_TRAYS,
                "COCKPIT: 右托盘小飞船(半透明壳)已建立 缩放=${String.format(Locale.US, "%.4f", scale)} " +
                    "不透明度=${String.format(Locale.US, "%.2f", SHELL_OPACITY)} " +
                    "机身=${shell.hull.triangles.size / 3}面 起落架=${gears.size} " +
                    "腿=${shell.gears.joinToString("/") { "${it.name}:${it.part.triangles.size / 3}" }}",
            )
            return CockpitConsoleTrays(
                terrainEntity = terrainEntity,
                terrainMesh = terrainMesh,
                terrainMaterial = terrainMaterial,
                shipRoot = root,
                hullMesh = hullMesh,
                gearNodes = gears,
                shipMaterial = material,
            ).also { trays ->
                trays.isShell = true
                trays.hullTriangleCount = shell.hull.triangles.size / 3
                trays.gearTriangleCount = shell.gears.sumOf { it.part.triangles.size / 3 }
                trays.shipBaseYawRadians = CockpitLayout.SHIP_WIRE_YAW_RADIANS
            }
        }

        /**
         * 建**黄色线框**形态的小飞船（2026-12-03 之前的形态，现为壳体不可用时的降级）。
         *
         * @return 句柄；机身网格建不出来时返回 `null`
         */
        private fun attachWire(
            consoleRoot: Entity,
            terrainEntity: ModelEntity,
            terrainMesh: MeshResource,
            terrainMaterial: UnlitMaterial,
            ship: ShipWireframe,
        ): CockpitConsoleTrays? {
            val material =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(WIRE_COLOR)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    // 与地形同一理由（见 `attach` 里的 `terrainMaterial`）：曲面盘面会把整架
                    // 小飞船按深度咬掉。线宽 0.6 mm 本来就靠加法混合读出来。
                    setDepthTest(false)
                    setApplyToneMapping(false)
                }
            val scale = CockpitLayout.SHIP_WIRE_LENGTH_M.toDouble() / ship.scaleReferenceM
            val halfWidth = CockpitLayout.SHIP_WIRE_HALF_WIDTH_M.toDouble()
            val root = placeShipRoot("CockpitShipWireRoot", shipBottomM(ship, scale))

            val hullMesh =
                createWireMesh(
                    name = "CockpitShipHull",
                    geometry = CockpitWireGeometry.build(ship.hull, scale, halfWidth),
                    box = wireBox(ship.hull, scale),
                )
            if (hullMesh == null) {
                runCatching { material.close() }
                return null
            }
            root.addChild(
                ModelEntity(mesh = hullMesh, material = material).apply { setName("CockpitShipHull") },
            )

            val gears = ArrayList<GearNode>(ship.gears.size)
            for (gear in ship.gears) {
                val geometry = CockpitWireGeometry.build(gear.part, scale, halfWidth)
                if (geometry.positions.isEmpty()) {
                    Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: 起落架 ${gear.name} 几何为空，跳过")
                    continue
                }
                val mesh =
                    createWireMesh(
                        name = "CockpitShipGear_${gear.name}",
                        geometry = geometry,
                        box = wireBox(gear.part, scale),
                    ) ?: continue
                val entity =
                    ModelEntity(mesh = mesh, material = material).apply {
                        setName("CockpitShipGear_${gear.name}")
                    }
                entity.components[TransformComponent::class.java]?.apply {
                    setPosition(hipVector(gear.hipM, scale))
                }
                root.addChild(entity)
                gears.add(GearNode(entity = entity, mesh = mesh))
            }
            consoleRoot.addChild(root)
            Log.w(
                TAG_COCKPIT_TRAYS,
                "COCKPIT: 右托盘小飞船(线框降级)已建立 缩放=${String.format(Locale.US, "%.4f", scale)} " +
                    "机身边=${ship.hull.edges.size} 起落架=${gears.size} " +
                    "腿=${ship.gears.joinToString("/") { "${it.name}:${it.part.edges.size}" }}",
            )
            return CockpitConsoleTrays(
                terrainEntity = terrainEntity,
                terrainMesh = terrainMesh,
                terrainMaterial = terrainMaterial,
                shipRoot = root,
                hullMesh = hullMesh,
                gearNodes = gears,
                shipMaterial = material,
            ).also { trays ->
                trays.hullEdgeCount = ship.hull.edges.size
                trays.gearEdgeCount = ship.gears.sumOf { it.part.edges.size }
                trays.shipBaseYawRadians = CockpitLayout.SHIP_WIRE_YAW_RADIANS
            }
        }

        /**
         * 小飞船根实体：落在右托盘圆心，并把"机身最低点"抬到盘面之上。
         *
         * @param name 实体名（日志可见）
         * @param bottomM 机身局部坐标里的最低点（米，通常为负）：沿盘面法线补掉这一截
         */
        private fun placeShipRoot(name: String, bottomM: Double): Entity {
            val root = Entity().apply { setName(name) }
            val right = CockpitLayout.rightTrayM()
            val normal = CockpitLayout.trayNormalLocal()
            root.components[TransformComponent::class.java]?.apply {
                setPosition(
                    Vector3(
                        (right.x - normal.x * bottomM).toFloat(),
                        (right.y - normal.y * bottomM).toFloat(),
                        (right.z - normal.z * bottomM).toFloat(),
                    ),
                )
                setQuaternion(
                    (
                        CockpitLayout.trayTiltQuat() *
                            DoubleQuat.fromAxisAngle(DoubleVec3.AXIS_Y, CockpitLayout.SHIP_WIRE_YAW_RADIANS)
                        ).toSdkQuat(),
                )
            }
            return root
        }

        /** 建一个线框网格；平台拒绝建网格时返回 `null`（调用方降级，不崩）。 */
        private fun createWireMesh(
            name: String,
            geometry: CockpitWireGeometry.Geometry,
            box: BoundingBox,
        ): MeshResource? {
            if (geometry.positions.isEmpty()) return null
            return runCatching { MeshResource.createWithMeshModel(toMeshModel(geometry), box, name) }
                .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: $name 网格创建失败 -> ${it.message}") }
                .getOrNull()
        }

        /** 线框几何 → 平台 `MeshModel`（顶点色留白：黄由材质基色给）。 */
        private fun toMeshModel(geometry: CockpitWireGeometry.Geometry): MeshModel {
            val vertexCount = geometry.positions.size / 3
            val positions = ArrayList<Vector3>(vertexCount)
            val normals = ArrayList<Vector3>(vertexCount)
            val colors = ArrayList<Color4>(vertexCount)
            for (index in 0 until vertexCount) {
                positions.add(
                    Vector3(
                        geometry.positions[index * 3],
                        geometry.positions[index * 3 + 1],
                        geometry.positions[index * 3 + 2],
                    ),
                )
                normals.add(Vector3.UP)
                colors.add(Color4(1f, 1f, 1f, 1f))
            }
            return MeshModel(
                positions = positions,
                triangleIndices = geometry.indices,
                normals = normals,
                colors = colors,
            )
        }

        /** 地形几何 → 平台 `MeshModel`（灰度在顶点色，颜色在材质基色）。 */
        private fun toMeshModel(geometry: LandingDiskGeometry.Geometry): MeshModel {
            val vertexCount = geometry.positions.size / 3
            val positions = ArrayList<Vector3>(vertexCount)
            val normals = ArrayList<Vector3>(vertexCount)
            val colors = ArrayList<Color4>(vertexCount)
            for (index in 0 until vertexCount) {
                positions.add(
                    Vector3(
                        geometry.positions[index * 3],
                        geometry.positions[index * 3 + 1],
                        geometry.positions[index * 3 + 2],
                    ),
                )
                normals.add(Vector3.UP)
                val gray = geometry.gray.getOrElse(index) { 1f }
                colors.add(Color4(gray, gray, gray, 1f))
            }
            return MeshModel(
                positions = positions,
                triangleIndices = geometry.indices,
                normals = normals,
                colors = colors,
            )
        }

        /** 地形包围盒：六边形外接圆半径再留 20%（起伏只抬高、不扩横向）。 */
        private fun terrainBox(): BoundingBox {
            val half = CockpitLayout.TERRAIN_HEX_RADIUS_M * 1.2f
            return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
        }

        /** 线框包围盒：按几何实际跨度算（边宽 1 mm 量级，多留 20%）。 */
        private fun wireBox(part: WirePart, scale: Double): BoundingBox {
            var maxAbs = 0.0
            for (vertex in part.vertices) {
                maxAbs = maxOf(maxAbs, abs(vertex.x) * scale, abs(vertex.y) * scale, abs(vertex.z) * scale)
            }
            val half = (maxAbs * 1.2).toFloat().coerceAtLeast(0.002f)
            return BoundingBox(Vector3.ZERO, Vector3(half, half, half))
        }

        /** 壳体包围盒：与线框同口径（按实际跨度、多留 20%）。 */
        /**
         * 壳体网格的包围盒（平台用它做剔除 / 阴影范围）。
         *
         * 2026-12-03 修：原来按 `maxAbs*1.2` 从**原点**起算（`BoundingBox(ZERO, (h,h,h))`），
         * 而 GLB 的机身沿 X/Z 都以 0 为中心（X ±7.09、Z ±8.72 m），负半轴整个落在盒外。
         * 半透明壳实测一个像素都不出，与这个错误包围盒一致。现在按真实 min/max 给盒，
         * 各轴至少留 1 mm，避免退化轴被判成空包围盒。
         */
        private fun shellBox(part: ShellPart, scale: Double): BoundingBox {
            if (part.vertices.isEmpty()) return BoundingBox(Vector3.ZERO, Vector3(0.002f, 0.002f, 0.002f))
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var minZ = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            var maxZ = Double.NEGATIVE_INFINITY
            for (vertex in part.vertices) {
                val x = vertex.x * scale
                val y = vertex.y * scale
                val z = vertex.z * scale
                minX = minOf(minX, x)
                minY = minOf(minY, y)
                minZ = minOf(minZ, z)
                maxX = maxOf(maxX, x)
                maxY = maxOf(maxY, y)
                maxZ = maxOf(maxZ, z)
            }
            fun span(low: Double, high: Double): Pair<Float, Float> {
                val shrunkenLow = low.toFloat()
                val shrunkenHigh = high.toFloat()
                return if (shrunkenHigh - shrunkenLow < 0.001f) {
                    shrunkenLow - 0.001f to shrunkenHigh + 0.001f
                } else {
                    shrunkenLow to shrunkenHigh
                }
            }
            val (x0, x1) = span(minX, maxX)
            val (y0, y1) = span(minY, maxY)
            val (z0, z1) = span(minZ, maxZ)
            // `BoundingBox(中心, 半尺寸)`：x0..x1 是范围，不是中心/半尺寸。
            return BoundingBox(
                Vector3((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, (z0 + z1) * 0.5f),
                Vector3((x1 - x0) * 0.5f, (y1 - y0) * 0.5f, (z1 - z0) * 0.5f),
            )
        }

        /** 建一个壳体网格；几何为空或平台拒绝时返回 `null`（调用方降级，不崩）。 */
        private fun createShellMesh(
            name: String,
            geometry: CockpitShellGeometry.Geometry,
            box: BoundingBox,
        ): MeshResource? {
            if (geometry.positions.isEmpty() || geometry.indices.isEmpty()) return null
            return runCatching { MeshResource.createWithMeshModel(toMeshModel(geometry), box, name) }
                .onFailure { Log.w(TAG_COCKPIT_TRAYS, "COCKPIT: $name 网格创建失败 -> ${it.message}") }
                .getOrNull()
        }

        /** 壳体几何 → 平台 `MeshModel`（亮度在顶点色，颜色与不透明度在材质）。 */
        private fun toMeshModel(geometry: CockpitShellGeometry.Geometry): MeshModel {
            val vertexCount = geometry.positions.size / 3
            val positions = ArrayList<Vector3>(vertexCount)
            val normals = ArrayList<Vector3>(vertexCount)
            val colors = ArrayList<Color4>(vertexCount)
            for (index in 0 until vertexCount) {
                positions.add(
                    Vector3(
                        geometry.positions[index * 3],
                        geometry.positions[index * 3 + 1],
                        geometry.positions[index * 3 + 2],
                    ),
                )
                normals.add(
                    Vector3(
                        geometry.normals.getOrElse(index * 3) { 0f },
                        geometry.normals.getOrElse(index * 3 + 1) { 1f },
                        geometry.normals.getOrElse(index * 3 + 2) { 0f },
                    ),
                )
                val shade = geometry.shades.getOrElse(index) { 1f }
                colors.add(Color4(shade, shade, shade, 1f))
            }
            return MeshModel(
                positions = positions,
                triangleIndices = geometry.indices,
                normals = normals,
                colors = colors,
            )
        }

        /** 髋部位置（托盘局部，米）：缩放到托盘尺度后的原值。 */
        private fun hipVector(hipM: DoubleVec3, scale: Double): Vector3 =
            Vector3((hipM.x * scale).toFloat(), (hipM.y * scale).toFloat(), (hipM.z * scale).toFloat())

        /** 毫米读数（一位小数）：抬升量是 10 mm 量级，用米读（0.02）在日志里分不清 2 cm 与 2 mm。 */
        private fun fmtMm(meters: Float): String = String.format(Locale.US, "%.1f", meters * 1000f)

        /**
         * 线框小飞船在机身局部坐标里的最低点（米，通常是负值）。
         *
         * 机身原点在质心偏上，腿尖在 `y ≈ −0.163` 单位；托盘显示要把这个最低点抬到盘面之上，
         * 否则起落架会穿进托盘。腿的顶点以髋为原点，所以先叠加髋的 y 再取最小。
         */
        private fun shipBottomM(ship: ShipWireframe, scale: Double): Double {
            var bottom = 0.0
            for (vertex in ship.hull.vertices) bottom = minOf(bottom, vertex.y * scale)
            for (gear in ship.gears) {
                for (vertex in gear.part.vertices) bottom = minOf(bottom, (gear.hipM.y + vertex.y) * scale)
            }
            return bottom
        }

        /** 壳体小飞船的最低点（与线框同口径：腿的顶点以髋为原点，先叠加髋的 y）。 */
        private fun shipBottomM(shell: ShipShell, scale: Double): Double {
            var bottom = 0.0
            for (vertex in shell.hull.vertices) bottom = minOf(bottom, vertex.y * scale)
            for (gear in shell.gears) {
                for (vertex in gear.part.vertices) bottom = minOf(bottom, (gear.hipM.y + vertex.y) * scale)
            }
            return bottom
        }

        /** 可降落地形的绿：与驾驶台「降落」按钮 / hud 同一条绿色口径（0.24, 1.0, 0.42）。 */
        private val READY_COLOR: Color4 = Color4(0.24f, 1.0f, 0.42f, 1f)

        /** 不可降落地形的红（偏橙，加法混合下不会糊成白点）。 */
        private val BLOCKED_COLOR: Color4 = Color4(1.0f, 0.20f, 0.16f, 1f)

        /** 线框小飞船的黄：偏暖，在托盘上辨识度够。 */
        private val WIRE_COLOR: Color4 = Color4(1.0f, 0.82f, 0.15f, 1f)

        /**
         * 半透明壳的基色：比线框更亮的琥珀黄。
         *
         * 线框用 0.82 的绿通道靠"加法混合"叠亮；壳走普通透明混合，
         * 亮度只有 `基色 × 不透明度`，所以要更饱和才不会在暗托盘上读成灰。
         */
        private val SHELL_COLOR: Color4 = Color4(1.0f, 0.83f, 0.22f, 1f)

        /**
         * 壳的不透明度。
         *
         * 2026-12-03 从 0.35 提到 0.60：0.35 在亮托盘上只剩一层薄黄，机翼与机身边缘分不开，
         * 实测读成"一团黄"。0.60 仍能透出盘面（保住"半透明"这个诉求），同时轮廓清楚。
         * 再往上（≥0.75）就会读成不透明的黄色塑料壳，失去"素体轮廓"的意思。
         */
        private const val SHELL_OPACITY: Float = 0.60f
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_COCKPIT_TRAYS = "SpaceTraveler"

/** `DoubleQuat` → SDK 四元数（与望远镜适配层同一转换）。 */
internal fun DoubleQuat.toSdkQuat(): Quat =
    Quat(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat()).normalize()
