package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载具照明灯的**公式锁 + 结构锁**（2026-12-11）。
 *
 * ## 为什么需要锁这些
 *
 * 这盏灯横跨三处、每一处写错都**静默**：
 *
 * 1. `terrainChunk.glsl` 的 `tcShipLampAt` 与 [ShipLamp] 是同一公式的两份实现（着色器读不到
 *    Kotlin 常量）—— 常量或曲线漂了，画面只是"亮一点 / 暗一点"，不会报错；
 * 2. 端口号（`CustomFunction_Default_37/38`）错一位，`setParameter` 照样返回成功，
 *    只会把别的端口写坏（KB 06 §4.0.10）；
 * 3. `.usda` 的 `inputs:Default_N` 与 GLSL 形参**按声明顺序**映射，新增端口必须与
 *    形参顺序同时改，否则整份材质画错。
 *
 * 所以本类盯死三件事：**曲线行为**（纯函数）、**常量镜像**（GLSL ↔ Kotlin）、
 * **端口顺序**（Kotlin ↔ usda ↔ GLSL）。
 */
class ShipLampTest {

    /** 着色器源文件（相对 `app/` 模块根，与其它地形结构锁同一约定）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /** 场景（材质节点图）文件：端口声明顺序的权威。 */
    private val sceneFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Scenes/TerrainChunkScene.usda")

    /** 池子：**唯一**写参数名的地方。 */
    private val poolFile = File("src/main/java/com/spacetraveler/surface/adapter/TerrainMeshPool.kt")

    /** 调试开关：产品默认增益的第二处（第一处是 [ShipLamp.DEFAULT_GAIN]）。 */
    private val switchesFile = File("src/main/java/com/spacetraveler/debug/DebugSwitches.kt")

