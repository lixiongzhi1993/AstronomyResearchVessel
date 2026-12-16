package com.spacetraveler.companion.adapter

import android.util.Log
import com.spacetraveler.companion.CompanionPropShapes
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 宠物蜂鸟两件道具的**整件搬动**端口（需求 2026-12-11 第 5、8 条）。
 *
 * ## 为什么要走 `CabinFurnitureGrab`
 *
 * 抓握状态机（3 s 自锁定、同一部位才继续计时、拖动预览、松手提交）只有一份，
 * 在 `tablet/CabinFurnitureGrab` 里；两件道具只是各提供一个 [FurnitureGrabPort]。
 * 这样"抓杆 / 抓花"与"抓星图桌 / 抓传送门"的语义完全一致，模拟器上验到的落位
 * 与真机是同一条产品代码（调试后门也只替换"什么时候算抓住"）。
 *
 * ## 拖动只写实体变换，松手才吸附
 *
 * [previewOffset] 调 `CompanionSystem.previewPerch` / `previewNectar`（纯写位姿），
 * 吸附与"是否放平"的结算在 [commit] 那一帧由 `CompanionSystem.placePerch` /
 * `placeNectar` 做 —— 60 Hz 每帧吸附会让杆脚在桌沿来回跳。
 *
 * ## 坐标系
 *
 * 全部是**内容空间**（米）：手部采样在进入抓握判定前已由 `StageToContentFrame` 换算
 * （BUG-0328 §11），所以这里的锚点 / 壳直接吃 `CompanionSystem` 的实体位姿，不需要再换一次。
 *
 * @param system 宿主（本文件的两件道具都挂在它身上；它自己持有实体与房间面）
 */
class PerchGrabPort(private val system: CompanionSystem) : FurnitureGrabPort {

    /** 部位 id：与 [GrabCatalog.perch] 同一个字符串（状态机靠它判"同一部位"）。 */
    override val partId: String = GrabCatalog.perch.id

    /** 栖杆存在才可抓（鸟还没召唤 / 已经收杆时为 `false`）。 */
    override val available: Boolean
        get() = system.perchBaseM() != null

    /** 杆的几何中心（内容空间米）。 */
    override val anchorM: Vec3
        get() = system.perchBaseM()?.let { CompanionPropShapes.perchAnchorM(it, system.perchRotation()) } ?: Vec3.ZERO

    /** 抓握区半径（米）：杆长的一半（只作为读数用，判定走 [shell] 的长方体）。 */
    override val radiusM: Float
        get() = com.spacetraveler.companion.CompanionSpec.PERCH_SIZE_M.z * 0.5f

    /** 杆的长方体壳（跟着玩家转过的偏航转）。 */
    override val shell: GrabShell?
        get() {
            if (!available) return null
            val base = system.perchBaseM() ?: return null
            return CompanionPropShapes.perchShell(base, system.perchRotation())
        }

    /** 抓起那一刻的杆底座（内容空间米）；`null` = 没在拖。 */
    private var startBaseM: Vec3? = null

    /** 抓起那一刻的杆偏航（弧度）。 */
    private var startRotation = FlightQuat.IDENTITY

    override fun beginDrag(): Boolean {
        val base = system.perchBaseM() ?: return false
        startBaseM = base
        startRotation = system.perchRotation()
        return true
    }

    override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
        val start = startBaseM ?: return
        system.previewPerch(start + deltaM, CompanionPropShapes.yawQuaternion(yawRadians) * startRotation)
    }

    override fun clearPreview() {
        val start = startBaseM ?: return
        system.previewPerch(start, startRotation)
    }

    override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
        val start = startBaseM ?: return false
        startBaseM = null
        return system.placePerch(start + deltaM, CompanionPropShapes.yawQuaternion(yawRadians) * startRotation)
    }
}

/**
 * 天星花蜜的整件搬动端口（需求 2026-12-11 §8：玩家可以抓握到平面 mesh 放好）。
 *
 * **即时抓握**（部位 [GrabCatalog.nectar] 的语义是 `INSTANT`，见 2026-12-11 14:0x 的修正）：
 * 握拳贴住就当帧搬动，不等 3 s。
 *
 * **只改位置**（[acceptsYaw] = `false`）：花必须永远平放，否则鸟的吸食动作会歪。
 * 所以 [previewOffset] 收到的偏航恒为 0 —— 这是 `CabinFurnitureGrab` 按 [acceptsYaw]
 * 钉住的，不是本类自己忽略参数。
 *
 * @param system 宿主
 */
class NectarGrabPort(private val system: CompanionSystem) : FurnitureGrabPort {

    /** 部位 id：与 [GrabCatalog.nectar] 同一个字符串。 */
    override val partId: String = GrabCatalog.nectar.id

    /** 场景里有花才可抓。 */
    override val available: Boolean
        get() = system.nectarBaseM() != null

    /** 花的几何中心（内容空间米）。 */
    override val anchorM: Vec3
        get() = system.nectarBaseM()?.let(CompanionPropShapes::nectarAnchorM) ?: Vec3.ZERO

    /** 抓握区半径（米）：花盆最大半宽（只作为读数用，判定走 [shell] 的长方体）。 */
    override val radiusM: Float
        get() = com.spacetraveler.companion.CompanionSpec.FLOWER_SIZE_M.x * 0.5f

    /**
     * 不跟手腕转：花的姿态恒为平放（用户 2026-12-11 14:0x：吸食动作不能歪）。
     *
     * 生效方式在 `CabinFurnitureGrab`：它按这个位把偏航钉成 0，读数也写"固定"。
     */
    override val acceptsYaw: Boolean = false

    /** 花盆的长方体壳（轴对齐：花没有玩家可转的偏航）。 */
    override val shell: GrabShell?
        get() {
            if (!available) return null
            val base = system.nectarBaseM() ?: return null
            return CompanionPropShapes.nectarShell(base)
        }

    /** 抓起那一刻的花盆底面（内容空间米）；`null` = 没在拖。 */
    private var startBaseM: Vec3? = null

    override fun beginDrag(): Boolean {
        startBaseM = system.nectarBaseM() ?: return false
        return true
    }

    override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
        val start = startBaseM ?: return
        system.previewNectar(start + deltaM)
    }

    override fun clearPreview() {
        val start = startBaseM ?: return
        system.previewNectar(start)
    }

    override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
        val start = startBaseM ?: return false
        startBaseM = null
        Log.i(TAG_PROP_GRAB, "COMPANION-GRAB: 花松手 → 交给吸附落位")
        return system.placeNectar(start + deltaM)
    }
}

private const val TAG_PROP_GRAB = "SpaceTraveler"
