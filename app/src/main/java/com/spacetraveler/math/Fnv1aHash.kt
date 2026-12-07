package com.spacetraveler.math

/**
 * FNV-1a 64 位哈希：把字符串变成稳定、可复现的种子。
 *
 * ## 为什么在 `math` 而不是某个领域包
 *
 * 它被至少六个领域包用（`universe` 的星系 / 系体种子、`celestial` 的地形与环、
 * `surface` 的地貌、`warp` 的落点、`navigation` 的卫星方位、`porthole` 的星层、`starmap` 的点云）。
 * 放在其中任何一包里，其余包都得反向依赖那一包 —— 这正是 ADR-0025 记录的
 * `universe ↔ surface` 环回潮的一半原因（另一半是 `SunAngularSize`）。
 * 它是纯函数、零领域知识，唯一正确的归属是 `math`。
 *
 * ## 为什么不用 `String.hashCode()`
 *
 * 它是 32 位、历史上跨平台实现不保证一致，且对短字符串分布很差
 * （`"S1"` / `"S2"` 只差最后一位，低位雪崩弱）。
 *
 * ## 注意：高位雪崩也弱
 *
 * FNV-1a 的强度在低位；把结果当 `[0,1)` 均匀数用时必须取高位
 * （`(hash ushr 11) / 2^53`），不要 `% n` 或取低位。已有调用点因此踩过坑，
 * 见 `SystemSkyFromCruise` 的卫星方位注释。
 *
 * @param text 输入串（空串返回初始值，不是 0）
 * @return 64 位哈希
 */
fun fnv1a64(text: String): Long {
    var hash = FNV_OFFSET_BASIS
    text.forEach { char ->
        hash = hash xor char.code.toLong()
        hash *= FNV_PRIME
    }
    return hash
}

/** FNV-1a 的 64 位初始值（标准常数 0xcbf29ce484222325）。 */
internal const val FNV_OFFSET_BASIS = -0x340d631b7bdddcdbL

/** FNV-1a 的 64 位乘数（标准常数 0x100000001b3）。 */
internal const val FNV_PRIME = 0x100000001b3L
