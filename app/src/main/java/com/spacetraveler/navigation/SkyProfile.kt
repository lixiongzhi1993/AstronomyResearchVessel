package com.spacetraveler.navigation

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.warp.WarpLocation

/**
 * 窗外那片天属于**哪一档剖面**，以及这一档该开哪些层。
 *
 * ## 为什么现在才建
 *
 * `docs/design/sky-backdrop-and-approach.md` §5 的进度里原本写着"`SkyProfile` 有意未建：
 * 第二个剖面还不存在，先建会成为没有实现的抽象层"。虚空档（阶段 C）是**第二个剖面**，
 * 所以现在建它是"出现第二个实现才抽接口"，不是提前设计。
 *
 * ## 三档（本轮三档都已有实现）
 *
 * | 档 | 何时 | 内容 | 状态 |
 * | --- | --- | --- | --- |
 * | 照片档 [PHOTO] | 开局 / 母星系（银河系）内 | ESO 银河全景 + HYG 星点 + OpenNGC 深空 | 已实现 |
 * | 程序化档 [PROCEDURAL] | 跃迁进入的**别的**星系内 | 密度场沿视线积分烘成天图（阶段 D） | 本轮实现弥散层 |
 * | 虚空档 [VOID] | 团内虚空 / 团外深空 | 纯黑底 + 团成员星系 + 深空层增亮 | 已实现 |
 *
 * ⚠️ **程序化档本轮只做弥散星光**：亮星层（按星等切分，调研稿 §4.8）还没做，
 * 所以那一片天是"有带、有核球、有尘埃，但没有一颗颗星"。这是已知缺口，
 * 不要读成"程序化天空已经完成"。
 *
 * ## 判据只看层级，不看船的位置
 *
 * [skyProfileOf] 只读 [WarpLocation]：剖面是**所在层级**的属性，
 * 不是"离某个天体多近"的属性。所以飞船在团内怎么飞、飞多远，窗外都是同一档天 ——
 * 与"天球跟着姿态转、不跟着位移变"是同一条约定（`SkyLayerRadii` 文件头）。
 */
enum class SkyProfile(
    /** 中文一档名，直接进日志与（将来的）致谢面板，不在这里再做翻译。 */
    val label: String,
    /**
     * 是否显示那张银河全景照片（盘面 + 尘埃带）。
     *
     * `false` 时窗外背景换成纯黑或程序化天图：别处没有"我们自己星系的盘面"可看。
     */
    val usesPhotoBackdrop: Boolean,
    /**
     * 是否显示 HYG 星点 / 晕圈两层。
     *
     * `false` 的依据：HYG 是**太阳附近**的恒星表（几十到几千光年），
     * 站在另一个星系里（或团际虚空），那些恒星既不该在、也没有任何坐标意义 ——
     * 留着它们等于把太阳邻域的星图贴到 Mpc 之外的天上。
     */
    val usesStarCatalog: Boolean,
    /**
     * 是否显示 OpenNGC 深空层。
     *
     * 程序化档关掉：星表里的天体全部是**从地球看到的方向与距离**，
     * 站在另一个星系里，它们的方位没有意义（"窗外出现 M31"是最容易被看穿的假）。
     */
    val usesDeepSky: Boolean,
    /**
     * 深空天体层的亮度倍数（1.0 = 星表原来的显示强度）。
     *
     * 虚空里没有银河照片与星点抢对比度，深空天体是**唯一**有层次的远景，
     * 所以按 [VOID_DEEP_SKY_BRIGHTNESS_SCALE] 提亮。倍数乘在顶点色上、
     * 结果夹到 1.0，所以"已经很亮的天体"不会再变亮（只提暗的那些）。
     */
    val deepSkyBrightnessScale: Float,
    /**
     * 是否等待一张**现场生成**的天图（[PROCEDURAL]）。
     *
     * 组合根用它决定走"等生成完再换底图"还是"立刻换黑底 / 照片"。
     */
    val usesProceduralBackdrop: Boolean,
) {
    /** 照片档：开局与母星系内。窗外是真实观测到的那张全景。 */
    PHOTO(
        label = "照片档",
        usesPhotoBackdrop = true,
        usesStarCatalog = true,
        usesDeepSky = true,
        deepSkyBrightnessScale = 1f,
        usesProceduralBackdrop = false,
    ),

    /**
     * 程序化档：跃迁进入的别的星系内。
     *
     * 底图由 `GalaxySkyTexture` 现场生成（密度场积分），星点与深空层都关掉。
     */
    PROCEDURAL(
        label = "程序化档",
        usesPhotoBackdrop = false,
        usesStarCatalog = false,
        usesDeepSky = false,
        deepSkyBrightnessScale = 1f,
        usesProceduralBackdrop = true,
    ),

    /** 虚空档：团内虚空 / 团外深空。纯黑底 + 团成员星系 + 增亮的深空层。 */
    VOID(
        label = "虚空档",
        usesPhotoBackdrop = false,
        usesStarCatalog = false,
        usesDeepSky = true,
        deepSkyBrightnessScale = VOID_DEEP_SKY_BRIGHTNESS_SCALE,
        usesProceduralBackdrop = false,
    ),
}

/**
 * 虚空档的深空亮度倍数。
 *
 * 取 **1.6**：`DeepSkyMesh.displayBrightness` 的显示区间是 0.08–0.87，
 * 1.6 倍后暗端（0.08 → 0.128）与中段（0.40 → 0.64）都明显抬头，
 * 而亮端（0.87）夹到 1.0 只提亮 15% —— 层次被拉开，最亮的几个天体不会过曝。
 *
 * 为什么不用更高的值（2.0 以上）：那时 12 等的背景星系会和中段的星系一样亮，
 * "这里有几百个星系"就变成了"这里是一片灰雾"，反而看不出结构。
 */
const val VOID_DEEP_SKY_BRIGHTNESS_SCALE = 1.6f

/**
 * 由飞船所在层级选剖面。
 *
 * | 层级 | 剖面 | 依据 |
 * | --- | --- | --- |
 * | 母星系内（开局 / 回到银河系） | [SkyProfile.PHOTO] | 只有太阳附近有真实照片 |
 * | 别的星系内 | [SkyProfile.PROCEDURAL] | 照片在别处不成立，用密度场积分出一片新天 |
 * | 团内虚空 / 团外深空 | [SkyProfile.VOID] | 窗外不该再有银河盘面，只剩别的星系 |
 *
 * @param location 飞船所在层级（来自飞行会话，只读）
 * @param homeGalaxyId 母星系 id（默认 [HomeGalaxy.ID]）。显式参数让测试不需要构造"家"
 * @return 该层级对应的剖面；**永不返回 null**（每一层都有明确的一档）
 */
fun skyProfileOf(
    location: WarpLocation,
    homeGalaxyId: String = HomeGalaxy.ID,
): SkyProfile =
    when {
        !location.isInsideGalaxy -> SkyProfile.VOID
        location.galaxyId == homeGalaxyId -> SkyProfile.PHOTO
        else -> SkyProfile.PROCEDURAL
    }
