package com.spacetraveler.portal.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.DoorFrameSample
import com.spacetraveler.portal.DoorPose
import com.spacetraveler.portal.DoorTraversal
import com.spacetraveler.portal.PortalDoorTick
import com.spacetraveler.portal.PortalTraversal
import com.spacetraveler.portal.PortalTraversalGate
import com.spacetraveler.portal.PortalTraversalRequest

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_CABIN_DOOR = "SpaceTraveler"

/**
 * **舱内门**（成对矩形门的上游那一扇）的行为外壳。
 *
 * ## 它比 [PortalDoorRig] 多做什么
 *
 * [PortalDoorRig] 只负责"一扇门长什么样"（门框 + 窗面 + 遮罩板 + 分侧呈现）。
 * 这一层负责**这扇门在房间里怎么活**：每帧判观察侧、判穿行、把"穿过去了"这件事
 * 交给组合根（`onTraverse`），以及 R9 的移动锁。
 *
 * ## 窗内是**借来的**世界
 *
 * 舱内门不看真实房间（那是舱外门 `PASSTHROUGH` 的活），它看的是
 * **舷窗那份 `UniverseWorld@shared`** —— 同一个世界里本来就有天体表面 / 天空 / 地形
 * （`docs/design/surface-world.md` §3）。所以构造时传入那个世界实体，`PortalDoorRig`
 * 会**借用**它（不新建、不写世界级状态、关闭时不销毁）。
 *
 * 借不到世界（房间还没有任何舷窗 / 世界已随最后一扇窗销毁）时本类**不建门**：
 * 没有世界就没有内容，建出来只是一块黑片。调用方下一帧再试。
 *
 * ## 判定口径
 *
 * 与舱外门**同一条**：`PortalDoorTick`（纯函数）给采样 / 穿行 / 观察侧，
 * 本类只负责"THROUGH 且方向是 正面→背面 ⇒ 请求出舱"。判据不许在这里再写一遍。
 */
