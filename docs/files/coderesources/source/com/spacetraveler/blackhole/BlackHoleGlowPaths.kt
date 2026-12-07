package com.spacetraveler.blackhole

/**
 * 黑洞吸积盘的**两条渲染通道**（见 `.cursor/rules/gpu-dual-path.mdc`）。
 *
 * | 通道 | 谁用 | 画什么 | 现在的状态 |
 * | --- | --- | --- | --- |
 * | [EMULATOR_BAKED] | 默认。模拟器与真机都能跑 | CPU 按 [BlackHoleImage] 逐像素烘一张贴图，贴在公告板上（`UnlitMaterial` + 加法混合） | **已接线** |
 * | [DEVICE_GPU] | 真机、且 bundle 里的着色器绑上了 | 片元着色器逐像素跑**同一套算法**（零测地线 + 盘面辐射） | **未接线**（着色器还没导出成 asset bundle） |
 *
 * ## 为什么必须分成两条
 *
 * 模拟器**不是没有 GPU**（它用宿主 GPU，Vulkan 1.3 可用），缺的是**入口**：
 * Kotlin 侧只有 `ShaderGraphMaterial.loadFromAssetBundle(...)`，着色器要由 Spatial Editor
 * 导出成 bundle；主画面后处理连入口都没有。所以真机 GPU 版的循环成本（每改一次着色器
 * 都要走一遍 Editor 导出）在这里是不可接受的，模拟器必须有一条"改一行就能重装验证"的路。
 *
 * ## 两条通道必须共用同一套算法
 *
 * 贴图烘焙与着色器**不能各写一份**数学：[BlackHoleImage.radianceAt] /
 * [AccretionDiskLight] 是唯一真值，着色器移植时逐句对应、不许另调参数。
 * 否则模拟器上验过的画面到了真机就换了一张脸，而这类漂移只能靠人眼看出来。
 */
enum class BlackHoleGlowPath {

    /** CPU 烘一张贴图贴到公告板上：模拟器默认，改一行即可重装验证。 */
    EMULATOR_BAKED,

    /** 片元着色器逐像素光线追踪：真机 GPU 版，需要 asset bundle 里的着色器。 */
    DEVICE_GPU,
}

/**
 * 两条通道的**选择规则与共用参数**（组合根唯一的开关，见 `gpu-dual-path.mdc`）。
 */
object BlackHoleGlowPaths {

    /**
     * 决定这一帧用哪条通道。
     *
     * 规则只有一条：**着色器没绑上就退回模拟器版**，绝不画空场景。
     * 不允许在渲染循环里散落 `if (gpu)`：模式只在组合根算一次。
     *
     * @param shaderBundleBound asset bundle 里的黑洞着色器是否已加载并绑定
     * @return 该用的通道
     */
    fun resolve(shaderBundleBound: Boolean): BlackHoleGlowPath =
        if (shaderBundleBound) BlackHoleGlowPath.DEVICE_GPU else BlackHoleGlowPath.EMULATOR_BAKED

    /**
     * 烘焙贴图的边长（纹素）：512。
     *
     * 成本：512² = 262k 像素，典型每像素 60–200 步 RK4 ⇒ 桌面 JVM 约 1–3 s。
     * 分辨率依据：贴图覆盖 `b ≤ 9.28 R_s`，在舷窗里阴影半角约 10°–30°，
     * 512 对应 3–9 纹素/度；再高（1024）成本 ×4，收益要在真机头显里才看得出来。
     */
    const val BAKED_TEXTURE_SIZE_PX = 512

    /**
     * 烘焙用的标准盘面倾角（度）：72。
     *
     * ## 为什么是一个固定值，而不是跟飞船位置算
     *
     * **盘面姿态还没有进数据模型**：`PlanetarySystem` / `SkyBody` 里没有"盘面法向"这个量，
     * 黑洞的吸积盘此刻在任何方向上都是同样合法的展示。既然没有可跟随的模拟量，
     * 就选一个固定视角（72° = 略俯视的经典构图），而不是凭空造一个假的盘面法向。
     *
     * ## 什么时候该改成"按取向分桶"
     *
     * 盘面法向进了数据模型之后（`SkyBody.diskNormal`），这里应改成
     * `bakeKey(seed, inclinationBucket)`，像天球跟随那样分桶重烘。
     * 在那之前，改动这里只是换一个展示角度，不影响任何模拟量。
     */
    const val BAKED_INCLINATION_DEGREES = 72.0

