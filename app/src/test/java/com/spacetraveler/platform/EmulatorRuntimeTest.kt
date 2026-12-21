package com.spacetraveler.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模拟器判定的回归锁。
 *
 * 为什么要有测试：这个判定只影响**默认画质档**（模拟器 2K / 真机 4K），
 * 判错不会崩，但会出错的方向很难被发现 ——
 * 把真机判成模拟器 = 需求写明的"4K 默认"被悄悄改掉；
 * 把模拟器判成真机 = 退回撞资源池的老问题。
 *
 * 所以这里钉的是**"强信号才认"**这条策略：含糊的特征一律判真机（安全方向）。
 */
class EmulatorRuntimeTest {

    @Test
    fun `ranchu 与 goldfish 硬件识别为模拟器`() {
        assertTrue(EmulatorRuntime.classify(hardware = "ranchu", fingerprint = "PICO/increment", model = "PICO 4"))
        assertTrue(EmulatorRuntime.classify(hardware = "goldfish", fingerprint = "PICO/increment", model = "PICO 4"))
        // 有的模拟器会把硬件名写成大驼峰
        assertTrue(EmulatorRuntime.classify(hardware = "RANCHU", fingerprint = "", model = ""))
    }

    @Test
    fun `generic 指纹识别为模拟器`() {
        assertTrue(
            EmulatorRuntime.classify(
                hardware = "unknown",
                fingerprint = "generic/sdk_gphone64_arm64/emu64a:14/UE1A.230829.036/11228840:userdebug/dev-keys",
                model = "sdk_gphone64_arm64",
            ),
        )
    }

    @Test
    fun `含 emulator 的指纹识别为模拟器`() {
        assertTrue(
            EmulatorRuntime.classify(
                hardware = "unknown",
                fingerprint = "Android/emulator_arm64/emulator_arm64:13/TQ3A.230805.001/1:userdebug/test-keys",
                model = "emulator_arm64",
            ),
        )
    }

    @Test
    fun `sdk_gphone 型号识别为模拟器`() {
        assertTrue(EmulatorRuntime.classify(hardware = "unknown", fingerprint = "whatever", model = "sdk_gphone_x86"))
        assertTrue(EmulatorRuntime.classify(hardware = "unknown", fingerprint = "whatever", model = "sdk_phone_arm64"))
    }

    @Test
    fun `PICO 真机的典型特征不识别为模拟器`() {
        // 真机 PICO 4 / Space Pro 的硬件名是 SoC 名，指纹以厂商名开头
        assertFalse(
            EmulatorRuntime.classify(
                hardware = "qcom",
                fingerprint = "PICO/PICO_4/PICO_4:10/QKQ1.200830.002/1:user/release-keys",
                model = "PICO 4",
            ),
        )
        assertFalse(
            EmulatorRuntime.classify(
                hardware = "sparrow",
                fingerprint = "PICO/SpacePro/SpacePro:12/SQ3A.220705.001/1:user/release-keys",
                model = "Space Pro",
            ),
        )
    }

    @Test
    fun `空特征一律判真机`() {
        // Build 字段取不到时兜底成空串：空串不命中任何信号 → 用需求默认的 4K（安全方向）
        assertFalse(EmulatorRuntime.classify(hardware = "", fingerprint = "", model = ""))
    }
}
