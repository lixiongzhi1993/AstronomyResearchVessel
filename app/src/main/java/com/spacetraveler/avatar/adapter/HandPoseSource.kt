package com.spacetraveler.avatar.adapter

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose as SdkHandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandJointSource
import com.spacetraveler.avatar.HandSampleGuard
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.avatar.gesture.HandGesture
import com.spacetraveler.avatar.gesture.HandGestureSynthesis
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.findActivity
import com.spacetraveler.platform.queuePermission
import com.spacetraveler.platform.toVec3
import kotlin.math.PI

/**
 * 手部数据的**适配层**：唯一 `import com.pico.spatial.tracking.hand.*` 的地方。
 *
 * ## 两条来源，一条出口
 *
 * | 条件 | 来源 | 给什么 |
 * | --- | --- | --- |
 * | 手部追踪已授权且平台在给数据 | `HandTrackingProvider` | 26 个关节（`position` + `rotation`） |
 * | 否则（手柄 / 模拟器 / 权限被拒 / 不在 Full Space） | `ControllerTrackingProvider` | 左右腕位姿（无手指） |
 *
 * 上层不需要知道来自哪条：`HandFrame.source` 会说明。
 *
 * ## 平台事实（不要当成已验证）
 *
 * | 项 | 依据 | 档位 |
 * | --- | --- | --- |
 * | `HandTrackingProvider` / `HandTrackingData` / `HandJoint`（26 枚举）在 SDK 里存在 | `api-reference/com.pico.spatial.tracking.hand.md` | 官方文档 |
 * | 手部数据需要 **Full Space** + `com.picovr.permission.HAND_TRACKING` | 官方《手部追踪》原文 | 官方文档（未实测） |
 * | 没权限时 `supportState` 是 `WITHOUT_PERMISSION`、不在 Full Space 时是 `NOT_IN_FULL_SPACE` | `DataProvider.SupportState` 文档 | 官方文档 |
 * | 模拟器眼手模式可给 26 关节（需开实验室设置） | KB 03 §1.1 | 模拟器已验证（文档口径） |
 * | 模拟器手柄位姿是**静态占位** | KB C37 | 模拟器已验证 |
 * | **同一进程里两个 `ControllerTrackingProvider` 同时 `start()` 是否冲突** | 未测（`ThumbstickInput` 已经有一个） | **未验证** |
 * | 真机上两条来源的实际跟随质量（延迟 / 抖动） | 未测 | **未验证** |
 *
 * ## 权限
 *
 * 清单里声明 + 运行时申请，缺一不可。这里**主动申请一次**（找到 Activity 时），
 * 之后每秒最多重试一次 `start()`：用户在系统弹窗里点"允许"之后不需要重启应用。
 * 拿不到就静默降级到手柄，并打一行日志 —— 没有手的形象仍然能走能跑。
 *
 * ⚠️ 警告（BUG-0411，发布阻断级，禁止删除 / 回退）：
 * 构造传入的 [Context] 必须能经 `findActivity()` 找到 Activity（宿主必须传保留 Activity
 * 包装链的 context，禁止传 `applicationContext`）；[requestHandPermissionOnce] 必须先
 * `findActivity()` 成功、再置位 `permissionRequested`。两者任一被改回旧写法，真机首次安装
 * 时 `HAND_TRACKING` 权限不会弹窗，舱内手势交互全部不可用。
 */
class HandPoseSource(private val context: Context) : HandJointSource {

    /** 项目名（日志与调试回执用）。 */
    override val label: String = "手部追踪/手柄"

    /** 手部追踪通道（26 关节）。 */
    private val handProvider = HandTrackingProvider()
    private val samples = HandSampleGuard()

    /**
     * 手柄通道（腕位姿）。
     *
     * 注意它与 `locomotion/adapter/ThumbstickInput` 里那个是**两个实例**：那条链路只读摇杆轴。
     * 平台是否允许两个提供者并存没有验证过，所以两边的 `start()` 结果都单独打日志，
     * 任何一边失败都只是那一条来源不可用（不会让另一条跟着死）。
     */
    private val controllerProvider = ControllerTrackingProvider()

    /** 手柄通道是否已启动（与手部追踪独立）。 */
    private var controllerStarted = false

    /** 手部追踪通道是否已启动。 */
    private var handStarted = false

    /**
     * 是否已经向系统要过一次权限（只自动要一次，之后等用户 / `pm grant`）。
     *
     * ⚠️ 只在 [requestHandPermissionOnce] 确认 `findActivity()` 成功之后才能置 `true`；
     * 提前置位会让本实例永久跳过申请（BUG-0411），故该字段只允许在那一处写 `true`。
     */
    private var permissionRequested = false

