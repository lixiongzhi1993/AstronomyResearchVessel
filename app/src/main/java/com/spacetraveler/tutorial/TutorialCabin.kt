package com.spacetraveler.tutorial

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.gaze.GazeResult
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.room.RoomScan
import com.spacetraveler.tablet.CabinFistKeys
import com.spacetraveler.universe.StarCatalog

/** 练习只读取已经转到 content 的采样，不持有正式物品栏和设置的写入能力。 */
internal class TutorialCabin(
    private val keys: CabinFistKeys,
    private val sample: () -> List<HandFrame>,
    val gaze: (HudViewerPose) -> GazeResult,
    val room: () -> RoomScan?,
    val stars: () -> StarCatalog?,
    val reset: () -> Unit,
) {
    fun hands(): List<PracticeHand> {
        val frames = keys.gripFrames(sample())
        return frames.map { frame ->
            PracticeHand(frame.side, frame.grabPointM, frame.wrist?.rotation,
                keys.isFist(frame.side), keys.heldPinchPoint(frame.side, frames))
        }
    }
}
