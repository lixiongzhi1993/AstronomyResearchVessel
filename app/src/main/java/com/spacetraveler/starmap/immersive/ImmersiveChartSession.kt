package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.min

/**
 * 沉浸星图的**状态机**（2026-12-03 负责人需求第 2–4、8、11 条）。
 *
 * ## 三个稳定状态
 *
 * | 状态 | 画面 | 能不能操作 |
 * | --- | --- | --- |
 * | [ImmersivePhase.SHELL] | 微波背景球壳，没有展开边界圈 | 可抓球壳（选中）/ 拖空白（平移） |
 * | [ImmersivePhase.SELECTED] | 父层构图 + 被选中的结构 + 黄色展开边界圈 | 可拖动结构 / 双手拉伸展开 / 菜单 |
 * | [ImmersivePhase.EXPANDED] | 被展开结构内部的下一层构图，填满立方体 | 可平移 / 双手缩放 / 挤压坍缩 |
 *
 * ## 为什么"展开 / 坍缩"用过渡而不是瞬移
 *
 * 需求第 2 条要求"展开过程中，被展开的结构一边放大一边平移让几何中心与立方体中心重合"；
 * 第 3 条要求"快速收缩"。两者都是**时间上的连续变化**，所以走 [ImmersiveTransition]
 * （几秒 / 几百毫秒的缓动），`advance(dt)` 由帧循环推进，不用 `delay()`。
 *
 * ## 为什么"坍缩回上一层"要一个栈
 *
 * 展开是嵌套的（星系团 → 星系 → 行星系）。坍缩必须回到**展开前那一层的构图**
 * （包括玩家当时的缩放与平移），否则每坍缩一次就把父层重置一遍。
 * 所以本类保存一个 [poseStack]：展开时压入父层姿态，坍缩时弹出。
 *
 * ## 不做什么
 *
 * - 不旋转：需求第 1 条"仅支持缩放和平移拖拽，不支持旋转"。
 * - 不发起跃迁、不写飞行会话：航线与航点在 [ImmersiveRoute] / 适配层。
 * - 不写星表：结构由适配层翻译成本包的 [ImmersiveStructure]。
 *
 * @param params 初始几何参数
 */
class ImmersiveChartSession(params: ImmersiveChartParams = ImmersiveChartParams.DEFAULT) {

    /** 当前几何参数（已 sanitize）。 */
    var params: ImmersiveChartParams = params.sanitized()
        private set

    /** 当前状态（不可变；每次动作换一个新实例）。 */
    var state: ImmersiveChartState = ImmersiveChartState.initial(this.params)
        private set

    /** 仅跟踪星图视角。手动操作、搜索或复位会解除跟踪，不改飞控的目标和航线。 */
    var followingShip = false
        private set

    fun locateShip(hit: ImmersiveSearch.Hit) {
        val container = hit.structure
        val pose = ImmersiveChartState.initial(params).pose.copy(
            phase = ImmersivePhase.EXPANDED, container = container,
            containerRadiusM = params.minExpandedRadiusM,
        )
        poseStack.clear()
        poseStack.addLast(pose.copy(container = hit.parent, selection = container, phase = ImmersivePhase.SELECTED))
        state = state.copy(pose = pose, transition = null)
        followingShip = true
    }

    fun centerShip(position: Vec3) {
        if (!followingShip || state.pose.panM == -position) return
        state = state.copy(pose = state.pose.copy(panM = -position))
    }

    /** 展开前的父层姿态栈（坍缩时逐层弹出）。 */
    private val poseStack = ArrayDeque<ImmersivePose>()

    /** 当前的微波背景壳（半径随参数走，不单独存一份）。 */
    val microwaveBackground: ImmersiveStructure
        get() = ImmersiveStructure.microwaveBackground(params)

    /** 现在允不允许操作星图（需求第 7 条：导航飞行期间不能操作）。 */
    val interactionEnabled: Boolean
        get() = !state.navigating && state.transition == null && state.pose.lock?.animating != true

    /**
     * 换一组参数（平板设置页写入）。
     *
     * 会被一起收进来的东西：
     * - 被选中结构的半径强制回到 `边界半径 − 1 cm`；
     * - 展开半径夹进 `[最小展开, 软上限]`；
     * - 所有中心 / 平移重新夹进立方体；
     * - 进行中的过渡直接落到终点（避免参数一变、动画目标还是旧值）。
     *
     * @param next 新参数（内部会 sanitize）
     */
    fun updateParams(next: ImmersiveChartParams) {
        val safe = next.sanitized()
        params = safe
        val pose = state.pose
        val transition = state.transition
        val landed = transition?.to ?: pose
        val containerRadius = when (landed.phase) {
            ImmersivePhase.EXPANDED -> landed.containerRadiusM.coerceIn(
                safe.minExpandedRadiusM,
                safe.softMaxExpandedRadiusM,
            )
            ImmersivePhase.SHELL -> safe.markedStructureRadiusM
            ImmersivePhase.SELECTED -> if (landed.container == null) {
                safe.markedStructureRadiusM
            } else {
                landed.containerRadiusM.coerceIn(safe.minExpandedRadiusM, safe.softMaxExpandedRadiusM)
            }
        }
        val containerCenter = clampCenter(landed.containerCenterM, containerRadius)
        val pan = clampPan(landed.panM)
        val selectionCenter = ImmersiveGeometry.clampCenterToCube(
            landed.selectionCenterM + pan,
            safe.markedStructureRadiusM,
            safe.cubeEdgeM,
        ) - pan
        state = state.copy(
            params = safe,
            pose = landed.copy(
                lock = null,
                containerRadiusM = containerRadius,
                containerCenterM = containerCenter,
                selectionRadiusM = safe.markedStructureRadiusM,
                selectionCenterM = selectionCenter,
                panM = pan,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            ),
            transition = null,
        )
    }

    /** 搜索与调试按星表 ID 直接选中，裸手掐捏从 [pinch] 进入。 */
    fun select(structure: ImmersiveStructure): Boolean = selectAt(structure, null)

    /** 调用方只在稳定捏合的按下沿传入两指中点，位置已换到立方体坐标。 */
    fun pinch(pointM: Vec3, items: List<ImmersiveStructure>, focus: ImmersiveFocus? = null): Boolean {
        if (!interactionEnabled) return false
        if (state.container?.tier == ImmersiveTier.PLANETARY_SYSTEM) {
            val hit = ImmersiveSystem.pick(state, pointM, items, focus) ?: return false
            return selectAt(hit, null)
        }
        val cell = ImmersivePinchGrid.cellAt(pointM, params.cubeEdgeM) ?: return false
        val target = ImmersivePinchGrid.target(state, cell, items) ?: return false
        return selectAt(target, ImmersiveCellLock(cell.relativeTo(state.panM)))
    }