    /** 是否已经打过"找不到 Activity"的降级日志（每秒重试时避免刷屏）。 */
    private var loggedMissingActivity = false

    /** 下一次重试手部追踪的时刻（毫秒）；0 = 立刻可试。 */
    private var nextHandRetryAtMs: Long = 0L

    /** 是否打过"手部追踪已可用"的日志（只打一次，避免逐帧刷屏）。 */
    private var loggedHandAvailable = false

    /** 是否正在注入假位姿（`avatar hand inject on`）。 */
    private var injected = false

    /**
     * 正在注入的**合成手势**（`avatar gesture <name>`）；`null` = 不注入。
     *
     * 与 [injected] 分开：那个是"张开手缓慢摆"的挂件取证，这个是"手势语义"取证。
     * 两者都走 [sample] 同一出口，产品链路不区分来源。
     */
    private var injectedGesture: HandGesture? = null

    /**
     * 最近一次**失败原因**（给 `avatar hand status`：区分"没权限"与"没数据"）。
     *
     * `null` = 还没试过 / 正常。
     */
    var lastIssue: String? = null
        private set

    override fun start(): Boolean {
        val controllerOk =
            runCatching { controllerProvider.start() }
                .onFailure { Log.w(TAG_HAND, "HAND: 手柄追踪启动失败 -> ${it.message}") }
                .getOrNull()
                ?.let { result ->
                    Log.i(
                        TAG_HAND,
                        "HAND: 手柄追踪 start=$result state=${controllerProvider.state} " +
                            "support=${controllerProvider.supportState}",
                    )
                    true
                } ?: false
        controllerStarted = controllerOk
        tryStartHandTracking(force = true)
        Log.i(
            TAG_HAND,
            "HAND: 数据源已启动 手柄=$controllerOk 手部追踪=$handStarted " +
                "权限=${if (handPermissionGranted()) "已授予" else "未授予"}" +
                (lastIssue?.let { " 问题=$it" } ?: ""),
        )
        return controllerOk || handStarted
    }

    override fun stop() {
        samples.reset()
        if (controllerStarted) {
            controllerStarted = false
            runCatching { controllerProvider.stop() }
                .onFailure { Log.w(TAG_HAND, "HAND: 手柄追踪停止失败 -> ${it.message}") }
        }
        if (handStarted) {
            handStarted = false
            runCatching { handProvider.stop() }
                .onFailure { Log.w(TAG_HAND, "HAND: 手部追踪停止失败 -> ${it.message}") }
        }
    }

    override fun sample(): List<HandFrame> {
        injectedGesture?.let { gesture ->
            // 合成手势只用右手：项目里指向 / 确认 / 抓握都按右手主权（见手势方案 §2）。
            // 手枪类手势向下俯 35°：水平食指射线与地面平行，`GunAim.sample` 永远求不到落点，
            // 模拟器上就验不到"指向 → 确认 → 移动"这条链路。
            val aimPitch = if (gesture == HandGesture.GUN_AIM || gesture == HandGesture.GUN_CONFIRM) 35f else 0f
            return listOf(
                HandGestureSynthesis.frame(gesture, side = HandSide.RIGHT, aimPitchDegrees = aimPitch),
            )
        }
        if (injected) return injectedFrames()
        val fromHands = sampleHandTracking()
        if (fromHands.isNotEmpty()) return fromHands
        return sampleControllers()
    }

    /**
     * 注入一帧假的"张开手"位姿（`avatar hand inject on|off`）。
     *
     * 为什么需要：模拟器的手柄位姿是静态占位（KB C37），手部追踪要开实验室设置；
     * 没有一条换得动的输入，"手挂件到底会不会跟着动"就只能靠读代码。
     * 注入走的是**同一条** [sample] 出口，所以验的是产品链路本身，不是另写一条旁路。
     *
     * @param enabled true = 打开（右手摆在脸前 40 cm，缓慢左右摆）；false = 关闭
     */
    fun injectTestPose(enabled: Boolean) {
        injected = enabled
        if (enabled) injectedGesture = null
        Log.i(TAG_HAND, "HAND: 调试注入 ${if (enabled) "打开（右手摆在脸前）" else "关闭"}")
    }