    /**
     * 黑洞公告板的"阴影半径占板半边长的比例"：与贴图里的阴影比例**必须相等**。
     *
     * 板半边长 = 阴影半径 / 本值。日冕用的 0.45 是按"圆面占贴图 45%"设计的；
     * 黑洞的透镜贴图要把盘（8.5 R_s）整个装进板里，所以阴影只能占更小的一块。
     */
    val BAKED_EDGE_RATIO: Float = BlackHoleImage.SHADOW_RATIO_IN_IMAGE.toFloat()

    /**
     * 黑洞**显示半径**（史瓦西半径的倍数）：阴影半径 `3√3/2 ≈ 2.598`。
     *
     * 与 `SystemCenterKind.radiusSolar` 里黑洞那一支对应：可见轮廓是**阴影**，
     * 不是 ISCO。用 3 R_s（ISCO）当球半径会让不透明球遮住阴影边缘上方卷起来的次级像。
     */
    val SHADOW_RADIUS_RS: Double = SchwarzschildLens.CRITICAL_IMPACT_PARAMETER_RS

    /**
     * 动画帧的贴图边长（纹素）：384。
     *
     * 为什么比单帧的 [BAKED_TEXTURE_SIZE_PX]（512）小一档：贴图要一次留
     * [ANIMATION_FRAME_COUNT] 份常驻显存，512 × 6 = 6.0 MB，384 × 6 = 3.4 MB。
     * 384 在舷窗里仍是 2–7 纹素/度（阴影半角 10°–30°），光子环约 1.5 像素，
     * 与 512 的差别只有"贴着阴影的那一圈略软"，换来的是显存与烘焙时间都降 45%。
     *
     * 尺寸同时决定几何缓冲的开销（ODE 是逐像素的）：384² 的 ODE 在模拟器上约 3 s。
     */
    const val ANIMATION_TEXTURE_SIZE_PX = 384

    /**
     * 动画帧数：6。
     *
     * 帧不是"播放序列"而是**交叉淡入淡出的两个端点**：任意时刻只有 2 帧在画
     * （前一层权重 `w`、后一层 `1−w`），换帧发生在 `w` 到 1 的那一刻 —— 画面连续，
     * 不会看到"跳帧"。所以帧数只影响"一次循环里花纹走了多远"，不影响流畅度。
     *
     * 6 帧覆盖 5 个相位步，内圈（r ≈ 4 R_s）合计转过约 25°，一循环 8 s。
     */
    const val ANIMATION_FRAME_COUNT = 6

    /**
     * 相邻动画帧之间的时间步（`R_s/c`）：3.0。
     *
     * 内圈（r = 4 R_s，`Ω ≈ 0.088 rad / (R_s/c)`）每帧约转 15°，外圈（r = 8.5 R_s）约 5° ——
     * 差分转动的观感就来自这个比例。实测（360² 预览逐像素比对）：0 → 3 已有约 5% 的像素
     * 变化超过 8/255，够读出"在流"；1.0 时只有 1–2%，接近静止。
     * 调大（>5）会让一循环里花纹扫过太多，接缝处的交叉淡化会露出重影。
     */
    const val ANIMATION_PHASE_STEP_RS = 3.0

    /**
     * 播完 [ANIMATION_FRAME_COUNT] 帧（= 一个循环）的墙钟秒数：8.0。
     *
     * 相邻两帧的交叉淡入淡出用时 = 本值 / 帧数 ≈ 1.33 s。
     * 之所以要有循环：几何与噪声都是程序化的，"无缝循环"在这里做不到
     * （差分转动本身不是周期的），所以用**循环接缝处的交叉淡化**把它掩掉 ——
     * 接缝两侧只差一个相位步，而交叉淡化期间画面始终连续。
     */
    const val ANIMATION_CYCLE_SECONDS = 8.0f
}
