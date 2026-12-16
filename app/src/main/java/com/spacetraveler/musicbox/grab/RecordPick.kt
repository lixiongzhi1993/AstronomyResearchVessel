package com.spacetraveler.musicbox.grab

import com.spacetraveler.gesture.GestureKind
import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.CollectRules

/**
 * 唱片机里「手指点选某颗缩略唱片」的命中判定（纯函数）。
 *
 * ## 为什么单独抽出来
 *
 * 需求 B-1 #6 原话是「玩家手指点击选中此天体 → 放大到 20 cm」。这条判定要同时吃
 * 三个会随实现漂的量：天体在环上的实时位置、档位直径、判定点的选取口径
 * （手部追踪给的是**握持腔**，比指尖靠前 4–6 cm）。写在适配层里就没法脱离设备验，
 * 而"点了没反应"在模拟器上极难取证（缩略球 3 cm、点选半径 4–6 cm、球还在动）。
 *
 * 抽成纯函数之后可以逐条断言：命中最近的、不选被排除的那颗、半径下限、边界相等算命中。
 */
object RecordPick {
    private val selectable = setOf(GestureKind.GRAB, GestureKind.PINCH)
    private val moveOnly = setOf(GestureKind.GRAB)

    /** 特殊天体只响应握拳搬移，不参与捏合选片。 */
    fun acceptedGestures(bodyClass: String): Set<GestureKind> =
        if (CollectRules.canMakeRecord(bodyClass)) selectable else moveOnly

    /**
     * 找出判定点落在哪些唱片的命中球里，取**最近**的一颗。
     *
     * 用"最近"而不是"先遍历到的那颗"：内侧轨道相邻两槽在相位接近时可能同时在半径内，
     * 取最近的才符合玩家"我点的是离我手近的那颗"的直觉。
     *
     * @param targetM 判定点（米，内容空间；手部追踪给的握持腔中心）
     * @param centers 唱片 id → 球心（米，内容空间）
     * @param hitRadiusOf 唱片 id → 这一帧的命中半径（米）；返回负数视为不可点
     * @param excludeId 要排除的唱片（当前焦点那颗，不会再被点选）
     * @return 命中且最近的唱片 id；没有命中返回 `null`
     */
    fun nearest(
        targetM: Vec3,
        centers: Map<String, Vec3>,
        hitRadiusOf: (String) -> Float,
        excludeId: String? = null,
    ): String? {
        var bestId: String? = null
        var bestDistance = Float.MAX_VALUE
        centers.forEach { (recordId, centerM) ->
            if (recordId == excludeId) return@forEach
            val radius = hitRadiusOf(recordId)
            if (radius < 0f) return@forEach
            val distance = targetM.distanceTo(centerM)
            // 边界相等算命中：球面上的那一点本来就在"够得着"的范围里
            if (distance <= radius && distance < bestDistance) {
                bestDistance = distance
                bestId = recordId
            }
        }
        return bestId
    }

    /**
     * 一颗唱片的命中半径（米）。
     *
     * @param thumbnailDiameterM 该唱片缩略状态下的直径（米，档位值）
     * @param marginM 在半径外再放宽的余量（米），覆盖"判定点到指尖"的偏移
     * @param minimumM 下限（米）：档位再小也要点得到
     */
    fun hitRadiusM(thumbnailDiameterM: Float, marginM: Float, minimumM: Float): Float {
        val radius = thumbnailDiameterM * 0.5f + marginM
        return if (radius < minimumM) minimumM else radius
    }
}
