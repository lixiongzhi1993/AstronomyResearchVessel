package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.LocationChain
import com.spacetraveler.universe.WarpTargetKind

/** 输入为唤醒后的完整问句。方向使用舱室坐标，距离从船位算到天体中心。 */
data class SkyQuestion(val mode: Mode, val planetOnly: Boolean = false) {
    enum class Mode { HERE, GALAXY, SYSTEM, NEAREST, FRONT, BACK, LEFT, RIGHT }

    data class Body(val name: String, val kind: WarpTargetKind, val direction: Vec3, val distanceAu: Double)
    data class Result(val name: String, val kind: String, val hierarchy: String, val clip: String)

    fun resolve(chain: LocationChain, forward: Vec3, bodies: () -> List<Body>): Result? {
        // HUD 使用英文星表名，中文离线资料和官方目录以中文名检索。
        val system = chain.planetarySystemName?.let { if (it == "Sol") "太阳系" else it }
        val galaxy = chain.galaxyName?.let { if (it == "Milky Way") "银河系" else it }
        val path = listOfNotNull(chain.clusterName, galaxy, system).joinToString(" / ")
        when (mode) {
            Mode.HERE -> return (system ?: galaxy ?: chain.clusterName)?.let {
                Result(it, if (system != null) "恒星系" else if (galaxy != null) "星系" else "星系团", path, "chatlocation")
            }
            Mode.GALAXY -> return galaxy?.let { Result(it, "星系", listOfNotNull(chain.clusterName, galaxy).joinToString(" / "), "chatgalaxy") }
            Mode.SYSTEM -> return system?.let { Result(it, "恒星系", path, "chatlocation") }
            else -> Unit
        }
        val candidates = bodies().filter {
            it.distanceAu.isFinite() && it.distanceAu > 0 && it.kind.isCelestialBody &&
                (!planetOnly || it.kind == WarpTargetKind.PLANET)
        }
        val nearest = mode == Mode.NEAREST
        val match = if (nearest) candidates.minByOrNull { it.distanceAu } else {
            val axis = when (mode) {
                Mode.FRONT -> forward.normalized()
                Mode.BACK -> forward.normalized() * -1f
                Mode.RIGHT -> Vec3.cross(forward, Vec3.UP).normalized()
                Mode.LEFT -> Vec3.cross(Vec3.UP, forward).normalized()
                else -> return null
            }
            // 半角 45°，同角度时选近处。
            candidates.map { it to Vec3.dot(axis, it.direction.normalized()) }
                .filter { it.second > 0.70710678f }
                .maxWithOrNull(compareBy<Pair<Body, Float>> { it.second }.thenByDescending { it.first.distanceAu })?.first
        } ?: return null
        return Result(match.name, match.kind.label, path,
            if (nearest) "chatnearest" else "chatdirection")
    }

    companion object {
        private val opening = Regex("^(?:能不能告诉我|可以告诉我|你知道|请问|请告诉我|告诉我|帮我看看|我想知道|能告诉我|看看)?(?:现在|当前|目前)?(?:我们|咱们|我|飞船)?(?:现在|当前|目前)?")
        private val place = Regex("(?:在|位于|到)(?:哪|哪儿|哪里|什么地方|什么位置)|(?:这儿|这里|这是|这里是|这是在)(?:哪儿|哪里|什么地方)|位置")
        private val galaxy = Regex("(?:所处的|所在的|这里|这儿|这)?(?:是|在|位于|属于|处于)?(?:哪一?个|什么)(星系|恒星系|行星系)")
        private const val BODY = "(?:天体|行星|星球|星体|星星)"
        private const val WHICH = "(?:什么|哪一?[个颗]|哪)"
        private val nearest = Regex("(?:(?:距离|离|距)(?:我们|咱们|我|飞船|这里|这儿)?)?最近的?(?:$BODY(?:是$WHICH$BODY?)?|是$WHICH$BODY)|$WHICH$BODY(?:距离|离|距)(?:我们|我|飞船)?最近")
        private val direction = Regex("的?正?([前后左右])(?:面|方|边|侧|头)?的?(?:这颗|那颗|这个|那个)?(?:有|是)?(?:$WHICH$BODY?|$BODY(?:是$WHICH$BODY?)?)")

        fun parse(body: String): SkyQuestion? {
            val text = body.replaceFirst(opening, "")
                .replace("所处的位置", "位置").replace("身处", "在").replace("飞到哪", "到哪")
                .replace("咱们", "我们").replace("正对着的", "前方的").replace("面前", "前方")
                .replace("眼前", "前方").replace("身后", "后方").replace("附近最近", "最近")
                .replace("在哪个位置", "在哪里").trimEnd('呀', '呢', '啊', '啦', '了', '吗')
            if (place.matches(text)) return SkyQuestion(Mode.HERE)
            galaxy.matchEntire(text)?.let {
                return SkyQuestion(if (it.groupValues[1] == "星系") Mode.GALAXY else Mode.SYSTEM)
            }
            val mode = if (nearest.matches(text)) Mode.NEAREST else {
                when (direction.matchEntire(text)?.groupValues?.get(1)) {
                    "前" -> Mode.FRONT
                    "后" -> Mode.BACK
                    "左" -> Mode.LEFT
                    "右" -> Mode.RIGHT
                    else -> return null
                }
            }
            return SkyQuestion(mode, text.contains("行星"))
        }
    }
}