    private fun selectAt(structure: ImmersiveStructure, lock: ImmersiveCellLock?): Boolean {
        if (!interactionEnabled) return false
        followingShip = false
        if (!state.canSelect(structure)) return false
        if (lock == null && state.pose.selection?.id == structure.id) return false
        val isShell = structure.tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND
        // 内容根统一加一次 pan。先在立方体空间夹取，再转回根下局部位置。
        val pose = state.pose
        val local = lock?.cell?.center ?: if (isShell) Vec3.ZERO else structure.centerM * pose.layerZoom(params)
        val center = clampCenter(local + pose.panM, params.markedStructureRadiusM) - pose.panM
        val normalized = if (isShell) microwaveBackground else structure
        state = state.copy(
            pose = state.pose.copy(
                phase = ImmersivePhase.SELECTED,
                selection = normalized,
                lock = lock,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = center,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            ),
        )
        return true
    }

    private fun settleSearchAlignment() {
        val t = state.transition ?: return
        if (!state.navigating && t.kind == ImmersiveTransitionKind.ALIGN && t.to.selection != null)
            state = state.copy(pose = t.to, transition = null)
    }

    /** 只收起本次解锁目标的选中圈，保留用户已切换到的其它视角。 */
    fun releaseSearchFocus(id: String): Boolean {
        val target = (state.transition?.to ?: state.pose).selection ?: return false
        val flightId = target.flightTarget?.id ?: ChartFlightMap.flightId(target.id) ?: target.id
        if (flightId != id) return false
        settleSearchAlignment()
        return cancelSelection()
    }

    /**
     * 取消选中（需求第 2 条）：收起展开边界圈。
     *
     * 回到父层构图（有父层 = 展开态，没有 = 微波背景壳），父层姿态不变。
     */
    fun cancelSelection(): Boolean {
        if (state.navigating || state.transition != null) return false
        val pose = state.pose
        if (pose.phase != ImmersivePhase.SELECTED) return false
        val phase = if (pose.container == null) ImmersivePhase.SHELL else ImmersivePhase.EXPANDED
        state = state.copy(
            pose = pose.copy(
                phase = phase,
                selection = null,
                lock = null,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            ),
        )
        return true
    }

    /**
     * 展开当前选中的结构（需求第 2、6、11 条）。
     *
     * 条件：
     * - 处于 [ImmersivePhase.SELECTED] 且没有过渡；
     * - 结构可展开（天体 / 无详细数据且未开虚拟天体 ⇒ `false`，按钮置灰）。
     *
     * 展开动画：结构半径从当前值 → 立方体半边长；中心 → 立方体中心；
     * 父层构图同步放大（"整个星图区域整体扩大"）。结束时内容切到下一层。
     */
    fun expand(): Boolean {
        if (!interactionEnabled) return false
        val pose = state.pose
        if (pose.phase != ImmersivePhase.SELECTED) return false
        val selection = pose.selection ?: return false
        if (!selection.canExpand) return false
        // 需求星图第 3 条：微波背景球展开之后进入的是"可观测宇宙"这一层，
        // 而不是把微波背景球本身当成容器（否则内容层会错成"可观测宇宙的光点"）。
        val nextContainer = if (selection.tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND) {
            ImmersiveStructure.observableUniverse(params, selection)
        } else {
            selection
        }
        val target = pose.copy(
            phase = ImmersivePhase.EXPANDED,
            container = nextContainer,
            lock = null,
            containerRadiusM = params.minExpandedRadiusM,
            containerCenterM = Vec3.ZERO,
            selection = null,
            selectionRadiusM = params.markedStructureRadiusM,
            selectionCenterM = Vec3.ZERO,
            panM = Vec3.ZERO,
            squeezeProgressM = 0.0,
            reboundRadiusM = null,
        )
        poseStack.addLast(pose)
        state = state.copy(
            transition = ImmersiveTransition(
                kind = ImmersiveTransitionKind.EXPAND,
                from = pose,
                to = target,
                elapsedSeconds = 0.0,
                durationSeconds = OUTER_GROW_SECONDS + INNER_GROW_SECONDS,
                outerSeconds = OUTER_GROW_SECONDS,
                innerSeconds = INNER_GROW_SECONDS,
                // 需求：外围星图先放大，选中光圈内的目标**静默等待加载**完成后再放大
                worldReady = false,
            ),
        )
        return true
    }

    /**
     * 宣告"新一层的世界已经装进内存"（需求星图第 3–6 条的缓冲加载）。
     *
     * 调用方是宿主：它在展开过渡的"外围放大"阶段后台生成下一层结构，生成完成后
     * 调本方法，过渡才进入"光圈内目标放大"的阶段。没有调用时过渡会停在加载阶段，
     * 由宿主在 [WORLD_LOAD_TIMEOUT_SECONDS] 后强制放行（不能永远卡住）。
     */
    fun worldReady() {
        val transition = state.transition ?: return
        if (transition.kind != ImmersiveTransitionKind.EXPAND) return
        if (transition.worldReady) return
        state = state.copy(transition = transition.copy(worldReady = true))
    }

    /**
     * 坍缩回上一层（需求第 3 条：挤压进程达到阈值后的"快速收缩"）。
     *
     * 只在 [ImmersivePhase.EXPANDED] 且栈里有父层姿态时生效。
     * 目标 = 父层构图 + 当前结构被展开边界圈住（半径 = 边界 − 1 cm，居中）。
     */
    fun collapse(): Boolean {
        if (!interactionEnabled) return false
        followingShip = false
        val pose = state.pose
        if (pose.phase != ImmersivePhase.EXPANDED) return false
        val expanded = pose.container ?: return false
        val parent = poseStack.removeLastOrNull() ?: return false
        val parentRadius = if (parent.container != null) {
            // 父层本身是"某个结构内部"（EXPANDED 或已选中子结构）：沿用它的容器半径
            parent.containerRadiusM.coerceIn(params.minExpandedRadiusM, params.softMaxExpandedRadiusM)
        } else {
            // 父层是初始微波背景壳：没有容器，回到"边界 − 1 cm"
            params.markedStructureRadiusM
        }
        val parentCenter = ImmersiveGeometry.clampCenterToCube(
            parent.containerCenterM,
            parentRadius,
            params.cubeEdgeM,
        )
        val target = parent.copy(
            phase = ImmersivePhase.SELECTED,
            selection = expanded,
            lock = null,
            containerRadiusM = parentRadius,
            containerCenterM = parentCenter,
            selectionRadiusM = params.markedStructureRadiusM,
            selectionCenterM = ImmersiveGeometry.clampCenterToCube(
                pose.containerCenterM + pose.panM,
                params.markedStructureRadiusM,
                params.cubeEdgeM,
            ) - parent.panM,
            squeezeProgressM = 0.0,
            reboundRadiusM = null,
        )
        state = state.copy(
            transition = ImmersiveTransition(
                kind = ImmersiveTransitionKind.COLLAPSE,
                from = pose,
                to = target,
                elapsedSeconds = 0.0,
                // "快速收缩"：比展开短得多，但不瞬移
                durationSeconds = COLLAPSE_SECONDS,
            ),
        )
        return true
    }

