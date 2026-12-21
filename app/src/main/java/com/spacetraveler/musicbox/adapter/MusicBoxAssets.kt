package com.spacetraveler.musicbox.adapter

import android.graphics.Bitmap
import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.body.BodyRelief
import com.spacetraveler.musicbox.body.BodySizeTier
import com.spacetraveler.musicbox.geometry.SphericalBandGeometryFactory
import com.spacetraveler.musicbox.geometry.UnitSphereGeometryFactory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天体音乐盒用到的**资产、尺度与最小网格工厂**。
 *
 * ## 为什么自带一份网格工厂
 *
 * `hud/adapter/HudMeshFactory` 里有同类工具，但它的单位四边形、箭头都是 HUD 专用的，
 * 且是**私有**的。跨 feature import 会让「删掉 hud 就编译不过」
 * （`modular-decoupling.mdc` 的验金石）。这里只建三张最小网格：
 * 单位球（UV）、单位环（轨道）、单位锥（光束），全部按"缩放写进 Transform"复用。
 *
 * ## 三件资产的实测尺度（2026-12-08 用临时探针逐顶点量过）
 *
 * | 资产 | 三角面 | 包围球半径 | 装进 R=0.10 的缩放 |
 * | --- | --- | --- | --- |
 * | 钢琴（去琴凳） | 15,606 | 1.3187 m | 0.0758 |
 * | 琵琶 | 19,534 | 0.9572 m | 0.1045 |
 * | 铃铛 | 6,000 | 铃口 Ø 0.1226 m | 0.1631（按 2 cm 铃口） |
 *
 * 缩放后三件都能塞进 20 cm 球；铃铛按需求只约束**铃口直径**（见 `PlaybackBell`）。
 */
object MusicBoxAssets {

    /** 钢琴资产（`app/src/main/assets/props/instruments/piano_crystal_v1.glb`）。 */
    const val PIANO_PATH: String = "asset://props/instruments/piano_crystal_v1.glb"

    /** 琵琶资产（`app/src/main/assets/props/instruments/pipa_crystal_v1.glb`）。 */
    const val PIPA_PATH: String = "asset://props/instruments/pipa_crystal_v1.glb"

    /** 铃铛资产（与 `PlaybackBell.ASSET_PATH` 同一份，这里只是给适配层一个短名）。 */
    const val BELL_PATH: String = "asset://props/bell/handbell_crystal_v1.glb"

    /** 钢琴的顶点级包围球球心（模型局部坐标，米）。 */
    val PIANO_SPHERE_CENTER: Vec3 = Vec3(0f, 0.9071f, -0.2850f)

    /** 钢琴包围球半径（米）。 */
    const val PIANO_SPHERE_RADIUS_M: Float = 1.3187f

    /** 钢琴缩放：`0.10 / 1.3187`。 */
    const val PIANO_SCALE: Float = 0.0758f

    /** 琵琶的顶点级包围球球心（几乎在原点）。 */
    val PIPA_SPHERE_CENTER: Vec3 = Vec3(-0.0001f, 0.0030f, -0.0014f)

    /** 琵琶包围球半径（米）。 */
    const val PIPA_SPHERE_RADIUS_M: Float = 0.9572f

    /** 琵琶缩放：`0.10 / 0.9572`。 */
    const val PIPA_SCALE: Float = 0.1045f

    /** 钢琴里要隐藏的琴凳节点名（需求：只留琴，琴凳收走）。 */
    const val PIANO_BENCH_NODE: String = "grand-piano_bench"

    /** 琵琶后仰角（弧度）：需求"琵琶竖立后仰"，12° 让琴面朝向玩家。 */
    const val PIPA_TILT_RADIANS: Float = (12.0 * PI / 180.0).toFloat()

    /** 缩略唱片直径（米）的**最低档**：档位制的下界，实际直径按档位取（见 `BodySizeTier`）。 */
    const val THUMBNAIL_DIAMETER_M: Float = BodySizeTier.MIN_DIAMETER_M

    /** 放大唱片直径（米）：需求"变大到原始尺寸20cm"，与档位无关（单一真值在 `BodySizeTier`）。 */
    const val FOCUS_DIAMETER_M: Float = BodySizeTier.FOCUSED_DIAMETER_M

    /** 缩略唱片外圈的提示光环半径（米）：1 cm 球在舱内太小，光环让玩家找得到。 */
    const val THUMBNAIL_HALO_RADIUS_M: Float = 0.020f

