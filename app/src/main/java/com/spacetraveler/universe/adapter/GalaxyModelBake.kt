package com.spacetraveler.universe.adapter

import com.spacetraveler.math.StructureApproachGeometry
import com.pico.spatial.core.ecs.resource.MeshModel
import com.spacetraveler.galaxy.GalaxyApproachCloud
import com.spacetraveler.galaxy.GalaxyModelAtlas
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
 * [approach] 为逼近准备四层细星、远近两张云图、拖迹与初始光点。
 * [bake] 供离别和诊断使用，底盘可走着色器或 32² 贴片。两路使用同一星系配方。
 *
 * ## 为什么盘面倾角必须只在这里定义
 *
 * 底盘（像素里的椭圆压扁）与网格（星点投影）必须用**同一个**短轴 / 长轴比，
 * 否则星点会落在盘外（`GalaxyModelProbe` 的判据）。
 *
 * ## 线程
 *
 * 两条路径都在后台准备数据。逼近还会在后台上传网格和图集。
 */
object GalaxyModelBake {

    /**
     * 底盘贴片边长（像素）。
     *
     * 32² ≈ 1.3 s（模拟器实测，KB C67）：这是唯一能塞进 3 s 光斑窗口的档。
     * 仅离别和诊断使用该尺寸，逼近纹理由 GalaxyApproachCloud 生成。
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
     *   逼近走 `true`；离别 / 停靠那种"一眼看整盘"的场合保持 `false`，观感不变
     */
    fun bake(
        galaxyId: String,
        withPlate: Boolean = true,
        parameters: GalaxyParameters = GalaxyModelRecipe.of(galaxyId),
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
        val cloud = GalaxyCloudBuilder.build(parameters)
        val millis = (System.nanoTime() - startedAtNanos) / 1_000_000
        if (plate == null) {
            Log.i(
                TAG_GALAXY_BAKE,
                "GALAXY-MODEL: 点云完成 星系=$galaxyId ${millis} ms / ${cloud.stars.size} 星" +
                    "（底盘走着色器，不烘贴片）",
            )
        } else {
            Log.i(
                TAG_GALAXY_BAKE,
                "GALAXY-MODEL: 烘焙完成 星系=$galaxyId ${PLATE_SIZE_PX}²=${millis} ms / ${cloud.stars.size} 星",
            )
        }
        return BakedGalaxy(
            galaxyId = galaxyId,
            parameters = parameters,
            plate = plate,
            cloud = cloud,
            diskProperties = if (plate == null) {
                galaxyDiskPropertiesOf(parameters, AXIS_RATIO.toDouble())
            } else {
                null
            },
        )
    }

    /** 与网格相同的倾角和径向透镜，先分出远处轮廓，再按投影半径补中心细节。 */
    internal class Approach(
        val galaxyId: String,
        val atlas: GalaxyModelAtlas.AtlasPixels,
        val models: List<MeshModel>,
        val starCount: Int,
    )

    /** 所有逐星运算和顶点分配留在烘焙线程。材质和实体由场景线程分帧创建。 */
    internal fun approach(galaxyId: String, radiusM: Float, lens: Float): Approach {
        val parameters = GalaxyModelRecipe.of(galaxyId)
        val cloud = GalaxyPointLod.approachCloud(parameters)
        val layers = approachLayers(cloud, lens)
        val atlas = GalaxyApproachCloud.bake(parameters, AXIS_RATIO.toDouble(), population = cloud)
        val peak = cloud.stars.firstOrNull()?.flux
        val models = ArrayList<MeshModel>()
        var count = 0
        for ((index, layer) in layers.withIndex()) {
            // 最亮的少数恒星常驻，其余按光度分位抽样，避免把整个暗端和旋臂采空。
            val budget = 480 + 64 * index
            val selected = if (layer.stars.size <= budget) layer.stars else List(budget) { i ->
                val source = if (i < 32) i else 32 + (i - 32) * (layer.stars.size - 32) / (budget - 32)
                layer.stars[source]
            }
            count += selected.size
            models += createGalaxyModelMeshModel(
                layer.copy(stars = selected), atlas, radiusM, AXIS_RATIO.toDouble(),
                includeDiskPlate = false, approach = true, referencePeak = peak, lensStrength = lens,
            )
        }
        val empty = cloud.copy(stars = emptyList(), dust = emptyList())
        models += createGalaxyModelMeshModel(empty, atlas, radiusM, lensStrength = lens)
        models += createGalaxyModelMeshModel(
            empty, atlas, radiusM, detailPlate = true,
            plateMarginRatio = GalaxyApproachCloud.DETAIL_RADIUS, lensStrength = lens,
        )
        models += createGalaxyModelMeshModel(
            cloud.copy(stars = cloud.stars.take(160)), atlas, radiusM, AXIS_RATIO.toDouble(),
            includeDiskPlate = false, approach = true, trails = true, lensStrength = lens,
        )
        models += atlas.starUv.run { glowQuad(radiusM, u0, v0, u1, v1) }
        return Approach(galaxyId, atlas, models, count)
    }

    /** 只在航向中心补细星。逆投影使强透镜下的星点仍从前方出现，不随帧号重抽。 */
    internal fun approachLayers(cloud: GalaxyCloud, lensStrength: Float): List<GalaxyCloud> {
        val layers = List(StructureApproachGeometry.LAYER_COUNT) { ArrayList<GalaxyCloudStar>() }
        val cosTilt = sqrt(1.0 - AXIS_RATIO.toDouble() * AXIS_RATIO)
        cloud.stars.forEachIndexed { index, star ->
            val x = (-star.zKpc / cloud.diskRadiusKpc).toFloat()
            val y = ((-AXIS_RATIO * star.xKpc + cosTilt * star.yKpc) / cloud.diskRadiusKpc).toFloat()
            val radius = hypot(x, y) * RadialProjection.projectedScale(x, y, 1f, lensStrength)
            // 在真实投影的轴心保留更多原星点，不复制亮星到随机圆盘。
            val layer = if (index > 0 && radius < 0.115f && index % 3 == 1) 3
                else StructureApproachGeometry.detailLayer(radius, index)
            layers[layer] += star
        }
        return layers.mapIndexed { i, stars -> cloud.copy(stars = stars, dust = if (i == 0) cloud.dust else emptyList()) }
    }
}

/** 日志标签（与全局 TAG 一致，便于 `adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GALAXY_BAKE = "SpaceTraveler"