    /**
     * 「星图对齐」（需求第 9 条）：当前结构回到最小展开状态，几何中心与立方体中心重合。
     *
     * - 展开态：半径 → 最小展开半径，中心 → 0，平移 → 0；
     * - 选中态：结构中心 → 0（半径本来就是边界 − 1 cm）；
     * - 壳态：整张图平移 → 0。
     */
    fun align(): Boolean {
        if (!interactionEnabled) return false
        followingShip = false
        val pose = state.pose
        val target = when (pose.phase) {
            ImmersivePhase.EXPANDED -> pose.copy(
                containerRadiusM = params.minExpandedRadiusM,
                containerCenterM = Vec3.ZERO,
                panM = Vec3.ZERO,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            )
            ImmersivePhase.SELECTED -> pose.copy(
                panM = Vec3.ZERO,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            )
            ImmersivePhase.SHELL -> pose.copy(
                panM = Vec3.ZERO,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            )
        }
        if (target == pose) return false
        state = state.copy(
            transition = ImmersiveTransition(
                kind = ImmersiveTransitionKind.ALIGN,
                from = pose,
                to = target,
                elapsedSeconds = 0.0,
                durationSeconds = ALIGN_SECONDS,
            ),
        )
        return true
    }

    /**
     * 「重置星图」（需求第 9 条）：回到初始微波背景辐射球在立方体中心对齐的状态。
     *
     * 清空展开栈与选中；航线由调用方另行决定（本类不持有航线）。
     */
    fun reset(): Boolean {
        val cancelled = state.pose.lock?.animating == true && cancelSelection()
        if (!interactionEnabled) return false
        followingShip = false
        val pose = state.pose
        val target = ImmersiveChartState.initial(params).pose
        poseStack.clear()
        if (pose == target) return cancelled
        state = state.copy(
            transition = ImmersiveTransition(
                kind = ImmersiveTransitionKind.RESET,
                from = pose,
                to = target,
                elapsedSeconds = 0.0,
                durationSeconds = RESET_SECONDS,
            ),
        )
        return true
    }

    /**
     * 「查看」一条搜索结果（需求星图第 10 条）：直接切到目标的上级尺度、把它移到中心并选中。
     *
     * 为什么不是"逐级展开再点光点"：搜索是给玩家**少走几步**的入口，需求原话是
     * "星图自动平移 / 放大到此目标的上级天文尺度下，移动星图把此目标置于中心区域，并选中它"。
     * 这里一次构造成目标姿态，用对齐过渡播出来，因此仍然是连续动画，不是瞬移。
     *
     * @param hit 搜索结果（含目标结构 + 上级容器）
     * @return 是否接受了这次定位
     */
    fun focusOn(hit: ImmersiveSearch.Hit): Boolean {
        // 允许用户在上一次搜索的对齐动画结束前改选。
        settleSearchAlignment()
        if (!interactionEnabled) return false
        followingShip = false
        val target = hit.structure
        val parent = hit.parent
        val radius = params.markedStructureRadiusM
        val container = when {
            parent == null -> null
            // 可观测宇宙是"微波背景壳内部"这一层：容器仍为空，只有选中对象
            parent.tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND -> null
            else -> parent
        }
        val containerRadius = if (container == null) radius else params.minExpandedRadiusM
        // 目标中心 → 0：整张图平移 -center（夹到边界圈不出立方体）
        val limit = (params.cubeHalfEdgeM - radius).coerceAtLeast(0.0)
        val pan = Vec3(
            (-target.centerM.x.toDouble()).coerceIn(-limit, limit).toFloat(),
            (-target.centerM.y.toDouble()).coerceIn(-limit, limit).toFloat(),
            (-target.centerM.z.toDouble()).coerceIn(-limit, limit).toFloat(),
        )
        val centered = if (container == null && parent == null) Vec3.ZERO else target.centerM + pan
        val targetPose = ImmersivePose(
            phase = ImmersivePhase.SELECTED,
            container = container,
            containerRadiusM = containerRadius,
            containerCenterM = Vec3.ZERO,
            selection = if (target.tier == ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND) {
                microwaveBackground
            } else {
                target
            },
            selectionRadiusM = radius,
            selectionCenterM = ImmersiveGeometry.clampCenterToCube(centered, radius, params.cubeEdgeM) - pan,
            panM = pan,
            squeezeProgressM = 0.0,
            reboundRadiusM = null,
        )
        val from = state.pose
        poseStack.clear()
        poseStack.addLast(targetPose)
        state = state.copy(
            pose = from,
            transition = ImmersiveTransition(
                kind = ImmersiveTransitionKind.ALIGN,
                from = from,
                to = targetPose,
                elapsedSeconds = 0.0,
                durationSeconds = ALIGN_SECONDS,
            ),
        )
        return true
    }

    /**
     * 拖动**被选中结构的整张星图**（需求星图第 7 条：抓住光圈里的模型 = 平移整张图）。
     *
     * 与 [dragChartBy] 的区别：这里**不取消选中**，平移量整体叠加，边界圈仍然夹在立方体里。
     *
     * @param deltaM 位移（立方体本地坐标，米）
     * @return 是否真的移动了
     */
    fun dragGrabbedSelectionBy(deltaM: Vec3): Boolean {
        if (!interactionEnabled) return false
        val pose = state.pose
        if (pose.phase != ImmersivePhase.SELECTED) return false
        val proposed = clampPan(pose.panM + deltaM)
        val movedPan = clampCenter(pose.selectionCenterM + proposed, pose.selectionRadiusM) - pose.selectionCenterM
        if (movedPan == pose.panM) return false
        state = state.copy(pose = pose.copy(panM = movedPan))
        return true
    }

