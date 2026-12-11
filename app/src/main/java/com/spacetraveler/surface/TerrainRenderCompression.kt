package com.spacetraveler.surface

/**
 * 地形**远带等比压缩**的唯一口径：真实米 → 渲染米。
 *
 * ## 它解决的是哪一件事
 *
 * 平台的深度缓冲是 24 位定点、非反转 Z（`changes/2026-11-17-depth-buffer-measured.md` §2.4）：
 * 在 200 km 处深度量子已经 ≈ 48 km，在 650 km 处 ≈ 515 km。真几何要画到地平线，
 * 地球 15 km 高度就要画到 **437 km**、200 km 高度要到 **1 576 km** —— 那时
 *
 * - 天穹（加法层）与地形谁在前已经排不出来（BUG-0217 的"天空压在地上"）；
 * - 地面自身的前后关系也只剩"离眼睛多远"这一个量，起伏被量子吃掉。
 *
 * 而"离得远"这件事在**屏幕角度**上没有区别：把整片地形以**眼睛为中心**等比缩小 `k` 倍，
 * 所有方向不变、所有距离同时除以 `k` ⇒ 屏幕上的每个像素、每条角径**完全不变**，
 * 只有深度比回到 `≤ 100 km` 这一档（也就是现在贴地 800 m 已经在用的那一档）。
 *
 * ## 为什么不是"把远平面拉近"或"改近裁剪面"
 *
 * 近裁剪面是**平台级**参数（0.05 m，全应用共用），改它会裁掉舱内 5 cm 处的舱壁与手柄；
 * 远平面不裁（KB C69），问题不在裁剪而在**精度**。等比压缩是唯一只动"地形这一份"的做法。
 *
 * ## 代价：视差按 `k` 缩小
 *
 * 压缩是"以眼为中心"的，眼睛在压缩系里瞬间移动 `d/k` 而不是 `d` ⇒ 地形相对眼的视差
 * 少了 `k` 倍。地球 200 km 高度 `k = 16`：玩家走 2 m，等于真实 32 m 位移对应的视差，
 * 而 2 m / 200 km = 1e-5 rad ≈ **0.01 px** —— 本来就看不见。
 * `k → 1`（覆盖 ≤ 100 km，地球约 1.4 km 高度）时压缩自动退场，**没有切换点**。
 *
 * ## 纯逻辑
 *
 * 不 import 平台 SDK、不读全局状态 ⇒ 能在 JVM 里判死（`TerrainRenderCompressionTest`）。
 * 唯一的调用者是 `TerrainSurfaceRig`：它把 `k` 同时用在根变换、雾距离与着色器参数上，
 * 三处必须用**同一个** `k`，否则画面会出现"几何缩了、雾没缩"的错位。
 */
object TerrainRenderCompression {

    /**
     * 渲染空间里允许的最远距离（米）：等于地面段视距上限 [SurfaceDrawDistance.GROUND_DRAW_CEILING_M]。
     *
     * 为什么就是那个数：100 km 这一档是**已经实测能用**的（贴地 800 m 的接管帧就是这个覆盖），
     * 天穹半径 `1.5 × 100 km = 150 km` 也正好压在深度可靠线上（KB 的 200 km 档实测）。
     * 换一个新的数就得多验一轮深度，没有收益 —— 压缩之后"画得多远"与"真实覆盖"已经解耦。
     */
    const val MAX_RENDER_REACH_M: Double = SurfaceDrawDistance.GROUND_DRAW_CEILING_M

    /**
     * 本帧需要的压缩系数 `k ≥ 1`：渲染距离 = 真实距离 / k。
     *
     * `k = max(1, k·D(h) / 上限)`：真实需要的覆盖（`1.2 × 地平距`）一旦超过上限，
     * 就把整片地形缩到上限以内。`k = 1` 表示**不压缩**（地面段与现在逐位相同）。
     *
     * @param radiusM 天体平均半径（米，> 0）
     * @param altitudeM 眼离**脚下接触面**的高度（米）
     * @param ceilingM 渲染空间上限（米），默认 [MAX_RENDER_REACH_M]
     * @return 压缩系数，恒 ≥ 1；退化输入（半径非法）返回 1
     */
    fun factorFor(
        radiusM: Double,
        altitudeM: Double,
        ceilingM: Double = MAX_RENDER_REACH_M,
    ): Double {
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return 1.0
        require(ceilingM > 0.0) { "渲染上限必须为正，收到 $ceilingM" }
        val wanted = SurfaceDrawDistance.horizonReachM(radiusM, altitudeM)
        if (!wanted.isFinite() || wanted <= ceilingM) return 1.0
        return wanted / ceilingM
    }

    /**
     * 渲染空间里的地平线角（弧度）：压缩**不改变**它。
     *
     * 存在的意义只有一个：让单测能直接断言"压缩前后天空的地平线俯角一模一样"，
     * 而不是去信"等比缩放保角"这句话。
     *
     * @param radiusM 天体平均半径（米）
     * @param altitudeM 眼离接触面的高度（米）
     * @return 地平线相对"正下方"的角（弧度），`k` 不参与
     */
    fun horizonAngleRad(radiusM: Double, altitudeM: Double): Double {
        require(radiusM > 0.0) { "天体半径必须为正，收到 $radiusM" }
        val h = altitudeM.coerceAtLeast(0.0)
        return kotlin.math.acos(radiusM / (radiusM + h))
    }
}
