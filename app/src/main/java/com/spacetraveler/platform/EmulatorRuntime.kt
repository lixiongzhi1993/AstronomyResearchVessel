package com.spacetraveler.platform

import android.os.Build

/**
 * 判断当前运行环境是不是模拟器，用于选**默认**画质档。
 *
 * ## 为什么需要它
 *
 * 4K 银河贴图解码后约 33 MB，模拟器的空间渲染资源池曾被吃到
 * `Usage 1122 MB / Available 2 MB`，随后 `TextureResource.create` 抛 `NO_MEMORY`（KB C30）。
 * 而 2K 只有 8 MB。同一份应用在两个环境里最合适的默认值不同，
 * 但这个差异**不该让玩家去设置页手动改**（大部分时候他们不知道要改）。
 *
 * ## 判定策略：宁可漏判，不要误判
 *
 * | 错误 | 后果 | 严重性 |
 * | --- | --- | --- |
 * | 把真机判成模拟器 | 真机默认 2K，银河细节下降（玩家可手动切回 4K） | **较严重**（动了需求写明的默认） |
 * | 把模拟器判成真机 | 模拟器仍默认 4K，回到现状（撞池子的老问题） | 较轻（不会更差） |
 *
 * 所以只认**强信号**，且全部是"模拟器必然有、真机几乎不可能有"的特征。
 * 判断错了也只是默认值不同 —— 玩家随时能在设置页改，不会是"坏了"。
 *
 * ## 为什么不查 `ro.kernel.qemu`
 *
 * 那需要 `SystemProperties`（隐藏 API）或反射；为了一个默认值去碰隐藏 API
 * 不划算（且 SDK 升级会静默失效）。上表三个信号已经覆盖主流模拟器。
 */
object EmulatorRuntime {

    /**
     * 纯函数：给一组系统特征字符串，判断像不像模拟器。
     *
     * 抽成纯函数是为了能单测 —— 运行时的 [isEmulator] 依赖 `Build`，JVM 单测里是空值。
     *
     * @param hardware `Build.HARDWARE`；模拟器通常是 `goldfish` 或 `ranchu`
     * @param fingerprint `Build.FINGERPRINT`；AOSP 模拟器以 `generic` 开头，或含 `emulator`
     * @param model `Build.MODEL`；Android Studio 模拟器形如 `sdk_gphone64_arm64`
     * @return 命中任一强信号返回 `true`
     */
    fun classify(
        hardware: String,
        fingerprint: String,
        model: String,
    ): Boolean {
        val hardwareLower = hardware.lowercase()
        if (hardwareLower.contains("goldfish") || hardwareLower.contains("ranchu")) return true

        val fingerprintLower = fingerprint.lowercase()
        if (fingerprintLower.startsWith("generic") || fingerprintLower.contains("emulator")) return true

        // `sdk_gphone*` / `sdk_phone*`：Android Studio 模拟器的固定命名前缀
        return model.lowercase().startsWith("sdk_gphone") || model.lowercase().startsWith("sdk_phone")
    }

    /**
     * 当前设备是不是模拟器。
     *
     * `Build` 的字段在极少数定制系统上可能为 null，所以统一兜底成空串
     * （空串不会命中任何信号 → 判为真机 → 用需求默认的 4K，属于安全方向）。
     */
    fun isEmulator(): Boolean =
        classify(
            hardware = Build.HARDWARE.orEmpty(),
            fingerprint = Build.FINGERPRINT.orEmpty(),
            model = Build.MODEL.orEmpty(),
        )
}