    /**
     * 拖动空白处（需求星图第 7 条：抓空处 = 取消选中 + 模型退回光点 / 贴图）。
     *
     * 与 [dragChartBy] 同义，名字更直白；保留旧名给既有调用方与测试。
     */
    fun dragEmptySpaceBy(deltaM: Vec3): Boolean = dragChartBy(deltaM)

    /**
     * 拖动**被选中的结构**（需求第 2 条：抓住球 / 结构在立方体内移动，到边缘卡住）。
     *
     * 只有 [ImmersivePhase.SELECTED] 才会动；中心逐轴夹到"球体不越界"的范围。
     *
     * @param deltaM 位移（立方体本地坐标，米）
     * @return 是否真的移动了
     */
    fun dragSelectedStructureBy(deltaM: Vec3): Boolean {
        if (!interactionEnabled) return false
        val pose = state.pose
        if (pose.phase != ImmersivePhase.SELECTED) return false
        val moved = ImmersiveGeometry.clampCenterToCube(
            pose.selectionCenterM + pose.panM + deltaM,
            pose.selectionRadiusM,
            params.cubeEdgeM,
        ) - pose.panM
        if (moved == pose.selectionCenterM) return false
        state = state.copy(pose = pose.copy(selectionCenterM = moved))
        return true
    }

    /**
     * 拖动**整张星图**（需求第 2 条：抓空白处拖动会先取消选中）。
     *
     * 有选中时先立刻取消（不播过渡），再把平移量叠加到星图上。
     *
     * @param deltaM 位移（立方体本地坐标，米）
     * @return 是否有状态变化
     */
    fun dragChartBy(deltaM: Vec3): Boolean {
        if (!interactionEnabled) return false
        followingShip = false
        var pose = state.pose
        var changed = false
        if (pose.phase == ImmersivePhase.SELECTED) {
            pose = pose.copy(
                phase = if (pose.container == null) ImmersivePhase.SHELL else ImmersivePhase.EXPANDED,
                selection = null,
                lock = null,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                squeezeProgressM = 0.0,
                reboundRadiusM = null,
            )
            changed = true
        }
        val panned = clampPan(pose.panM + deltaM)
        if (panned != pose.panM) {
            pose = pose.copy(panM = panned)
            changed = true
        }
        if (!changed) return false
        state = state.copy(pose = pose)
        return true
    }

    /**
     * 双手缩放手势（需求第 2、3 条）。
     *
     * ## 选中态
     *
     * 拉大结构；**超过展开边界半径**立刻触发展开（需求第 2 条）。缩到"边界 − 1 cm"为止。
     *
     * ## 展开态
     *
     * 在 `[最小展开半径, 软上限]` 之间缩放：
     * - 已经在最小展开半径、还继续向内挤 ⇒ 累加**挤压进程**；达到
     *   `squeezeDistanceM` 立刻触发坍缩（需求第 3 条）；
     * - 松手时进程不够 ⇒ 回弹到最小展开半径（由 [endGrip] 处理）；
     * - 拉过硬上限只允许一点点橡皮筋余量，松手回弹。
     *
     * @param factor 半径倍率（> 1 = 放大，< 1 = 缩小）
     * @param handSpanDeltaM 本帧双手间距变化（米，负 = 向内挤）；单手柄传 0
     * @return 是否有状态变化
     */
    fun scaleBy(factor: Double, handSpanDeltaM: Double = 0.0): Boolean {
        if (!interactionEnabled) return false
        followingShip = false
        if (!factor.isFinite() || !handSpanDeltaM.isFinite() || factor <= 0.0) return false
        val pose = state.pose
        return when (pose.phase) {
            ImmersivePhase.SELECTED -> scaleSelection(pose, factor)
            ImmersivePhase.EXPANDED -> scaleContainer(pose, factor, handSpanDeltaM)
            ImmersivePhase.SHELL -> false
        }
    }

    private fun scaleSelection(pose: ImmersivePose, factor: Double): Boolean {
        val marked = params.markedStructureRadiusM
        val boundary = params.boundaryRadiusM
        // 允许略微超过边界再触发，避免浮点边界上"差 1e-9 不展开"
        val overshootLimit = boundary * (1.0 + SELECTION_OVERSHOOT_FRACTION)
        val next = (pose.selectionRadiusM * factor).coerceIn(marked, overshootLimit)
        if (next == pose.selectionRadiusM) return false
        state = state.copy(
            pose = pose.copy(
                selectionRadiusM = next,
                selectionCenterM = clampCenter(pose.selectionCenterM + pose.panM, next) - pose.panM,
                // 握持中不预置回弹目标；松手才回弹（同 container 的纪律）
                reboundRadiusM = null,
            ),
        )
        // 2026-12-04 修（需求星图第 3 条）：**放大到边界不自动进入下一层**。
        // 旧写法在 `next > boundary` 时直接 `expand()`，于是滑块推到顶就会从
        // 可观测宇宙跳进星系团，违反"继续放大地图最小尺度也不会到达星系团尺度"。
        // 进入下一层只能由「展开」按钮 / `chart expand` 触发。
        return true
    }

    private fun scaleContainer(
        pose: ImmersivePose,
        factor: Double,
        handSpanDeltaM: Double,
    ): Boolean {
        val minimum = params.minExpandedRadiusM
        val softMaximum = params.softMaxExpandedRadiusM
        val atMinimum = pose.containerRadiusM <= minimum + RADIUS_EPSILON

        if (factor < 1.0 && atMinimum) {
            // 已经在最小展开半径：半径不再变小，改记"挤压进程"
            val progress = pose.squeezeProgressM + (-handSpanDeltaM).coerceAtLeast(0.0)
            if (progress >= params.squeezeDistanceM) {
                state = state.copy(
                    pose = pose.copy(containerRadiusM = minimum, squeezeProgressM = 0.0),
                )
                collapse()
                return true
            }
            state = state.copy(pose = pose.copy(containerRadiusM = minimum, squeezeProgressM = progress))
            return true
        }

        val next = (pose.containerRadiusM * factor).coerceIn(minimum, softMaximum)
        val progress = if (next <= minimum + RADIUS_EPSILON && factor < 1.0) {
            // 跨过最小半径时，先扣除用于正常缩小的那段手距。
            val excess = ((minimum / pose.containerRadiusM - factor) / (1.0 - factor)).coerceIn(0.0, 1.0)
            pose.squeezeProgressM + (-handSpanDeltaM).coerceAtLeast(0.0) * excess
        } else {
            0.0
        }
        if (progress >= params.squeezeDistanceM) {
            state = state.copy(
                pose = pose.copy(containerRadiusM = minimum, squeezeProgressM = 0.0),
            )
            collapse()
            return true
        }
        if (next == pose.containerRadiusM && progress == pose.squeezeProgressM) return false
        state = state.copy(
            pose = pose.copy(
                containerRadiusM = next,
                squeezeProgressM = progress,
                // 握持中不预置回弹目标；松手才回弹（否则 advance 会在还握着时把半径拉回去）
                reboundRadiusM = null,
            ),
        )
        return true
    }

