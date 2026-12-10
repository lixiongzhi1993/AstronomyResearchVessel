package com.spacetraveler.musicbox.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.resource.AudioResource
import com.spacetraveler.debug.perf.ProbeMeter
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.body.BodySizeTier
import com.spacetraveler.musicbox.orbit.OrbitKinematics
import com.spacetraveler.musicbox.orbit.OrbitPlane
import com.spacetraveler.musicbox.orbit.OrbitSlots
import com.spacetraveler.musicbox.playback.PlaybackBell
import com.spacetraveler.platform.quatFromTo
import com.spacetraveler.platform.rotateVector
import com.spacetraveler.platform.toVec3
import com.spacetraveler.platform.toVector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 唱片机的**表现层**：一个根实体 + 中心乐器 + 12 条轨道 + 若干星球 + 铃铛 + 10 条纬度带。
 *
 * ## 为什么运动学不在这里
 *
 * 轨道相位、自转、跟随延迟都在 `musicbox/orbit` 的纯函数里（JVM 可测）。
 * 本类只做"把已经算好的数写进 ECS"：给一个 [RecordVisualState] 就摆到那个位置。
 * 这样"唱片转到哪了"能单测，而"实体写没写进去"能看日志。
 *
 * ## 资源所有权
 *
 * | 资源 | 谁建 | 谁关 |
 * | --- | --- | --- |
 * | 单位球网格 | 本类一次 | [dispose] |
 * | 每条轨道网格（按实际半径建，保证线宽恒定） | 本类 | [dispose] |
 * | 每颗星球的材质 + 贴图 | 本类（贴图由 System 在后台建好后交进来） | [dispose] |
 * | 中心乐器 / 铃铛（`Entity.loadSuspend`） | 本类 | [dispose] |
 *
 * 贴图**先绑新、再关旧**（与 HUD 同一条纪律），因为换绑那一帧旧的仍被 GPU 引用。
 */
