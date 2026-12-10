package com.spacetraveler.tablet

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.interaction.GrabCalibrationBoxes
import com.spacetraveler.interaction.GrabCalibrationFit
import com.spacetraveler.interaction.GrabCalibrationSession
import com.spacetraveler.interaction.GrabCalibrationTexts
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabPart
import com.spacetraveler.interaction.GrabPointCorrection
import com.spacetraveler.interaction.calibrationCorners
import com.spacetraveler.interaction.GrabCalibrationGesture
import com.spacetraveler.interaction.GRAB_CALIBRATION_SPACE_VERSION
import com.spacetraveler.interaction.grabBoxCorners
import com.spacetraveler.interaction.shouldDiscardGrabCalibration
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3

/**
 * 握持标点的宿主侧：设置页单选、黄/绿点、手势确认、按部位记住房间平移。
 *
 * 领域计算在 `interaction/GrabCalibration`（不碰平台）。这里只做三件平台的事：
 * 从已经在场的物体上取出八个顶点、把点画出来、把采用的平移交给各个抓握判定。
 *
 * 平移存在本机偏好里，重启后还在。没标过的部位不写条目，判定侧减去的是 0。
 *
 * @param editor 舱内宿主（同模块，读它的物体位姿与手部采样）
 * @param context 用来读写偏好
 */
