package com.spacetraveler.musicbox

import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodySize
import com.spacetraveler.musicbox.body.BodySizeTier

/**
 * 一件**已收藏的天体**：玩家在它附近按过"收藏"，它的外观与档案已烘焙到本地。
 *
 * ## 为什么不直接存 `SkyBodyDatum`
 *
 * `SkyBodyDatum` 是"本机这一帧的天体几何"（中心 AU、半径 AU），随宇宙生成器变化；
 * 收藏体要能跨版本、跨星系、甚至跨玩家存在（赠予来的唱片里可能是本机飞不到的天体），
 * 所以它的身份是 [fingerprint]（由系统 id + 天体名 + 半径 + 种子算出的稳定摘要），
 * 而不是任何运行时对象。
 *
 * ## 与唱片的关系
 *
 * [recordId] 非空 ⇒ 该天体名下**已有一张在册唱片**。需求要求"每天体至多一张、生成后必须
 * 先删除才能重新生成"，所以 `recordId` 同时就是"生成按钮是否禁用"的判据（单一真值，
 * 不再另存一个 `hasRecord` 布尔）。
 *
 * @param fingerprint 身份摘要（见 `body/BodyIdentity.fingerprintOf`），同时是磁盘目录名来源
 * @param displayName 列表与封面上显示的名字（玩家可以用铅笔改名）
 * @param defaultName 采集那一刻的天体名（改名后仍保留，用于"恢复原名"与去重提示）
 * @param originSystemId 来源行星系 id（仅溯源；本机可能没有这个系）
 * @param originBodyLabel 来源天体在**那个系里**的显示名（航点 / 日志同一份口径）
 * @param bodyClass 天体类别（`PLANET` / `MOON` / `STAR` …，字符串以容忍旧档）
 * @param radiusKm 天体半径（千米）；只用于展示与"附近"判定的量级，不参与渲染
 * @param seed 外观种子（烘焙可复现的依据之一）
 * @param collectedAtMs 采集时刻（epoch ms）；用于列表排序与谱系
 * @param originAvailable 本机宇宙里现在还能不能飞到这颗（赠予来的天体为 `false`）
 * @param recordId 在册唱片 id；`null` = 尚未生成唱片
 * @param size 缩略尺寸档位（1–6 cm）。默认按 [radiusKm] 现算，与唱片档案里的
 *   `size` 走同一个纯函数，所以"库里的档位"与"唱片里的档位"不会分叉
 */
data class CollectedBody(
    val fingerprint: String,
    val displayName: String,
    val defaultName: String,
    val originSystemId: String,
    val originBodyLabel: String,
    val bodyClass: String,
    val radiusKm: Double,
    val seed: Long,
    val collectedAtMs: Long,
    val originAvailable: Boolean = true,
    val recordId: String? = null,
    val size: BodySize = BodySizeTier.estimate(radiusKm = radiusKm, seed = seed),
) {

    val canMakeRecord: Boolean get() = CollectRules.canMakeRecord(bodyClass)

    /** 特殊天体按收藏指纹记轨道，不伪造唱片或音轨。普通收藏仍须先制片。 */
    val orbitId: String? get() = if (canMakeRecord) recordId else "body-$fingerprint"

    /** 是否已在本机生成（或导入）唱片。 */
    val hasRecord: Boolean get() = recordId != null
}

/** 从同一份天体档案生成玩家收藏或预设收藏。采集时间为列表排序使用的 epoch 毫秒。 */
internal fun BodyDescriptor.collectedBody(name: String, collectedAtMs: Long, recordId: String? = null) =
    CollectedBody(
        fingerprint = identity.fingerprint,
        displayName = name,
        defaultName = identity.displayName,
        originSystemId = identity.originSystemId,
        originBodyLabel = identity.originBodyLabel,
        bodyClass = identity.bodyClass,
        radiusKm = identity.radiusKm,
        seed = appearance.seed,
        collectedAtMs = collectedAtMs,
        recordId = recordId,
        size = size,
    )

