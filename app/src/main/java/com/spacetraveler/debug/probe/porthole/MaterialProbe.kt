package com.spacetraveler.debug.probe.porthole

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.RenderTextureDescriptor
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.TexturePixelFormat
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.adapter.unitHudQuadMesh
import com.spacetraveler.platform.quatFromTo

/**
 * **一次性探针**：验证 Spatial SDK 6.2 的两个材质相关新 API 在 6.2.1 模拟器上的真实行为。
 *
 * 验证目标（结论回写 `docs/knowledge-base/pico-emulator/06-api-surface.md` §4.0.2）：
 *
 * 1. `Entity.renderMaterialToTexture(material, texture, callback)` —— 能否把材质渲到离屏贴图，
 *    并且结果真的能当贴图用（**用肉眼可见的方式验证**：渲一片纯绿，再把结果贴到正前方的四边形上）。
 * 2. `ShaderGraphMaterial` —— 两条通道分别到哪一步：
 *    - `loadFromAssetBundle(bundle, name)`：没有 asset bundle 时的失败形态（是否抛 `ResourceLoadingException`）
 *    - 无参构造 `ShaderGraphMaterial()`：默认着色器图能不能直接上实体
 *
 * ## 为什么用"渲绿再显示"而不是读像素
 *
 * 读回纹理需要额外的 `ml.readback` 依赖，而**显示出来**是同一件事更强的证据：
 * 若 `renderMaterialToTexture` 没有真正执行，四边形上的贴图只可能是黑的/空的。
 *
 * ## 失败行为
 *
 * 每一步单独 `runCatching`，任何一步失败只记日志，不打断其它探针与正常画面。
 * 所有日志都带 `材质探针` 前缀，便于一次 `logcat | grep SpaceTraveler` 看完。
 *
 * @param content 场景内容容器（由调用方提供，本文件不持有它）
 */
fun runMaterialProbe(content: SpatialViewContent) {
    val mesh = unitHudQuadMesh()
    if (mesh == null) {
        Log.w(TAG_MATERIAL_PROBE, "材质探针：单位四边形建不出来，跳过")
        return
    }
    if (PROBE_RENDER_TO_TEXTURE_ENABLED) probeRenderMaterialToTexture(content, mesh)
    if (PROBE_SHADER_GRAPH_ENABLED) probeShaderGraphMaterial(content, mesh)
}

/** 一块信标的摆放规格：画面里看到的颜色直接告诉你画面用的是哪套原点。 */
private data class BeaconSpec(
    /** 日志与实体名用的短名（品红 / 绿 / 黄）。 */
    val name: String,
    /** 这块信标中心的高度（米，Stage 坐标 Y 轴）。 */
    val centerHeightM: Float,
    /** 这块信标的基色（RGB 各分量 0..1）。 */
    val color: Color4,
    /** 这个高度对应的是哪套原点，写进日志便于回读。 */
    val originNote: String,
)

/**
 * 「3D 到底画不画」信标：正前方并排三块**巨大纯色**四边形，见 [VISIBILITY_BEACON_ATTACHED]。
 *
 * 三块都摆在同一深度 `−`[BEACON_DISTANCE_M]，只是高度不同，所以**同一帧里最多看到其中之一**
 * （除非视野大到同时装下 2.84 m 的高度跨度）。看到品红 = 画面用平台相机原点；看到绿 = 用项目假想眼位。
 *
 * @param content 场景内容容器（由调用方提供，本函数不持有它）
 */
