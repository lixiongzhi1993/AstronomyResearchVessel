package com.spacetraveler.cockpit.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.cockpit.ConsolePanelSpec
import com.spacetraveler.cockpit.ConsoleScreenLayout
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3

/**
 * 中央仪表台**中间显示屏**上的附着屏（平台托管面板 + 承载实体）。
 *
 * ## 结构（2026-12-04 起）
 *
 * ```
 * consoleRoot（仪表台装配根，局部系 = ConsoleScreenLayout 的口径）
 * └── CockpitConsoleScreen（承载实体：1 cm 小盒，藏在玻璃后面）
 *     └── <AttachmentPanel 实体>（platform 面板；local z = +CARRIER_BEHIND_M，scale = 1.0）
 * ```
 *
 * - 承载实体必须是**能渲染的模型实体**：面板实体直接 `addEntity` 进场景不显示（`SettingsTablet` 实测）。
 * - 面板的**世界尺寸**由平台按 `声明 dp × 0.4 mm` 定死（实测，见 [ConsolePanelSpec.PANEL_MM_PER_DP]），
 *   声明 dp 又从目标米数反解，所以面板四边形正好铺满玻璃梯形的外接矩形（0.427 × 0.318 m）。
 *   **不需要**再乘一个 0.5 —— 2026-12-04 之前那样做把屏缩成了一半。
 * - 面板挂在**装配根的子实体**下：仪表台被抓握搬动 / 转向时由平台一层矩阵带过来，
 *   这里不需要每帧读父变换再手算世界位姿（那是 2026-12-04 实测"屏悬空 0.35 m"的错法）。
 *
 * ## 与旧贴图版的差别
 *
 * | 项 | 旧（CPU 光栅化贴图） | 新（平台面板） |
 * | --- | --- | --- |
 * | 清晰度 | 512 × 438 px / 1.20 px/mm | 932 × 797 px / 2.5 px/mm |
 * | 内容更新 | 后台烘一张贴图（700–900 ms，KB C50） | Compose 重组，无贴图 |
 * | 文字 | 位图字体 | 矢量 |
 * | 指向点 | 自绘 3D 四边形 | 平台系统指向点（与平板同一套） |
 * | 点击 | 手柄射线 + 自算 UV | 平台派发 → Compose 点击 → UV |
 *
 * ## 显隐有三个来源，必须相乘
 *
 * | 来源 | 谁写 | 语义 |
 * | --- | --- | --- |
 * | [visible] | `cockpit screen visible on|off`（调试） | 这块屏自己要不要画 |
 * | [parentVisible] | 仪表台遮挡判定（`CockpitOcclusionRig`）/ hud-4 收起 | 整棵仪表台要不要画 |
 * | 承载实体的 `ModelComponent.isVisible` | 只有本类 | 上面两条的乘积（只对 1 cm 的黑盒有效） |
 *
 * **收起时承载实体要被搬走，不能只写 `isVisible`**：平台面板的四边形不跟随父实体的显隐
 * （2026-12-04 实测：`cockpit screen visible off` 求差 0 像素，屏照常发光）。
 * 所以真正让屏消失的是位置（[PARKED_LOCAL_POSITION_M]），`isVisible` 只是顺手把黑盒也藏掉。
 *
 * 面板实体本身不写 `isVisible`：平台面板的可见性跟着父实体的 `ModelComponent` 走，
 * 而遮挡判定每 0.25 s 会把整棵子树的 `isVisible` 写回 `true` —— 所以承载实体必须是
 * "显隐自理"名单里那一个（见 [ENTITY_NAME]），否则调试开关半秒内就被抹掉。
 */