    /**
     * 松手（双手 / 单手握持结束）。
     *
     * 判据（需求第 3 条）：
     * 1. 在最小展开半径、挤压进程 **≥ 10 cm** ⇒ 坍缩（快速收缩）；
     * 2. 进程 **< 10 cm** ⇒ 回弹到最小展开半径；
     * 3. 拉伸超过硬上限 ⇒ 回弹到硬上限。
     *
     * @return 是否有状态变化
     */
    fun endGrip(): Boolean {
        if (!interactionEnabled) return false
        val pose = state.pose
        return when (pose.phase) {
            ImmersivePhase.SELECTED -> {
                val canExpand = pose.selection?.canExpand == true
                if (pose.selectionRadiusM > params.boundaryRadiusM && canExpand) {
                    expand()
                } else if (pose.selectionRadiusM > params.markedStructureRadiusM) {
                    // 不可展开 / 没超过边界：松手回弹到"边界 − 1 cm"
                    state = state.copy(pose = pose.copy(reboundRadiusM = params.markedStructureRadiusM))
                    true
                } else {
                    false
                }
            }
            ImmersivePhase.EXPANDED -> {
                if (pose.squeezeProgressM >= params.squeezeDistanceM) {
                    collapse()
                    return true
                }
                var changed = false
                var next = pose
                if (next.squeezeProgressM > 0.0) {
                    next = next.copy(squeezeProgressM = 0.0)
                    changed = true
                }
                if (next.containerRadiusM > params.maxExpandedRadiusM) {
                    // 橡皮筋区：不要硬夹，交给 advance 做一段可见的回弹
                    next = next.copy(reboundRadiusM = params.maxExpandedRadiusM)
                    changed = true
                } else if (next.containerRadiusM < params.minExpandedRadiusM) {
                    next = next.copy(
                        containerRadiusM = params.minExpandedRadiusM,
                        reboundRadiusM = null,
                    )
                    changed = true
                } else if (next.reboundRadiusM != null) {
                    next = next.copy(reboundRadiusM = null)
                    changed = true
                }
                if (changed) state = state.copy(pose = next)
                changed
            }
            ImmersivePhase.SHELL -> false
        }
    }

    /**
     * 每帧推进（过渡 / 回弹）。
     *
     * @param deltaSeconds 距上一帧的秒数（调用方负责夹到合理上界）
     * @return 这一帧画面是否变了
     */
    fun advance(deltaSeconds: Double): Boolean {
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0.0) return false
        val lock = state.pose.lock
        if (lock != null && lock.animating && state.transition == null) {
            val elapsed = min(ImmersiveCellLock.DURATION, lock.elapsed + deltaSeconds)
            state = state.copy(pose = state.pose.copy(lock = lock.copy(elapsed = elapsed)))
            return true
        }
        val transition = state.transition
        if (transition != null) {
            val next = transition.advanced(deltaSeconds)
            if (next.finished) {
                state = state.copy(pose = next.to, transition = null)
            } else {
                state = state.copy(transition = next)
            }
            return true
        }
        val rebound = state.pose.reboundRadiusM ?: return false
        val selecting = state.pose.phase == ImmersivePhase.SELECTED
        val current = if (selecting) {
            state.pose.selectionRadiusM
        } else {
            state.pose.containerRadiusM
        }
        val remaining = rebound - current
        if (abs(remaining) <= REBOUND_EPSILON_M) {
            state = state.copy(
                pose = if (selecting) {
                    state.pose.copy(selectionRadiusM = rebound, reboundRadiusM = null)
                } else {
                    state.pose.copy(containerRadiusM = rebound, reboundRadiusM = null)
                },
            )
            return true
        }
        val fraction = min(1.0, deltaSeconds * REBOUND_RATE_PER_SECOND)
        state = state.copy(
            pose = if (selecting) {
                state.pose.copy(selectionRadiusM = current + remaining * fraction)
            } else {
                state.pose.copy(containerRadiusM = current + remaining * fraction)
            },
        )
        return true
    }

    /**
     * 设置"是否正在导航飞行"（需求第 7 条：飞行期间玩家不能操作星图）。
     *
     * 进入导航时把进行中的过渡直接落到终点，避免半展开的构图冻结在屏幕上。
     *
     * @param navigating true = 导航飞行中
     */
    fun setNavigating(navigating: Boolean) {
        if (state.navigating == navigating) return
        val landed = state.transition?.to
        state = state.copy(
            navigating = navigating,
            pose = landed ?: state.pose.lock?.let {
                state.pose.copy(lock = it.copy(elapsed = ImmersiveCellLock.DURATION))
            } ?: state.pose,
            transition = null,
        )
    }

    /** 当前选中菜单的按钮（[hasWaypointDraft] 由航点草稿模块提供）。 */
    fun menuButtons(hasWaypointDraft: Boolean): List<ImmersiveActionButton> {
        val selection = state.effectivePose.selection
        return ImmersiveMenu.buttonsFor(
            tier = selection?.tier,
            canExpand = selection?.canExpand == true,
            hasWaypointDraft = hasWaypointDraft,
        )
    }

    /** 调试 / 日志一行。 */
    fun describe(): String {
        val pose = state.effectivePose
        val radius = pose.primaryRadiusM(params)
        val selection = pose.selection?.name ?: "无"
        val container = pose.container?.name ?: "无"
        return "相位=${pose.phase} 容器=$container 选中=$selection " +
            "半径=%.3fm 挤压=%.3fm 过渡=%s".format(
                radius,
                pose.squeezeProgressM,
                state.transition?.kind?.name ?: "无",
            )
    }

    /** 逐轴夹取"半径为 [radiusM] 的球"的中心。 */
    private fun clampCenter(centerM: Vec3, radiusM: Double): Vec3 =
        ImmersiveGeometry.clampCenterToCube(centerM, radiusM, params.cubeEdgeM)

    /** 平移量夹取：让星图中心至少还留在立方体内（按选中半径留边）。 */
    private fun clampPan(panM: Vec3): Vec3 {
        val limit = (params.cubeHalfEdgeM - params.markedStructureRadiusM).coerceAtLeast(0.0).toFloat()
        return Vec3(
            panM.x.coerceIn(-limit, limit),
            panM.y.coerceIn(-limit, limit),
            panM.z.coerceIn(-limit, limit),
        )
    }

    companion object {

        /** 外围星图先放大的时长（秒）：看得见"整张图在长"。 */
        const val OUTER_GROW_SECONDS: Double = 0.55

        /** 光圈内目标放大的时长（秒）：加载完成后这一段才开始。 */
        const val INNER_GROW_SECONDS: Double = 0.75

        /**
         * 展开动画的总时长（秒）：外围放大 + 目标放大两段。
         *
         * 拆成两段见 [OUTER_GROW_SECONDS] / [INNER_GROW_SECONDS]；保留这个总时长常量
         * 给"只看总时长"的调用方（调试回执 / 测试）。
         */
        const val EXPAND_SECONDS: Double = OUTER_GROW_SECONDS + INNER_GROW_SECONDS

        /**
         * 加载阶段最长等待（秒）：超过它宿主强制放行。
         *
         * 1.5 s：程序化子结构在 JVM 上是毫秒级，真机上还要建网格；给 1.5 s 的余量，
         * 之后宁可先显示空的一层，也不让星图卡在"永远不长大"的状态。
         */
        const val WORLD_LOAD_TIMEOUT_SECONDS: Double = 1.5

        /** 坍缩动画时长（秒）：需求第 3 条"快速收缩"，比展开短一个量级。 */
        const val COLLAPSE_SECONDS: Double = 0.35

        /** 星图对齐动画时长（秒）。 */
        const val ALIGN_SECONDS: Double = 0.6

        /** 重置动画时长（秒）。 */
        const val RESET_SECONDS: Double = 0.6

        /**
         * 选中态拉伸允许超过边界半径多少（比例）。
         *
         * 5%：双手拉过头时先看到球"顶出黄圈"，下一帧才触发展开；
         * 不给余量的话球永远停在圈内，"超过边界才展开"的因果看不见。
         */
        const val SELECTION_OVERSHOOT_FRACTION: Double = 0.05

        /** 回弹速度（1/秒）：14 时约 0.2 s 收敛到 5% 以内。 */
        const val REBOUND_RATE_PER_SECOND: Double = 14.0

        /** 回弹收敛阈值（米）：小于它直接落到目标。 */
        private const val REBOUND_EPSILON_M: Double = 1e-4

        /** 半径比较的浮点余量（米）。 */
        private const val RADIUS_EPSILON: Double = 1e-5
    }
}

