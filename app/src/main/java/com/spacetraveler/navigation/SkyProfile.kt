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
 * ## 三档（2026-11-13 起三档全部是程序化天球）
 *
 * | 档 | 何时 | 内容 | 状态 |
 * | --- | --- | --- | --- |
 * | 母星系档 [HOME] | 开局 / 母星系（银河系）内 | 离线烘好的母星系天球（三档贴图）+ HYG 星点 + OpenNGC 深空 | 已实现 |
 * | 程序化档 [PROCEDURAL] | 跃迁进入的**别的**星系内 | 同一个模型，运行时烘 1024×512 的弥散层 | 本轮实现弥散层 |
 * | 虚空档 [VOID] | 团内虚空 / 团外深空 | 纯黑底 + 团成员星系 + 深空层增亮 | 已实现 |
 *
 * ⚠️ **"母星系档"这个名字 2026-11-13 才改**：原来叫"照片档"，因为窗外是那张 ESO
 * 银河全景照片。负责人定下"天空背景全面替换"之后，窗外换成了子项目渲染的母星系天球，
 * 照片不再出现 —— 名字若还叫"照片档"，读代码的人会以为窗外仍是实拍素材。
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
     * 是否显示那张烘好的母星系全景贴图（盘面 + 尘埃带）。
     *
     * `false` 时窗外背景换成纯黑或现场烘的程序化天图：别处没有"我们自己星系的盘面"可看。
     */
    val usesBakedPanorama: Boolean,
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
     * 虚空里没有银河带与星点抢对比度，深空天体是**唯一**有层次的远景，
     * 所以按 [VOID_DEEP_SKY_BRIGHTNESS_SCALE] 提亮。倍数乘在顶点色上、
     * 结果夹到 1.0，所以"已经很亮的天体"不会再变亮（只提暗的那些）。
     */
    val deepSkyBrightnessScale: Float,
    /**
     * 是否等待一张**现场生成**的天图（[PROCEDURAL]）。
     *
     * 组合根用它决定走"等生成完再换底图"还是"立刻换黑底 / 已就绪的母星系图"。
     */
    val usesProceduralBackdrop: Boolean,
) {
    /**
     * 母星系档：开局与母星系内。
     *
     * 底图是 `assets/stars/home_galaxy_equirect_*.jpg`，由 `tools/sky/bake_home_sky.py`
     * 从预研工程渲染的等距柱面图重投影并按档导出。**不是照片**，没有署名义务。
     */
    HOME(
        label = "母星系档",
        usesBakedPanorama = true,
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
        usesBakedPanorama = false,
        usesStarCatalog = false,
        usesDeepSky = false,
        deepSkyBrightnessScale = 1f,
        usesProceduralBackdrop = true,
    ),

    /** 虚空档：团内虚空 / 团外深空。纯黑底 + 团成员星系 + 增亮的深空层。 */
    VOID(
        label = "虚空档",
        usesBakedPanorama = false,
        usesStarCatalog = false,
        usesDeepSky = true,
        deepSkyBrightnessScale = VOID_DEEP_SKY_BRIGHTNESS_SCALE,
        usesProceduralBackdrop = false,
    ),

    /**
     * 跃迁疾驰档：高速跃迁的**巡航段**（`tier ≥ JUMP_SECTOR`）。
     *
     * 四层全关：那一段窗外只剩星尘光束与船尾后掠的星系模型，
     * 另外叠一层红移色层（见 `WarpShearVision` 与
     * [`warp-vision-filter.md`](../../../../docs/design/warp-vision-filter.md)）。
     *
     * ## 为什么干脆不显示天球
     *
     * 疾驰档的速度让 0.3 kpc 的重烘阈值 0.48 s 就跨一次，而重烘要 9.3 s ——
     * 显示一张**追不上船的位置**的天球比不显示更假。而"我在高速掠过"本身就由
     * 光束 + 后掠星系表达完了，天球在这一段不是必需品。
     */
    WARP_SHEAR(
        label = "跃迁疾驰档",
        usesBakedPanorama = false,
        usesStarCatalog = false,
        usesDeepSky = false,
        deepSkyBrightnessScale = 1f,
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
 * | 母星系内（开局 / 回到银河系） | [SkyProfile.HOME] | 只有母星系有一份离线烘好的天球贴图 |
 * | 别的星系内 | [SkyProfile.PROCEDURAL] | 别处没有那张贴图，用同一个模型现场烘一片天 |
 * | 团内虚空 / 团外深空 | [SkyProfile.VOID] | 窗外不该再有银河盘面，只剩别的星系 |
 *
 * @param location 飞船所在层级（来自飞行会话，只读）
 * @param homeGalaxyId 母星系 id（默认 [HomeGalaxy.ID]）。显式参数让测试不需要构造"家"
 * @return 该层级对应的剖面；**永不返回 null**（每一层都有明确的一档）
 */
fun skyProfileOf(
    location: WarpLocation,
    homeGalaxyId: String = HomeGalaxy.ID,
    warpShear: Boolean = false,
): SkyProfile =
    when {
        // 疾驰档优先于层级：它只描述"这一段怎么飞"，不改变"我在哪"
        warpShear && location.isInsideGalaxy -> SkyProfile.WARP_SHEAR
        !location.isInsideGalaxy -> SkyProfile.VOID
        location.galaxyId == homeGalaxyId -> SkyProfile.HOME
        else -> SkyProfile.PROCEDURAL
    }