class GrabCalibrationHost(
    private val editor: PortholeEditorHost,
    context: Context,
) {

    /** 玩家能标的部位（望远镜已去掉，含天体唱片机即时抓握）。 */
    val options: List<GrabPart> = GrabCatalog.calibrationOptions()

    /** 当前单选的部位 id；`null` = 没在标，点全部藏起。设置页读它画勾。 */
    var selectedId: String? by mutableStateOf(null)
        private set

    /** 设置页上的一句状态。空串 = 用布局里的说明文字。 */
    var statusLine: String by mutableStateOf("")
        private set

    /** 已采用的房间平移。各个抓握判定每帧来读，不跟物体偏航转。 */
    val correction: GrabPointCorrection = GrabPointCorrection()

    /** 这一轮八点的进度。换选项就重置，已采用的平移不跟着清。 */
    private val session = GrabCalibrationSession()

    /** 八个小球。 */
    private val markers = GrabCalibrationMarkers()

    /** 偏好：每个部位一行 `x,y,z`（米）。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** 帧循环可能不在主线程，提示文字回到主线程再写，Compose 才重组得到。 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 上一句已经交给设置页的文字。同一句不重复投递，避免物体还没放出来时每帧刷一次。 */
    private var lastPublished: String = ""

    init {
        // 口径迁移：旧标定的平移可能含两个坐标空间之间的差，见 GRAB_CALIBRATION_SPACE_VERSION。
        val savedVersion =
            (preferences.all[KEY_SPACE_VERSION] as? Int)
        val hasEntries = preferences.all.keys.any { it != KEY_SPACE_VERSION }
        if (shouldDiscardGrabCalibration(savedVersion = savedVersion, hasEntries = hasEntries)) {
            preferences.edit().clear().putInt(KEY_SPACE_VERSION, GRAB_CALIBRATION_SPACE_VERSION).apply()
            Log.i(
                TAG,
                "GRAB-CALIB: 旧标定已作废（空间口径 ${savedVersion ?: "无版本"} → v$GRAB_CALIBRATION_SPACE_VERSION），" +
                    "各部位抓握先按 0 平移判定，需要的话到设置页重标一次",
            )
        } else if (savedVersion == null) {
            // 干净安装：只记口径版本，不写任何部位条目
            preferences.edit().putInt(KEY_SPACE_VERSION, GRAB_CALIBRATION_SPACE_VERSION).apply()
        }
        val saved = HashMap<String, Vec3>()
        for ((key, value) in preferences.all) {
            // 版本键不是平移；其它键的值可能被别处写成非字符串，这里一律按"没标过"处理
            if (key == KEY_SPACE_VERSION) continue
            val parsed = parseShift(value as? String) ?: continue
            saved[key] = parsed
        }
        correction.import(saved)
    }

    /**
     * 选中一件，从头开始标它。
     *
     * 再点一次同一件也重新来过（八点清掉），已经采用的平移要等新的八点收拢才覆盖。
     *
     * @param partId 部位 id；不在 [options] 里的忽略
     */
    fun select(partId: String) {
        if (options.none { it.id == partId }) return
        selectedId = partId
        session.reset()
        publish(GrabCalibrationTexts.prompt(0))
    }

    /**
     * 把「追踪点减本部位平移」接到各个抓握判定上。
     *
     * 每帧调用，而且要在抓握判定**之前**：判定对象有的是后来才建出来的
     * （座舱三件套），只在构造时接一次会漏。
     */
    fun bindAdjust() {
        val adjust = { partId: String, hand: Vec3 -> correction.adjusted(partId, hand) }
        editor.cockpitGrab?.handAdjust = adjust
        editor.tabletGrab.handAdjust = adjust
        editor.cabinPortholeGrab.handAdjust = adjust
        editor.furnitureGrab.handAdjust = adjust
        editor.navAnchorHandGrab.handAdjust = adjust
        editor.musicBoxSystem?.grabHandAdjust = { hand -> correction.adjusted(GrabCatalog.musicBox.id, hand) }
    }

    /**
     * 画点，并在手势停稳时把当前顶点记下来。
     *
     * 变绿不看食指离顶点的距离。物体还没放出来时不画点，也不计手势。
     *
     * @param deltaSeconds 距上一帧的秒数
     */
    fun advance(deltaSeconds: Float) {
        val partId = selectedId
        if (partId == null) {
            markers.sync(editor.content, emptyList(), 0)
            return
        }
        val corners = cornersOf(partId)
        if (corners == null || corners.size != CORNER_NEED) {
            markers.sync(editor.content, emptyList(), 0)
            publish(GrabCalibrationTexts.missing())
            return
        }
        markers.sync(editor.content, corners, session.captured)
        if (session.fit == null && lastPublished == GrabCalibrationTexts.missing()) {
            publish(GrabCalibrationTexts.prompt(session.captured))
        }
        val posed = editor.sampleCabinHand().firstOrNull { GrabCalibrationGesture.matches(it) }
        val tip = posed?.let { GrabCalibrationGesture.indexTipM(it) }
        val corner = corners.getOrNull(session.captured)
        val step = session.advance(deltaSeconds, posed != null, corner, tip)
        if (!step.justCaptured) return
        when (val fit = step.fit) {
            is GrabCalibrationFit.Applied -> {
                correction.set(partId, fit.shiftM)
                preferences.edit().putString(partId, formatShift(fit.shiftM)).apply()
                publish(GrabCalibrationTexts.applied(fit.shiftM, fit.spreadM))
            }
            is GrabCalibrationFit.Rejected -> publish(GrabCalibrationTexts.rejected(fit.spreadM))
            null -> publish(GrabCalibrationTexts.prompt(session.captured))
        }
    }

    /**
     * 这件物体现在的八个顶点（米，Stage）。
     *
     * 座舱件与平板用规划好的局部盒乘上实体姿态。舷窗 / 星图桌 / 传送门用现场壳，
     * 因为它们的尺寸不是固定的。还没放出来返回 `null`。
     *
     * @param partId 部位 id
     */
    private fun cornersOf(partId: String): List<Vec3>? =
        when (partId) {
            GrabCatalog.joystick.id,
            GrabCatalog.joystickLever.id,
            GrabCatalog.throttle.id,
            GrabCatalog.throttleLever.id,
            GrabCatalog.console.id,
            -> cockpitCorners(partId)
            GrabCatalog.tablet.id -> tabletCorners()
            GrabCatalog.musicBox.id -> musicBoxCorners()
            GrabCatalog.navAnchor.id -> navAnchorCorners()
            GrabCatalog.porthole.id,
            GrabCatalog.portholeGlass.id,
            -> editor.cabinPortholeGrab.calibrationShell(partId)?.calibrationCorners()
            GrabCatalog.starMap.id,
            GrabCatalog.portal.id,
            -> editor.furnitureGrab.calibrationShell(partId)?.calibrationCorners()
            else -> null
        }

    /** 座舱件：局部盒 × 根实体的位置与姿态。根还没建出来时 `null`。 */
    private fun cockpitCorners(partId: String): List<Vec3>? {
        val box = GrabCalibrationBoxes.of(partId) ?: return null
        val fixture = editor.cockpitRig?.grabFixture(partId) ?: return null
        val origin = fixture.positionM()?.toVec3() ?: return null
        val rotation = fixture.rootQuat() ?: FlightQuat.IDENTITY
        return grabBoxCorners(box.centerM, box.halfM, origin, rotation)
    }

    /** 平板背板上的局部盒。背板还没建出来时 `null`。 */
    private fun tabletCorners(): List<Vec3>? {
        val box = GrabCalibrationBoxes.of(GrabCatalog.tablet.id) ?: return null
        val (origin, rotation) = entityPoseOf(editor.tabletBackplate) ?: return null
        return grabBoxCorners(box.centerM, box.halfM, origin, rotation)
    }

    /** 中心乐器：±0.10 m 的盒子摆在乐器中心，跟着乐器的旋转。没召唤时 `null`。 */
    private fun musicBoxCorners(): List<Vec3>? {
        val (center, rotation) = editor.musicBoxSystem?.instrumentCalibrationPose() ?: return null
        val half = GrabCalibrationBoxes.MUSIC_BOX_HALF_M
        return grabBoxCorners(Vec3.ZERO, Vec3(half, half, half), center, rotation)
    }

    /** 锚点模型：±0.12 m 的盒子摆在模型中心。还没摆过时 `null`。 */
    private fun navAnchorCorners(): List<Vec3>? {
        val center = editor.navAnchorPositionM ?: return null
        val half = GrabCalibrationBoxes.NAV_ANCHOR_HALF_M
        return grabBoxCorners(Vec3.ZERO, Vec3(half, half, half), center, FlightQuat.IDENTITY)
    }

    /** 把提示写到设置页。已经在主线程就直接写，否则丢回主线程。同一句不重复写。 */
    private fun publish(text: String) {
        if (text == lastPublished) return
        lastPublished = text
        if (Looper.myLooper() == Looper.getMainLooper()) {
            statusLine = text
        } else {
            mainHandler.post { statusLine = text }
        }
    }

    /** 偏好里的一行 `x,y,z`（米）。解析失败返回 `null`，这行就当没标过。 */
    private fun parseShift(raw: String?): Vec3? {
        val parts = raw?.split(',') ?: return null
        if (parts.size != 3) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        val z = parts[2].toFloatOrNull() ?: return null
        return Vec3(x, y, z)
    }

    /** 写成偏好里的一行。 */
    private fun formatShift(shift: Vec3): String = "${shift.x},${shift.y},${shift.z}"
}

/** 偏好文件名。与别的设置分开，清掉这一份不会动星空画质那些。 */
private const val PREFERENCES_NAME: String = "grab_calibration"

/**
 * 偏好里的**口径版本**键。它存的不是米，是"这些平移是在哪套坐标口径下量的"。
 *
 * 用独立键而不是文件名带版本：文件名变了旧条目会永远留在盘上，也没法在日志里说清
 * "作废了几条"。
 */
private const val KEY_SPACE_VERSION: String = "space_version"

/**
 * 日志标签。与舱内其它日志同一个 tag：`logcat` 里按 `SpaceTraveler` 过滤时这一条也在，
 * 按 `GRAB-CALIB` 前缀单独筛也还在（行的 message 自带前缀）。
 */
private const val TAG: String = "SpaceTraveler"

/** 顶点数。写在宿主侧是为了不在每一处调用再 import 常量。与领域侧的 8 是同一个数。 */
private const val CORNER_NEED: Int = 8
