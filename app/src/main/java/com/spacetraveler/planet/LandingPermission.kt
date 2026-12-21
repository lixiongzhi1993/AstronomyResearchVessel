package com.spacetraveler.planet

/**
 * 天体**登陆许可**：这一版里哪几类天体允许降落、允许进入近域（T2/T3）画面。
 *
 * ## 为什么需要它（2026-11-30 负责人拍板）
 *
 * 已经验收过登陆效果的天体只有**类地行星**。气巨 / 冰巨 / 恒星 / 黑洞的近域画面
 * （光谱海、光球、透镜天穹）仍在研发中，验收口径未定；让它们继续挂在产品路径上，
 * 等于把"未验收的画面"当成可用功能（违反 `first-principles.mdc` 原则 1：不许假状态）。
 *
 * 所以把"能不能落"收成一个**代码级开关**：
 *
 * - 主分支只开放 [LandingBodyClass.TERRESTRIAL]；
 * - 其余类别的研发在 `labs/celestial-lab` 分支（`lab/celestial-lab`）继续，
 *   那条分支把 [enabled] 改成全集；
 * - 主分支只负责把该分支的成果**集成**回来（见 `docs/labs/celestial-lab-branch-spec.md`）。
 *
 * ## 为什么是代码常量而不是调试开关
 *
 * `debug/DebugSwitches` 是"调试观感"用的，玩家 / 调试者可当场改；本开关是**产品能力边界**，
 * 改了就会改变"哪些天体能落"，必须走代码评审与集成流程。放进调试开关等于给了一条
 * 绕过验收的运行时后门。
 *
 * ## 判据只有一句
 *
 * **删掉这一行允许项 = 该类别天体在近域与降落入入口上全部被闸住**，不需要在业务代码里
 * 再散落 `if (kind == ...)`。
 *
 * ## 类别怎么定
 *
 * | 生成侧 | 类别 | 现成分支 |
 * | --- | --- | --- |
 * | `TERRESTRIAL` / `SUPER_EARTH` / `DWARF_PLANET` / 卫星 | [LandingBodyClass.TERRESTRIAL] | [LandingPermission.classOf] |
 * | `GAS_GIANT` | [LandingBodyClass.GAS_GIANT] | 同上 |
 * | `ICE_GIANT` | [LandingBodyClass.ICE_GIANT] | 同上 |
 * | 恒星 / 中子星 / 白矮星 | [LandingBodyClass.STAR] | `universe/PlanetLanding.landingClassOfCenter` |
 * | 黑洞 | [LandingBodyClass.BLACK_HOLE] | 同上 |
 */
object LandingPermission {

    /**
     * **当前分支开放登陆的天体类别**（唯一开关）。
     *
     * 主分支只放类地行星。lab 分支改成 `LandingBodyClass.entries.toSet()`，
     * 并在那边继续做外观 / 下降剖面；集成时把结论带回主分支，再逐类放开。
     *
     * 改这里的后果：
     * - 移除一项 ⇒ 该类天体的接近请求被 `LandingRejectReason.BODY_NOT_PERMITTED` 拒绝，
     *   且 T2/T3 近域画面不再接管（保持在球外档）；
     * - 加入一项 ⇒ 上述两道闸一起放开，**没有第二处需要改**。
     */
    val enabled: Set<LandingBodyClass> = setOf(LandingBodyClass.TERRESTRIAL)

    /**
     * 该类天体是否允许降落 / 进入近域。
     *
     * 降落与近域共用同一个集合：只挡降落、不挡近域会得到"能飞进来但落不下去"的半成品画面，
     * 而那正是本开关要避免的形态。
     *
     * @param bodyClass 天体类别
     * @return `true` = 开放
     */
    fun allows(bodyClass: LandingBodyClass): Boolean = bodyClass in enabled

    /**
     * 生成侧的行星表面类别 → 登陆类别。
     *
     * 只做一次映射：`universe/PlanetLanding` 与近域几何都调这里，
     * 不在各处按 `PlanetKind` 再判一遍（那会让"新增一种天体"必须改三个文件）。
     *
     * @param surfaceKind 岩质 / 气巨 / 冰巨
     * @return 登陆类别
     */
    fun classOf(surfaceKind: PlanetSurfaceKind): LandingBodyClass =
        when (surfaceKind) {
            PlanetSurfaceKind.ROCKY -> LandingBodyClass.TERRESTRIAL
            PlanetSurfaceKind.GAS_GIANT -> LandingBodyClass.GAS_GIANT
            PlanetSurfaceKind.ICE_GIANT -> LandingBodyClass.ICE_GIANT
        }

    /**
     * 一行诊断读数：开放哪几类、关掉哪几类。
     *
     * 模拟器 / 真机上截不到空间层时，靠这一行确认"这次装包到底开没开"。
     */
    fun describe(): String {
        val open = LandingBodyClass.entries.filter { it in enabled }
        val closed = LandingBodyClass.entries.filter { it !in enabled }
        return "登陆许可 开放=${open.joinToString("、") { it.label }} " +
            "关闭=${closed.joinToString("、") { it.label }.ifEmpty { "无" }}"
    }
}

/**
 * 登陆许可的**天体类别**：只按"近域画面 + 接触面"的形态分类，不按叙事分型。
 *
 * 新增类别必须同时回答三个问题：接触面取哪个半径、近域用哪套 painter、降落后能不能出舱。
 * 只改配色 / 只改一条条带不新增类别（与 [com.spacetraveler.planet.LandingSurfaceKind] 同一条纪律）。
 *
 * @param label 中文名（日志与文档用；不要用于 UI 文案）
 */
enum class LandingBodyClass(val label: String) {

    /** 岩质 / 冰质行星、矮行星、卫星：真实地形高度场，可出舱。 */
    TERRESTRIAL("类地行星"),

    /** 气巨：流体层顶（10 bar）当接触面，光谱海 + 云墙。 */
    GAS_GIANT("气态巨行星"),

    /** 冰巨：与气巨同一条渲染链，1 bar 层更低（70 km），色板偏青蓝。 */
    ICE_GIANT("冰巨行星"),

    /** 恒星 / 中子星 / 白矮星：光球当表面。 */
    STAR("恒星"),

    /** 黑洞：事件视界 `R_s` + 透镜天穹（`P2-B11`）。 */
    BLACK_HOLE("黑洞"),
}