/** 沉浸星图的三个稳定相位（过渡由 `state.transition` 表达，不单独成相位）。 */
enum class ImmersivePhase {

    /** 微波背景球壳：没有展开边界圈。 */
    SHELL,

    /** 已选中一个结构：黄色展开边界圈可见。 */
    SELECTED,

    /** 已展开：立方体内是下一层构图，没有边界圈。 */
    EXPANDED,
}

/** 过渡的种类（日志 / 读数用）。 */
enum class ImmersiveTransitionKind {

    /** 展开：结构放大到填满立方体并居中。 */
    EXPAND,

    /** 坍缩：快速收缩回被展开边界圈住的状态。 */
    COLLAPSE,

    /** 星图对齐：当前结构回到最小展开状态并居中。 */
    ALIGN,

    /** 重置：回到初始微波背景壳。 */
    RESET,
}

/**
 * 一帧的**冻结姿态**：相位 + 容器 + 选中 + 半径 / 中心 / 平移。
 *
 * 过渡期间的渲染姿态由 [ImmersiveTransition.poseAt] 插值得到，不改这个对象。
 *
 * @param phase 稳定相位
 * @param container 当前被展开的结构（立方体里是它的内部）；`null` = 还没展开
 * @param containerRadiusM 容器显示半径（米）
 * @param containerCenterM 容器中心（立方体本地坐标，米；不含平移）
 * @param selection 当前选中的结构；`null` = 没选中
 * @param selectionRadiusM 选中结构显示半径（米）
 * @param selectionCenterM 选中结构中心（立方体本地绝对坐标，米；已含平移）
 * @param panM 整张星图的平移（米）
 * @param squeezeProgressM 最小展开半径上的挤压进程（米）
 * @param reboundRadiusM 松手后的回弹目标（米）；`null` = 不回弹
 */
data class ImmersivePose(
    val phase: ImmersivePhase,
    val container: ImmersiveStructure?,
    val containerRadiusM: Double,
    val containerCenterM: Vec3,
    val selection: ImmersiveStructure?,
    val selectionRadiusM: Double,
    val selectionCenterM: Vec3,
    val panM: Vec3,
    val squeezeProgressM: Double = 0.0,
    val reboundRadiusM: Double? = null,
    val lock: ImmersiveCellLock? = null,
) {

    /** 这一帧"主角"的半径：选中 > 展开 > 壳。 */
    fun primaryRadiusM(params: ImmersiveChartParams): Double = when (phase) {
        ImmersivePhase.SELECTED -> selectionRadiusM
        ImmersivePhase.EXPANDED -> containerRadiusM
        ImmersivePhase.SHELL -> params.markedStructureRadiusM
    }

    /** 这一帧"主角"的中心（不含平移；渲染层按相位决定是否叠加 [panM]）。 */
    fun primaryCenterM(): Vec3 = when (phase) {
        ImmersivePhase.SELECTED -> selectionCenterM
        ImmersivePhase.EXPANDED -> containerCenterM
        ImmersivePhase.SHELL -> Vec3.ZERO
    }
}

/**
 * 一段过渡（展开 / 坍缩 / 对齐 / 重置）。
 *
 * ## 展开的两段（2026-12-04 需求星图第 3–6 条）
 *
 * ```
 * [0, outerSeconds)               外围星图整体放大（容器半径长大）
 * [outerSeconds, worldReady 之前)  加载：光圈内目标停在原尺寸，等宿主把世界装进内存
 * [worldReady, +innerSeconds)     光圈内目标放大到立方体中心
 * ```
 *
 * 其余过渡（坍缩 / 对齐 / 重置）只有一段：`outerSeconds = 0`，按 [progress] 插值。
 *
 * @param kind 种类
 * @param from 起点姿态
 * @param to 终点姿态（走完那一帧直接落成它，不用插值近似）
 * @param elapsedSeconds 已播放秒数（加载阶段不增长，见 [advanced]）
 * @param durationSeconds 总时长（秒）
 * @param outerSeconds 外围放大时长（秒，仅展开）
 * @param innerSeconds 目标放大时长（秒，仅展开）
 * @param worldReady 目标世界是否已装进内存（仅展开）
 */
