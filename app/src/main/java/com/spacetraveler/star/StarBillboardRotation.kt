package com.spacetraveler.star

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** 在天球中确定盘面上方，再整体转回 Stage。只在 Stage 对齐法线会丢掉飞船滚转。 */
internal fun starBillboardRotation(skyToStage: FlightQuat, normalStage: Vec3): FlightQuat {
    val normalSky = skyToStage.conjugate().rotate(normalStage)
    // facing 将局部 -Z 对准前方，恒星网格朝眼睛的一面是 +Z。
    return skyToStage * FlightQuat.facing(-normalSky)
}
