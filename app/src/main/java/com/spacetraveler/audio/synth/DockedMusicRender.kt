package com.spacetraveler.audio.synth

/**
 * **行星系中央天体背景音乐**的运行时渲染入口（需求 2026-12-09 第 9 条）。
 *
 * 算法本体在 `DockedGrand`（8 个文件整体从 `pre_dev_navigator_voice` 搬来，零桌面依赖）。
 * 这个对象只负责把"算法输出"变成"播放器能吃的字节"，把三件容易写错的事定死：
 *
 * | 事 | 这里的决定 | 为什么 |
 * | --- | --- | --- |
 * | 拍率 | 48 kHz（[SAMPLE_RATE]） | 算法内部就是 48 kHz 常量（`LAB_SAMPLE_RATE`）；平台空间音频流也按 48 kHz 建 |
 * | 时长 | 30 s 无缝循环（[LOOP_SECONDS]） | 交接文档实测：30 s ≈ 3.0 s 渲染、72 s ≈ 4.8 s；而 72 s 的 `StereoMix` 占 110 MB，Android 普通堆扛不住 |
 * | 格式 | 16 bit 小端交织立体声（[BYTES_PER_FRAME] = 4） | `AudioFormat.INT16` + `interleaved` + `littleEndian`，与平台 `AudioStreamConfig` 同一口径 |
 *
 * ## 为什么必须 `seamlessLoop = true`
 *
 * 循环播放的素材如果是"从头再来"，接缝处一定有下坠感（尾音的混响被硬切）。
 * `seamlessLoop` 会多渲染 6 s 尾巴并按等功率折回开头，接缝就是信号自身的自然延续。
 * **先母带再折尾**是算法内部的顺序，这里不要插手。
 *
 * ## 内存
 *
 * 渲染期峰值 = 36 s 的 `StereoMix`（约 55 MB，4 条 `DoubleArray`）＋ 5.76 MB 输出。
 * 折算完立刻只保留输出字节数组，`StereoMix` 交给 GC。这也是选 30 s 而不是 72 s 的原因：
 * 72 s 的峰值是 110 MB＋，在很多设备的普通堆上直接 `OutOfMemoryError`。
 */
object DockedMusicRender {

    /** 采样率（Hz）：与 `LAB_SAMPLE_RATE` 同值，播放侧按它建 `AudioFormat`。 */
    const val SAMPLE_RATE: Int = 48_000

    /** 循环长度（秒）：交接文档推荐的集成形态。 */
    const val LOOP_SECONDS: Double = 30.0

    /** 每帧字节数：16 bit × 2 声道 = 4。 */
    const val BYTES_PER_FRAME: Int = 4

    /** 循环的帧数（`LOOP_SECONDS × SAMPLE_RATE`）。 */
    val LOOP_FRAMES: Int = (LOOP_SECONDS * SAMPLE_RATE).toInt()

    /**
     * 用 [seed] 渲一段可无缝循环的立体声 PCM。
     *
     * **不要在 UI 线程 / 渲染帧里调**：30 s 素材在本机 JVM 约 3 s，真机更慢。
     * 调用方负责放到工作线程，并把结果一次性交给播放侧。
     *
     * @param seed 由 `SystemMusicSeed.ofSystem(systemId)` 给出的 64 位种子
     * @return 小端交织的 16 bit PCM，长度恒为 [LOOP_FRAMES] × [BYTES_PER_FRAME]
     */
    fun renderLoop(seed: Long): ByteArray {
        val controls =
            LabControls(
                // 四个宏观旋钮用交接文档给的默认值：它们只做微调，不改变"是什么曲子"
                intensity = 0.62,
                duration = LOOP_SECONDS,
                brightness = 0.50,
                texture = 0.50,
                space = 0.55,
                endingSlam = false,
                seamlessLoop = true,
            ).clamped(SoundType.DOCKED_GRAND)
        val mix = DockedGrand.render(seed, controls, RenderPlan())
        return toPcm16LittleEndian(mix)
    }

    /**
     * `StereoMix` → 小端交织 16 bit PCM。
     *
     * 干声取 `left` / `right`（混响已经并入母带，`sendLeft` / `sendRight` 是给监听用的分支，
     * 再混一次会把湿声叠两遍）。限幅与归一化已在 `Master.finish` 里做完，这里只做
     * `[-1, 1] → [-32768, 32767]` 的量化，并用 `coerceIn` 兜住浮点误差。
     *
     * @param mix 算法输出（每条 `DoubleArray` 逐样本约在 `[-1, 1]`）
     * @return 交织字节：`L0 L1 R0 R1 …`（小端）
     */
    fun toPcm16LittleEndian(mix: StereoMix): ByteArray {
        val out = ByteArray(mix.length * BYTES_PER_FRAME)
        var byteIndex = 0
        for (frame in 0 until mix.length) {
            byteIndex = putSample(out, byteIndex, mix.left[frame])
            byteIndex = putSample(out, byteIndex, mix.right[frame])
        }
        return out
    }

    /** 写一个 16 bit 小端样本，返回下一个写入位置。 */
    private fun putSample(target: ByteArray, index: Int, value: Double): Int {
        val quantized =
            (value.coerceIn(-1.0, 1.0) * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        target[index] = (quantized and 0xFF).toByte()
        target[index + 1] = ((quantized shr 8) and 0xFF).toByte()
        return index + 2
    }
}