class CockpitConsoleScreenRig private constructor(
    /** 承载实体（`consoleRoot` 的子实体；面板挂在它下面）。 */
    private val carrier: Entity,
    /** 平台面板实体（[AttachmentPanel] 注册后由 `attachments.entity(key)` 取回）。 */
    private val panel: Entity,
    /** 仪表台装配根（面板的父级；局部坐标与 [ConsoleScreenLayout] 同一套）。 */
    private val consoleRoot: Entity,
) {

    /**
     * 调试偏移（米，沿屏幕的 右 / 上 / 法线 三轴）。
     *
     * 只在 `cockpit screen shift` 里被写；产品路径恒为 `Vec3.ZERO`。
     * 校准完成后要把结果写回 `ConsoleScreenLayout` 的常量，而不是依赖这个偏移。
     */
    private var shiftM: Vec3 = Vec3.ZERO

    /**
     * 面板世界尺寸的倍数（相对 [ConsolePanelSpec.CARRIER_SCALE]）。
     *
     * 只在 `cockpit screen scale` 里被写；产品路径恒为 1。
     * 标定完要把结论写回 [ConsolePanelSpec.CARRIER_SCALE]，而不是依赖这个倍数。
     */
    private var panelScaleFactor: Float = 1f

    /** 当前是否要画（**本类自己的显隐**：调试开关 / 宿主收起舱内组件时用）。 */
    var visible: Boolean = true
        private set

    /**
     * 父级（仪表台整棵子树）当前是否该画。
     *
     * 由仪表台遮挡判定（`CockpitOcclusionRig.onOwnedVisibility`）写入：
     * 眼睛与仪表台之间被墙挡住时它是 `false`，这块屏跟着不画。
     */
    private var parentVisible: Boolean = true

    /**
     * 把承载实体摆到仪表台屏幕上（**装配根局部坐标**）。
     *
     * 只在建出来时与 `cockpit screen shift` 之后调用：承载实体是 `consoleRoot` 的子实体，
     * 仪表台被抓握搬动时子实体的世界位姿会自动跟着走，**不需要每帧重写**
     * （每帧写 ECS 一批 setter 约 3 ms，见 KB C35，而这里的位姿在两次调试之间是常量）。
     *
     * @return 是否写成功（承载实体被回收 / 没有变换组件时返回 `false`）
     */
    fun placedOn(consoleRoot: Entity): Boolean {
        if (consoleRoot != this.consoleRoot) return false
        val transform = carrier.components[TransformComponent::class.java] ?: return false
        transform.setQuaternion(
            basisToQuat(
                xAxis = RIGHT_LOCAL_VEC,
                yAxis = UP_LOCAL_VEC,
                zAxis = NORMAL_LOCAL_VEC,
            ).toSdkQuat(),
        )
        applyCarrierPosition(transform)
        return true
    }

    /**
     * 承载实体该摆在哪：显示时贴玻璃，收起时搬到视野外（[PARKED_LOCAL_POSITION_M]）。
     *
     * **为什么收起必须靠"搬走"**：平台面板的四边形不跟随父实体的 `isVisible`
     * （2026-12-04 模拟器实测：`cockpit screen visible off` 只让 1 cm 的黑盒消失，
     * 屏本身照常发光；A/B 求差 0 像素）。平板早就踩过同一条（`TABLET_PARKED_POSITION_M`），
     * 结论一样：面板只能搬，不能藏。
     *
     * @param transform 承载实体的变换组件（调用方已确认存在）
     */
    private fun applyCarrierPosition(transform: TransformComponent) {
        if (!visible || !parentVisible) {
            transform.setPosition(PARKED_LOCAL_POSITION_M)
            return
        }
        val base = ConsoleScreenLayout.liftedCenterLocalM()
        // 调试后门：沿屏幕自身三轴微调（`cockpit screen shift`）；产品路径恒为 0
        val center =
            DoubleVec3(
                base.x + RIGHT_LOCAL_VEC.x * shiftM.x + UP_LOCAL_VEC.x * shiftM.y + NORMAL_LOCAL_VEC.x * shiftM.z,
                base.y + RIGHT_LOCAL_VEC.y * shiftM.x + UP_LOCAL_VEC.y * shiftM.y + NORMAL_LOCAL_VEC.y * shiftM.z,
                base.z + RIGHT_LOCAL_VEC.z * shiftM.x + UP_LOCAL_VEC.z * shiftM.y + NORMAL_LOCAL_VEC.z * shiftM.z,
            )
        transform.setPosition(
            Vector3(
                // 承载盒退到玻璃后面：面板本身贴在承载盒 +z 侧，
                // 两者相加正好落在玻璃面外 [ConsoleScreenLayout.SCREEN_LIFT_M] 处
                (center.x - NORMAL_LOCAL_VEC.x * CARRIER_BEHIND_M).toFloat(),
                (center.y - NORMAL_LOCAL_VEC.y * CARRIER_BEHIND_M).toFloat(),
                (center.z - NORMAL_LOCAL_VEC.z * CARRIER_BEHIND_M).toFloat(),
            ),
        )
    }

    /**
     * 沿屏幕自身三轴平移这块屏（米）。
     *
     * 只在调试通道里用：`console.glb` 的屏幕平面是网格量出来的，量偏 1 cm
     * 在 0.5 m 视距上就读成"字压在仪表台凸起上"。这里给出**不重装**的校准入口。
     *
     * @param rightM 沿屏幕右方向（正 = 玩家右侧）
     * @param upM 沿屏幕上方向（正 = 仪表台后上方）
     * @param normalM 沿屏幕法线（正 = 离玻璃更远，即更靠近玩家）
     */
    fun setShift(rightM: Float, upM: Float, normalM: Float) {
        shiftM = Vec3(rightM, upM, normalM)
        placedOn(consoleRoot)
        Log.i(
            TAG_COCKPIT_SCREEN,
            String.format(
                java.util.Locale.US,
                "COCKPIT: 中间屏偏移 = 右%+.3f 上%+.3f 法线%+.3f m",
                rightM,
                upM,
                normalM,
            ),
        )
    }

    /** 当前偏移的读数（回执 / `cockpit screen status` 用）。 */
    fun shiftText(): String =
        String.format(
            java.util.Locale.US,
            "偏移=(右%+.3f 上%+.3f 法线%+.3f)m",
            shiftM.x,
            shiftM.y,
            shiftM.z,
        )

    /**
     * 改面板的**世界尺寸倍数**（`cockpit screen scale <倍数>`）。
     *
     * 平台面板只认"声明的 dp 数 × 平台自己的每 dp 毫米数"，后者没有官方口径；
     * 2026-12-04 用 `shift` 标定出本机是 0.4 mm/dp（`ConsolePanelSpec.PANEL_MM_PER_DP`），
     * 并据此把 [ConsolePanelSpec.CARRIER_SCALE] 定回 1.0。这个倍数只留给"换设备后重新标定"用。
     *
     * @param factor 相对 [ConsolePanelSpec.CARRIER_SCALE] 的倍数（1 = 保持设计值）
     */
    fun setPanelScale(factor: Float) {
        panelScaleFactor = factor
        val scale = ConsolePanelSpec.CARRIER_SCALE * factor
        panel.components[TransformComponent::class.java]?.setScaleVector(Vector3(scale, scale, scale))
        Log.i(
            TAG_COCKPIT_SCREEN,
            String.format(java.util.Locale.US, "COCKPIT: 中间屏面板尺寸倍数 = ×%.3f（实体缩放 %.3f）", factor, scale),
        )
    }

    /**
     * 调试入口：改显隐 / 偏移 / 旧贴图外框，并回一行读数（宿主直接把它回给调试通道）。
     *
     * @param visible `null` = 不改显隐
     * @param shift （右, 上, 法线）米；`null` = 不改偏移
     * @param frame `null` = 不改；旧贴图版在贴图边缘画品红外框，**平台面板没有贴图边缘**，
     *   所以这里只记一条日志、不改变任何绘制
     * @param panelScale `null` = 不改；否则把面板实体缩放改成 `CARRIER_SCALE × 本值`
     * @return 生效后的读数（含当前位姿与偏移）
     */
    fun applyDebug(
        visible: Boolean?,
        shift: Vec3?,
        frame: Boolean? = null,
        panelScale: Float? = null,
    ): String {
        visible?.let { setVisible(it) }
        frame?.let {
            Log.i(
                TAG_COCKPIT_SCREEN,
                "COCKPIT: `cockpit screen frame` 已废弃 —— 中间屏是平台面板，没有贴图边缘可画外框",
            )
        }
        shift?.let { setShift(it.x, it.y, it.z) }
        panelScale?.let { setPanelScale(it) }
        return describe()
    }

    /** 显示 / 隐藏（不改内容；再显示时仍是同一页）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        applyVisibility()
    }

    /**
     * 父级（仪表台）的显隐结论（遮挡判定 / hud-4 收起传进来）。
     *
     * 只在这里记下"父级该不该画"，真正的 `isVisible` 永远是它与 [visible] 的乘积 ——
     * 两条来源各自独立写同一个 `isVisible` 的话，后写的那条会静默覆盖前一条
     * （2026-12-04 实测：`cockpit screen visible off` 被 4 Hz 的遮挡判定半秒内抹掉）。
     *
     * @param visible `true` = 仪表台可见
     */
    fun setParentVisible(visible: Boolean) {
        if (parentVisible == visible) return
        parentVisible = visible
        applyVisibility()
    }

    /** 把"自己想要的显隐 × 父级显隐"写给承载实体（唯一的 `isVisible` 写入口）。 */
    private fun applyVisibility() {
        val model = carrier.components[ModelComponent::class.java]
        model?.isVisible = visible && parentVisible
        // 面板四边形不认父实体的 isVisible，只能把承载实体搬到视野外（见 applyCarrierPosition）
        carrier.components[TransformComponent::class.java]?.let { applyCarrierPosition(it) }
        // 面板实体不单独写显隐（它随父实体渲染）；这里确认一下面板还在，被平台回收时打一条日志
        if (panel.components[TransformComponent::class.java] == null) {
            Log.w(TAG_COCKPIT_SCREEN, "COCKPIT: 面板实体已失效（平台回收？），中间屏将不再显示")
        }
    }

    /** 一行状态读数（调试指令 `cockpit status` 用）。 */
    fun describe(): String =
        "中间屏=${if (!visible) "隐藏" else "显示"}" +
            (if (!parentVisible) "（仪表台被遮挡/收起，实际不画）" else "") +
            String.format(
                java.util.Locale.US,
                " 面板=%dx%dpx %.1fpx/mm 尺寸=%.1fx%.1fcm 页面=%s %s 倍数=×%.3f",
                ConsolePanelSpec.WIDTH_DP,
                ConsolePanelSpec.HEIGHT_DP,
                ConsolePanelSpec.pixelsPerMillimeter(),
                ConsolePanelSpec.widthM() * 100f * panelScaleFactor,
                ConsolePanelSpec.heightM() * 100f * panelScaleFactor,
                panelPageLabel(),
                shiftText(),
                panelScaleFactor,
            )

    /**
     * 面板当前页标签（`cockpit status` 用）。
     *
     * 页面状态由宿主持有（Compose 侧订阅），这里只知道"面板建出来了"；
     * 具体页由 `cockpitScreenStatusLine` 另打一行（它读宿主自己的 [ConsoleScreenPage]）。
     */
    private fun panelPageLabel(): String = "平台面板"

    /** 释放承载实体（面板实体由平台按 key 管理，仪表台根销毁时一并回收）。 */
    fun close() {
        runCatching { carrier.destroy() }
            .onFailure { Log.w(TAG_COCKPIT_SCREEN, "COCKPIT: 中间屏承载实体释放失败 -> ${it.message}") }
    }

    companion object {

        /** 承载实体名（日志 / 场景探针 / 遮挡判定的"显隐自理"名单用）。 */
        const val ENTITY_NAME: String = "CockpitConsoleScreen"

        /**
         * 承载盒的中心退到玻璃面**之后**的距离（米）。
         *
         * 面板贴在承载盒 +z 侧（局部 z = +[CARRIER_BEHIND_M]），所以两者相加正好回到
         * 玻璃面外 [ConsoleScreenLayout.SCREEN_LIFT_M] 处 —— 面板落在玻璃上，盒子藏在仪表台里。
         * 0.06 m 也确保 1 cm 的盒子完全埋进仪表台（不会从玻璃边缘露出）。
         */
        const val CARRIER_BEHIND_M: Float = 0.06f

        /**
         * 收起时承载实体被搬到的位置（**仪表台局部**，米）：`y = −30` 远在房间地板下方。
         *
         * 与平板（`TABLET_PARKED_POSITION_M`）同一做法：平台面板的四边形**不认**
         * 父实体的 `isVisible`，所以"收起这块屏"只能把承载实体搬出视野。搬走只改一个
         * `TransformComponent`，可逆，也不会重建面板的 Compose 树。
         */
        private val PARKED_LOCAL_POSITION_M: Vector3 = Vector3(0f, -30f, 0f)

        /** 承载盒半尺寸（米）：1 cm 的小盒，只需要"能渲染 + 能当父节点"。 */
        private const val CARRIER_HALF_M: Float = 0.01f

        /**
         * 建平台面板的承载实体，并把面板挂上去。
         *
         * @param content 场景内容容器（保留参数：与设置平板同一套建实体接口，便于以后换实现）
         * @param consoleRoot 仪表台装配根（本地坐标见 [ConsoleScreenLayout]）
         * @param panelEntity `attachments.entity(CONSOLE_SCREEN_PANEL_KEY)` 取回的实体；
         *   `null` = key 没对上 / 时序太早（面板还没注册），此时**不建**承载实体
         * @return 句柄；承载盒建不出来时返回 `null`（仪表台照常显示，只是没有屏内容）
         */
        fun attach(
            content: SpatialViewContent,
            consoleRoot: Entity,
            panelEntity: Entity?,
        ): CockpitConsoleScreenRig? {
            if (panelEntity == null) {
                Log.w(TAG_COCKPIT_SCREEN, "COCKPIT: 中间屏面板实体为空（key 或时序不对），未挂载")
                return null
            }
            val carrier =
                runCatching {
                        ModelEntity(
                            // `createBox` 的第一参数是**半尺寸**（实测：传全尺寸会得到 2 倍大的盒子）
                            mesh = MeshResource.createBox(Vector3(CARRIER_HALF_M, CARRIER_HALF_M, CARRIER_HALF_M), 0f),
                            material = createCarrierMaterial(),
                        )
                    }
                    .onFailure { Log.w(TAG_COCKPIT_SCREEN, "COCKPIT: 中间屏承载盒建不出来 -> ${it.message}") }
                    .getOrNull() ?: return null
            val rig = CockpitConsoleScreenRig(carrier, panelEntity, consoleRoot)
            return runCatching {
                    carrier.setName(ENTITY_NAME)
                    consoleRoot.addChild(carrier)
                    // 面板贴在承载盒的 +z 侧（法线方向），缩放由 ConsolePanelSpec 给出（设计值 1.0）
                    panelEntity.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, 0f, CARRIER_BEHIND_M))
                        setScaleVector(
                            Vector3(
                                ConsolePanelSpec.CARRIER_SCALE,
                                ConsolePanelSpec.CARRIER_SCALE,
                                ConsolePanelSpec.CARRIER_SCALE,
                            ),
                        )
                    }
                    carrier.addChild(panelEntity)
                    rig.placedOn(consoleRoot)
                    rig.applyVisibility()
                    Log.i(
                        TAG_COCKPIT_SCREEN,
                        "COCKPIT: 中间屏已建立（平台面板）${rig.describe()}",
                    )
                    rig
                }
                .onFailure { Log.w(TAG_COCKPIT_SCREEN, "COCKPIT: 中间屏挂载失败 -> ${it.message}") }
                .getOrNull()
        }

        /**
         * 承载盒的材质：纯黑、无光照、不做色调映射。
         *
         * 它藏在仪表台里，玩家看不到 —— 只需要"能渲染"这一条（面板必须挂在能渲染的实体下）。
         * 用 Unlit 而不是 PBR：PBR 建不出来时的降级分支会让这里多一层失败面。
         */
        private fun createCarrierMaterial(): com.pico.spatial.core.ecs.resource.Material =
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0f, 0f, 0f, 1f))
                // 平台默认开映射会把深灰再压暗（KB C56）；这里本来就是纯黑，关掉免得多一次映射
                setApplyToneMapping(false)
            }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_COCKPIT_SCREEN = "SpaceTraveler"

