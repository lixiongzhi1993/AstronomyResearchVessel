package com.spacetraveler.starmap.adapter

import android.util.Log
import com.spacetraveler.interaction.FurnitureGrabPort
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.starmap.StarMapSandbox
import com.spacetraveler.starmap.starMapTableShellOf

/**
 * 三维星图**下方白桌**的整件搬动（用户 2026-12-07 R5.6：3 s 自锁定，整桌平移 / 旋转）。
 *
 * ## 为什么抓桌不抓球
 *
 * 球是内容（星系点云 / 壳 / 航点），它自己有一套手势（`StarMapGestureDelta`：转视角、缩放）。
 * 伸手抓到球上就搬走整张桌子，会让"看星图"变成"搬家"。清单里登记的是 `starmap` 部位、
 * 抓握区 `下方白桌`（见 [GrabCatalog.starMap]）。
 *
 * ## 拖动只搬沙盘实体
 *
 * [StarMapSandboxHost.previewAnchorStageM] 只写沙盘根实体的变换：桌 / 点云 / 壳 / 航点
 * 一起走，控制台背板与支臂**留在原地**直到松手。否则 60 Hz 拖动期间那块平台 2D 面板
 * 每帧换位置（`applyConsoleVisibility` 每帧写一次 TransformComponent），画面会抖。
 *
 * ## 松手才写锚点与存档
 *
 * [commit] 走 [StarMapSandboxHost.setAnchorOverride]（沙盘 + 控制台一起搬）并回调
 * `onPlaced`（组合根写 [com.spacetraveler.platform.CabinLayoutStore]）。
 *
 * @param host 取星图沙盘宿主（`null` = 这个 Stage 还没有星图）
 * @param onPlaced 落位后的通知（组合根用它写布局记录）
 */
class StarMapTableGrab(
    private val host: () -> StarMapSandboxHost?,
    private val onPlaced: (Vec3) -> Unit = {},
) : FurnitureGrabPort {

    /** 部位 id：与 [GrabCatalog.starMap] 同一个字符串（状态机靠它判"同一部位"）。 */
    override val partId: String = GrabCatalog.starMap.id

    /**
     * 星图被**放出**时才可抓。
     *
     * 收起态整块装置是隐藏的（`setVisible(false)` 连控制台一起收起），伸手去抓一块
     * 看不见的桌子只会让玩家以为抓握坏了。
     */
    override val available: Boolean
        get() = host()?.visibleForSummon == true

    /** 桌心（Stage 米）：沙盘锚点就是桌心高度上的圆心。 */
    override val anchorM: Vec3
        get() = host()?.grabCenterStageM()?.toVec3() ?: Vec3.ZERO

    /**
     * 抓握区半径：桌面半径 0.34 m。
     *
     * 只作为"桌面有多宽"的读数用；**判定走 [shell]**（桌面圆盘 + 立柱两段圆柱）。
     */
    override val radiusM: Float
        get() = StarMapSandbox.TABLE_RADIUS_M

    /**
     * 桌子的**凸体近似**（2026-12-08，§2.1）：桌面圆盘 + 中央立柱两段圆柱。
     *
     * 旧实现是一个 `0.68 × 0.10 × 0.68 m` 的薄盒，且中心挂在**全息球中心**（比桌面高 0.39 m）：
     * 于是"手悬在球下半部"能搬桌、桌角外侧半米也能搬桌，而真正贴着桌面边缘反而判不到。
     * 几何本身在 [starMapTableShellOf]（纯函数，JVM 可测）。
     */
    override val shell: GrabShell?
        get() {
            if (!available) return null
            return starMapTableShellOf(anchorM, host()?.placementRotation?.rotate(Vec3.UP) ?: Vec3.UP)
        }

    /** 抓起那一刻的桌心（Stage 米）；`null` = 没在拖。 */
    private var startAnchorM: Vec3? = null

    override fun beginDrag(): Boolean {
        val current = host() ?: return false
        startAnchorM = current.grabCenterStageM().toVec3()
        return true
    }

    override fun previewOffset(deltaM: Vec3, yawRadians: Float) {
        val start = startAnchorM ?: return
        // 圆桌绕自身竖轴转没有可见后果，偏航在这里被忽略（接口统一，不是漏实现）
        val target = start.plus(deltaM)
        host()?.previewAnchorStageM(target.toVector3())
    }

    override fun clearPreview() {
        val start = startAnchorM ?: return
        host()?.previewAnchorStageM(start.toVector3())
    }

    override fun commit(deltaM: Vec3, yawRadians: Float): Boolean {
        val start = startAnchorM ?: return false
        startAnchorM = null
        val current = host() ?: return false
        val target = start.plus(deltaM)
        if (!target.y.isFinite() || target.y < MIN_TABLE_CENTER_Y_M) {
            // 桌子不能沉到地板以下：那会让桌面整块埋进地面，玩家找不到它
            current.previewAnchorStageM(start.toVector3())
            Log.w(
                TAG_STARMAP_GRAB,
                "STARMAP-GRAB: 目标高度 ${"%.2f".format(target.y)} m 低于下限 " +
                    "${"%.2f".format(MIN_TABLE_CENTER_Y_M)} m，写回原位",
            )
            return false
        }
        current.setAnchorOverride(target.toVector3())
        onPlaced(target)
        Log.i(TAG_STARMAP_GRAB, "STARMAP-GRAB: 松手落位 ${target.describe()}")
        return true
    }
}

private const val TAG_STARMAP_GRAB = "SpaceTraveler"

/**
 * 桌心高度下限（米，Stage）：默认桌心 = 地板 + `CENTER_HEIGHT_M`（≈1.09 m）。
 *
 * 允许玩家把桌子放低，但不许低于 0.45 m —— 再低整张桌子就穿进地板，
 * 抓握点也跟着沉到地面以下（真机地板在 y≈0，模拟器假地板在 y≈0.39 m）。
 */
private const val MIN_TABLE_CENTER_Y_M: Float = 0.45f