data class ImmersiveTransition(
    val kind: ImmersiveTransitionKind,
    val from: ImmersivePose,
    val to: ImmersivePose,
    val elapsedSeconds: Double,
    val durationSeconds: Double,
    val outerSeconds: Double = 0.0,
    val innerSeconds: Double = 0.0,
    val worldReady: Boolean = true,
) {

    /** 归一化进度（0–1）。 */
    val progress: Double
        get() = if (durationSeconds <= 0.0) 1.0 else (elapsedSeconds / durationSeconds).coerceIn(0.0, 1.0)

    /** 外围放大进度（0–1）：没有两段的过渡恒为 1。 */
    val outerProgress: Double
        get() = if (outerSeconds <= 0.0) 1.0 else (elapsedSeconds / outerSeconds).coerceIn(0.0, 1.0)

    /** 目标放大进度（0–1）：加载没完成时恒为 0。 */
    val innerProgress: Double
        get() {
            if (innerSeconds <= 0.0) return 1.0
            if (!worldReady) return 0.0
            val passed = (elapsedSeconds - outerSeconds).coerceAtLeast(0.0)
            return (passed / innerSeconds).coerceIn(0.0, 1.0)
        }

    /** 是否正停在"等世界加载"的阶段。 */
    val loading: Boolean
        get() = kind == ImmersiveTransitionKind.EXPAND &&
            outerSeconds > 0.0 &&
            elapsedSeconds >= outerSeconds &&
            !worldReady

    /** 缓动后的总进度：smoothstep，起止速度都为 0。 */
    val easedProgress: Double
        get() {
            val t = progress
            return t * t * (3.0 - 2.0 * t)
        }

    /** 是否已经走完。 */
    val finished: Boolean get() = elapsedSeconds >= durationSeconds && worldReady

    /**
     * 推进一帧。
     *
     * 加载阶段**不推进时间**：否则世界一到，目标会从"还没放大"直接跳到"已放大"。
     */
    fun advanced(deltaSeconds: Double): ImmersiveTransition {
        if (loading) return this
        return copy(elapsedSeconds = elapsedSeconds + deltaSeconds)
    }

    /**
     * 这一帧的渲染姿态。
     *
     * 内容（容器 / 选中对象）在过渡期间保持**起点**的那一层：展开时看父层里的结构长大，
     * 坍缩时看当前层缩回去；到终点那一帧才切换（由 [ImmersiveChartSession.advance] 落地）。
     */
    fun poseAt(): ImmersivePose {
        if (kind == ImmersiveTransitionKind.EXPAND && outerSeconds > 0.0) {
            return expandPoseAt()
        }
        val t = easedProgress
        return when (from.phase) {
            ImmersivePhase.EXPANDED -> ImmersivePose(
                phase = ImmersivePhase.EXPANDED,
                container = from.container,
                containerRadiusM = lerp(from.containerRadiusM, to.expandedTargetRadiusM(), t),
                containerCenterM = lerp(from.containerCenterM, to.expandedTargetCenterM(), t),
                selection = null,
                selectionRadiusM = from.selectionRadiusM,
                selectionCenterM = from.selectionCenterM,
                panM = lerp(from.panM, to.panM, t),
            )

            ImmersivePhase.SELECTED -> {
                // 坍缩 / 对齐：选中结构回到"边界 − 1 cm"，父层内容按目标插值
                val expanding = to.phase == ImmersivePhase.EXPANDED
                val targetSelectionRadius = if (expanding) to.containerRadiusM else to.selectionRadiusM
                val targetSelectionCenter = if (expanding) to.containerCenterM else to.selectionCenterM
                val targetContainerRadius = if (expanding) to.containerRadiusM else from.containerRadiusM
                val targetContainerCenter = if (expanding) to.containerCenterM else from.containerCenterM
                ImmersivePose(
                    phase = ImmersivePhase.SELECTED,
                    container = from.container,
                    containerRadiusM = lerp(from.containerRadiusM, targetContainerRadius, t),
                    containerCenterM = lerp(from.containerCenterM, targetContainerCenter, t),
                    selection = from.selection,
                    selectionRadiusM = lerp(from.selectionRadiusM, targetSelectionRadius, t),
                    selectionCenterM = lerp(from.selectionCenterM, targetSelectionCenter, t),
                    panM = lerp(from.panM, to.panM, t),
                )
            }

            ImmersivePhase.SHELL -> ImmersivePose(
                phase = ImmersivePhase.SHELL,
                container = null,
                containerRadiusM = lerp(from.containerRadiusM, to.containerRadiusM, t),
                containerCenterM = lerp(from.containerCenterM, to.containerCenterM, t),
                selection = null,
                selectionRadiusM = lerp(from.selectionRadiusM, to.selectionRadiusM, t),
                selectionCenterM = lerp(from.selectionCenterM, to.selectionCenterM, t),
                panM = lerp(from.panM, to.panM, t),
            )
        }
    }

    /**
     * 展开的两段姿态：外围先长大，目标随后长大。
     *
     * 外围 = 父层内容（`from.container` 的半径 / 中心）；目标 = 选中的结构。
     */
    private fun expandPoseAt(): ImmersivePose {
        val outer = smooth(outerProgress)
        val inner = smooth(innerProgress)
        val selectionRadius = lerp(from.selectionRadiusM, to.containerRadiusM, inner)
        val selectionCenter = lerp(from.selectionCenterM, to.containerCenterM, inner)
        return ImmersivePose(
            phase = ImmersivePhase.SELECTED,
            container = from.container,
            containerRadiusM = lerp(from.containerRadiusM, to.containerRadiusM, outer),
            containerCenterM = lerp(from.containerCenterM, to.containerCenterM, outer),
            selection = from.selection,
            lock = from.lock,
            selectionRadiusM = selectionRadius,
            selectionCenterM = selectionCenter,
            panM = lerp(from.panM, to.panM, outer),
        )
    }

    /** smoothstep（起止速度都为 0）。 */
    private fun smooth(t: Double): Double = t * t * (3.0 - 2.0 * t)

    /** 终点姿态里"当前主角"的半径：坍缩目标取被选中的半径，展开 / 对齐取容器半径。 */
    private fun ImmersivePose.expandedTargetRadiusM(): Double = when (phase) {
        ImmersivePhase.EXPANDED -> containerRadiusM
        ImmersivePhase.SELECTED -> selectionRadiusM
        ImmersivePhase.SHELL -> containerRadiusM
    }

    /** 终点姿态里"当前主角"的中心。 */
    private fun ImmersivePose.expandedTargetCenterM(): Vec3 = when (phase) {
        ImmersivePhase.EXPANDED -> containerCenterM
        ImmersivePhase.SELECTED -> selectionCenterM
        ImmersivePhase.SHELL -> Vec3.ZERO
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun lerp(a: Vec3, b: Vec3, t: Double): Vec3 = Vec3(
        (a.x + (b.x - a.x) * t).toFloat(),
        (a.y + (b.y - a.y) * t).toFloat(),
        (a.z + (b.z - a.z) * t).toFloat(),
    )
}

/**
 * 沉浸星图的**完整状态**（参数 + 姿态 + 过渡 + 导航门）。
 *
 * @param params 几何参数（已 sanitize）
 * @param pose 稳定姿态
 * @param transition 进行中的过渡；`null` = 没有
 * @param navigating 是否正在导航飞行（需求第 7 条）
 */
data class ImmersiveChartState(
    val params: ImmersiveChartParams,
    val pose: ImmersivePose,
    val transition: ImmersiveTransition? = null,
    val navigating: Boolean = false,
) {

    /** 这一帧实际用于渲染的姿态（过渡中就插值）。 */
    val effectivePose: ImmersivePose get() = transition?.poseAt() ?: pose

    /** 稳定相位。 */
    val phase: ImmersivePhase get() = effectivePose.phase

    /** 当前选中的结构（过渡期间取起点那一层）。 */
    val selection: ImmersiveStructure? get() = effectivePose.selection

    /** 当前被展开的结构。 */
    val container: ImmersiveStructure? get() = effectivePose.container

    /**
     * 展开过渡的**目标容器**（还没落地，但世界已经开始加载）。
     *
     * 宿主在读它来预生成下一层结构：外围先放大的那半秒里，目标层已经装进内存，
     * 于是"加载完成后目标再放大"是真的等到了数据，而不是固定延时。
     */
    val pendingContainer: ImmersiveStructure?
        get() = transition?.takeIf { it.kind == ImmersiveTransitionKind.EXPAND }?.to?.container

    /** 是否正停在"等目标世界加载"的阶段（宿主据此推进预生成）。 */
    val awaitingWorld: Boolean get() = transition?.loading == true

    /** 目标放大进度（0 = 还没开始，1 = 已撑满）；其它相位恒为 1。 */
    val loadProgress: Double get() = transition?.innerProgress ?: 1.0

    /**
     * 立方体里显示的**内容层**。
     *
     * - 没展开 ⇒ 微波背景辐射层；
     * - 展开可观测宇宙 ⇒ 可观测宇宙层；
     * - 展开某个结构 ⇒ 它自身的层（容器就是这一帧显示的那一层）。
     */
    val contentTier: ImmersiveTier
        get() = container?.tier ?: ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND

    /**
     * 当前构图里**可点选的结构层**。
     *
     * 规则：
     * - 壳态：唯一的可点选对象是微波背景壳本身；
     * - 展开态：容器内部下一级结构（展开可观测宇宙后是星系团，展开星系团后是星系）；
     * - 内容层已是终点（天体）：天体本身就是可点选对象。
     *
     * 写成 `contentTier.child ?: contentTier` 而不是逐层 `when`：层级顺序改一次，
     * 这里自动跟上（见 [ImmersiveTier.child]）。
     */
    val itemTier: ImmersiveTier
        get() {
            if (container == null) return ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND
            val content = contentTier
            return content.child ?: content
        }

    /** 这一帧主角的显示半径（米）。 */
    val primaryRadiusM: Double get() = effectivePose.primaryRadiusM(params)

    /** 容器的显示半径（米）。 */
    val containerRadiusM: Double get() = effectivePose.containerRadiusM

    /** 容器的绝对中心（含平移，米）。 */
    val containerCenterAbsoluteM: Vec3 get() = effectivePose.containerCenterM + effectivePose.panM

    /** 选中结构的显示半径（米）；没有选中时等于"边界 − 1 cm"。 */
    val selectionRadiusM: Double get() = effectivePose.selectionRadiusM

    /** 选中结构的绝对中心（米，已含平移）。 */
    val selectionCenterAbsoluteM: Vec3 get() = effectivePose.let { it.selectionCenterM + it.panM }

    /** 整张星图的平移（米）。 */
    val panM: Vec3 get() = effectivePose.panM

    /** 挤压进程（米）。 */
    val squeezeProgressM: Double get() = effectivePose.squeezeProgressM

    /**
     * 当前内容层的缩放倍数（相对"被选中半径"）。
     *
     * 渲染层用它把父层点云整体放大：展开时"整个星图区域整体扩大"。
     * 壳态 = 1。
     */
    val containerScale: Double
        get() = when (phase) {
            ImmersivePhase.SHELL -> 1.0
            else -> (containerRadiusM / params.markedStructureRadiusM).coerceAtLeast(0.0)
        }

    /** 选中结构内部预览的缩放倍数；没有选中 = 1。 */
    val selectionScale: Double
        get() = selection?.let {
            (selectionRadiusM / params.markedStructureRadiusM).coerceAtLeast(0.0)
        } ?: 1.0

    /**
     * 当前结构能否被选中。
     *
     * @param structure 候选结构
     */
    fun canSelect(structure: ImmersiveStructure): Boolean = structure.tier == itemTier

    companion object {

        /**
         * 初始状态：微波背景球壳在立方体中心，没有选中、没有展开、没有平移。
         *
         * @param params 几何参数（会 sanitize）
         */
        fun initial(params: ImmersiveChartParams): ImmersiveChartState {
            val safe = params.sanitized()
            val radius = safe.markedStructureRadiusM
            return ImmersiveChartState(
                params = safe,
                pose = ImmersivePose(
                    phase = ImmersivePhase.SHELL,
                    container = null,
                    containerRadiusM = radius,
                    containerCenterM = Vec3.ZERO,
                    selection = null,
                    selectionRadiusM = radius,
                    selectionCenterM = Vec3.ZERO,
                    panM = Vec3.ZERO,
                ),
            )
        }
    }
}


/** 星表位置按最小展开半径生成，当前层放大倍数以此为 1。 */
internal fun ImmersivePose.layerZoom(params: ImmersiveChartParams): Float =
    if (container == null) 1f else (containerRadiusM / params.minExpandedRadiusM).toFloat()
