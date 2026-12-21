package com.spacetraveler.universe

/**
 * 星空全景贴图的质量档（2K / 4K / 8K）。
 *
 * ## 为什么是"档位"而不是一个路径
 *
 * 贴图尺寸直接决定**内存**与**启动耗时**，而这两项在模拟器上有硬上限
 * （见 [SkyPanoramaQuality.COMPACT_2K] 与 [SkyPanoramaQuality.ULTRA_8K] 的注释）。做成枚举后：
 * - 界面只认档位，不认识 assets 路径；
 * - 加一档（例如以后的 16K 或 HDR）只需要在这里补一条；
 * - 单测可以断言"真机默认一定是 4K"，而不是断言某个字符串。
 *
 * ## 4K≠横向 4000 像素
 *
 * 等距柱面贴图是 2:1，这里的 `widthPixels` 指横向像素数：
 * 4K = 4096×2048，8K = 8192×4096。资产管理见 `tools/sky/bake_home_sky.py`。
 *
 * ## 底图不再是照片
 *
 * 三档全部来自预研工程 `pre_dev_sky_lab` 渲染的母星系天球（2026-11-13 负责人决定
 * "天空背景全面替换"）。所以这一枚举里**没有**第三方素材，也没有署名义务；
 * 换素材的复现命令写在 `assets/stars/SOURCE.md`。
 *
 * @param title 界面上显示的档位名
 * @param assetPath assets 里的相对路径
 * @param widthPixels 横向像素数（纵向为一半）
 * @param detail 界面上的补充说明（一句话说清代价）
 * @param emulatorSafe `false` = 模拟器上很可能因内存被系统杀掉，只允许真机验证
 */
enum class SkyPanoramaQuality(
    val title: String,
    val assetPath: String,
    val widthPixels: Int,
    val detail: String,
    val emulatorSafe: Boolean,
) {

    /**
     * 2K：**省显存档**，模拟器默认用这一档。
     *
     * 2048×1024 解码后约 8 MB（ARGB_8888），是 4K 的四分之一。
     * 为什么需要它：模拟器的空间渲染资源池曾被 4K 银河贴图吃到
     * `Usage 1122 MB / Available 2 MB`，随后 `TextureResource.create` 抛 `NO_MEMORY`
     * （KB C30）。池子在 `com.pico.spatial.runtime` 进程里，应用堆 GC 管不到。
     *
     * 真机上不默认用这一档：4K 是需求写明的默认档，2K 只在模拟器或玩家手动选择时生效。
     */
    COMPACT_2K(
        title = "2K 星空",
        assetPath = "stars/home_galaxy_equirect_2048.jpg",
        widthPixels = 2048,
        detail = "省显存（约 8 MB）。模拟器默认；真机建议 4K。",
        emulatorSafe = true,
    ),

    /**
     * 4K：**真机默认档**（需求写明"4K 为默认"）。
     *
     * 4096×2048 解码后约 33 MB（ARGB_8888），比 8K 少 4 倍。
     * 模拟器上不是默认（默认 2K，见 [COMPACT_2K]），但允许手动切到这一档。
     */
    STANDARD_4K(
        title = "4K 星空",
        assetPath = "stars/home_galaxy_equirect_4096.jpg",
        widthPixels = 4096,
        detail = "默认。银河细节与显存占用平衡，模拟器与真机都能跑。",
        emulatorSafe = true,
    ),

    /**
     * 8K：**备选档，只留真机实测**。
     *
     * 8192×4096 解码后约 134 MB，模拟器的可用内存撑不住
     * （工程里 4096 宽的程序化贴图曾把 RSS 顶到 539 MB 被 lowmemorykiller 杀掉，
     * 见 `docs/architecture/ADR-0007-realistic-starfield.md`）。
     * 在模拟器上切到这一档很可能直接闪退，属于**预期行为**，不是缺陷。
     *
     * 另外渲染源是 4096 宽，8K 由双线性上采样得到：
     * 细节不会真的比 4K 多，收益主要在"远看银河边缘更平滑"。
     */
    ULTRA_8K(
        title = "8K 星空",
        assetPath = "stars/home_galaxy_equirect_8192.jpg",
        widthPixels = 8192,
        detail = "仅真机。显存约 134 MB，模拟器可能因内存不足闪退。",
        emulatorSafe = false,
    ),
    ;

    companion object {

        /**
         * 真机默认档。
         *
         * 需求写明"4K 为默认"，不要为了好看改成 8K。
         * **模拟器的默认档不是它**，见 [SkyQualitySettings]（模拟器默认 [COMPACT_2K]）。
         */
        val DEFAULT: SkyPanoramaQuality = STANDARD_4K

        /**
         * 按枚举名还原（读偏好设置用）。
         *
         * @param stored 存下来的枚举名；为 null / 不认识 / 已移除的档位时回退 [fallback]
         * @param fallback 回退档；组合根按运行环境给出（模拟器 2K / 真机 4K）
         */
        fun fromStoredName(
            stored: String?,
            fallback: SkyPanoramaQuality = DEFAULT,
        ): SkyPanoramaQuality = entries.firstOrNull { it.name == stored } ?: fallback
    }
}

/**
 * 贴图注册失败时的兜底**档位**。
 *
 * 为什么是"档位"而不是一条路径：兜底要走的整条链路和正常档位完全一样
 * （解码 → 注册 → 失败再降），区别只在尺寸。以前这里是一个没人引用的
 * `FALLBACK_MILKYWAY_ASSET_PATH` 常量（2026-11-02 删除：注释承诺了兜底，
 * 实际没有任何调用点，注册失败时直接退化成程序化星空）。
 *
 * 由 `content/UniverseStage` 的贴图加载链使用：4K / 8K 解码或注册失败时，
 * 用同一套逻辑再加载一次这一档。
 */
val FALLBACK_SKY_QUALITY: SkyPanoramaQuality = SkyPanoramaQuality.COMPACT_2K