    /**
     * 注入一个**合成手势**（`avatar gesture <name>|off`），用于模拟器上验手势链路。
     *
     * 注入帧的掌心固定在 Stage 原点上方 1.25 m、身前 0.38 m；食指朝 −Z（正前方），
     * 足以让地面求交落在角色正前方，不依赖手柄 / 手部追踪。
     *
     * @param gesture 要注入的手势；`null` = 关闭注入并回到真实输入
     */
    fun injectGesture(gesture: HandGesture?) {
        injectedGesture = gesture
        if (gesture != null) injected = false
        Log.i(TAG_HAND, "HAND: 手势注入 ${gesture?.name ?: "关闭"}")
    }

    /** 当前注入的手势（`avatar gesture status` 用；`null` = 未注入）。 */
    fun injectedGestureOrNull(): HandGesture? = injectedGesture

    /** 当前是否在注入假位姿。 */
    fun isInjecting(): Boolean = injected

    /** 手部追踪通道是否拿到数据（`avatar hand status` 用）。 */
    fun handTrackingActive(): Boolean = handStarted

    /** 手部追踪的 `SupportState` 名（人读用；没启动时是 `null`）。 */
    fun handSupportName(): String? =
        if (!handStarted) null else runCatching { handProvider.supportState.name }.getOrNull()

    /** 手部追踪：26 关节逐帧搬过来。 */
    private fun sampleHandTracking(): List<HandFrame> {
        if (!handStarted) {
            tryStartHandTracking(force = false)
            if (!handStarted) return emptyList()
        }
        val data = runCatching { handProvider.latestData }.getOrNull() ?: return emptyList()
        val frames = ArrayList<HandFrame>(2)
        // 追踪尚未建立时平台会给"26 关节全压在 Stage 原点"的占位帧：它会判成握拳、
        // 抢走控制权并把判定点变成世界原点（BUG-0333）。这种帧一律当"没有这只手"。
        val now = System.nanoTime()
        data.left
            ?.let { frameOf(HandSide.LEFT, it, data.leftPinch?.takeIf { pinch -> pinch.isReady }?.pinchValue ?: 0f) }
            ?.takeIf { samples.accept(it, now) }
            ?.let { frames += it }
        data.right
            ?.let { frameOf(HandSide.RIGHT, it, data.rightPinch?.takeIf { pinch -> pinch.isReady }?.pinchValue ?: 0f) }
            ?.takeIf { samples.accept(it, now) }
            ?.let { frames += it }
        return frames
    }

    /** SDK 的一只手 → 项目的一帧（关节按枚举逐条映射，不认识的关节丢弃）。 */
    private fun frameOf(side: HandSide, pose: SdkHandPose, gripAmount: Float): HandFrame {
        val joints = LinkedHashMap<HandJointKind, HandJointPose>(26)
        for (joint in pose.handJoints) {
            val kind = kindOf(joint) ?: continue
            joints[kind] =
                HandJointPose(
                    positionM = joint.position.toVec3(),
                    rotation =
                        FlightQuat(joint.rotation.x, joint.rotation.y, joint.rotation.z, joint.rotation.w)
                            .normalized(),
                )
        }
        return HandFrame(
            side = side,
            joints = joints,
            source = HandSource.HAND_TRACKING,
            gripAmount = gripAmount.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
        )
    }

    /** 手柄：只有腕位姿（模拟器恒为静态占位，KB C37）。 */
    private fun sampleControllers(): List<HandFrame> {
        if (!controllerStarted) return emptyList()
        val data = runCatching { controllerProvider.latestData }.getOrNull() ?: return emptyList()
        val frames = ArrayList<HandFrame>(2)
        data.left?.let {
            frames += controllerFrame(HandSide.LEFT, it.position.toVec3(), it.rotation)
        }
        data.right?.let {
            frames += controllerFrame(HandSide.RIGHT, it.position.toVec3(), it.rotation)
        }
        return frames
    }

    /** 手柄位姿 → 一帧（只填 WRIST：手挂件只需要腕位姿）。 */
    private fun controllerFrame(
        side: HandSide,
        position: Vec3,
        rotation: com.pico.spatial.core.math.Quat,
    ): HandFrame =
        HandFrame(
            side = side,
            joints =
                mapOf(
                    HandJointKind.WRIST to
                        HandJointPose(
                            positionM = position,
                            rotation =
                                FlightQuat(rotation.x, rotation.y, rotation.z, rotation.w).normalized(),
                        ),
                ),
            source = HandSource.CONTROLLER,
        )