class CabinPortalRig private constructor(
    /** 底层那扇门（几何 + 呈现）。 */
    private val door: PortalDoorRig,
) {

    /** 门当前位姿；`null` = 还没摆。 */
    val pose: DoorPose?
        get() = door.pose

    /**
     * 穿行请求的处理者（组合根注入）：返回 `false` = 已有切换在跑 / 交接单未就绪。
     *
     * 与舱外门同一条纪律：本类不知道"出舱"是什么，只知道"有人从门里走过去了"。
     */
    var onTraverse: ((String) -> Boolean)? = null

    /** 上一帧采样；`null` = 还没采过 / 刚重摆（门的朝向变了）。 */
    private var lastSample: DoorFrameSample? = null

    /**
     * 穿行请求的状态机：`IDLE → PENDING → COMMITTED`，PENDING 有两条出口（失败回调 / 3 s 超时）。
     *
     * 为什么不是一个布尔量：修 BUG-0236 —— 原来只有一个置位字段，Stage 切换失败时没有任何
     * 出口，一次偶发失败把门永久锁死。状态与出口都在 [PortalTraversalGate] 里，本类只负责接线。
     *
     * 与舱外门的关系：舱外门（[PortalDoorRig]）**没有**这把锁（它不切 Stage），
     * 所以"同一机制"这句话只对舱内门成立 —— 2026-12-01 之前的注释写反了，已改。
     */
    private val traversalGate = PortalTraversalGate()

    /** 本 rig 是否已释放：失败回调可能在 Stage 拆完之后才到，那时不许再碰任何状态。 */
    private var closed: Boolean = false

    /** 当前是否要求门可见（只在变化时写 ECS）。 */
    private var visible: Boolean = false

    /** 摆一次门（**不是每帧跟人**）。重摆会清空采样历史，避免用上一处的偏移判跨越。 */
    fun place(newPose: DoorPose) {
        door.place(newPose)
        lastSample = null
    }

    /**
     * 整扇门显隐。
     *
     * `false` = "这一段时间不摆这扇门"（未停靠 / hud-4 收起 / 切换中）。**它是完整的收起**：
     * 底层会先关 Portal、把窗面换成全透明材质，再隐藏子树 —— 只藏网格挡不住 Portal，
     * 会留下"门框没了、窗内透视画面还在"的残影（2026-12-03 实机上报）。
     *
     * @param newVisible `true` = 摆出并恢复当前观察侧的呈现；`false` = 整扇收起
     */
    fun setVisible(newVisible: Boolean) {
        if (visible == newVisible) return
        visible = newVisible
        door.setVisible(newVisible)
        if (!newVisible) lastSample = null
        Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 显隐=$newVisible")
    }

    /**
     * R9：进入 / 退出移动锁（移动期间两侧全透明 + 拒绝穿行）。
     *
     * @param moving `true` = 正在被移动 / 编辑
     * @param reason 日志里说明是谁要求的
     */
    fun setMoving(moving: Boolean, reason: String) {
        door.setMoving(moving, reason)
    }

    /** 本帧找门是否接受穿行（R9：移动中拒绝；已有在途请求 / 已提交也拒绝）。 */
    val acceptsTraversal: Boolean
        get() = door.acceptsTraversal && traversalGate.acceptsTraversal

    /**
     * R10：窗内内容就绪与否（**每帧调一次**）。
     *
     * 舱内门窗内是借来的 `UniverseWorld@shared`，地形第一批块要 1–8 s 才到；
     * 这段时间用紫色光幕盖住洞口（曲线在 [PortalLoadingCurtain]）。就绪后 `0.8 s` 淡出。
     *
     * @param ready 内容是否已经能看（`TerrainSurfaceRig.apertureContentReady`：接管门同一条
     *   门槛——计划块里至少 9 块已上屏；没有地形 rig 时按就绪处理）
     * @param nowNanos 当前时刻（`System.nanoTime()`）
     * @param contentToken 内容身份（地形 rig 的 `identityHashCode`）：换了内容 = 新的加载段，
     *   上一段的"超时已淡出"不继承，见 [PortalDoorRig.setContentReady]
     */
    fun setContentReady(ready: Boolean, nowNanos: Long, contentToken: Int = 0) {
        door.setContentReady(ready, nowNanos, contentToken)
    }

    /** 门是否正处在移动锁里（R9）。只读，供调试读数与将来的编辑锁判断。 */
    val isMoving: Boolean
        get() = door.isMoving

    /**
     * 门借用的窗内世界实体（**只读**，取证用）。
     *
     * `ensureCabinDoor` 只在建件那一刻拿到一次 `sharedUniverseWorldRoot()`；世界被重建
     * （`PortholeSpace.universeWorlds.clear()`）后这份引用会变旧。取证要判"门与地形是不是
     * 同一个世界"（施工图 §4.1 步骤 4），所以必须能读出来跟当前共享世界比对。
     */
    val portalWorld: Entity
        get() = door.portalWorldEntity

    /**
     * Stage 切换的**结果**回来了：成功 ⇒ 一次性提交；失败 ⇒ 立刻解锁。
     *
     * 这是 [PortalTraversalGate] 的快路径（约 0.75 s 内能重试）。**慢路径是超时**：
     * 回调可能根本不会到（本 rig 随 Stage 拆掉 / 请求被取消），所以 `advance` 每帧还会 tick。
     * 只靠回调 = 又回到 BUG-0236 的形态。
     *
     * @param opened 平台是否接受了切换
     * @param reason 日志来源（"出舱" / "已有切换在跑" …）
     */
    fun onTraversalSettled(opened: Boolean, reason: String) {
        if (closed) {
            // Stage 已经拆掉：本次结果与这扇门无关，读了只会写脏一个将死的对象
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 穿行结果到达时门已释放（opened=$opened，reason=$reason）—— 忽略")
            return
        }
        if (opened) {
            traversalGate.onStageOpened()
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 穿行已落地（reason=$reason）—— 本 rig 随 Stage 一起销毁")
            return
        }
        if (traversalGate.onFailed()) {
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 穿行锁已复位（reason=$reason）—— 可以再次走进门")
        }
    }

    /**
     * 丢弃上一帧采样（调试走位结束时用）。
     *
     * 假设眼位走完会瞬移回真实眼位；两次采样之间跨越了门平面但**没有过程**，
     * 不清掉就会被当成一次真实穿行（日志里多一条 `穿门 THROUGH`），把取证读数搅乱。
     */
    fun forgetSample() {
        lastSample = null
    }

    /**
     * 每帧推进：**先判穿行，再判观察侧**。
     *
     * 顺序不能反：先换侧会让"跨平面那一帧"落到背面侧，`applyFaceSide(BACK)` 会把
     * 窗面换成全透明 —— 传送画面在切 Stage 之前先消失一帧。
     *
     * @param eyeXZ 眼睛的水平位置（米，Stage 坐标）
     * @param eyeYM 眼睛的高度（米，Stage 坐标）
     */
    fun advance(eyeXZ: HorizontalPoint, eyeYM: Double) {
        val poseNow = door.pose ?: return
        if (!visible) return

        // 超时兜底必须**在提前 return 之前**：Stage 切换失败 / 回调丢失时，这一行是解锁的唯一出口
        if (traversalGate.tick(System.nanoTime())) {
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 穿行锁超时复位（3.0 s 内没收到 Stage 切换结果）—— 可以再次走进门")
        }

        val step =
            PortalDoorTick.step(
                previous = lastSample,
                eyeXZ = eyeXZ,
                eyeYM = eyeYM,
                pose = poseNow,
                previousSide = door.faceSide,
            )
        val previous = lastSample
        // 存**锚点**而不是本帧采样：消抖带内的采样不配当"上一帧"，否则走路（每帧约 2 cm）
        // 必然有一帧落在带里，跨越会被吞掉（BUG-0240）。语义见 [PortalDoorTick] 的 `anchor`。
        lastSample = step.anchor

        // PENDING / COMMITTED：保持正面呈现，跳过换侧（切走前闪一帧换侧会露馅）
        if (!traversalGate.acceptsTraversal) return

        if (step.traversal != DoorTraversal.NONE && previous != null) {
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: ${PortalTraversal.describe(step.traversal, previous, step.sample)}")
        }
        if (step.traversal == DoorTraversal.THROUGH && step.towardBack) {
            if (!door.acceptsTraversal) {
                Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 穿行被拒 —— 门正在移动（R9）")
            } else {
                val accepted = onTraverse?.invoke("穿门") ?: false
                val requested = if (accepted) traversalGate.request(System.nanoTime()) else null
                Log.i(
                    TAG_CABIN_DOOR,
                    when {
                        accepted && requested == PortalTraversalRequest.ACCEPTED ->
                            "CABIN-DOOR: 穿门成功 —— 已受理出舱，保持正面呈现直到切换完成"
                        accepted ->
                            "CABIN-DOOR: 穿门被拒（穿行锁状态=$requested），按普通换侧继续"
                        else ->
                            "CABIN-DOOR: 穿门被拒（交接单未就绪或已有切换在跑），按普通换侧继续"
                    },
                )
                if (accepted && requested == PortalTraversalRequest.ACCEPTED) return
            }
        }

        door.applyFaceSide(step.side)
    }

    /** 释放门（借用的世界不会被销毁，见 [PortalDoorRig.close]）。 */
    fun close() {
        closed = true
        door.close()
        lastSample = null
        visible = false
    }

    companion object {

        /**
         * 建舱内门。
         *
         * @param content 舱内 Stage 的内容容器（门实体挂在这里）
         * @param name 实体名前缀（与舱外门不要重名）
         * @param world 借用的窗内世界（舷窗那份 `UniverseWorld@shared`）；`null` = 没有世界，不建
         * @return 建失败 / 没有世界时 `null`（调用方下一帧可以重试）
         */
        suspend fun load(
            content: SpatialViewContent,
            name: String,
            world: Entity?,
        ): CabinPortalRig? {
            if (world == null) return null
            val door = PortalDoorRig.load(content = content, name = name, borrowedWorld = world) ?: return null
            // 舱内门不挂遮罩（R11 是舱外门的需求）：遮罩板保持全透明，只是占一个实体的位。
            door.setMaskOpacity(0f)
            Log.i(TAG_CABIN_DOOR, "CABIN-DOOR: 已建成（窗内借用 ${runCatching { world.getName() }.getOrNull() ?: "?"}）")
            return CabinPortalRig(door = door)
        }
    }
}
