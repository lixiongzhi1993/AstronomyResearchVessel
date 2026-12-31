package com.spacetraveler.interaction

/**
 * 一个**交互源**：平台可能派发的输入方式，加上我们自建的一条。
 *
 * ## 为什么不能直接用 [ClickKind]
 *
 * [ClickKind] 是平台 `InteractionKind` 的镜像，**值域必须与平台一一对应**（多一个就会有人
 * 照着它写业务，而真机上永远不会出现那个值）。本枚举多出 [HEAD_GAZE] 这一项，
 * 它来自我们自建的头朝向射线，**只做悬停反馈，永远不参与点击判定**；把它塞进 [ClickKind]
 * 就会打破"镜像"这条约定，所以单独放一层。
 *
 * ## 与官方口径的对应
 *
 * | 本枚举 | 平台 `InteractionKind` | 官方定位（KB 06 §1 / §3） |
 * | --- | --- | --- |
 * | [GAZE_PINCH] | `GazePinch` | 眼手协同，Space Pro 的**默认**交互 |
 * | [DIRECT_PINCH] | `DirectPinch` | 近场直接捏合（手靠近物体后） |
 * | [POKE] | `Poke` | 指尖戳，适合按钮与页面滚动 |
 * | [RAY_BASED_PINCH] | `RayBasedPinch` | 手柄射线 + 扳机（选配设备） |
 * | [POINTER] | `Pointer` | 鼠标等指针设备（桌面场景） |
 * | [HEAD_GAZE] | 无 | 本项目自建的头朝向，**仅悬停** |
 *
 * `Unknown`（模拟器鼠标 2D 触摸就是它）**没有对应源**：[of] 返回 `null`，一律拒绝 ——
 * 它连"这是哪种交互"都说不出来，放进来只会让"点哪都一样"。
 */
enum class InputSource {

    /** 眼手协同：注视锁定目标 + 食指拇指捏合（OS 6 默认）。 */
    GAZE_PINCH,

    /** 近场直接捏合：手靠近物体后捏合确认。 */
    DIRECT_PINCH,

    /** 指尖戳：食指点在表面上。 */
    POKE,

    /** 手柄射线 + 扳机（平台派发的 `RayBasedPinch`）。 */
    RAY_BASED_PINCH,

    /** 鼠标 / 指针设备。 */
    POINTER,

    /** 本项目自建的头朝向射线：**只喂悬停，不参与点击判定**（见类注释）。 */
    HEAD_GAZE;

    /**
     * 这一源是否只允许用于悬停反馈。
     *
     * [HEAD_GAZE] 为 `true`；其余都是平台派发的真实点击来源。
     * 抓握体积（1 cm 外扩壳）**不听这个判断** —— 它走手部关节自建碰撞，见 `GrabCatalog`。
     */
    val hoverOnly: Boolean get() = this == HEAD_GAZE

    companion object {

        /**
         * 平台 [ClickKind] → 交互源。
         *
         * @return 对应源；[ClickKind.UNKNOWN] 返回 `null`（没有可信的源，必须拒绝）
         */
        fun of(kind: ClickKind): InputSource? = when (kind) {
            ClickKind.GAZE_PINCH -> GAZE_PINCH
            ClickKind.DIRECT_PINCH -> DIRECT_PINCH
            ClickKind.POKE -> POKE
            ClickKind.RAY_PINCH -> RAY_BASED_PINCH
            ClickKind.POINTER -> POINTER
            ClickKind.UNKNOWN -> null
        }
    }
}

/**
 * **交互源开关**：回答"这一种点击让不让进产品判定"。
 *
 * ## 为什么需要一层显式开关，而不是各处 `when (kind)`
 *
 * 交互源是**产品口径**（`docs/design/interaction-standard.md` §2.4）：Space Pro 上
 * 默认且应开放的是眼手协同，近场捏合 / Poke 是它的补充；手柄射线与鼠标不是这条产品路径。
 * 这条口径每加一块可点面都要用一次，写在各处会漂成"这块面收、那块面不收"。
 *
 * 口径落成一处之后，消费方只问 [allows]，**不要去判断设备存不存在**
 * （`modular-decoupling.mdc`：业务层不许猜平台状态）。设备没有对应输入时，
 * 平台压根不会派发那种 kind，开关自然就不会被问到。
 *
 * ## 默认值：只开前三项
 *
 * [PRODUCT] = [GAZE_PINCH] + [DIRECT_PINCH] + [POKE]：
 *
 * - 这是 OS 6 的默认交互（眼手协同）与它的近场补充（KB 06 §1）；
 * - [RAY_BASED_PINCH] / [POINTER] 关闭：手柄与鼠标是选配设备，不作为产品路径；
 * - [HEAD_GAZE] 永不参与点击（[InputSource.hoverOnly]）；
 * - `Unknown` 没有源，[allows] 恒为 `false`。
 *
 * 调试通道要验链路时**不要放宽这个开关**：调试注入用 [ClickKind.GAZE_PINCH] 就够
 * （见 `SpatialInputHub.debugProbe` 与 `media tap`），放宽等于把"真机上有没有这条源"
 * 一起绕过去了。
 *
 * ## 为什么是 data class
 *
 * 单测要能直接比对"产品默认集"与"放宽集"，`equals` 必须按内容比。
 *
 * @param allowed 允许进入点击判定的源集合；空集 = 什么都点不动（故障态，可观测）
 */
data class InputSourceSwitch(
    val allowed: Set<InputSource> = PRODUCT_ALLOWED,
) {

    /**
     * 这一种平台点击是否允许进入路由。
     *
     * @param kind 平台识别出的交互方式
     * @return `true` = 允许；`false` = 拒绝（[ClickKind.UNKNOWN] 与未在白名单里的源）
     */
    fun allows(kind: ClickKind): Boolean {
        val source = InputSource.of(kind) ?: return false
        if (source.hoverOnly) return false
        return source in allowed
    }

    /**
     * 拒绝原因（日志 / 调试回执用）。
     *
     * @return 允许时 `null`；拒绝时一句话，说明"是哪一种源被关掉了"
     */
    fun rejectReason(kind: ClickKind): String? {
        if (allows(kind)) return null
        val source = InputSource.of(kind)
            ?: return "平台未识别交互方式（${kind.name}），不参与点击判定"
        return "交互源 ${source.name} 已关闭（当前允许 ${describe()}）"
    }

    /** 一行读数：当前允许哪些源（日志 / `spatial status` 用）。 */
    fun describe(): String = allowed
        .filterNot { it.hoverOnly }
        .joinToString("+") { it.name }
        .ifEmpty { "无" }

    companion object {

        /** 产品默认允许的源：眼手协同 + 近场直接捏合 + 指尖戳。 */
        val PRODUCT_ALLOWED: Set<InputSource> = setOf(
            InputSource.GAZE_PINCH,
            InputSource.DIRECT_PINCH,
            InputSource.POKE,
        )

        /** 产品默认开关（见类注释）。 */
        val PRODUCT: InputSourceSwitch = InputSourceSwitch(PRODUCT_ALLOWED)

        /** Activated only while PSP supplies controllers. Hand tracking keeps its original click policy. */
        val CONTROLLERS = InputSourceSwitch(setOf(InputSource.RAY_BASED_PINCH, InputSource.POKE))
    }
}
