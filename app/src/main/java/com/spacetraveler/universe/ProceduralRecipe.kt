package com.spacetraveler.universe

import com.spacetraveler.math.fnv1a64

/**
 * 程序化宇宙的**配方版本**：同一套「配方」生成出来的是同一个宇宙。
 *
 * ## 为什么需要它
 *
 * 本项目**不存 seed**（见施工图 §5.7）：星系团 → 星系 → 行星系的种子都是
 * `SplitMix64(fnv1a64("<父 id>/<前缀><下标>"))`，即**实体 id 的纯函数**。
 * 存 seed 既是冗余，又会在"算法改了、存档里还是旧 seed"时产生比不存更糟的结果。
 *
 * 真正会变、也真正会让同 id 换脸的是**配方本身**（密度常数、偏移公式、哈希）。
 * 所以记录的是 `(entityId, PROCEDURAL_RECIPE_VERSION)`：id 指到哪一颗，版本指到哪一套算法。
 * 望远镜的读数（施工图 S5）只显示这两项，不落盘。
 *
 * ## 什么时候必须 +1（缺一不可判）
 *
 * - 改 [ProceduralUniverse.SYSTEMS_PER_GALAXY] / [ProceduralUniverse.GALAXIES_PER_CLUSTER] /
 *   [ProceduralUniverse.CLUSTER_MEMBER_ANGULAR_RADIUS_DEG] /
 *   [ProceduralUniverse.GALAXY_MEMBER_ANGULAR_RADIUS_DEG] /
 *   [ProceduralUniverse.MEMBER_DISTANCE_SPREAD]
 * - 改任何 `fnv1a64` 的输入串拼法（`"${id}/g$index"`、`"${id}/s$index"` 这类）
 * - 换 `SplitMix64` / `fnv1a64` 的实现，或改生成器公式
 *
 * ## 什么时候**不必** +1
 *
 * 纯追加式扩容：`systemsOf(galaxy, count)` 的**默认值不动**，前 N 项逐字段不变
 * （望远镜展开 64 个成员就是这一类 —— 老目标表的 5 个成员一个都没动）。
 *
 * 判据一句话：**改完之后，同 id 生成出来的东西会不会变？会，就 +1。**
 */
// v2 新增固定的行星外观路径与分型，原有星体位置和地形种子不变。
const val PROCEDURAL_RECIPE_VERSION: Int = 2
