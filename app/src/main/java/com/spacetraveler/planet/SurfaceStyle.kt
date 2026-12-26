package com.spacetraveler.planet

import com.spacetraveler.math.fnv1a64

/** 视觉环境。与决定着陆、海平面及碰撞的 [SurfaceClimate] 分开，推测成分只影响外观。 */
enum class SurfaceRegime { ROCK, ICE, OCEAN, CLOUD, MOLTEN, GIANT }

/**
 * 宏观外观的稳定代号与五段 sRGB 色板。代号跟随研究样张，禁止用枚举顺序作存储值。
 * 巨行星的五色在渲染入口折合成暗带、中带、亮带与涡旋四个槽。
 */
enum class SurfaceStyle(
    val label: String,
    val regime: SurfaceRegime,
    colors: String,
) {
    R1("撞击高地", SurfaceRegime.ROCK, "443f3f 766f69 9f968b c4b9a9 e2dacd"),
    R2("暗色撞击盆地", SurfaceRegime.ROCK, "211f23 37333a 555054 8b8280 b7ac9f"),
    R3("风蚀赤原", SurfaceRegime.ROCK, "442f2b 794637 ab6848 c99267 e4bc8b"),
    R4("大陆裂谷", SurfaceRegime.ROCK, "2a272a 594b43 897361 b09879 d6b994"),
    R5("凝固熔岩台地", SurfaceRegime.ROCK, "19191c 353237 504847 7c685b b29477"),
    I1("碎裂冰板", SurfaceRegime.ICE, "2e4248 61757c 9dabae c5d1d0 e6eded"),
    I2("霜冠裸岩", SurfaceRegime.ICE, "302e31 5e5957 918479 b6c1c1 e6ebe9"),
    I3("冰原与暗岛", SurfaceRegime.ICE, "4e4849 756a66 adb6b2 d3d9d4 ecece6"),
    O1("大洋大陆", SurfaceRegime.OCEAN, "0b253e 225469 696c50 96805d d5c8ab"),
    O2("群岛浅海", SurfaceRegime.OCEAN, "102f45 286071 548883 a9a378 d3bf91"),
    C1("厚云旋带", SurfaceRegime.CLOUD, "908171 b29e80 c8ba9c e2d6ba f3ecdc"),
    L1("高温熔融区", SurfaceRegime.MOLTEN, "19171b 383033 69504a ae5933 e6a061"),
    G1("雾幕冰巨星", SurfaceRegime.GIANT, "477281 6995a0 8fb1b6 a9c9c8 c3dbd6"),
    G2("暗斑巨行星", SurfaceRegime.GIANT, "1c3648 31576e 507d93 699eae a1c8cf"),
    G3("细带巨行星", SurfaceRegime.GIANT, "82664e ab8a68 c5ae87 d2c29e e1d4b6"),
    G4("风暴巨行星", SurfaceRegime.GIANT, "603f36 945e4d b6856d d3b190 e8d7ba"),
    M1("铁镍混合岩", SurfaceRegime.ROCK, "16181d 443e3b 816d57 afaea5 e1dee0"),
    M2("裸露金属地貌", SurfaceRegime.ROCK, "12171c 303a43 657383 9aa9b7 e3e9ea"),
    L2("半球熔岩海", SurfaceRegime.MOLTEN, "0f1016 343238 5d504a 93715c d2956c"),
    L3("岩浆海与浮壳", SurfaceRegime.MOLTEN, "100e13 372a27 765340 9a5c39 c78050"),
    V1("硫质火山原", SurfaceRegime.ROCK, "141112 8e3724 bc802f e2c665 f4eace"),
    S1("黑岩盐斑", SurfaceRegime.ROCK, "191a1f 444145 75777d c4c8c4 f4f3ea"),
    I4("双色冰岩半球", SurfaceRegime.ICE, "1d1717 584335 96877a c7cac8 e9eff0"),
    I5("向星面融水", SurfaceRegime.ICE, "04182e 144362 6590a1 b0c9d6 e4f0f3"),
    I6("氮冰对流平原", SurfaceRegime.ICE, "46312b 8f5840 c79270 e1c6ac f3e8d6"),
    O3("甲烷湖海", SurfaceRegime.OCEAN, "141719 614122 98632f c1894d e6bc77"),
    G5("高反射矿物云", SurfaceRegime.GIANT, "555460 827f8a b4b2b7 e1e4e5 f8f8f1"),
    G6("极暗热巨星", SurfaceRegime.GIANT, "090912 241c28 382c3c 513645 87554c");

    /** 按暗到亮排列，只在枚举初始化时解析。 */
    val srgb: List<Int> = colors.split(' ').map { it.toInt(16) }
}

/** 资料指定与模型推断分开，后者不能当作成分观测。 */
enum class SurfaceOrigin { CATALOG, INFERRED }

/** 一个天体只有一条外观记录。[bodyId] 是完整路径，[seed] 仅用于定位表面纹理。 */
data class SurfaceIdentity(
    val bodyId: String,
    val style: SurfaceStyle,
    val origin: SurfaceOrigin,
    /** 固化旧地形与高清资产的索引，即使随后改显示名也不重新求值。 */
    val legacySeed: Long,
) {
    val seed: Long = seedOf(bodyId)

    companion object {
        /** 固定路径版本。只允许用完整身份推导种子，不能拿哈希结果分配类型。 */
        fun seedOf(bodyId: String): Long = fnv1a64("appearance/v2/$bodyId")
    }
}
