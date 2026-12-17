package com.spacetraveler.universe.adapter

import com.spacetraveler.math.StructureApproachGeometry
import android.util.Log
import com.spacetraveler.galaxy.GalaxyBake
import com.spacetraveler.galaxy.GalaxyCloud
import com.spacetraveler.galaxy.GalaxyCloudBuilder
import com.spacetraveler.galaxy.GalaxyDiskProperties
import com.spacetraveler.galaxy.galaxyDiskPropertiesOf
import com.spacetraveler.galaxy.GalaxyParameters
import com.spacetraveler.galaxy.GalaxyPlate
import com.spacetraveler.galaxy.GalaxyPointLod
import com.spacetraveler.universe.GalaxyModelRecipe
import com.spacetraveler.galaxy.GalaxyCloudStar
import com.spacetraveler.math.RadialProjection
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 星系点云模型的**烘焙**：底盘贴片 + 星点云，一次出一份。
 *
 * ## 为什么单独一个文件
 *
 * 两处需要同一件东西 —— 逼近（[WarpApproachRig]）与离别（[GalaxyDepartureRig]）。
 * 两边都要"32² 底盘 + 6 k 星点"，而 32² 是**设备实测**选出来的唯一能塞进光斑窗口的档
 * （KB C67：模拟器 128² 要 15 s、256² 要 79 s，只有 32² 的 1.3 s 能用）。
 * 把烘焙抄成两份的那一天，两份的盘面倾角就会漂开 —— 星点云会浮在底盘外面。
 *
 * ## 为什么盘面倾角必须只在这里定义
 *
 * 底盘（像素里的椭圆压扁）与网格（星点投影）必须用**同一个**短轴 / 长轴比，
 * 否则星点会落在盘外（`GalaxyModelProbe` 的判据）。
 *
 * ## 线程
 *
 * [bake] 是纯 CPU + 纯 Kotlin（不碰 ECS、不碰 GPU），两边的调用方都在**单线程烘焙线程**里跑它；
 * 结果回主线程后才发现成贴图与网格。
 */
object GalaxyModelBake {

    /**
     * 底盘贴片边长（像素）。
     *
     * 32² ≈ 1.3 s（模拟器实测，KB C67）：这是唯一能塞进 3 s 光斑窗口的档。
     * 贴脸时的细节由 6 k 星点云承担，底盘只负责"盘面弥散光"这一个低频成分。
     */
    const val PLATE_SIZE_PX = 32

    /**
     * 盘面倾角（短轴 / 长轴）。
     *
     * 0.55 ≈ 与盘面成 56° 的斜视：贴脸时既能看出旋臂的椭圆压扁，又看得到盘的厚度。
     * **必须**同时喂给底盘烘焙与网格投影，否则星点云会浮在盘外。
     */
    const val AXIS_RATIO = 0.55f

    /** 一次烘焙的成品（一次建件用完后丢弃）。 */
    data class BakedGalaxy(
        /** 星系稳定 id（只用于校验"还是不是同一个目标"与日志） */
        val galaxyId: String,
        /** 该星系的配方（着色器底盘要按它归一化参数） */
        val parameters: GalaxyParameters,
        /**
         * 底盘贴片（正方形）。
         *
         * `null` = **没有烘底盘**（走着色器底盘那条路，盘面由片元着色器现画）。
         * 那时只有 [cloud] 会被用到。
         */
        val plate: GalaxyPlate?,
        /** 星点云（kpc 尺度；建件时按盘半径缩放） */
        val cloud: GalaxyCloud,
        /**
         * 星点云按投影半径划分的深度层，见 [approachLayers]。
         *
         * 原地放大时按放大进度逐层淡入，这就是"不断填充新的光点"；
         * 盘缘外的点已在烘焙线程里合并成软团块（[GalaxyPointLod.mergeRim]），
         * 每层一份网格。只有一个元素时等价于"不分层"。
         */
        val cloudShells: List<GalaxyCloud> = listOf(cloud),
        /**
         * 着色器底盘要的参数（归一化后的纯数据）。
         *
         * 在**烘焙线程**就算好：这些都是除法与夹取，主线程建件时不该再算一遍。
         * `null` = 这次烘了贴片（CPU 底盘路），着色器参数用不上。
         */
        val diskProperties: GalaxyDiskProperties?,
    )