/**
 * 收藏库：**唯一写者**（`modular-decoupling.mdc` §三 的"单一所有者"）。
 *
 * ## 纯 Kotlin
 *
 * 不 import 任何 SDK / Android 类型，也不读写文件：磁盘读写放在
 * `musicbox/adapter/MusicBoxBodyCache`。这样"改名""挂唱片""去重"这些规则可以在 JVM 里断言。
 *
 * ## 变更通知
 *
 * 平板界面是 Compose，但本类不持有 Compose 状态（领域层不 import `androidx.compose.*`）。
 * 装配层订阅 [addListener]，在回调里把 [version] 灌进 `mutableStateOf` 触发重组。
 *
 * ## 不变式
 *
 * 1. 同一 [CollectedBody.fingerprint] 至多一条（[collect] 去重）；
 * 2. 同一 `fingerprint` 至多一张在册唱片（[attachRecord] 在已有唱片时返回 `false`）；
 * 3. [bodies] 的顺序就是列表顺序：按采集时间倒序（最近收的在最上面）。
 */
class CelestialLibrary {

    private val entries = LinkedHashMap<String, CollectedBody>()

    /** 每次内容变化 +1；装配层用它判断要不要刷新界面。 */
    var version: Long = 0L
        private set

    private val listeners = ArrayList<() -> Unit>()

    /** 订阅变更（装配层持有；不需要反订阅，库的生命周期与宿主一致）。 */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    /** 当前全部收藏体（最近采集的在前）。 */
    fun bodies(): List<CollectedBody> =
        entries.values.sortedByDescending { it.collectedAtMs }

    /** 按身份摘要查一件收藏体；不在库里返回 `null`。 */
    fun body(fingerprint: String): CollectedBody? = entries[fingerprint]

    /** 按显示名查（列表点击 / 调试读数用）；同名不可判定时返回第一条。 */
    fun bodyNamed(name: String): CollectedBody? =
        entries.values.firstOrNull { it.displayName == name || it.defaultName == name }

    /**
     * 收藏一件天体。
     *
     * @return [CollectOutcome.ADDED] 新收录；[CollectOutcome.DUPLICATE] 已在库里（不改任何字段）
     */
    fun collect(body: CollectedBody): CollectOutcome {
        if (entries.containsKey(body.fingerprint)) return CollectOutcome.DUPLICATE
        entries[body.fingerprint] = body
        mutate()
        return CollectOutcome.ADDED
    }

    /**
     * 改名（铅笔）。空名 / 全空白视为"恢复原名"，避免列表出现一行看不见的空白。
     *
     * @return 值真的变了返回 `true`
     */
    fun rename(fingerprint: String, name: String): Boolean {
        val current = entries[fingerprint] ?: return false
        val trimmed = name.trim().take(MAX_NAME_LENGTH)
        val next = trimmed.ifEmpty { current.defaultName }
        if (next == current.displayName) return false
        entries[fingerprint] = current.copy(displayName = next)
        mutate()
        return true
    }

    /**
     * 挂上一张在册唱片。
     *
     * @return `false` = 该天体已有唱片（不变式 2）；调用方应走"替换"流程而不是这里
     */
    fun attachRecord(fingerprint: String, recordId: String): Boolean {
        val current = entries[fingerprint] ?: return false
        if (!current.canMakeRecord || current.recordId != null) return false
        entries[fingerprint] = current.copy(recordId = recordId)
        mutate()
        return true
    }

    /**
     * 摘下唱片（删除唱片实体 / 替换的第 7 步）。
     *
     * @return 原本有唱片返回 `true`
     */
    fun detachRecord(fingerprint: String): Boolean {
        val current = entries[fingerprint] ?: return false
        if (current.recordId == null) return false
        entries[fingerprint] = current.copy(recordId = null)
        mutate()
        return true
    }

    /** 恢复一份快照（启动装载 / 撤销用）；不做逐条合并。 */
    fun restore(bodies: List<CollectedBody>) {
        entries.clear()
        bodies.forEach { entries[it.fingerprint] = it }
        mutate()
    }

    private fun mutate() {
        version += 1
        listeners.forEach { it() }
    }

    /** [collect] 的结果。 */
    enum class CollectOutcome {
        /** 新收录。 */
        ADDED,

        /** 已在库里，什么都没改。 */
        DUPLICATE,
    }

    companion object {
        /**
         * 名称长度上限（字符）：需求要求"改名用于备注"，24 个汉字在 253 dp 宽的列表行里
         * 已经要折行（`TabletMetrics` 的正文 11 sp），再长就只能截断显示，不如从源头限制。
         */
        const val MAX_NAME_LENGTH: Int = 24
    }
}