fun runVisibilityBeaconProbe(content: SpatialViewContent) {
    val mesh = unitHudQuadMesh()
    if (mesh == null) {
        Log.w(TAG_MATERIAL_PROBE, "可见性信标：单位四边形建不出来，跳过")
        return
    }
    for (spec in BEACON_SPECS) {
        runCatching {
            val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(spec.color)
                // 四边形法线朝 +Z、相机朝 −Z：按默认剔除会整块不可见（见色调映射探针同一处注释）
                setCullingMode(MaterialCullingMode.NONE)
                // 关掉映射，否则纯色会被压暗，"没有鲜艳纯色"就不能当判据
                setApplyToneMapping(false)
            }
            val entity = ModelEntity(mesh = mesh, material = material).apply {
                setName("VisibilityBeacon_${spec.name}")
            }
            entity.components[TransformComponent::class.java]?.let { transform ->
                transform.setPosition(Vector3(0f, spec.centerHeightM, -BEACON_DISTANCE_M))
                transform.setScaleVector(Vector3(BEACON_SIZE_M, BEACON_SIZE_M, BEACON_SIZE_M))
            }
            content.addEntity(entity)
            Log.i(
                TAG_MATERIAL_PROBE,
                "可见性信标 ${spec.name}：位置=(0, ${spec.centerHeightM}, -$BEACON_DISTANCE_M) " +
                    "尺寸=${BEACON_SIZE_M}m 共 ${BEACON_SIZE_M * BEACON_SIZE_M} m²（${spec.originNote}）",
            )
        }.onFailure {
            Log.w(TAG_MATERIAL_PROBE, "可见性信标 ${spec.name}：挂载失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
    }
    Log.i(TAG_MATERIAL_PROBE, "可见性信标：三块已就位，画面里出现的颜色决定坐标系")
}

/** 信标边长（米）。1.5 m 在 1.2 m 外张角约 64°，大于竖直视野，装不进画面是不可能的。 */
private const val BEACON_SIZE_M = 1.5f

/** 信标离相机的深度（米，沿 −Z）。太近会被近裁剪面切，太远会变小。 */
private const val BEACON_DISTANCE_M = 1.2f

/** 三块信标的摆位：高度分别对应平台相机原点 / 项目假想眼位 / KB C51 的站立眼高。 */
private val BEACON_SPECS = listOf(
    BeaconSpec("品红", 0f, Color4(1f, 0f, 1f, 1f), "平台相机原点 y=0（KB C58）"),
    BeaconSpec("绿", 1.6f, Color4(0f, 1f, 0f, 1f), "项目假想眼位 y=1.6（KB C58）"),
    BeaconSpec("黄", 2.84f, Color4(1f, 1f, 0f, 1f), "KB C51 的站立眼高 y≈2.84"),
)

/**
 * 验证 `UnlitMaterial` 的**色调映射默认值与可见影响**。
 *
 * ## 为什么需要它
 *
 * 平台默认 `isApplyToneMapping() == true`（2026-11-14 实测，OPAQUE 与 TRANSPARENT 都是 `true`）。
 * 项目里 12 处 `UnlitMaterial` 显式写成 `setApplyToneMapping(false)`，理由是"走映射会被压暗 / 偏色"，
 * 但 `surface/adapter/SurfaceViewAdapter`（窗面）与 `surface/adapter/SphereProxyAdapter`（球面代理）
 * **没有关**。到底有没有可见差异，只能用同帧 A/B 比。
 *
 * ## 怎么验
 *
 * 正前方并排放两块**同贴图、同几何、同尺寸**的四边形，只差 `setApplyToneMapping`：
 * 左 = `true`（平台默认，也就是那两个文件当前的实际情况），右 = `false`。
 * 同一帧里两块受完全相同的相机与时间影响，所以两半的像素均值差就是映射本身的效果。
 * 贴图是 6 条等宽竖条（255 / 200 / 150 / 100 / 50 / 12），从高光到近黑各一档，
 * 能看到"哪一段被压、压了多少"。
 *
 * ## 为什么按"眼睛位置"摆，而不是按 Stage 原点摆
 *
 * 模拟器的眼高与房间地板都不在 Stage 原点（KB C51：地板 `y≈0.39`、站立眼高 `y≈2.84`），
 * 按常量 `y=1.5` 摆出来会落到视野外 —— 2026-11-14 第一版就是这么没出现在画面里的。
 * 所以必须由调用方把**当前眼位**传进来，三档高度都相对眼睛算。
 *
 * 判据：截图左半与右半逐条比均值；差值落在两帧噪声地板内 = 无可见影响。
 *
 * @param content 场景内容容器
 * @param eyeWorldM 当前眼睛位置（米，Stage 坐标）
 */
fun runToneMappingProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    val mesh = unitHudQuadMesh()
    if (mesh == null) {
        Log.w(TAG_MATERIAL_PROBE, "色调映射探针：单位四边形建不出来，跳过")
        return
    }
    val texture = runCatching { buildToneStepTexture() }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "色调映射探针：贴图创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return

    Log.i(
        TAG_MATERIAL_PROBE,
        "色调映射探针：眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z}) 距离=${TONE_QUAD_DISTANCE_M}m",
    )
    for (heightOffsetM in TONE_QUAD_HEIGHT_OFFSETS_M) {
        for ((name, applyToneMapping, offsetX) in TONE_QUAD_SPECS) {
            runCatching {
                val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(Color4(1f, 1f, 1f, 1f))
                    setBaseColorTexture(texture)
                    setApplyToneMapping(applyToneMapping)
                    // 双面：四边形法线朝 +Z、相机朝 −Z，按默认剔除会整块看不见
                    setCullingMode(MaterialCullingMode.NONE)
                }
                val entity = ModelEntity(mesh = mesh, material = material).apply { setName("ToneProbe_${name}_$heightOffsetM") }
                entity.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(
                        Vector3(
                            eyeWorldM.x + offsetX,
                            eyeWorldM.y + heightOffsetM,
                            eyeWorldM.z - TONE_QUAD_DISTANCE_M,
                        ),
                    )
                    transform.setScaleVector(
                        Vector3(TONE_QUAD_SIZE_M, TONE_QUAD_SIZE_M, TONE_QUAD_SIZE_M),
                    )
                }
                content.addEntity(entity)
            }.onFailure {
                Log.w(TAG_MATERIAL_PROBE, "色调映射探针：$name@${heightOffsetM}m 挂载失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
    }
    Log.i(TAG_MATERIAL_PROBE, "色调映射探针：已就位（每档高度左 = 映射开，右 = 映射关），请截图比对两半")
}

/**
 * 验证**加法混合（`BlendingMode.ADD`）下 `setOpacity` 到底吃不吃**。
 *
 * ## 为什么需要它
 *
 * `universe/SkyBackdropCover.kt` 用 `material.setOpacity(clamped)` 驱动 0.3 s 的闪光壳淡入，
 * 而那条材质是 `BlendingMode.ADD`。两种可能都成立：
 * ① 加法层只看基色，`opacity` 被忽略 ⇒ 闪光是**硬弹**，不是渐亮；
 * ② `opacity` 参与乘算 ⇒ 渐变正常。
 * 项目里星尘亮度是刻意用**基色**调的（`PortholeSpace.applyDustIntensity`），说明这个坑被绕开过，
 * 但一直没留结论（审查 §10）。
 *
 * ## 怎么验
 *
 * 正前方摆一块**不透明纯黑**背景板，前面并排四块同色（`0.6` 灰）加法四边形，
 * 只差 `setOpacity`（0.1 / 0.35 / 0.7 / 1.0）。背景板负责"吃掉"房间的真实画面，
 * 让加法结果只由这四块自己决定 —— 否则窗外的走廊灯会让亮度读数随视角变。
 *
 * 判据：四段亮度**随 opacity 单调上升** ⇒ 吃 opacity（②）；
 * 四段基本相等 ⇒ 不吃（①，闪光要改成写基色）。
 *
 * @param content 场景内容容器
 * @param eyeWorldM 当前眼睛位置（米，Stage 坐标）
 */
fun runAdditiveOpacityProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    val mesh = unitHudQuadMesh()
    if (mesh == null) {
        Log.w(TAG_MATERIAL_PROBE, "加法不透明度探针：单位四边形建不出来，跳过")
        return
    }
    Log.i(
        TAG_MATERIAL_PROBE,
        "加法不透明度探针：眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z}) 距离=${ADD_PROBE_DISTANCE_M}m " +
            "四向=${ADD_PROBE_YAW_DEGREES_M.size} 组",
    )
    // 四个朝向各摆一组：探针只拿得到**位置**、拿不到头姿朝向，摆一个方向必然有落空的可能
    // （2026-11-14 实测：按世界 −Z 摆四块，截图里连黑色背景板都找不到）。
    ADD_PROBE_YAW_DEGREES_M.forEach { yawDegrees ->        val yawRadians = Math.toRadians(yawDegrees.toDouble()).toFloat()
        val forward = Vector3(kotlin.math.sin(yawRadians), 0f, -kotlin.math.cos(yawRadians))
        val rightward = Vector3(kotlin.math.cos(yawRadians), 0f, kotlin.math.sin(yawRadians))
        val facing = quatFromTo(Vector3.FORWARD, forward)
        val center = Vector3(
            eyeWorldM.x + forward.x * ADD_PROBE_DISTANCE_M,
            eyeWorldM.y,
            eyeWorldM.z + forward.z * ADD_PROBE_DISTANCE_M,
        )
        for (heightOffsetM in ADD_PROBE_HEIGHT_OFFSETS_M) {
            // ① 背景板：不透明纯黑，铺在整排加法四边形后面
            runCatching {
                val backdropMaterial = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(Color4(0f, 0f, 0f, 1f))
                    setApplyToneMapping(false)
                    setCullingMode(MaterialCullingMode.NONE)
                }
                val backdrop = ModelEntity(mesh = mesh, material = backdropMaterial).apply {
                    setName("AddOpacityProbeBackdrop_${yawDegrees}_$heightOffsetM")
                }
                backdrop.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(
                        Vector3(
                            center.x - forward.x * ADD_PROBE_BACKDROP_DEPTH_M,
                            center.y + heightOffsetM,
                            center.z - forward.z * ADD_PROBE_BACKDROP_DEPTH_M,
                        ),
                    )
                    transform.setQuaternion(facing)
                    transform.setScaleVector(
                        Vector3(ADD_PROBE_BACKDROP_WIDTH_M, ADD_PROBE_BACKDROP_HEIGHT_M, 1f),
                    )
                }
                content.addEntity(backdrop)
            }.onFailure {
                Log.w(TAG_MATERIAL_PROBE, "加法不透明度探针：背景板挂载失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }

            // ② 四块加法四边形，只差 opacity
            ADD_PROBE_OPACITIES.forEachIndexed { index, opacity ->
                val offsetX = (index - (ADD_PROBE_OPACITIES.size - 1) * 0.5f) * ADD_PROBE_STRIDE_M
                runCatching {
                    val material = UnlitMaterial.create(BlendingMode.ADD).apply {
                        setBaseColor(ADD_PROBE_BASE_COLOR)
                        setOpacity(opacity)
                        setApplyToneMapping(false)
                        setCullingMode(MaterialCullingMode.NONE)
                    }
                    val entity = ModelEntity(mesh = mesh, material = material).apply {
                        setName("AddOpacityProbe_${opacity}_${yawDegrees}_$heightOffsetM")
                    }
                    entity.components[TransformComponent::class.java]?.let { transform ->
                        transform.setPosition(
                            Vector3(
                                center.x + rightward.x * offsetX,
                                center.y + heightOffsetM,
                                center.z + rightward.z * offsetX,
                            ),
                        )
                        transform.setQuaternion(facing)
                        transform.setScaleVector(
                            Vector3(ADD_PROBE_QUAD_SIZE_M, ADD_PROBE_QUAD_SIZE_M, 1f),
                        )
                    }
                    content.addEntity(entity)
                }.onFailure {
                    Log.w(
                        TAG_MATERIAL_PROBE,
                        "加法不透明度探针：opacity=$opacity@${yawDegrees}°/${heightOffsetM}m 挂载失败 -> " +
                            "${it.javaClass.simpleName}: ${it.message}",
                    )
                }
            }

            // ③ 对照组：**不透明纯绿**。与四块红在同一个平面、同一个距离，只差混合模式。
            //    没有它就无法区分"加法层画不出来"和"整组实体都没进场景"——2026-11-14 第一版
            //    只摆了红块，截图里全是 0，两种解释都成立。
            runCatching {
                val controlMaterial = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(ADD_PROBE_CONTROL_COLOR)
                    setApplyToneMapping(false)
                    setCullingMode(MaterialCullingMode.NONE)
                }
                val controlOffsetX = ADD_PROBE_STRIDE_M * (ADD_PROBE_OPACITIES.size * 0.5f + 0.5f)
                val control = ModelEntity(mesh = mesh, material = controlMaterial).apply {
                    setName("AddOpacityProbeControl_${yawDegrees}_$heightOffsetM")
                }
                control.components[TransformComponent::class.java]?.let { transform ->
                    transform.setPosition(
                        Vector3(
                            center.x + rightward.x * controlOffsetX,
                            center.y + heightOffsetM,
                            center.z + rightward.z * controlOffsetX,
                        ),
                    )
                    transform.setQuaternion(facing)
                    transform.setScaleVector(
                        Vector3(ADD_PROBE_QUAD_SIZE_M, ADD_PROBE_QUAD_SIZE_M, 1f),
                    )
                }
                content.addEntity(control)
            }.onFailure {
                Log.w(TAG_MATERIAL_PROBE, "加法不透明度探针：对照组挂载失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
    }
    Log.i(
        TAG_MATERIAL_PROBE,
        "加法不透明度探针：已就位（每组从左到右 opacity = ${ADD_PROBE_OPACITIES.joinToString(" / ")}），请截图比对四段红通道",
    )
}

/**
 * 验证**「空间层到底进不进截图」**的参照板：三块尺寸与颜色都独一无二的不透明四边形。
 *
 * ## 为什么需要它
 *
 * 2026-11-14 20:20 复验加法探针时，探针日志打印「已就位」，但截图里连**不透明纯绿对照组**
 * 都一个像素都没有（KB C57）。两种解释当时无法区分：①实体没进场景；②空间层没进 `screencap`。
 * 同一天 19:02 的色调探针截图（`.tmp-shots/tone-ab3.png`）里 6 档灰都在，
 * 说明通道本身可用，于是必须换一块**不可能被认错**的东西来重测这两种解释。
 *
 * ## 怎么判
 *
 * 三块板子用画面里不会出现的颜色（品红 / 青 / 黄），并且三种尺寸同时摆：
 *
 * | 颜色 | 边长 | 距离 | 它排除什么 |
 * | --- | --- | --- | --- |
 * | 品红 | 2.0 m | 1.0 m | 尺寸太小看不见 / 只有小物体才失败 |
 * | 青 | 1.0 m | 2.0 m | 只有近距离可见 |
 * | 黄 | 0.22 m | 0.55 m | 只有小物体失败（与色调探针同尺寸） |
 *
 * 有任意一块出现在截图里 ⇒ 空间层是进截图的，探针不可见就是**摆位**问题；
 * 三块全都没有 ⇒ 本次会话的空间层没进截图（不是探针代码的问题）。
 *
 * @param content 场景内容容器
 * @param eyeWorldM 当前眼睛位置（米，Stage 坐标）
 */
fun runCaptureReferenceProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    val mesh = unitHudQuadMesh()
    if (mesh == null) {
        Log.w(TAG_MATERIAL_PROBE, "捕获参照板：单位四边形建不出来，跳过")
        return
    }
    Log.i(
        TAG_MATERIAL_PROBE,
        "捕获参照板：眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z}) 三块（品红 2.0m / 青 1.0m / 黄 0.22m）",
    )
    CAPTURE_REFERENCE_SPECS.forEach { spec ->
        runCatching {
            val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(spec.color)
                // 参照板必须"看到的颜色就是设的颜色"，否则没法用品红/青/黄当掩膜
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.NONE)
            }
            val entity = ModelEntity(mesh = mesh, material = material).apply { setName("CaptureRef_${spec.name}") }
            entity.components[TransformComponent::class.java]?.let { transform ->
                // 只按眼位摆：探针拿不到头姿朝向，正前方按世界 −Z 算（模拟器初始朝向即 −Z）。
                // 高度用"相机原点 + 偏移"而不是眼位：模拟器真实相机在 (0,0,0)，
                // 应用侧假想眼位是 (0,1.6,0)（见 CAPTURE_REFERENCE_SPECS 的说明）。
                transform.setPosition(
                    Vector3(eyeWorldM.x, spec.heightOffsetM, eyeWorldM.z - spec.distanceM),
                )
                transform.setScaleVector(Vector3(spec.sizeM, spec.sizeM, 1f))
            }
            content.addEntity(entity)
            Log.i(
                TAG_MATERIAL_PROBE,
                "捕获参照板：${spec.name} 已挂上 size=${spec.sizeM}m 距离=${spec.distanceM}m 高度=${spec.heightOffsetM}m",
            )
        }.onFailure {
            Log.w(TAG_MATERIAL_PROBE, "捕获参照板：${spec.name} 挂载失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
    }
}

/**
 * 造一张 6 档灰度的竖条贴图，用来做色调映射 A/B。
 *
 * 灰度用**线性间距**（255/200/150/100/50/12）而不是对数间距：映射曲线对高光端的压缩
 * 最明显，线性间距能让"哪一档被压了"一眼看出。
 *
 * @return 平台贴图资源；失败抛异常（由调用方 `runCatching` 兜住）
 */
private fun buildToneStepTexture(): TextureResource {
    val width = TONE_STEP_TEXTURE_WIDTH_PX
    val height = TONE_STEP_TEXTURE_HEIGHT_PX
    val bandWidth = width / TONE_STEP_GRAY_LEVELS.size
    val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    for (x in 0 until width) {
        val level = TONE_STEP_GRAY_LEVELS[(x / bandWidth).coerceAtMost(TONE_STEP_GRAY_LEVELS.lastIndex)]
        val color = android.graphics.Color.rgb(level, level, level)
        for (y in 0 until height) bitmap.setPixel(x, y, color)
    }
    return TextureResource.create(bitmap).also {
        // 位图只在 CPU 侧用一次；上传后立刻回收（与 renderMaterialToTexture 探针同规矩）
        bitmap.recycle()
    }
}

/**
 * 验证 `renderMaterialToTexture`：把纯绿材质渲到 256×256 离屏贴图，再贴到正前方四边形上。
 *
 * 判据：正前方那块四边形呈**绿色** = 渲染成功；黑/透明 = 失败。
 */
private fun probeRenderMaterialToTexture(content: SpatialViewContent, mesh: com.pico.spatial.core.ecs.resource.MeshResource) {
    // 源材质：白底 + 棋盘格贴图。棋盘是"绝不可能自然出现"的图案，
    // 因此显示四边形上只要出现棋盘，就一定是"渲染结果贴图"而不是别的东西。
    val checkerTexture = runCatching { buildCheckerboardTexture() }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：棋盘贴图创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return

    val sourceMaterial = runCatching {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTexture(checkerTexture)
            // 关色调映射，保证渲出来的颜色就是设定的颜色（否则平台会再映射一遍）。
            setApplyToneMapping(false)
        }
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：源材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return

    // 源实体必须在场景里：SceneCaptureUtility 是遍历场景实体来渲的。
    val sourceEntity = runCatching {
        ModelEntity(mesh = mesh, material = sourceMaterial).apply { setName("MaterialProbeSource") }
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：源实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return
    content.addEntity(sourceEntity)
    // **关键消歧**：把源实体本身藏掉。这样画面上若还能看到绿色，
    // 就只可能来自「渲染到离屏贴图 → 贴到显示四边形」这条链，而不是源实体自己画出来的。
    // 顺带回答另一个问题：隐藏的实体能不能被 renderMaterialToTexture 渲染。
    runCatching { sourceEntity.components[com.pico.spatial.core.ecs.ModelComponent::class.java]?.isVisible = false }
        .onFailure { Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：隐藏源实体失败 -> ${it.message}") }
    // 再把源实体挪到地面以下 50 m：即使隐藏失效，它也不可能出现在视野里，
    // 于是画面上任何蓝色都只能来自「渲染结果贴图」。
    runCatching {
        sourceEntity.components[TransformComponent::class.java]
            ?.setPosition(Vector3(0f, PROBE_SOURCE_HIDDEN_Y_M, 0f))
    }.onFailure { Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：挪走源实体失败 -> ${it.message}") }

    val renderTarget = runCatching {
        TextureResource.createRenderTexture(
            RenderTextureDescriptor(PROBE_TEXTURE_SIZE, PROBE_TEXTURE_SIZE, TexturePixelFormat.RGBA8_UNORM),
            "MaterialProbeTarget",
        )
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：离屏贴图创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return
    Log.i(TAG_MATERIAL_PROBE, "renderMaterialToTexture：离屏贴图已创建 ${PROBE_TEXTURE_SIZE}x$PROBE_TEXTURE_SIZE")

    // 回调在平台侧渲染完成后触发；这里只记日志，用来确认"回调到底有没有回来"。
    val accepted = runCatching {
        sourceEntity.renderMaterialToTexture(sourceMaterial, renderTarget) { _, deliveredTexture, timestamp ->
            Log.i(TAG_MATERIAL_PROBE, "renderMaterialToTexture：回调触发 ts=$timestamp tex=${deliveredTexture.hashCode()}")
        }
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：调用抛异常 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull()

    Log.i(TAG_MATERIAL_PROBE, "renderMaterialToTexture：返回值 accepted=$accepted")

    // 把渲染结果贴到正前方偏左的四边形上。若渲染没发生，这块只会是黑的。
    val displayMaterial = runCatching {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setBaseColorTexture(renderTarget)
            setApplyToneMapping(false)
        }
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：显示材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull() ?: return

    runCatching {
        val displayEntity = ModelEntity(mesh = mesh, material = displayMaterial).apply { setName("MaterialProbeDisplay") }
        displayEntity.components[TransformComponent::class.java]?.let { transform ->
            transform.setPosition(Vector3(-PROBE_DISPLAY_OFFSET_X, PROBE_DISPLAY_HEIGHT_M, -PROBE_DISPLAY_DISTANCE_M))
            transform.setScaleVector(Vector3(PROBE_DISPLAY_SIZE_M, PROBE_DISPLAY_SIZE_M, PROBE_DISPLAY_SIZE_M))
        }
        content.addEntity(displayEntity)
        Log.i(TAG_MATERIAL_PROBE, "renderMaterialToTexture：结果显示四边形已挂上（正前方偏左，应显示白/品红棋盘）")
    }.onFailure {
        Log.w(TAG_MATERIAL_PROBE, "renderMaterialToTexture：结果显示失败 -> ${it.javaClass.simpleName}: ${it.message}")
    }
}

/**
 * 验证 `ShaderGraphMaterial` 的真实通道：从随 APK 打包的 `editor-asset.bundle` 里加载着色器图材质。
 *
 * ## 前提（架构事实，不是可选项）
 *
 * `ShaderGraphMaterial()` 无参构造在 Kotlin 侧是 **`internal`**（编译报
 * `Cannot access 'constructor(): ShaderGraphMaterial': it is internal`），
 * 所以应用侧**唯一入口是 `loadFromAssetBundle(bundle, name)`**，而 bundle 只能由
 * Spatial Editor 工具链（`spatialbundle pack` / `com.pico.spatial.tools` 插件）产出。
 *
 * 本项目的 bundle 来自 `editor-asset/src/main/res3d/probe/Sources/Scenes/ProbeScene.usda`
 * （自建最小着色器图：unlit surface + 常量亮绿），材质名 `ProbeMaterial`。
 *
 * 判据：正前方出现**纯绿色四边形** = 着色器图材质真的加载并渲染了；
 * 不出现 / 全黑 = 加载或渲染失败（日志里会有对应异常）。
 *
 * @param content 场景内容容器
 * @param mesh 单位四边形网格（与 renderMaterialToTexture 探针共用）
 */
private fun probeShaderGraphMaterial(content: SpatialViewContent, mesh: com.pico.spatial.core.ecs.resource.MeshResource) {
    // 先看"没有 bundle 时"的失败形态：这条结论不依赖任何资产，可单独复现。
    val bundleFailure = runCatching {
        AssetBundle.load(PROBE_MISSING_BUNDLE_PATH, LoadType.FROM_ASSETS)
    }.exceptionOrNull()
    if (bundleFailure != null) {
        Log.i(
            TAG_MATERIAL_PROBE,
            "ShaderGraphMaterial：无 bundle 时 AssetBundle.load 抛出 " +
                "${bundleFailure.javaClass.name}: ${bundleFailure.message}",
        )
    }

    // 真通道：随 APK 打包的 bundle。
    val bundle = runCatching { AssetBundle.load(PROBE_BUNDLE_URL) }.onFailure {
        Log.w(
            TAG_MATERIAL_PROBE,
            "ShaderGraphMaterial：加载 $PROBE_BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}",
        )
    }.getOrNull() ?: return
    Log.i(TAG_MATERIAL_PROBE, "ShaderGraphMaterial：bundle 已加载")

    val material = runCatching {
        ShaderGraphMaterial.loadFromAssetBundle(bundle, PROBE_MATERIAL_NAME)
    }.onFailure {
        Log.w(
            TAG_MATERIAL_PROBE,
            "ShaderGraphMaterial：loadFromAssetBundle(${PROBE_MATERIAL_NAME}) 失败 -> " +
                "${it.javaClass.simpleName}: ${it.message}",
        )
    }.getOrNull() ?: return
    Log.i(TAG_MATERIAL_PROBE, "ShaderGraphMaterial：材质已加载 $PROBE_MATERIAL_NAME")

    // 摆三份：模拟器每次启动的相机朝向/高度并不稳定（`pico-cli camera get` 显示 y≈0），
    // 单点摆位经常落到视野外。三个高度里只要有一个进视野，判据就成立。
    for (heightM in PROBE_SHADER_GRAPH_HEIGHTS_M) {
        runCatching {
            val entity = ModelEntity(mesh = mesh, material = material).apply {
                setName("MaterialProbeShaderGraph_${heightM}")
            }
            entity.components[TransformComponent::class.java]?.let { transform ->
                transform.setPosition(Vector3(0f, heightM, -PROBE_DISPLAY_DISTANCE_M))
                transform.setScaleVector(
                    Vector3(PROBE_SHADER_GRAPH_SIZE_M, PROBE_SHADER_GRAPH_SIZE_M, PROBE_SHADER_GRAPH_SIZE_M),
                )
            }
            content.addEntity(entity)
            Log.i(TAG_MATERIAL_PROBE, "ShaderGraphMaterial：实体已挂上 height=$heightM（正前方，应显示纯绿）")
        }.onFailure {
            Log.w(TAG_MATERIAL_PROBE, "ShaderGraphMaterial：挂到实体失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
    }
}

/**
 * 造一张 4×4 格的白/品红棋盘贴图。
 *
 * 用**品红**而不是红色：房间与星空里没有品红，判据不受画面内容干扰。
 *
 * @return 平台贴图资源；创建失败抛异常（由调用方 `runCatching` 兜住）
 */
private fun buildCheckerboardTexture(): TextureResource {
    val size = CHECKER_TEXTURE_SIZE_PX
    val cell = size / CHECKER_CELL_COUNT
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until size) {
        for (x in 0 until size) {
            val isBright = ((x / cell) + (y / cell)) % 2 == 0
            bitmap.setPixel(x, y, if (isBright) android.graphics.Color.WHITE else CHECKER_DARK_COLOR)
        }
    }
    return TextureResource.create(bitmap)
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_MATERIAL_PROBE = "SpaceTraveler"

/** 棋盘贴图边长（像素）。128 足够看清 4×4 格，又不占显存。 */
private const val CHECKER_TEXTURE_SIZE_PX = 128

/** 棋盘每边的格数。4×4 格在 1.75 m 外的 0.6 m 四边形上也分得清。 */
private const val CHECKER_CELL_COUNT = 4

/** 棋盘的暗格颜色：品红（`#FF00FF`）。画面里不会自然出现这个颜色。 */
private const val CHECKER_DARK_COLOR = 0xFFFF00FF.toInt()

/**
 * 探针总开关：默认关闭，复验时改 `true` 重装。
 *
 * release 包里 `editor-asset.bundle` 现在**是有的**（从 2026-12-10 起该模块随 release 出包，
 * 因为产品材质就装在里头），所以这个开关在 release 里也能用；但探针本身是调试用的，
 * 打开与否只看"这一轮要验什么"，不要因为"release 里也有包"就默认打开。
 */
const val MATERIAL_PROBE_ATTACHED = false

/**
 * 可见性信标开关：三块**巨大纯色**四边形，专门用来一次判死「SpatialView 里的 3D 内容到底画不画」。
 *
 * ## 为什么还需要一个新的探针
 *
 * 已有的探针（材质 / 色调映射 / 加法不透明度）都**很小**（0.22–0.6 m）且按"眼睛位置"摆，
 * 于是"没看到"永远有两种解释：①3D 根本没画出来；②画了但不在视野里（KB C58）。
 * 这个探针把两种可能分开：
 *
 * - **尺寸 1.5 m、距离 1.2 m** ⇒ 张角 ≈ 64°，比竖直视野（约 ±30°）还大，装不进画面是不可能的；
 * - **三块分别摆在三个候选原点上**（`y=0` 平台相机原点 / `y=1.6` 项目假想眼位 / `y=2.84` KB C51 的站立眼高），
 *   颜色各不同（品红 / 绿 / 黄），**看到哪个颜色就知道画面用的是哪套坐标**；
 * - 全部用 `UnlitMaterial` + `setCullingMode(NONE)` + `setApplyToneMapping(false)`，
 *   排除光照、剔除、色调映射三个"看不见"的原因。
 *
 * 判据：三条通路（`adb screencap` / `screencap --spatial` / 宿主窗口 `PrintWindow`）里
 * **任何一个**出现这三种纯色之一 ⇒ 3D 能画，问题在别处；三个通道全都没有 ⇒ 3D 层没出图。
 *
 * ⚠️ 复验完必须改回 `false`：它是画面里的调试图，产品包里不该出现。
 */
const val VISIBILITY_BEACON_ATTACHED = false

/**
 * 两个子探针的开关。
 *
 * 分开控制是为了**消歧**：`renderMaterialToTexture` 探针也会在画面里放一块品红/白棋盘，
 * 与着色器图探针同色时会分不清是哪一块。单独复验着色器图时把前者关掉。
 */
private const val PROBE_RENDER_TO_TEXTURE_ENABLED = false

/** 着色器图探针开关（见 [PROBE_RENDER_TO_TEXTURE_ENABLED] 的说明）。 */
private const val PROBE_SHADER_GRAPH_ENABLED = false

/**
 * 色调映射 A/B 探针总开关（**独立于** [MATERIAL_PROBE_ATTACHED]）。
 *
 * 打开后正前方（相对眼睛）出现三档高度、每档两块同贴图四边形：
 * 左 = `setApplyToneMapping(true)`（= 平台默认 = 窗面 / 球面代理当前的实际情况），
 * 右 = `false`（= 项目其它 12 处显式关掉的做法）。详见 [runToneMappingProbe]。
 *
 * ⚠️ 复验完必须改回 `false`：它是画面里的调试图，产品包里不该出现。
 */
const val TONE_MAPPING_PROBE_ATTACHED = false

/**
 * 加法混合 × `setOpacity` 探针开关（**独立于**其它探针）。
 *
 * 打开后正前方出现一块黑色背景板 + 一排四块同色加法四边形（opacity 0.1 / 0.35 / 0.7 / 1.0）。
 * 详见 [runAdditiveOpacityProbe]。
 *
 * ⚠️ 复验完必须改回 `false`：它是画面里的调试图，产品包里不该出现。
 */
const val ADD_OPACITY_PROBE_ATTACHED = false

/**
 * 捕获参照板开关（**独立于**其它探针，见 [runCaptureReferenceProbe]）。
 *
 * ⚠️ 复验完必须改回 `false`：三块大板子会盖住整个视野。
 */
const val CAPTURE_REFERENCE_PROBE_ATTACHED = false

/**
 * 参照板规格：名字 / 基色 / 边长（米）/ 距离（米）/ 相对相机的高度偏移（米）。
 *
 * 三种尺寸同时摆，用来区分「只有小物体看不见」与「整层都不在截图里」；
 * 高度偏移两档，用来验证「相机在原点」这条实测事实（见下）。
 */
private data class CaptureReferenceQuad(
    val name: String,
    val color: Color4,
    val sizeM: Float,
    val distanceM: Float,
    val heightOffsetM: Float,
)

/**
 * 参照板清单。
 *
 * ## 为什么有两档高度
 *
 * 2026-11-14 20:40 用 `pico-cli camera get` 读到模拟器相机位姿是 **`position=[0,0,0]`**，
 * 而应用侧 `ensureHeadPose()` 拿不到真位姿、退回假想眼位 `(0,1.6,0)`（日志
 * `HMD: pos=(0.00, 0.00, 0.00) 不可用（平台零值），修正为 (0.00, 1.60, 0.00)`）。
 * 也就是说：**按"眼位"摆的探针会比真实相机高 1.6 m**，1 m 外就跑到竖直视野之外。
 * 两档高度（0 与 +1.6）同帧摆出来，哪一档可见就说明真实相机在哪一档的高度上。
 */
private val CAPTURE_REFERENCE_SPECS = listOf(
    CaptureReferenceQuad("Magenta", Color4(1f, 0f, 1f, 1f), 2.0f, 1.0f, 0f),
    CaptureReferenceQuad("Cyan", Color4(0f, 1f, 1f, 1f), 1.0f, 2.0f, 0f),
    CaptureReferenceQuad("Yellow", Color4(1f, 1f, 0f, 1f), 0.22f, 0.55f, 0f),
    CaptureReferenceQuad("Green", Color4(0f, 1f, 0f, 1f), 1.0f, 1.0f, 1.6f),
)

/** 加法探针离眼睛多远（米）。与色调探针同理：必须比编辑器平板（0.75 m）更近。 */
private const val ADD_PROBE_DISTANCE_M = 0.55f

/** 加法探针每块四边形的边长（米）。四块 + 间隙总宽 0.5 m，0.55 m 外约 50°。 */
private const val ADD_PROBE_QUAD_SIZE_M = 0.11f

/** 四块四边形中心的横向步距（米）：边长 + 4 mm 间隙，保证相邻不重叠、比色不串色。 */
private const val ADD_PROBE_STRIDE_M = 0.115f

/** 背景板宽度（米）：盖住整排四边形并留边，避免房间画面从缝里透进来。 */
private const val ADD_PROBE_BACKDROP_WIDTH_M = 0.62f

/** 背景板高度（米）：比四边形高一些，防止相机微动时露出房间。 */
private const val ADD_PROBE_BACKDROP_HEIGHT_M = 0.22f

/** 背景板比加法四边形更远多少（米）：远一点点就不会 z-fighting，也不会挡住它们。 */
private const val ADD_PROBE_BACKDROP_DEPTH_M = 0.03f

/** 加法探针两排的高度偏移（米）。三档太挤，两排够用且好切块取样。 */
private val ADD_PROBE_HEIGHT_OFFSETS_M = listOf(0.03f, -0.13f)

/**
 * 加法探针摆几个朝向（度，绕 +Y；0 = 世界 −Z）。
 *
 * 探针只拿得到眼睛**位置**、拿不到朝向，所以按单一方向摆有可能整组落在背后
 * （2026-11-14 实测：按 −Z 摆四块，截图里连黑色背景板都找不到）。四个朝向里总有一组在视野内。
 */
private val ADD_PROBE_YAW_DEGREES_M = listOf(0, 90, 180, 270)

/** 四块四边形分别设的 opacity，从左到右。取 0.1 与 1.0 两端 + 两个中间值，能看出是线性还是阈值。 */
private val ADD_PROBE_OPACITIES = listOf(0.1f, 0.35f, 0.7f, 1.0f)

/**
 * 加法探针的基色：**纯红**（`1, 0, 0`）。
 *
 * 为什么不用中灰：房间与 HUD 都是灰白，灰色四边形在截图里无法和背景分离（2026-11-14 实测：
 * 连通域分割出来的最大亮块是整个房间画面，读数里看不出四段差异）。
 * 加法混合下纯红只会抬高**红通道**，`R − max(G,B)` 就是"这块是不是探针"的判据，
 * 读数取每段红通道均值即可。
 */
private val ADD_PROBE_BASE_COLOR = Color4(1f, 0f, 0f, 1f)

/**
 * 加法探针的对照组颜色：**不透明纯绿**。
 *
 * 同一平面、同一距离，只差混合模式。用来区分两种失败解释：
 * "加法层没画出来" vs "整组实体都没进场景"。绿色在房间 / HUD 里同样不会自然出现。
 */
private val ADD_PROBE_CONTROL_COLOR = Color4(0f, 1f, 0f, 1f)

/**
 * 两块 A/B 四边形：显示名 / 是否开色调映射 / 横向偏移（米，负数 = 偏左）。
 *
 * 偏移取 `±(边长/2 + 2 mm)`：两块紧挨着但不重叠，便于按中线切半比较。
 */
private val TONE_QUAD_SPECS = listOf(
    Triple("ToneOn", true, -(TONE_QUAD_SIZE_M / 2f + 0.002f)),
    Triple("ToneOff", false, TONE_QUAD_SIZE_M / 2f + 0.002f),
)

/** A/B 四边形离眼睛多远（米）。放在 0.55 m：必须比编辑器平板（0.75 m）更近，否则被平板整块挡住。 */
private const val TONE_QUAD_DISTANCE_M = 0.55f

/** A/B 四边形边长（米）。0.22 m 在 0.55 m 外约 22°，足以分辨 6 条竖条。 */
private const val TONE_QUAD_SIZE_M = 0.22f

/**
 * A/B 四边形相对眼睛的高度偏移（米），三档一起摆。
 *
 * 模拟器的相机俯仰不恒定（实测约 −7°），三档里至少一档落在画面内；
 * 哪一档可见，可由截图里四边形的位置直接看出来。
 */
private val TONE_QUAD_HEIGHT_OFFSETS_M = listOf(0.05f, -0.10f, -0.25f)

/** A/B 贴图宽度（像素）。6 条竖条 × 42 px ≈ 252，取 252 的整数倍以免末条被截断。 */
private const val TONE_STEP_TEXTURE_WIDTH_PX = 252

/** A/B 贴图高度（像素）。竖条贴图不需要纵向细节。 */
private const val TONE_STEP_TEXTURE_HEIGHT_PX = 32

/** A/B 贴图的 5 档灰度值（0–255，线性间距）。 */
private val TONE_STEP_GRAY_LEVELS = listOf(255, 200, 150, 100, 50, 12)

/** 离屏贴图边长（像素）。256 是源棋盘 128 的两倍，缩放后棋盘格边界仍清晰。 */
private const val PROBE_TEXTURE_SIZE = 256

/** 故意指向一个不存在的 bundle，用来观察失败形态。 */
private const val PROBE_MISSING_BUNDLE_PATH = "probe/does-not-exist.bundle"

/** 随 APK 打包的资产 bundle（由 `editor-asset` 模块从 `res3d/` 生成）。 */
private const val PROBE_BUNDLE_URL = "asset://editor-asset.bundle"

/**
 * bundle 里着色器图材质的路径（**不是裸名字**）。
 *
 * 实测：传 `"ProbeMaterial"` 会报 `No entry for path: ProbeMaterial`；
 * 必须传 bundle 资产索引里的完整路径 `ProbeScene/Root/ProbePlane/ProbeMaterial`
 * （见 bundle 内 `AssetInfo.json` 的 `materialinstance` 项）。
 */
private const val PROBE_MATERIAL_NAME = "ProbeScene/Root/ProbePlane/ProbeMaterial"

/** 着色器图材质四边形边长（米）。0.6 m 在 1.75 m 外约 20°，足以看清颜色。 */
private const val PROBE_SHADER_GRAPH_SIZE_M = 0.6f

/** 着色器图材质试摆的三个高度（米）。模拟器相机高度不稳定，所以三个高度同时摆。 */
private val PROBE_SHADER_GRAPH_HEIGHTS_M = listOf(0f, 0.9f, 1.7f)

/** 结果四边形离玩家多远（米，Stage −Z 正前方）。 */
private const val PROBE_DISPLAY_DISTANCE_M = 1.75f

/** 结果四边形离地多高（米）。 */
private const val PROBE_DISPLAY_HEIGHT_M = 1.5f

/** 结果四边形边长（米）。0.6 m 在 1.75 m 外约 20°，足够看清颜色。 */
private const val PROBE_DISPLAY_SIZE_M = 0.6f

/** 结果四边形相对正前方的横向偏移（米，负数 = 偏左）。 */
private const val PROBE_DISPLAY_OFFSET_X = 0.45f

/** 源实体藏到地面以下的深度（米）。藏这么深是为了彻底排除"看到的是源实体"这一解释。 */
private const val PROBE_SOURCE_HIDDEN_Y_M = -50f