    /**
     * 调试注入：两只手都摆在**视野内**、手指朝前，位置随正弦缓慢摆动（看得出"在跟"）。
     *
     * 摆位依据：模拟器的眼位在 Stage 高度 [INJECT_EYE_HEIGHT_M] 且朝 −Z，
     * 竖直半视场约 45°，所以"手比眼低 0.15 m、往前 0.4 m"≈ 俯角 21°，一定在画里；
     * 按真实垂手的高度（低 0.4–0.6 m）摆会落到视野下缘之外，验不了。
     * 旋转用 `+90° 绕 Y`：挂件局部 +X 是指尖方向，转完指尖指向 −Z（正前方）。
     */
    private fun injectedFrames(): List<HandFrame> {
        val time = System.nanoTime() * NANOS_TO_SECONDS
        val sway = kotlin.math.sin(time.toFloat() * 1.5f) * 0.05f
        val right =
            HandFrame(
                side = HandSide.RIGHT,
                joints =
                    mapOf(
                        HandJointKind.WRIST to
                            HandJointPose(
                                positionM = Vec3(0.16f + sway, INJECT_EYE_HEIGHT_M - 0.15f, -0.38f),
                                rotation = FINGERS_FORWARD,
                            ),
                    ),
                source = HandSource.INJECTED,
            )
        val left =
            HandFrame(
                side = HandSide.LEFT,
                joints =
                    mapOf(
                        HandJointKind.WRIST to
                            HandJointPose(
                                positionM = Vec3(-0.16f - sway, INJECT_EYE_HEIGHT_M - 0.21f, -0.42f),
                                rotation = FINGERS_FORWARD,
                            ),
                    ),
                source = HandSource.INJECTED,
            )
        return listOf(left, right)
    }

    /** 启动手部追踪（每 [HAND_RETRY_INTERVAL_MS] 最多重试一次）；没权限时顺手要一次。 */
    private fun tryStartHandTracking(force: Boolean) {
        if (handStarted) return
        val now = System.currentTimeMillis()
        if (!force && now < nextHandRetryAtMs) return
        nextHandRetryAtMs = now + HAND_RETRY_INTERVAL_MS
        if (!handPermissionGranted()) {
            lastIssue = "HAND_TRACKING 权限未授予"
            requestHandPermissionOnce()
            return
        }
        val result =
            runCatching { handProvider.start() }
                .onFailure {
                    lastIssue = "手部追踪启动抛异常：${it.message}"
                    Log.w(TAG_HAND, "HAND: 手部追踪启动失败 -> ${it.message}")
                }
                .getOrNull()
        val support = runCatching { handProvider.supportState.name }.getOrNull()
        handStarted = result != null
        if (!handStarted) return
        if (result == com.pico.spatial.tracking.DataProvider.StartResult.SUCCESS) {
            lastIssue = null
            if (!loggedHandAvailable) {
                loggedHandAvailable = true
                Log.i(TAG_HAND, "HAND: 手部追踪可用（26 关节）support=$support")
            }
        } else {
            // PENDING：权限齐了但平台还没给数据（常见于不在 Full Space / 设备不支持）
            lastIssue = "手部追踪 PENDING（support=$support）"
            if (!loggedHandAvailable) {
                loggedHandAvailable = true
                Log.i(TAG_HAND, "HAND: 手部追踪 start=$result support=$support（等平台给数据）")
            }
        }
    }

    /**
     * 运行时申请 `HAND_TRACKING`；没有 Activity 就先记下原因，等下一条重试再试。
     *
     * ⚠️ 警告（BUG-0411，发布阻断级，禁止删除 / 回退）：必须先确认拿到 Activity 再置
     * [permissionRequested]。之前先置位导致一次找不到 Activity 就永久放弃申请，
     * 真机首次安装后权限永远不会弹出、舱内手势全部失效。
     * 后续改动不得调整这个先后顺序，也不得删掉 `findActivity()` 判空分支。
     */
    private fun requestHandPermissionOnce() {
        if (permissionRequested) return
        // ⚠️ 这里之后才能置 permissionRequested = true：顺序反了即复现 BUG-0411。
        val activity = context.findActivity()
        if (activity == null) {
            lastIssue = "没有 Activity，无法申请 HAND_TRACKING"
            if (!loggedMissingActivity) {
                loggedMissingActivity = true
                Log.w(TAG_HAND, "HAND: 没有 Activity，无法申请 HAND_TRACKING（手挂件降级到手柄位姿）")
            }
            return
        }
        if (!activity.queuePermission(HAND_TRACKING_PERMISSION, HAND_TRACKING_REQUEST_CODE)) return
        permissionRequested = true
        Log.i(TAG_HAND, "HAND: 已排队 $HAND_TRACKING_PERMISSION，等待授权")
    }

