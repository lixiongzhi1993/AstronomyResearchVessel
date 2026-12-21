package com.spacetraveler.musicbox.adapter

import com.spacetraveler.musicbox.CollectedBody
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.universe.SolarSystem

/** 构建工具和收藏库共用的地球身份。随包唱片的 ID 跨构建稳定，供本机播放设置、轨道快照引用。 */
internal object EarthRecord {
    const val ID = "2cfc7bf8-908d-44ae-9ade-65e243b57cd0"
    const val ASSET = "musicbox/earth.jpg"

    /** 使用玩家在太阳系实际收藏到的配方。制片日期固定为 2026-12-16 UTC。 */
    fun descriptor(): BodyDescriptor {
        val system = SolarSystem.SYSTEM
        val index = SolarSystem.EARTH_INDEX
        val target = NearbyCollectTarget(system, NearbyBodyRef.Planet(index), system.planets[index].name)
        val earth = checkNotNull(NearbyCollectSource.descriptorOf(target))
        return earth.copy(identity = earth.identity.copy(collectedAtMs = 1_797_379_200_000L))
    }

    /** 删除唱片后地球仍在库中。兼容指纹口径不同的旧收藏，绝不按玩家备注判断身份。 */
    fun alreadyCollected(bodies: List<CollectedBody>, earth: BodyDescriptor): Boolean =
        bodies.any {
            it.fingerprint == earth.identity.fingerprint || it.recordId == ID ||
                (it.originSystemId == earth.identity.originSystemId &&
                    it.originBodyLabel == earth.identity.originBodyLabel)
        }
}
