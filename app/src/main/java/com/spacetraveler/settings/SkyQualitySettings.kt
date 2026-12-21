package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.platform.EmulatorRuntime
import com.spacetraveler.universe.SkyPanoramaQuality

/**
 * 系统设置里的**星空画质档位**：唯一写者 + 持久化。
 *
 * ## 谁写、谁读
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板「设置」应用 | 只调 [select] |
 * | 组合根（`UniverseStage`） | 观察 [quality]，负责真正换贴图，然后调 [markApplied] |
 *
 * 换贴图是异步的（解码 4K 约几百毫秒，8K 更久），所以"选了什么"与"已经生效了什么"
 * 是两个状态。界面同时显示两者，玩家才看得出"点了有没有反应"。
 *
 * ## 默认档按运行环境决定（2026-11-02 起）
 *
 * | 环境 | 默认档 | 理由 |
 * | --- | --- | --- |
 * | 真机 | 4K（[SkyPanoramaQuality.DEFAULT]） | 需求写明的默认档 |
 * | 模拟器 | 2K（[SkyPanoramaQuality.COMPACT_2K]） | 4K 解码 33 MB，会把空间渲染资源池吃满（KB C30） |
 *
 * 玩家显式选过一次就**以偏好为准**，不再按环境覆盖 —— 否则"我明明选了 4K，
 * 重启又变回 2K"会被当成设置没保存（[select] 写的就是这个偏好）。
 *
 * ## 为什么用 SharedPreferences 而不是内存
 *
 * 画质是玩家偏好，重启后又变回默认值会让人以为设置没保存。键名带前缀，
 * 以后加别的设置（语言、亮度）不会撞名。
 *
 * @param context 用于打开偏好文件（只取应用私有目录，不读外部存储）
 * @param runtimeDefault 本环境的默认档；测试里传固定值，运行时由 [EmulatorRuntime] 决定
 */
class SkyQualitySettings(
    context: Context,
    runtimeDefault: SkyPanoramaQuality = defaultSkyQualityForRuntime(),
) {

    /** 偏好文件：应用私有，卸载即清。 */
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /**
     * 玩家选择的档位（已持久化）。
     *
     * 立即可读，但不代表 GPU 上已经是这一档 —— 见 [appliedQuality]。
     * 没有存过偏好时取 [runtimeDefault]。
     */
    var quality: SkyPanoramaQuality by mutableStateOf(
        SkyPanoramaQuality.fromStoredName(
            stored = preferences.getString(KEY_SKY_QUALITY, null),
            fallback = runtimeDefault,
        ),
    )
        private set

    /**
     * 已经真正生效的档位（贴图已在 GPU 上）。
     *
     * `null` = 还没换过（首帧用的就是 [quality]，此时由组合根在首帧后补上）。
     */
    var appliedQuality: SkyPanoramaQuality? by mutableStateOf(null)
        private set

    /**
     * 上一次切换失败的说明；成功后清空。
     *
     * 失败时 [quality] 已经被写进偏好，所以界面要同时显示 [appliedQuality]，
     * 否则玩家会看到"选中了 8K 但画面还是 4K"却没有任何解释。
     */
    var failureMessage: String? by mutableStateOf(null)
        private set

    /**
     * 选择一档画质并持久化。
     *
     * 真正的换贴在组合根里做（本类不懂 TextureResource）。
     *
     * @param value 目标档位；与当前相同则什么都不做
     * @return 值真的变了返回 true（组合根据此决定要不要换贴图）
     */
    fun select(value: SkyPanoramaQuality): Boolean {
        if (value == quality) return false
        quality = value
        failureMessage = null
        preferences.edit().putString(KEY_SKY_QUALITY, value.name).apply()
        return true
    }

    /** 换贴图成功。 */
    fun markApplied(value: SkyPanoramaQuality) {
        appliedQuality = value
        failureMessage = null
    }

    /** 换贴图失败（解码失败 / GPU 拒绝注册）。 */
    fun markFailed(message: String) {
        failureMessage = message
    }

    private companion object {
        /** 偏好文件名。 */
        const val PREFERENCES_NAME = "spacetraveler_settings"

        /** 星空画质档位的键。 */
        const val KEY_SKY_QUALITY = "sky.panorama_quality"
    }
}

/**
 * 本环境的默认档：模拟器 2K、真机 4K。
 *
 * 抽成文件级私有函数而不是 companion 成员，是为了让它能直接出现在
 * [SkyQualitySettings] 的默认参数表达式里（不必绕一层 companion 访问）。
 *
 * 判定规则见 [EmulatorRuntime]：只认强信号，且"误判成真机"是安全方向
 * （回到 4K，等于现状）。
 *
 * @return 没有存过偏好时使用的档位
 */
private fun defaultSkyQualityForRuntime(): SkyPanoramaQuality =
    if (EmulatorRuntime.isEmulator()) {
        SkyPanoramaQuality.COMPACT_2K
    } else {
        SkyPanoramaQuality.DEFAULT
    }