    private fun source(file: File): String {
        assertTrue("文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 抽一个 `const float` 常量的数值；缺失即失败。 */
    private fun floatConstant(name: String): Double =
        Regex("""const\s+float\s+$name\s*=\s*([-0-9.eE+]+)\s*;""")
            .find(source(shaderFile))
            ?.groupValues
            ?.get(1)
            ?.toDouble()
            ?: error("terrainChunk.glsl 里找不到 float 常量 $name")

    // ─── 一、曲线行为（纯函数）──────────────────────────────────────────────

    @Test
    fun `关灯时照度恒为0`() {
        // 0 / 负数 / NaN 都必须是"关"，否则夜里会凭空多出一层光
        assertEquals(0f, ShipLamp.illuminanceAt(10f, 1f, 0f), 1e-6f)
        assertEquals(0f, ShipLamp.illuminanceAt(10f, 1f, -3f), 1e-6f)
        assertEquals(0f, ShipLamp.illuminanceAt(10f, 1f, Float.NaN), 1e-6f)
    }

    @Test
    fun `衰减在衰减长度处正好一半`() {
        // 1/(1+(d/L)²) 的定义性质：d = L 时恰好 0.5。写成 smoothstep 就没有这条了
        assertEquals(0.5f, ShipLamp.falloffAt(ShipLamp.FALLOFF_M), 1e-6f)
        assertEquals(1f, ShipLamp.falloffAt(0f), 1e-6f)
    }

    @Test
    fun `衰减必须单调递减且远场趋零`() {
        val samples = listOf(0f, 50f, 100f, 300f, 600f, 1200f, 2000f, 5000f)
        val values = samples.map { ShipLamp.falloffAt(it) }
        values.zipWithNext().forEach { (near, far) ->
            assertTrue("衰减必须随距离不增（$near -> $far）", far <= near + 1e-6f)
        }
        // 100 m 高度：落点几乎满亮（0.97），这是"降到 100 m 能看清落点"的判据
        assertTrue("100 m 处必须 >= 0.95（实测落点判据）：${ShipLamp.falloffAt(100f)}",
            ShipLamp.falloffAt(100f) >= 0.95f)
        // 5 km 外的远山不该被船灯点亮
        assertTrue("5 km 处必须 <= 0.02：${ShipLamp.falloffAt(5000f)}", ShipLamp.falloffAt(5000f) <= 0.02f)
    }

    @Test
    fun `朝向系数有下限_背坡不会全黑`() {
        // 法线背对灯（点积 <= 0）时必须留 FACING_FLOOR，否则地形褶皱里出现纯黑死区
        assertEquals(ShipLamp.FACING_FLOOR, ShipLamp.facingAt(-1f), 1e-6f)
        assertEquals(ShipLamp.FACING_FLOOR, ShipLamp.facingAt(0f), 1e-6f)
        assertEquals(1f, ShipLamp.facingAt(1f), 1e-6f)
        // 夹取的兜底：非有限值不能把画面打成 NaN
        assertEquals(ShipLamp.FACING_FLOOR, ShipLamp.facingAt(Float.NaN), 1e-6f)
    }

    @Test
    fun `增益被夹到合法区间`() {
        assertEquals(0f, ShipLamp.clampGain(-1f), 1e-6f)
        assertEquals(ShipLamp.MAX_GAIN, ShipLamp.clampGain(99f), 1e-6f)
        assertEquals(0f, ShipLamp.clampGain(Float.NaN), 1e-6f)
    }

    @Test
    fun `正确朝灯的面比背坡亮`() {
        val front = ShipLamp.illuminanceAt(100f, 1f, ShipLamp.DEFAULT_GAIN)
        val back = ShipLamp.illuminanceAt(100f, -1f, ShipLamp.DEFAULT_GAIN)
        assertTrue("朝灯的面必须更亮（这是能看出起伏的唯一来源）：$front vs $back", front > back)
        // 满增益 + 正对 + 灯心处 = 增益本身（照度不超过增益）
        assertEquals(
            ShipLamp.DEFAULT_GAIN,
            ShipLamp.illuminanceAt(0f, 1f, ShipLamp.DEFAULT_GAIN),
            1e-6f,
        )
    }

    // ─── 二、常量镜像：GLSL ↔ Kotlin ────────────────────────────────────────

    @Test
    fun `glsl里的灯常量必须与Kotlin侧同值`() {
        assertEquals(
            "衰减长度漂了会让「落点满亮」的高度整体挪位",
            ShipLamp.FALLOFF_M.toDouble(),
            floatConstant("TC_SHIP_LAMP_FALLOFF_M"),
            1e-4,
        )
        assertEquals(
            "背坡保底份额漂了会把褶皱画成纯黑死区",
            ShipLamp.FACING_FLOOR.toDouble(),
            floatConstant("TC_SHIP_LAMP_FACING_FLOOR"),
            1e-4,
        )
    }

    @Test
    fun `调试开关的默认增益必须等于产品增益`() {
        val declared = Regex("""var\s+shipLampGain:\s*Float\s*=\s*([0-9.]+)f""")
            .find(source(switchesFile))
            ?.groupValues
            ?.get(1)
            ?.toDouble()
            ?: error("DebugSwitches.kt 里找不到 shipLampGain 的默认值")
        assertEquals(
            "调试开关默认值必须等于 ShipLamp.DEFAULT_GAIN（否则 on / 初始状态是两个亮度）",
            ShipLamp.DEFAULT_GAIN.toDouble(),
            declared,
            1e-6,
        )
    }

    // ─── 三、端口顺序：Kotlin ↔ usda ↔ GLSL ────────────────────────────────

    @Test
    fun `灯的两个端口名必须与usda声明一致`() {
        val pool = source(poolFile)
        assertTrue(
            "池子必须写灯心端口 CustomFunction_Default_37",
            pool.contains("\"CustomFunction_Default_37\""),
        )
        assertTrue(
            "池子必须写增益端口 CustomFunction_Default_38",
            pool.contains("\"CustomFunction_Default_38\""),
        )
        val scene = source(sceneFile)
        assertTrue("usda 必须声明 inputs:Default_37（灯心）", scene.contains("inputs:Default_37"))
        assertTrue("usda 必须声明 inputs:Default_38（增益）", scene.contains("inputs:Default_38"))
        assertTrue(
            "新增两个输入端口后，输出端口必须顺延到 outputs:Default_39（否则节点图接到旧编号）",
            scene.contains("outputs:Default_39"),
        )
        assertTrue(
            "reorder properties 必须同时列出新端口（缺一项编辑器里就会丢线）",
            scene.contains("\"inputs:Default_37\", \"inputs:Default_38\", \"outputs:Default_39\""),
        )
    }

    @Test
    fun `glsl形参必须以灯心与增益结尾`() {
        // 端口按**声明顺序**映射：新增端口只能追加在 `out colorOut` 之前，
        // 插在中间会把后面所有参数整体错位（画面全错、不报错）
        val text = source(shaderFile)
        val matches =
            Regex(
                """vec3\s+lampOffsetFromAnchorBody,\s*float\s+lampGain,\s*out\s+vec3\s+colorOut""",
            ).findAll(text).toList()
        assertEquals("terrainChunk 的形参表里必须正好有一份灯心 + 增益（在 out 之前）", 1, matches.size)
    }

    @Test
    fun `灯必须加在照度上且与自阴影无关`() {
        val text = source(shaderFile)
        assertTrue(
            "灯必须与直射项**并列**加进 lightFactor（乘进去会被山影掐掉）",
            Regex("""float\s+lightFactor\s*=\s*ambient\s*\+\s*TC_DIFFUSE\s*\*\s*lambert\s*\*\s*terrainShadow\s*\*\s*reliefShadow\s*\+\s*shipLamp""")
                .containsMatchIn(text),
        )
        assertTrue(
            "关灯必须早退（gain <= 0 一次指令都不付，顶点色路径也不该有亮度差）",
            Regex("""if\s*\(gain\s*<=\s*0\.0001\)\s*return\s+0\.0;""").containsMatchIn(text),
        )
        assertTrue(
            "灯心到片元的距离必须用 `lampOffsetFromAnchorBody - fragPos`（与眼睛偏移同一框）",
            Regex("""vec3\s+toLamp\s*=\s*lampOffsetFromAnchorBody\s*-\s*fragPos;""").containsMatchIn(text),
        )
    }
}