    // ---- 材质 ----

    /**
     * 行星表面的无光照材质。
     *
     * `OPAQUE` + 写深度 + 不测深度：星球是实体，应该挡住在它后面的东西；
     * 不测深度是为了避开水晶乐器的透明排序（水晶会先写深度导致星球被裁掉一块）。
     */
    /**
     * 行星表面（唱片球）的无光照材质。
     *
     * **必须参与深度测试**（`setDepthTest(true)`）：平台在关闭深度测试时既不比较也不写深度，
     * 于是"谁盖住谁"完全由提交顺序决定 —— 铃铛贴在天体球面外 5 mm 也会被球盖掉，
     * 曲名带同样被吃掉（2026-12-11 用户报「某些角度只能看到天体唱片，看不到铃铛」，BUG-0367）。
     * 球是**不透明**的，正常写深度还让 `depthTest(true)` 的透明带（曲名）在球背面被正确挡住。
     *
     * 不参与深度测试的全息预览另有 [createHologramMaterial]，两者不要混用。
     */
    fun createBodyMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.BACK)
            setDepthWrite(true)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 星球材质创建失败 -> ${it.message}") }.getOrNull()

    /** 轨道的加色细环材质（黑色 = 透明，所以环只亮不挡）。 */
    fun createOrbitMaterial(color: Color4): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(color)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(false)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 轨道材质创建失败 -> ${it.message}") }.getOrNull()

    /**
     * 轨道线的材质：**半透明灰白色细线**（2026-12-08 需求）。
     *
     * 用 `TRANSPARENT` 而不是加色：加色线在多条重叠处会发白变亮，看起来像"轨道在发光"，
     * 与"细灰线"的意图相反。透明混合 + 低不透明度在任何背景上都只是淡淡一层。
     */
    fun createOrbitLineMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.84f, 0.86f, 0.90f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(false)
            setApplyToneMapping(false)
            setOpacity(0.42f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 轨道线材质创建失败 -> ${it.message}") }.getOrNull()

    /** 光束锥材质：半透明加色，锥尖亮、锥底淡。 */
    fun createBeamMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.45f, 0.78f, 1.0f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(false)
            setApplyToneMapping(false)
            setOpacity(0.22f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 光束材质创建失败 -> ${it.message}") }.getOrNull()

    /**
     * 全息球材质：半透明、略偏青的加色。
     *
     * 用加色而不是普通透明：全息球贴着的天体底色本身较暗，普通透明在舱内几乎看不出
     * "光从屏幕射出来"的感觉；加色会把天体的亮部提亮、暗部透出背景，正是全息影像的观感。
     */
    fun createHologramMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4(0.86f, 0.94f, 1.0f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(false)
            setApplyToneMapping(false)
            setOpacity(0.92f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 全息材质创建失败 -> ${it.message}") }.getOrNull()

    /**
     * 文字牌材质：贴一张带 alpha 的位图（`天体已拾取`）。
     *
     * 必须是 `TRANSPARENT`（不能用加色）：字形周围是**透明**，加色混合下黑色不发光，
     * 但白字依然发亮 —— 问题是背景完全消失、白字在浅色舱壁上会看不见。
     */
    fun createPlateMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4.WHITE)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(false)
            setApplyToneMapping(false)
            setOpacity(1f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 文字牌材质创建失败 -> ${it.message}") }.getOrNull()

    /**
     * 球面 HUD 带的曲名材质（设计 §9.5）。
     *
     * 与文字牌的区别是 **`depthTest(true)`**：带贴在天体球面上，远侧的字必须被球体挡住，
     * 否则会在球前叠出一圈镜像文字。球体材质 `depthWrite(true)`，所以只要带的绘制
     * 排在球体之后（透明材质通常在 opaque 之后），深度测试就能正确遮挡。
     *
     * 还没绑贴图时画成旧版淡琥珀细环（`opacity 0.35`），绑上后由 `setBandTitles` 提回 1.0。
     */
    fun createBandTextMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.90f, 0.72f, 0.28f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(0.35f)
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 带曲名材质创建失败 -> ${it.message}") }.getOrNull()

    /**
     * 播放进度填色的材质（2026-12-12 需求 4）：「极淡的半透明绿色背景覆盖当前播放的条带进度」。
     *
     * 弧段随进度重建。共享材质由唱片机托管，不能由首个弧段销毁时一并释放。
     * 不写深度只读：填色与带在同一球面上（同一 `SURFACE_LIFT`），写深度会与带互相裁切。
     */
    fun createBandProgressMaterial(): UnlitMaterial? = runCatching {
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.36f, 0.95f, 0.55f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setDepthTest(true)
            setApplyToneMapping(false)
            setOpacity(0.18f)
            toGlobal()
        }
    }.onFailure { Log.w(TAG, "MUSICBOX: 进度填色材质创建失败 -> ${it.message}") }.getOrNull()

    // ---- 网格 ----
    /**
     * 单位 UV 球（半径 1，`+Y` 为北极）。
     *
     * UV 约定与 [com.spacetraveler.musicbox.body.BodyBake.bakeAlbedo] 对齐：
     * `u = 经度`（0 → 2π 对应 0 → 1），`v = 1 − 纬度比`（北极 v = 1）。
     *
     * @param segments 经度分段
     * @param rings 纬度分段
     */
    fun unitSphereMesh(segments: Int, rings: Int, name: String): MeshResource? = runCatching {
        // 顶点与索引由纯函数生成（`geometry/UnitSphereGeometry`）：绕序朝外这件事在 JVM 里锁住，
        // 适配层只做平台类型转换。旧实现把索引写反，`CULLING BACK` 下看到的是远半球内壁。
        val geometry = UnitSphereGeometryFactory.create(segments, rings)
        // 这张共用球在位移网格就绪后可能暂时没有实体引用，下次上轨仍需使用。
        meshOfGeometry(geometry, BoundingBox(Vector3(-1f, -1f, -1f), Vector3(1f, 1f, 1f)), name)
            .apply { toGlobal() }
    }.onFailure { Log.w(TAG, "MUSICBOX: 球网格创建失败（$name）-> ${it.message}") }.getOrNull()

    /**
     * 一圈**球面带**（半径 1，`+Y` 为北极，略高于球面）。
     *
     * 曲名 HUD 带用它替换旧的水平平面环：平面环在极区与球面斜交，半个带宽会切进球体内部
     * （2026-12-11 用户报「曲名嵌进天体内看不到」）。几何由
     * [SphericalBandGeometryFactory] 生成，绕序与 UV 约定与单位球完全一致。
     *
     * @param polarCenterRad 带中心极角（弧度，从北极算起）
     * @param widthRad 带角宽（弧度）：沿经线方向
     * @param segments 经度分段
     */
    fun unitSphereBandMesh(
        polarCenterRad: Float,
        widthRad: Float,
        segments: Int,
        name: String,
    ): MeshResource? = runCatching {
        val geometry = SphericalBandGeometryFactory.create(polarCenterRad, widthRad, segments)
        val lift = SphericalBandGeometryFactory.SURFACE_LIFT
        meshOfGeometry(
            geometry,
            BoundingBox(Vector3(-lift, -lift, -lift), Vector3(lift, lift, lift)),
            name,
        )
    }.onFailure { Log.w(TAG, "MUSICBOX: 球面带网格创建失败（$name）-> ${it.message}") }.getOrNull()

    /**
     * 一段**球面带圆弧**（进度填色，2026-12-12 需求 4/5）。
     *
     * 与 [unitSphereBandMesh] 同一份几何（`SphericalBandGeometryFactory.createArc`），
     * 只是经度只铺 `sweepRad`。调用方按进度量化后重建，所以段数由调用方给。
     *
     * @param startLongitudeRad 弧起点经度（弧度）
     * @param sweepRad 扫角（弧度，`0..2π`）
     */
    fun unitSphereBandArcMesh(
        polarCenterRad: Float,
        widthRad: Float,
        startLongitudeRad: Float,
        sweepRad: Float,
        segments: Int,
        name: String,
    ): MeshResource? = runCatching {
        val geometry =
            SphericalBandGeometryFactory.createArc(
                polarCenterRad = polarCenterRad,
                widthRad = widthRad,
                startLongitudeRad = startLongitudeRad,
                sweepRad = sweepRad,
                segments = segments,
            )
        val lift = SphericalBandGeometryFactory.SURFACE_LIFT
        meshOfGeometry(
            geometry,
            BoundingBox(Vector3(-lift, -lift, -lift), Vector3(lift, lift, lift)),
            name,
        )
    }.onFailure { Log.w(TAG, "MUSICBOX: 进度弧网格创建失败（$name）-> ${it.message}") }.getOrNull()

    internal fun reliefMesh(height: ByteArray, width: Int, name: String): MeshResource =
        meshOfGeometry(
            BodyRelief.sphere(height, width),
            BoundingBox(Vector3(-1f, -1f, -1f), Vector3(1f, 1f, 1f)),
            "$name-relief",
        )

    /** 纯函数几何 → 平台 `MeshResource`（球 / 球带共用，避免两处各写一遍顶点转换）。 */
    private fun meshOfGeometry(
        geometry: com.spacetraveler.musicbox.geometry.UnitSphereGeometry,
        bounds: BoundingBox,
        name: String,
    ): MeshResource {
        val positions = List(geometry.vertexCount) { index ->
            Vector3(
                geometry.positions[index * 3],
                geometry.positions[index * 3 + 1],
                geometry.positions[index * 3 + 2],
            )
        }
        val normals = List(geometry.vertexCount) { index ->
            Vector3(
                geometry.normals[index * 3],
                geometry.normals[index * 3 + 1],
                geometry.normals[index * 3 + 2],
            )
        }
        val uvs = List(geometry.vertexCount) { index ->
            Vector2(geometry.uvs[index * 2], geometry.uvs[index * 2 + 1])
        }
        return MeshResource.createWithMeshModel(
            MeshModel(
                positions = positions,
                triangleIndices = geometry.indices.toList(),
                normals = normals,
                uv0 = uvs,
            ),
            bounds,
            name,
        )
    }

    /**
     * 单位赤道环（半径 1，位于 XZ 平面，绕 +Y）。
     *
     * 用一条 2 顶点宽的细带而不是线段：平台的线宽不可控，细带在任意视角都能看见。
     *
     * @param segments 分段数（48 段在 1.4 m 半径上是 18 cm 一段，够圆）
     * @param halfWidth 半宽（世界单位，会随实体缩放一起变）
     */
    fun unitRingMesh(segments: Int, halfWidth: Float, name: String): MeshResource? = runCatching {
        val positions = ArrayList<Vector3>()
        val normals = ArrayList<Vector3>()
        val uvs = ArrayList<Vector2>()
        val indices = ArrayList<Int>()
        for (index in 0..segments) {
            val angle = index.toFloat() / segments * 2f * PI.toFloat()
            val cosA = cos(angle)
            val sinA = sin(angle)
            // 环的宽度沿径向（内 → 外两条顶点）
            val inner = 1f - halfWidth
            val outer = 1f + halfWidth
            positions += Vector3(inner * cosA, 0f, inner * sinA)
            positions += Vector3(outer * cosA, 0f, outer * sinA)
            normals += Vector3(0f, 1f, 0f)
            normals += Vector3(0f, 1f, 0f)
            uvs += Vector2(index.toFloat() / segments, 0f)
            uvs += Vector2(index.toFloat() / segments, 1f)
        }
        for (index in 0 until segments) {
            val base = index * 2
            indices += base
            indices += base + 2
            indices += base + 1
            indices += base + 1
            indices += base + 2
            indices += base + 3
        }
        MeshResource.createWithMeshModel(
            MeshModel(positions = positions, triangleIndices = indices, normals = normals, uv0 = uvs),
            BoundingBox(Vector3(-1.1f, -0.01f, -1.1f), Vector3(1.1f, 0.01f, 1.1f)),
            name,
        )
    }.onFailure { Log.w(TAG, "MUSICBOX: 环网格创建失败（$name）-> ${it.message}") }.getOrNull()

    /**
     * 单位锥（底面半径 1，高 1，沿 +Y 从 y=0 到 y=1）。
     *
     * 用来做"平板射出锥形光线"：实体变换负责朝向与长度，顶点 alpha 从锥尖到锥底递减。
     *
     * @param segments 侧面分段
     */
    fun unitConeMesh(segments: Int, name: String): MeshResource? = runCatching {
        val positions = ArrayList<Vector3>()
        val normals = ArrayList<Vector3>()
        val uvs = ArrayList<Vector2>()
        val indices = ArrayList<Int>()
        // 锥尖
        positions += Vector3(0f, 1f, 0f)
        normals += Vector3(0f, 1f, 0f)
        uvs += Vector2(0.5f, 1f)
        for (index in 0..segments) {
            val angle = index.toFloat() / segments * 2f * PI.toFloat()
            val cosA = cos(angle)
            val sinA = sin(angle)
            positions += Vector3(cosA, 0f, sinA)
            normals += Vector3(cosA, 0.4f, sinA)
            uvs += Vector2(index.toFloat() / segments, 0f)
        }
        for (index in 0 until segments) {
            indices += 0
            indices += index + 1
            indices += index + 2
        }
        MeshResource.createWithMeshModel(
            MeshModel(positions = positions, triangleIndices = indices, normals = normals, uv0 = uvs),
            BoundingBox(Vector3(-1f, 0f, -1f), Vector3(1f, 1f, 1f)),
            name,
        )
    }.onFailure { Log.w(TAG, "MUSICBOX: 锥网格创建失败（$name）-> ${it.message}") }.getOrNull()

    /**
     * 单位四边形（1 × 1，位于 XY 平面、法线 `+Z`，原点在中心）。
     *
     * 用于文字牌与光束残影：实体只需要写位置 / 朝向 / 缩放，不再各建一张网格。
     * UV 右上为 `(1,1)` —— 位图按"从上往下"画，所以 `v=1` 是图片顶部。
     */
    fun unitQuadMesh(name: String): MeshResource? = runCatching {
        MeshResource.createWithMeshModel(
            MeshModel(
                positions = listOf(
                    Vector3(-0.5f, -0.5f, 0f),
                    Vector3(0.5f, -0.5f, 0f),
                    Vector3(0.5f, 0.5f, 0f),
                    Vector3(-0.5f, 0.5f, 0f),
                ),
                triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                normals = listOf(
                    Vector3(0f, 0f, 1f),
                    Vector3(0f, 0f, 1f),
                    Vector3(0f, 0f, 1f),
                    Vector3(0f, 0f, 1f),
                ),
                uv0 = listOf(
                    Vector2(0f, 0f),
                    Vector2(1f, 0f),
                    Vector2(1f, 1f),
                    Vector2(0f, 1f),
                ),
            ),
            BoundingBox(Vector3(-0.5f, -0.5f, -0.01f), Vector3(0.5f, 0.5f, 0.01f)),
            name,
        )
    }.onFailure { Log.w(TAG, "MUSICBOX: 四边形网格创建失败（$name）-> ${it.message}") }.getOrNull()

    // ---- 实体辅助 ----

    /**
     * 建一个贴图球实体。
     *
     * @param mesh 共享的单位球网格（调用方负责生命周期）
     * @param material 该实体**独有**的材质（每颗天体贴图不同）
     * @param diameterM 直径（米），写进 Transform 的等比缩放
     */
    fun createTexturedSphere(
        mesh: MeshResource,
        material: UnlitMaterial,
        diameterM: Float,
        name: String,
    ): ModelEntity? = runCatching {
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName(name) }
        entity.components[TransformComponent::class.java]?.setScaleVector(
            Vector3(diameterM * 0.5f, diameterM * 0.5f, diameterM * 0.5f),
        )
        entity
    }.onFailure { Log.w(TAG, "MUSICBOX: 星球实体创建失败（$name）-> ${it.message}") }.getOrNull()

    /**
     * 后台把像素包成贴图。
     *
     * `TextureResource.create` 在模拟器上单张 **0.8–0.9 s**（KB C50），
     * 所以调用方必须在后台执行器上调用它，主线程只做 `setBaseColorTexture`。
     */
    fun createTexture(pixels: IntArray, width: Int, height: Int, name: String): TextureResource? =
        runCatching {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            TextureResource.create(bitmap).also { bitmap.recycle() }
        }.onFailure { Log.w(TAG, "MUSICBOX: 贴图创建失败（$name ${width}×$height）-> ${it.message}") }
            .getOrNull()

    /** 从资产路径异步加载实体；失败返回 `null`（整件不显示，不影响其它） */
    suspend fun loadEntity(path: String): Entity? =
        runCatching { Entity.loadSuspend(path) }
            .onFailure { Log.w(TAG, "MUSICBOX: 资产加载失败 $path -> ${it.message}") }
            .getOrNull()

    /** 日志标签：与项目其它模块同一串。 */
    private const val TAG = "SpaceTraveler"
}