class MusicBoxTurntableRig private constructor(
    private val content: SpatialViewContent,
    private val root: Entity,
    private val corePivot: Entity,
    private val sphereMesh: MeshResource,
    private val ringBySlot: Map<Int, ModelEntity>,
    private val bandRings: List<ModelEntity>,
    /** 十二条轨道共用的一份线材质（调试改不透明度时只写这一份）。 */
    private val orbitLineMaterial: UnlitMaterial?,
) {

    private var instrument: Entity? = null
    private var bell: Entity? = null

    /** 整机根的世界位置（米，Stage 坐标）；[setCenter] 每帧写入，手部抓取要拿它换算世界点。 */
    private var centerStageM: Vec3 = Vec3(0f, 0f, 0f)

    /** 一颗星球的表现资源（材质 + 贴图 + 实体 + 音频）。 */
    private class RecordVisual(
        val entity: ModelEntity,
        val material: UnlitMaterial,
        var texture: TextureResource? = null,
    ) {
        /** 当前直径（米）；初值 0 = "还没按档位写过"，第一帧就会写入真实档位尺寸。 */
        var diameterM: Float = 0f

        /** 这颗星球当前加载的音频（**声源就在球心**，符合需求"音乐声源在天体内部"）。 */
        var audio: AudioResource? = null

        /** 播放控制器；换曲 / 停止时释放前要先 stop。 */
        var player: AudioPlayerController? = null
    }

    private val records = LinkedHashMap<String, RecordVisual>()

    /** 当前挂载的乐器（设置切换时重建）。 */
    var instrumentModel: String = ""

    /** 当前飞船 / 房间是否还持有这套实体（false 时所有写操作都是空操作）。 */
    var alive: Boolean = false
        private set

    /** 铃铛是否已加载出来。 */
    val hasBell: Boolean get() = bell != null

    /** 当前跟踪的唱片数量（调试读数）。 */
    val recordCount: Int get() = records.size

    /**
     * 设置整机的世界位置（米，Stage 坐标）。
     *
     * 只在跟随推进里调用；内部记录局部坐标相对它，因此星球位置无需重算 ——
     * 它们都是 [root] 的子实体。
     */
    fun setCenter(positionM: Vec3) {
        if (!alive) return
        centerStageM = positionM
        runCatching {
            root.components[TransformComponent::class.java]?.setPosition(positionM.toVector3())
        }.onFailure { Log.w(TAG, "MUSICBOX: 写中心位置失败 -> ${it.message}") }
    }

    /** 整机根的世界位置（米，Stage 坐标）；手部抓取用它把掌心换成相对根的点。 */
    fun centerStage(): Vec3 = centerStageM

    /**
     * 写**中心乐器枢轴**的姿态（局部 → Stage）；`null` = 回到装配姿态。
     *
     * 为什么写 `corePivot` 而不是根节点：根节点下面挂着轨道与天体，旋转它会把
     * 公转面与天体极轴一起扳歪，而需求要求天体**北极始终朝上**（§8.5 判据
     * `recordPoleDirection` 的 `y ≈ 1`）。需求同时写明"旋转不进轨道计算"，
     * 所以旋转只落在乐器自己这一层。
     *
     * @param rotation 1° 量化后的绝对姿态；`null` = 复位到单位阵
     */
    fun setInstrumentRotation(rotation: com.spacetraveler.math.FlightQuat?) {
        if (!alive) return
        runCatching {
            val quat = rotation ?: com.spacetraveler.math.FlightQuat.IDENTITY
            corePivot.components[TransformComponent::class.java]?.setQuaternion(
                com.pico.spatial.core.math.Quat(quat.x, quat.y, quat.z, quat.w),
            )
        }.onFailure { Log.w(TAG, "MUSICBOX: 写乐器姿态失败 -> ${it.message}") }
    }

    /**
     * 铃铛当前位置（**相对根**，米）；铃铛还没加载或读不到时返回 `null`。
     *
     * 为什么读实体的位置而不是再存一份镜像：铃铛每帧可能被状态机挪（上带 / 回北极），
     * 两份状态必然漂移，手部命中会开始"捏空气"。
     */
    fun bellLocalPoint(): Vec3? {
        val position = runCatching { bell?.components?.get(TransformComponent::class.java)?.position }.getOrNull() ?: return null
        return Vec3(position.x, position.y, position.z)
    }

    /** 某张唱片的球心（**相对根**，米）；不在轨 / 读不到返回 `null`。 */
    fun recordLocalCenter(recordId: String): Vec3? {
        val entity = records[recordId]?.entity ?: return null
        val position = runCatching { entity.components[TransformComponent::class.java]?.position }.getOrNull() ?: return null
        return Vec3(position.x, position.y, position.z)
    }

    /**
     * 某张唱片**北极轴**此刻在世界里的指向（平台回读）。
     *
     * 用途：需求要求"天体始终北极朝上、绕南北极连线自转"，而自转轴写错时
     * 画面看起来只是"在转"，肉眼很难断言轴对不对。把 `TransformComponent.quaternion`
     * 作用到球网格的局部 `+Y`（北极）上再读出来，这条读数能直接判：`y ≈ 1` 才算对。
     *
     * @return 单位方向；实体 / 变换读不到返回 `null`
     */
    fun recordPoleDirection(recordId: String): Vec3? {
        val entity = records[recordId]?.entity ?: return null
        val rotation = runCatching { entity.components[TransformComponent::class.java]?.quaternion }.getOrNull() ?: return null
        return rotateVector(rotation, Vector3(0f, 1f, 0f)).toVec3()
    }

    /**
     * 拖铃铛（手捏住后跟手）。
     *
     * @param stagePointM 铃底圆心的世界位置（Stage 米）
     * @param bodyLocalCenterM 天体球心（相对根，米）
     */
    fun dragBell(stagePointM: Vec3, bodyLocalCenterM: Vec3) {
        val local = stagePointM - centerStageM
        val up = (local - bodyLocalCenterM).normalized()
        placeBell(local, if (up.length() > 0.5f) up else Vec3.UP)
    }

    /**
     * 加载中心乐器（换乐器会先卸旧的）。
     *
     * @param assetPath `MusicBoxAssets.PIANO_PATH` / `PIPA_PATH`
     * @param modelKey 日志与状态用的键（`piano` / `pipa`）
     */
    suspend fun attachInstrument(assetPath: String, modelKey: String) {
        if (!alive) return
        if (instrument != null && instrumentModel == modelKey) return
        runCatching { instrument?.destroy() }
        instrument = null
        instrumentModel = ""
        val loaded = MusicBoxAssets.loadEntity(assetPath) ?: return
        val isPiano = modelKey == "piano"
        val scale = if (isPiano) MusicBoxAssets.PIANO_SCALE else MusicBoxAssets.PIPA_SCALE
        val center = if (isPiano) MusicBoxAssets.PIANO_SPHERE_CENTER else MusicBoxAssets.PIPA_SPHERE_CENTER
        runCatching {
            // 隐藏琴凳：它是独立节点，禁用即可（不用重建网格）
            if (isPiano) {
                loaded.findEntity(MusicBoxAssets.PIANO_BENCH_NODE)?.enabled = false
            }
            // 锚点 = 顶点级包围球球心（公转圆心），不是模型原点。
            // 注意：position 在**父空间**，不参与自身缩放，所以偏移量要乘 scale。
            loaded.components[TransformComponent::class.java]?.let { transform ->
                transform.setPosition(
                    Vector3(-center.x * scale, -center.y * scale, -center.z * scale),
                )
                transform.setScaleVector(Vector3(scale, scale, scale))
            }
            // 琵琶后仰 12°：绕 X 轴、绕球心转（tilt 的局部原点就是球心）
            val pivot = if (isPiano) {
                loaded
            } else {
                Entity().apply { setName("MusicBoxPipaTilt") }.also { tilt ->
                    tilt.addChild(loaded)
                    tilt.components[TransformComponent::class.java]?.setQuaternion(
                        com.pico.spatial.core.math.Quat(sin(PIPA_TILT_HALF), 0f, 0f, cos(PIPA_TILT_HALF)),
                    )
                }
            }
            corePivot.addChild(pivot)
        }.onFailure { Log.w(TAG, "MUSICBOX: 乐器装配失败 -> ${it.message}") }
        instrument = loaded
        instrumentModel = modelKey
        Log.i(TAG, "MUSICBOX: 中心乐器已装配 $modelKey 缩放=$scale 锚点=(${center.x},${center.y},${center.z})")
    }

    /** 取一只铃铛（懒加载）；`true` = 已经有可用铃铛。 */
    suspend fun ensureBell(): Boolean {
        if (!alive) return false
        bell?.let { return true }
        val loaded = MusicBoxAssets.loadEntity(MusicBoxAssets.BELL_PATH) ?: return false
        runCatching {
            loaded.components[TransformComponent::class.java]?.setScaleVector(
                Vector3(PlaybackBell.SCALE, PlaybackBell.SCALE, PlaybackBell.SCALE),
            )
            root.addChild(loaded)
            loaded.enabled = false
        }.onFailure { Log.w(TAG, "MUSICBOX: 铃铛装配失败 -> ${it.message}") }
        bell = loaded
        return true
    }

    /** 铃铛可见性（缩略唱片状态下必须隐藏 —— 需求"天体缩小时铃铛先消失"）。 */
    fun setBellVisible(visible: Boolean) {
        runCatching { bell?.enabled = visible }
    }

    /**
     * 摆铃铛。
     *
     * @param surfacePointM 铃底圆心应该落在的位置（**相对根**，米）
     * @param upDirection 铃体 +Y 应指向的方向（球面法线）
     */
    fun placeBell(surfacePointM: Vec3, upDirection: Vec3) {
        val entity = bell ?: return
        runCatching {
            val up = upDirection.normalized()
            val transform = entity.components[TransformComponent::class.java] ?: return
            transform.setPosition(surfacePointM.toVector3())
            // 资产的 +Y 是铃身向上：把 +Y 转到表面法线
            transform.setQuaternion(quatFromTo(Vector3(0f, 1f, 0f), up.toVector3()))
        }.onFailure { Log.w(TAG, "MUSICBOX: 铃铛位姿写入失败 -> ${it.message}") }
    }

    /**
     * 十條纬度带的可见性。
     *
     * 本轮只画**淡色环**（文字滚动需要单独的光栅化管线，见设计 §9.5 与遗留项）。
     */
    fun setBandsVisible(visible: Boolean) {
        bandRings.forEach { ring ->
            runCatching { ring.enabled = visible }
        }
    }

    /**
     * 改轨道线的不透明度（调试 / 取证用）。
     *
     * 0.3 左右是产品值（细灰线）；调到 1.0 便于截图里确认"环到底画在哪、朝向对不对"，
     * 因为 1.2 mm 的线在半透明下拍出来几乎看不见。
     *
     * @param opacity 0..1；越界会被夹取
     */
    fun setOrbitLineOpacity(opacity: Float) {
        orbitLineMaterial?.let { material ->
            runCatching { material.setOpacity(opacity.coerceIn(0f, 1f)) }
                .onFailure { Log.w(TAG, "MUSICBOX: 轨道线不透明度写入失败 -> ${it.message}") }
        }
    }

    /**
     * 轨道线调试配色：洋红 + 不透明（`normal` = 恢复产品的灰白细线）。
     *
     * 为什么需要：细灰线在深色舱内、1.2 mm 宽、半透明，截图里几乎无法判断
     * "画出来了没有"。洋红在整套场景里没有第二处出现，像素统计能直接给出有无与位置。
     *
     * @param debug `true` = 洋红全亮；`false` = 产品灰白 + 0.32
     */
    fun setOrbitLineDebug(debug: Boolean) {
        orbitLineMaterial?.let { material ->
            runCatching {
                if (debug) {
                    material.setBaseColor(Color4(1f, 0f, 1f, 1f))
                    material.setOpacity(1f)
                } else {
                    material.setBaseColor(Color4(0.84f, 0.86f, 0.90f, 1f))
                    material.setOpacity(RING_OPACITY)
                }
            }.onFailure { Log.w(TAG, "MUSICBOX: 轨道线配色写入失败 -> ${it.message}") }
        }
    }

    /**
     * 同步星球列表：新增的建，离开的删。
     *
     * @param recordIds 需要存在的唱片 id（顺序无关）
     */
    fun syncRecords(recordIds: Collection<String>) {
        if (!alive) return
        val wanted = recordIds.toSet()
        val stale = records.keys.filter { it !in wanted }
        stale.forEach { id ->
            val visual = records.remove(id) ?: return@forEach
            runCatching { visual.texture?.close() }
            runCatching { visual.material.close() }
            runCatching { visual.entity.destroy() }
        }
        recordIds.forEach { id ->
            if (records.containsKey(id)) return@forEach
            val material = MusicBoxAssets.createBodyMaterial() ?: return@forEach
            val entity = MusicBoxAssets.createTexturedSphere(
                mesh = sphereMesh,
                material = material,
                diameterM = MusicBoxAssets.THUMBNAIL_DIAMETER_M,
                name = "MusicBoxRecord_$id",
            )
            if (entity == null) {
                runCatching { material.close() }
                return@forEach
            }
            root.addChild(entity)
            records[id] = RecordVisual(entity = entity, material = material)
        }
    }

    /**
     * 绑定一颗星球的贴图（后台建好后在主线程调用）。
     *
     * 换绑顺序：**先绑新的、再关旧的**。
     */
    fun bindTexture(recordId: String, texture: TextureResource) {
        val visual = records[recordId] ?: run {
            runCatching { texture.close() }
            return
        }
        runCatching { visual.material.setBaseColorTexture(texture) }
            .onFailure { Log.w(TAG, "MUSICBOX: 贴图绑定失败 $recordId -> ${it.message}") }
        val previous = visual.texture
        visual.texture = texture
        previous?.let { runCatching { it.close() } }
    }

    /** 是否已经给这颗星球绑过贴图（避免重复烘焙）。 */
    fun hasTexture(recordId: String): Boolean = records[recordId]?.texture != null

    /**
     * 整机显隐（调试 / 截图 A/B 用）。
     *
     * 只写根的 `enabled`，实体、贴图、音频都不动 —— 于是"关 → 拍 → 开 → 拍"
     * 这一对帧之间相机与其它物体完全一致，求差得到的就是唱片机自己的像素。
     *
     * @param visible `false` = 整机不画（音频照常，播放状态不变）
     */
    fun setVisible(visible: Boolean) {
        if (!alive) return
        runCatching { root.enabled = visible }
            .onFailure { Log.w(TAG, "MUSICBOX: 整机显隐写入失败 -> ${it.message}") }
    }

    /**
     * 把一条音轨装到某颗星球内部（声源随球心移动）。
     *
     * @param recordId 唱片 id（必须已经在 [syncRecords] 里）
     * @param absolutePath 设备上的绝对路径（解包到缓存后的音轨文件）
     * @return `true` = 音频资源加载成功
     */
    suspend fun attachAudio(recordId: String, absolutePath: String): Boolean {
        if (!alive) return false
        val visual = records[recordId] ?: return false
        val startedNanos = System.nanoTime()
        try {
            return runCatching {
                stopAudio(recordId)
                val resource = AudioResource.load(
                    "$recordId-${absolutePath.hashCode()}",
                    absolutePath,
                    LoadType.FROM_STORAGE,
                )
                visual.audio = resource
                true
            }.onFailure {
                Log.w(TAG, "MUSICBOX: 音轨加载失败 $recordId -> ${it.message}")
            }.getOrDefault(false)
        } finally {
            // 音轨装载是"一次几百毫秒"的后台任务（解包协程里调），不属于任何一帧；
            // 记成帧外任务，报告里才不会把它平均进帧体。
            ProbeMeter.record("audio.recordAttach", System.nanoTime() - startedNanos)
        }
    }

    /**
     * 开始播放（从某一比例位置）。
     *
     * 空间化：组件挂在星球实体上，所以声源就在球心（需求 9）。
     * 距离衰减设为 `LINEAR`（1.5 m 内可闻），否则 `INVERSE_SQUARED` 在 0.3 m 处会爆音。
     *
     * @param recordId 唱片 id
     * @param seekFraction 0..1 的起点比例（铃铛经度决定）
     */
    fun startAudio(recordId: String, seekFraction: Float): Boolean {
        val visual = records[recordId] ?: return false
        val resource = visual.audio ?: return false
        val startedNanos = System.nanoTime()
        try {
            return runCatching {
                if (!visual.entity.components.has(ObjectAudioComponent::class.java)) {
                    visual.entity.components.set(
                        ObjectAudioComponent(
                            volume = 1f,
                            soundRadiusLevel = 0.35f,
                        ),
                    )
                }
                val player = visual.entity.playAudio(resource)
                visual.player = player
                val durationMs = runCatching { player.getDuration() }.getOrDefault(0L)
                if (durationMs > 0L) {
                    runCatching { player.seekTo((durationMs * seekFraction.coerceIn(0f, 0.9999f)).toLong()) }
                }
                runCatching { player.play() }
                Log.i(
                    TAG,
                    "MUSICBOX: 开始播放 $recordId seek=${(seekFraction * 100).toInt()}% duration=${durationMs}ms",
                )
                true
            }.onFailure { Log.w(TAG, "MUSICBOX: 播放失败 $recordId -> ${it.message}") }.getOrDefault(false)
        } finally {
            // 起播要跨平台音频进程建播放器 + 取时长 + seek：一次调用可能几毫秒到几十毫秒，
            // 属于"切歌 / 放针"那一下的延迟，单独记一条，避免与每帧公转混在一起。
            ProbeMeter.record("audio.recordStart", System.nanoTime() - startedNanos)
        }
    }

    /** 当前曲目已播放到的比例（0..1）；拿不到时长时返回 `null`。 */
    fun playbackFraction(recordId: String): Float? {
        val visual = records[recordId] ?: return null
        val player = visual.player ?: return null
        val duration = runCatching { player.getDuration() }.getOrDefault(0L)
        if (duration <= 0L) return null
        val position = runCatching { player.getCurrentPosition() }.getOrDefault(0L)
        return (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    /** 暂停（铃铛被拿起时用）。 */
    fun pauseAudio(recordId: String) {
        records[recordId]?.player?.let { player -> runCatching { player.pause() } }
    }

    /** 恢复。 */
    fun resumeAudio(recordId: String) {
        records[recordId]?.player?.let { player -> runCatching { player.resume() } }
    }

    /** 停掉某颗星球的播放并释放资源。 */
    fun stopAudio(recordId: String) {
        val visual = records[recordId] ?: return
        runCatching { visual.player?.stop() }
        visual.player = null
        runCatching { visual.audio?.close() }
        visual.audio = null
    }

    /**
     * 每帧摆位：把算好的轨道相位写进实体变换。
     *
     * @param states 每颗星球的状态（相位 / 轨道 / 是否放大）
     */
    fun applyRecordStates(states: List<RecordVisualState>) {
        if (!alive) return
        val occupiedSlots = HashSet<Int>()
        states.forEach { state ->
            val visual = records[state.recordId] ?: return@forEach
            // 收起 = 按档位（1–6 cm）；选中 / 放大 / 播放 = 恒定 20 cm，与档位无关。
            // 判据收在 `BodySizeTier.displayDiameterM` 一处，渲染层不再写第二份 if。
            val diameter = BodySizeTier.displayDiameterM(state.focused, state.thumbnailDiameterM)
            if (diameter != visual.diameterM) {
                visual.diameterM = diameter
                runCatching {
                    val half = diameter * 0.5f
                    visual.entity.components[TransformComponent::class.java]
                        ?.setScaleVector(Vector3(half, half, half))
                }
            }
            // 位置用这一帧的半径（放置过渡期间会从松手点缓入到轨道半径）
            val angle = state.plane.phaseRad + state.phaseRad
            val local = state.plane.basisX * (cos(angle) * state.radiusM) +
                state.plane.basisY * (sin(angle) * state.radiusM)
            runCatching {
                val transform = visual.entity.components[TransformComponent::class.java]
                transform?.setPosition(local.toVector3())
                // 自转：**绕天体北极（+Y）**，周期由音频进度驱动（见 MusicBoxSystem.advance）。
                // 轴必须是 Y，不是 X：球网格的北极在局部 +Y（`BodyBake` 的 UV 约定、
                // 纬度带与铃铛也都按 +Y 摆）。绕 X 转会把北极甩到正前方 ——
                // 那是"躺着翻滚"，既不是自转，也和铃铛 / 带的参照系对不上
                // （2026-12-08 用户报"自转方向不对、北极应该始终朝上"）。
                // 即使 spinRad 为 0 也要写一次：否则从转动状态停下时会留着上一帧的姿态。
                val spin = OrbitKinematics.spinQuaternion(state.spinRad)
                transform?.setQuaternion(
                    com.pico.spatial.core.math.Quat(spin[0], spin[1], spin[2], spin[3]),
                )
            }
            // 轨道环跟着这颗星球的平面转：环必须与真实轨迹重合（需求 2026-12-08）
            val slot = OrbitSlots.nearestSlot(state.plane.radiusM)
            occupiedSlots += slot
            ringBySlot[slot]?.let { ring ->
                runCatching {
                    ring.components[TransformComponent::class.java]?.let { transform ->
                        transform.setQuaternion(quatFromTo(Vector3(0f, 1f, 0f), state.plane.normal.toVector3()))
                        transform.setScaleVector(Vector3(state.plane.radiusM, 1f, state.plane.radiusM))
                    }
                    ring.enabled = true
                }
            }
        }
        // 没有天体的槽位不画环（空环会被误读成"有条轨道在那里"）
        ringBySlot.forEach { (slot, ring) ->
            if (slot !in occupiedSlots) runCatching { ring.enabled = false }
        }
    }

    /**
     * 轨道环的**平台回读**（调试取证用）：每槽环是否在画、半径、以及"环平面法线"。
     *
     * 环平面法线是拿 `TransformComponent.quaternion` 把 `+Y` 转出来的，
     * 因此这一行证明的是「引擎里这个环真的被转到那个平面上」，不是本类自己的期望值。
     *
     * @return 每槽一行；空槽也打印（`off`）
     */
    fun describeOrbits(): String = buildString {
        ringBySlot.keys.sorted().forEach { slot ->
            val ring = ringBySlot[slot]
            if (slot > 0) append('\n')
            append("  · slot=").append(slot)
            if (ring == null) {
                append(" 环缺失")
                return@forEach
            }
            append(" on=").append(ring.enabled)
            val transform = ring.components[TransformComponent::class.java]
            if (transform == null) {
                append(" 无变换组件")
                return@forEach
            }
            val scale = runCatching { transform.scaleVector }.getOrNull()
            if (scale != null) append(" r=").append("%.3f".format(scale.x))
            val rotation = runCatching { transform.quaternion }.getOrNull()
            if (rotation != null) {
                val normal = rotateVector(rotation, Vector3(0f, 1f, 0f))
                append(" n=(")
                append("%.2f, %.2f, %.2f".format(normal.x, normal.y, normal.z))
                append(')')
            }
        }
    }

    /**
     * 星球**直径**的平台回读（调试取证用）：每颗唱片在引擎里的实际缩放。
     *
     * 为什么不能只信 `music info`：那里的数字是本类自己算的期望值。
     * 这条读数拿的是 `TransformComponent.scaleVector` 的 x 分量 ×2（实体按**半径**缩放），
     * 于是"档位 1.5 cm 的星球在引擎里真的是 1.5 cm"可以被证明，
     * 而不是"我打算画 1.5 cm"。
     *
     * @return 每颗一行；缺实体 / 缺变换组件会明说
     */
    fun describeSizes(): String = buildString {
        records.entries.toList().forEachIndexed { index, (recordId, visual) ->
            if (index > 0) append('\n')
            append("  · ").append(recordId.take(8))
            val transform = visual.entity.components[TransformComponent::class.java]
            if (transform == null) {
                append(" 无变换组件")
                return@forEachIndexed
            }
            val scale = runCatching { transform.scaleVector }.getOrNull()
            if (scale == null) {
                append(" 缩放不可读")
                return@forEachIndexed
            }
            append(" 引擎直径=").append("%.2fcm".format(scale.x * 2f * 100f))
            append(" 记账直径=").append("%.2fcm".format(visual.diameterM * 100f))
            append(" 贴图=").append(if (visual.texture != null) "有" else "无")
        }
    }

    /** 释放全部实体与资源（幂等）。 */
    fun dispose() {
        if (!alive) return
        alive = false
        records.values.forEach { visual ->
            runCatching { visual.player?.stop() }
            runCatching { visual.audio?.close() }
            runCatching { visual.texture?.close() }
            runCatching { visual.material.close() }
        }
        records.clear()
        runCatching { instrument?.destroy() }
        instrument = null
        runCatching { bell?.destroy() }
        bell = null
        ringBySlot.values.forEach { ring -> runCatching { ring.destroy() } }
        runCatching { orbitLineMaterial?.close() }
        bandRings.forEach { ring -> runCatching { ring.destroy() } }
        runCatching { sphereMesh.close() }
        runCatching { root.destroy() }
        Log.i(TAG, "MUSICBOX: 唱片机已释放")
    }

    companion object {

        /** 琵琶后仰 12° 的半角（四元数用）。 */
        private val PIPA_TILT_HALF: Float = MusicBoxAssets.PIPA_TILT_RADIANS * 0.5f

    /** 轨道环的线宽（米）：0.8 mm（单侧）→ 1.6 mm 总宽。需求「更细的半透明灰白细线」。 */
    private const val RING_HALF_WIDTH_M = 0.0008f

    /** 产品透明度：够淡不抢戏，又在深色舱内看得见（0.32 在截图上几乎消失）。 */
    private const val RING_OPACITY = 0.42f

        /**
         * 建整套唱片机并挂进场景。
         *
         * @param content 场景容器
         * @param centerM 初始中心位置（米）
         * @return `null` = 网格建不出来（唱片机不显示，但收藏 / 唱片文件照常工作）
         */
        fun attach(content: SpatialViewContent, centerM: Vec3): MusicBoxTurntableRig? =
            runCatching {
                val root = Entity().apply { setName("MusicBoxTurntableRoot") }
                content.addEntity(root)
                runCatching {
                    root.components[TransformComponent::class.java]?.setPosition(centerM.toVector3())
                }
                val corePivot = Entity().apply { setName("MusicBoxCorePivot") }
                root.addChild(corePivot)

                val sphereMesh = MusicBoxAssets.unitSphereMesh(SEGMENTS, RINGS, "MusicBoxUnitSphere")
                    ?: return null

                // 每条轨道按实际半径单独建网格：线宽才恒定（缩放会把线宽一起缩）
                val orbitMaterial = MusicBoxAssets.createOrbitLineMaterial()
                val ringBySlot = LinkedHashMap<Int, ModelEntity>()
                for (slot in 0 until OrbitSlots.SLOT_COUNT) {
                    val radius = OrbitSlots.radiusOf(slot)
                    val mesh = MusicBoxAssets.unitRingMesh(
                        segments = 64,
                        halfWidth = RING_HALF_WIDTH_M / radius,
                        name = "MusicBoxOrbit_$slot",
                    ) ?: continue
                    val entity = ModelEntity(mesh = mesh, material = orbitMaterial ?: continue).apply {
                        setName("MusicBoxOrbit_$slot")
                    }
                    entity.components[TransformComponent::class.java]?.setScaleVector(
                        Vector3(radius, 1f, radius),
                    )
                    // 空槽不画：没有天体的环只是"假示意"，而且它的平面无从谈起。
                    // 真正在上面有唱片时由 `applyRecordStates` 摆到那条轨道的平面上并打开。
                    entity.enabled = false
                    root.addChild(entity)
                    ringBySlot[slot] = entity
                }

                // 十条纬度带（只在铃铛被拿起时显示）
                val bandMaterial = MusicBoxAssets.createOrbitMaterial(Color4(0.9f, 0.72f, 0.28f, 1f))
                val bandRings = ArrayList<ModelEntity>()
                for (index in 0 until PlaybackBell.BAND_COUNT) {
                    val polar = PlaybackBell.bandPolarAngle(index)
                    val radius = sin(polar) * PlaybackBell.BODY_RADIUS_M
                    val height = cos(polar) * PlaybackBell.BODY_RADIUS_M
                    val mesh = MusicBoxAssets.unitRingMesh(
                        segments = 48,
                        halfWidth = 0.02f,
                        name = "MusicBoxBand_$index",
                    ) ?: continue
                    val entity = ModelEntity(mesh = mesh, material = bandMaterial ?: continue).apply {
                        setName("MusicBoxBand_$index")
                    }
                    entity.components[TransformComponent::class.java]?.let { transform ->
                        transform.setPosition(Vector3(0f, height, 0f))
                        transform.setScaleVector(Vector3(radius, 1f, radius))
                    }
                    entity.enabled = false
                    root.addChild(entity)
                    bandRings += entity
                }

                MusicBoxTurntableRig(
                    content = content,
                    root = root,
                    corePivot = corePivot,
                    sphereMesh = sphereMesh,
                    ringBySlot = ringBySlot,
                    bandRings = bandRings,
                    orbitLineMaterial = orbitMaterial,
                ).also {
                    it.alive = true
                    Log.i(
                        TAG,
                        "MUSICBOX: 唱片机已召唤（${ringBySlot.size} 条轨道，${bandRings.size} 条带）",
                    )
                }
            }.onFailure { Log.w(TAG, "MUSICBOX: 唱片机创建失败 -> ${it.message}") }.getOrNull()

        /** 放大后的星球网格分段（64×32 在 20 cm 球上已看不到棱）。 */
        private const val SEGMENTS = 64

        /** 球网格的纬度分段。 */
        private const val RINGS = 32

        private const val TAG = "SpaceTraveler"
    }
}

/**
 * 一颗星球这一帧的摆位输入（由 `MusicBoxSystem` 从纯运动学算出）。
 *
 * @param recordId 唱片 id
 * @param plane 已量化的轨道平面
 * @param phaseRad 当前公转相位（弧度，从放置点算起）
 * @param focused 是否处在 20 cm 放大态
 */
data class RecordVisualState(
    val recordId: String,
    val plane: OrbitPlane,
    val phaseRad: Float,
    val focused: Boolean,
    /** 这一帧实际使用的轨道半径（米）：放置过渡期间与 [plane] 的半径不同。 */
    val radiusM: Float = plane.radiusM,
    /**
     * 缩略直径（米）：由唱片档位决定（1–6 cm，见 `BodySizeTier`）。
     *
     * 放大态（[focused]）恒为 20 cm，与档位无关 —— 需求"变大到原始尺寸 20cm"。
     */
    val thumbnailDiameterM: Float = MusicBoxAssets.THUMBNAIL_DIAMETER_M,
    /**
     * 自转相位（弧度，绕天体 +Y / 北极）。
     *
     * 播放时由音频进度驱动（周期 = 曲目时长），未播放时是慢速视觉自转。
     * 写进实体的 `quaternion` —— 贴图跟着球体转，这是"自转"唯一能被看见的方式。
     */
    val spinRad: Float = 0f,
)
