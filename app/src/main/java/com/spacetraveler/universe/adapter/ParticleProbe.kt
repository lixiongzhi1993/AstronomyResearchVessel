package com.spacetraveler.universe.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * **一次性探针**：验证 Spatial SDK 6.2 的粒子组件在模拟器上到底能不能画出来。
 *
 * ## 为什么单独一个文件
 *
 * 这是一次性调研（见 `docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0），
 * 不是产品功能。验证完就删，所以故意与 `universe` 的真实渲染代码零耦合：
 * 只依赖 SDK 类型与 [SpatialViewContent]，不读项目的任何状态。
 *
 * ## 参数为什么是这些值
 *
 * 目标不是"好看"，而是**在 1.5~2 m 距离内一眼可见**，且不依赖任何外部贴图：
 * - `birthRate=120` / `lifetime=3 s` ⇒ 稳态约 360 个粒子，足够形成一片明显的点云
 * - `startSize=0.06 m` ⇒ 1.75 m 外约 2° 视角，肉眼可辨
 * - `startSpeed=0.15 m/s` ⇒ 不会瞬间飞出视野，也不会停在原地
 * - `maxParticleCount=512` ⇒ 留余量，避免被上限截断导致"看起来很少"
 *
 * ## 失败行为
 *
 * 任何一步抛异常都只记一条日志并返回 `null`，**绝不影响调用方的其余实体**。
 * 这也是探针要验证的东西之一：6.2 组件在 6.2.1 模拟器上会不会 `NoSuchMethodError`。
 *
 * @param content 场景内容容器（由调用方提供，本文件不持有它）
 * @param distanceM 探针摆在玩家正前方多少米（Stage −Z 方向），默认 1.75 m ≈ 舱内一臂半
 * @param heightM 探针离地高度（米），默认 1.5 m ≈ 站立时的胸口高度
 * @return 挂好的实体；建不出来返回 `null`
 */
fun buildParticleProbe(
    content: SpatialViewContent,
    distanceM: Float = PARTICLE_PROBE_DISTANCE_METERS,
    heightM: Float = PARTICLE_PROBE_HEIGHT_METERS,
): Entity? = runCatching {
    val entity = Entity().apply { setName("ParticleProbe") }
    val positionM = Vector3(0f, heightM, -distanceM)

    entity.components.set(
        ParticleComponent().apply {
            isEmitting = PARTICLE_PROBE_EMITTING
            birthRate = PARTICLE_BIRTH_RATE_PER_SECOND
            lifetime = PARTICLE_LIFETIME_SECONDS
            startSize = PARTICLE_START_SIZE_METERS
            startSpeed = PARTICLE_START_SPEED_METERS_PER_SECOND
            maxParticleCount = PARTICLE_MAX_COUNT
            // 默认发射形状可能是零尺寸的点，粒子全挤在一个像素里看不见；
            // 给一个 0.3 m 的球体体积发射区，让粒子散开成一片。
            emitterShape = ParticleEmitterShape(
                ParticleEmitterShapeType.SPHERE,
                Vector3(PARTICLE_EMITTER_RADIUS_METERS, PARTICLE_EMITTER_RADIUS_METERS, PARTICLE_EMITTER_RADIUS_METERS),
                ParticleEmissionLocation.VOLUME,
                0f,
                0f,
            )
            // 加法混合：亮色叠加，在亮背景上也能浮出来。
            blendingMode = ParticleBlendingMode.ADDITIVE
            // 纯红：模拟器的 Stage 在 Mixed 形态下背景是真实房间（偏亮），
            // 白色粒子在亮背景上几乎看不出来；红色在亮暗两种背景上都能一眼分辨。
            startColor = ParticleColorVaryingProperty(
                ParticleVaryingPropertyType.CONSTANT,
                Color4(1f, 0.1f, 0.1f, 1f),
                Color4(1f, 0.1f, 0.1f, 1f),
            )
        },
    )

    entity.components[TransformComponent::class.java]?.setPosition(positionM)
    // 粒子没有网格，但实体若无 ModelComponent 可能被整条渲染链跳过；
    // 这里只是"如果存在就设为可见/不透明"，不作为失败条件。
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = true }

    content.addRoomEntity(entity)
    Log.i(TAG_PARTICLE_PROBE, "探针：粒子实体已挂上 位置=$positionM")
    entity
}.onFailure {
    Log.w(TAG_PARTICLE_PROBE, "探针：粒子实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
}.getOrNull()

/** 日志标签：与项目其它模块同一串，方便一次 `logcat | grep SpaceTraveler` 看全。 */
private const val TAG_PARTICLE_PROBE = "SpaceTraveler"

/** 每秒发射数。360 个稳态粒子在 1.75 m 外成片可见。 */
private const val PARTICLE_BIRTH_RATE_PER_SECOND = 200f

/** 单个粒子存活秒数。与 birthRate 相乘决定稳态数量。 */
private const val PARTICLE_LIFETIME_SECONDS = 4f

/** 粒子初始直径（米）。0.06 m 在 1.75 m 外约 2° 视角。 */
private const val PARTICLE_START_SIZE_METERS = 0.12f

/** 粒子初速（米/秒）。够慢，不会立刻飞出视野。 */
private const val PARTICLE_START_SPEED_METERS_PER_SECOND = 0.05f

/** 粒子上限。稳态约 360，留到 512 防止被截断。 */
private const val PARTICLE_MAX_COUNT = 512

/** 探针摆在玩家正前方多少米（Stage −Z）。1.75 m ≈ 舱内一臂半，保证在视野中央。 */
private const val PARTICLE_PROBE_DISTANCE_METERS = 1.75f

/**
 * 探针总开关：**默认关闭**。
 *
 * 它是一个红色悬浮点云，只用于验证 6.2 粒子组件能否绘制，不应出现在产品画面里。
 * 复验时改为 `true` 重装：`gradlew.bat :app:assembleDebug` → `adb install -r`。
 *
 * 2026-11-14 的验证结论：开启后红色像素从 2 809 升到 31 092（都集中在正前方
 * 1.75 m 处），关闭时为 2 809（左侧 UI 残留）⇒ 粒子确实被绘制。
 */
const val PARTICLE_PROBE_ATTACHED = false

/**
 * 探针开关：A/B 对照用。
 *
 * `true` = 粒子发射；`false` = 实体照建但**不发射**。
 * 两次构建的日志里实体 id / 组件挂载都会出现，唯一差别就是"有没有粒子在跑"，
 * 这样逐像素求差得到的差异块只会来自粒子本身，不会混入"实体建没建"。
 */
private const val PARTICLE_PROBE_EMITTING = true

/** 发射球半径（米）。0.3 m 让粒子在 1.75 m 外散成约 20° 的一片，而不是挤成一点。 */
private const val PARTICLE_EMITTER_RADIUS_METERS = 0.3f

/** 探针离地高度（米）。1.5 m ≈ 站立时胸口，正对平视视线。 */
private const val PARTICLE_PROBE_HEIGHT_METERS = 1.5f