    /** 当前进程是否已拿到手部追踪权限。 */
    private fun handPermissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    /** SDK 关节枚举 → 项目枚举（不认识的一律丢掉，不退化成别的关节）。 */
    private fun kindOf(joint: HandJoint): HandJointKind? =
        when (joint.index) {
            HandJoint.Index.PALM -> HandJointKind.PALM
            HandJoint.Index.WRIST -> HandJointKind.WRIST
            HandJoint.Index.THUMB_METACARPAL -> HandJointKind.THUMB_METACARPAL
            HandJoint.Index.THUMB_PROXIMAL -> HandJointKind.THUMB_PROXIMAL
            HandJoint.Index.THUMB_DISTAL -> HandJointKind.THUMB_DISTAL
            HandJoint.Index.THUMB_TIP -> HandJointKind.THUMB_TIP
            HandJoint.Index.INDEX_METACARPAL -> HandJointKind.INDEX_METACARPAL
            HandJoint.Index.INDEX_PROXIMAL -> HandJointKind.INDEX_PROXIMAL
            HandJoint.Index.INDEX_INTERMEDIATE -> HandJointKind.INDEX_INTERMEDIATE
            HandJoint.Index.INDEX_DISTAL -> HandJointKind.INDEX_DISTAL
            HandJoint.Index.INDEX_TIP -> HandJointKind.INDEX_TIP
            HandJoint.Index.MIDDLE_METACARPAL -> HandJointKind.MIDDLE_METACARPAL
            HandJoint.Index.MIDDLE_PROXIMAL -> HandJointKind.MIDDLE_PROXIMAL
            HandJoint.Index.MIDDLE_INTERMEDIATE -> HandJointKind.MIDDLE_INTERMEDIATE
            HandJoint.Index.MIDDLE_DISTAL -> HandJointKind.MIDDLE_DISTAL
            HandJoint.Index.MIDDLE_TIP -> HandJointKind.MIDDLE_TIP
            HandJoint.Index.RING_METACARPAL -> HandJointKind.RING_METACARPAL
            HandJoint.Index.RING_PROXIMAL -> HandJointKind.RING_PROXIMAL
            HandJoint.Index.RING_INTERMEDIATE -> HandJointKind.RING_INTERMEDIATE
            HandJoint.Index.RING_DISTAL -> HandJointKind.RING_DISTAL
            HandJoint.Index.RING_TIP -> HandJointKind.RING_TIP
            HandJoint.Index.LITTLE_METACARPAL -> HandJointKind.LITTLE_METACARPAL
            HandJoint.Index.LITTLE_PROXIMAL -> HandJointKind.LITTLE_PROXIMAL
            HandJoint.Index.LITTLE_INTERMEDIATE -> HandJointKind.LITTLE_INTERMEDIATE
            HandJoint.Index.LITTLE_DISTAL -> HandJointKind.LITTLE_DISTAL
            HandJoint.Index.LITTLE_TIP -> HandJointKind.LITTLE_TIP
        }
}

/** 手部追踪权限（官方《手部追踪》原文；只写在清单里不够，必须运行时申请）。 */
private const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"

/** 权限请求码（任意非 0 且本应用内唯一即可）。 */
private const val HAND_TRACKING_REQUEST_CODE = 0x48AD

/** 没权限时重试间隔（毫秒）：用户点完系统弹窗后最多这么久就能用上。 */
private const val HAND_RETRY_INTERVAL_MS = 1000L

/** 纳秒 → 秒。 */
private const val NANOS_TO_SECONDS = 1e-9

/**
 * 模拟器眼位的 Stage 高度（米）。
 *
 * 依据：`SURFACE-WORLD: 锚点已钉 脚下=(0.00, 0.00, 0.00) 眼高=1.65m`。
 * 只用于**调试注入**把假手摆进视野，产品链路不读它。
 */
private const val INJECT_EYE_HEIGHT_M = 1.65f

/**
 * 注入手的手指朝向：绕 +Y 转 90°。
 *
 * 手挂件的局部 +X 是指尖方向，绕 +Y 转 90° 把 +X 转到 −Z，
 * 即"指尖朝正前方"，看起来才像伸出去的手。
 */
private val FINGERS_FORWARD: FlightQuat =
    FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2.0).toFloat())

private const val TAG_HAND = "SpaceTraveler"