/** 屏幕右方向（**仪表台局部**，单位向量）：与 [ConsoleScreenLayout.RIGHT_LOCAL] 同一份数据。 */
private val RIGHT_LOCAL_VEC: DoubleVec3 = ConsoleScreenLayout.RIGHT_LOCAL

/** 屏幕上方向（仪表台局部，单位向量）。 */
private val UP_LOCAL_VEC: DoubleVec3 = ConsoleScreenLayout.UP_LOCAL

/** 屏幕法线（仪表台局部，单位向量，指向玩家）。 */
private val NORMAL_LOCAL_VEC: DoubleVec3 = ConsoleScreenLayout.NORMAL_LOCAL

/**
 * 由右手正交基 `(xAxis, yAxis, zAxis)` 构造四元数（旋转矩阵 → 四元数）。
 *
 * 三个参数是基向量在父坐标里的坐标（即旋转矩阵的三列）；用 Shepperd 分支法，
 * 挑对角最大项做除数，避免 `w → 0` 时的数值放大。与 `TelescopeScreenRig` 的
 * `basisToQuat` 同一算法（那里是私有实现，见 `telescope/adapter`）。
 *
 * @return 基变换四元数（把局部坐标的向量转到父坐标）
 */
private fun basisToQuat(
    xAxis: DoubleVec3,
    yAxis: DoubleVec3,
    zAxis: DoubleVec3,
): DoubleQuat {
    val m00 = xAxis.x
    val m10 = xAxis.y
    val m20 = xAxis.z
    val m01 = yAxis.x
    val m11 = yAxis.y
    val m21 = yAxis.z
    val m02 = zAxis.x
    val m12 = zAxis.y
    val m22 = zAxis.z
    val trace = m00 + m11 + m22
    return if (trace > 0.0) {
        val s = kotlin.math.sqrt(trace + 1.0) * 2.0
        DoubleQuat(x = (m21 - m12) / s, y = (m02 - m20) / s, z = (m10 - m01) / s, w = 0.25 * s)
    } else if (m00 > m11 && m00 > m22) {
        val s = kotlin.math.sqrt(1.0 + m00 - m11 - m22) * 2.0
        DoubleQuat(x = 0.25 * s, y = (m01 + m10) / s, z = (m02 + m20) / s, w = (m21 - m12) / s)
    } else if (m11 > m22) {
        val s = kotlin.math.sqrt(1.0 + m11 - m00 - m22) * 2.0
        DoubleQuat(x = (m01 + m10) / s, y = 0.25 * s, z = (m12 + m21) / s, w = (m02 - m20) / s)
    } else {
        val s = kotlin.math.sqrt(1.0 + m22 - m00 - m11) * 2.0
        DoubleQuat(x = (m02 + m20) / s, y = (m12 + m21) / s, z = 0.25 * s, w = (m10 - m01) / s)
    }.normalized()
}