    /**
     * 烘一颗星系的底盘与点云。
     *
     * 调用方必须在**单线程**（一次只烘一颗）：两处都只有一个烘焙线程，与
     * `GalaxySkyTextureCache` 同一条纪律 —— 并发烘两张只会互相抢 CPU、谁也赶不上窗口。
     *
     * @param galaxyId 星系稳定 id（配方由 [GalaxyModelRecipe] 决定，可复现）
     * @param withPlate 是否烘底盘贴片。`false` = 只出点云（底盘走着色器，见 ADR-0022 §2.1）；
     *   这时日志打的是 `点云完成`，**`烘焙完成` 那一行不再出现** —— 那是"底盘搬走了"的判据
     * @param parameters 该星系的配方；`null` = 按 id 现算
     * @param layeredStars 是否把点云切成多层并合并盘缘点（原地放大的填充与降开销）。
     *   逼近走 `true`；离别 / 停靠那种"一眼看整盘"的场合保持 `false`，观感不变
     */
    fun bake(
        galaxyId: String,
        withPlate: Boolean = true,
        parameters: GalaxyParameters = GalaxyModelRecipe.of(galaxyId),
        layeredStars: Boolean = false,
        lensStrength: Float = 0f,
    ): BakedGalaxy {
        val startedAtNanos = System.nanoTime()
        val plate: GalaxyPlate? = if (withPlate) {
            GalaxyBake.impostor(
                parameters = parameters,
                sizePixels = PLATE_SIZE_PX,
                supersample = 1,
                axisRatio = AXIS_RATIO.toDouble(),
            ).plate
        } else {
            null
        }
        val cloud = if (layeredStars) GalaxyPointLod.approachCloud(parameters) else GalaxyCloudBuilder.build(parameters)
        val merged = if (layeredStars) GalaxyPointLod.mergeRim(cloud) else cloud
        val shells = if (layeredStars) approachLayers(merged, lensStrength) else listOf(cloud)
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        val shellNote =
            if (layeredStars) {
                " / ${shells.size} 层（盘缘合并 ${GalaxyPointLod.mergedAwayCount(cloud, merged)} 点）"
            } else {
                ""
            }
        if (plate == null) {
            Log.i(
                TAG_GALAXY_BAKE,
                "GALAXY-MODEL: 点云完成 星系=$galaxyId ${millis} ms / ${cloud.stars.size} 星$shellNote" +
                    "（底盘走着色器，不烘贴片）",
            )
        } else {
            Log.i(
                TAG_GALAXY_BAKE,
                "GALAXY-MODEL: 烘焙完成 星系=$galaxyId ${PLATE_SIZE_PX}²=${millis} ms / ${cloud.stars.size} 星$shellNote",
            )
        }
        return BakedGalaxy(
            galaxyId = galaxyId,
            parameters = parameters,
            plate = plate,
            cloud = cloud,
            cloudShells = shells,
            diskProperties = if (plate == null) {
                galaxyDiskPropertiesOf(parameters, AXIS_RATIO.toDouble())
            } else {
                null
            },
        )
    }
    /** 与网格相同的倾角和径向透镜，先分出远处轮廓，再按投影半径补中心细节。 */
    internal fun approachLayers(cloud: GalaxyCloud, lensStrength: Float): List<GalaxyCloud> {
        val layers = List(StructureApproachGeometry.LAYER_COUNT) { ArrayList<GalaxyCloudStar>() }
        val cosTilt = sqrt(1.0 - AXIS_RATIO.toDouble() * AXIS_RATIO)
        cloud.stars.forEachIndexed { index, star ->
            val x = (-star.zKpc / cloud.diskRadiusKpc).toFloat()
            val y = ((-AXIS_RATIO * star.xKpc + cosTilt * star.yKpc) / cloud.diskRadiusKpc).toFloat()
            val radius = hypot(x, y) * RadialProjection.projectedScale(x, y, 1f, lensStrength)
            layers[StructureApproachGeometry.detailLayer(radius, index)] += star
        }
        return layers.mapIndexed { i, stars -> cloud.copy(stars = stars, dust = if (i == 0) cloud.dust else emptyList()) }
    }
}

/** 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GALAXY_BAKE = "SpaceTraveler"
