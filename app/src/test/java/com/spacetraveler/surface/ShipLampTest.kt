package com.spacetraveler.surface

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载具照明灯的**公式锁 + 结构锁**（2026-12-11；2026-12-13 随 V3 CDLOD 换口径）。
 *
 * ## 为什么需要锁这些
 *
 * 这盏灯横跨三处、每一处写错都**静默**：
 *
 * 1. `cdlodVertex.glsl` 的 `cdShipLampAt` 与 [ShipLamp] 是同一公式的两份实现（着色器读不到
 *    Kotlin 常量）—— 常量或曲线漂了，画面只是"亮一点 / 暗一点"，不会报错；
 * 2. 端口号（`CustomFunction_Default_8/14`）错一位，`setParameter` 照样返回成功，
 *    只会把别的端口写坏（KB 06 §4.0.10）；
 * 3. `.usda` 的 `inputs:Default_N` 与 GLSL 形参**按声明顺序**映射，新增端口必须与
 *    形参顺序同时改，否则整份材质画错。
 *
 * 所以本类盯死三件事：**曲线行为**（纯函数）、**常量镜像**（GLSL ↔ Kotlin）、
 * **端口顺序**（Kotlin ↔ usda ↔ GLSL）。
 *
 * ## V2 → V3 口径变化（2026-12-13）
 *
 * V2 的灯挂在 `terrainChunk.glsl`（T3 片元着色器）+ `TerrainMeshPool.kt`（端口 37/38）；
 * V3 单一树 CDLOD 的灯挂在 `cdlodVertex.glsl`（顶点+片元两分支）+ `CdlodSurfaceRig.kt`
 * （端口 8=灯心 cameraBody / 14=增益 lampGain），灯增益固定写 `ShipLamp.DEFAULT_GAIN`，
 * 不再有 `DebugSwitches.shipLampGain` 调试覆盖。
 */
class ShipLampTest {

    /** 着色器源文件（相对 `app/` 模块根，与其它地形结构锁同一约定）。 */
    private val shaderFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/cdlodVertex.glsl")

    /** 场景（材质节点图）文件：端口声明顺序的权威。 */
    private val sceneFile =
        File("../editor-asset/src/main/res3d/probe/Sources/Scenes/CdlodVertexScene.usda")

    /** 唯一写参数名的地方（V3 CDLOD rig）。 */
    private val rigFile = File("src/main/java/com/spacetraveler/surface/cdlod/adapter/CdlodSurfaceRig.kt")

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
            ?: error("cdlodVertex.glsl 里找不到 float 常量 $name")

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
            floatConstant("CD_SHIP_LAMP_FALLOFF_M"),
            1e-4,
        )
        assertEquals(
            "背坡保底份额漂了会把褶皱画成纯黑死区",
            ShipLamp.FACING_FLOOR.toDouble(),
            floatConstant("CD_SHIP_LAMP_FACING_FLOOR"),
            1e-4,
        )
    }

    @Test
    fun `cdlod写的是产品默认增益_不是硬编码`() {
        val rig = source(rigFile)
        assertTrue(
            "灯增益必须写 `ShipLamp.DEFAULT_GAIN`（不是硬编码数字，否则改常量会漏一处）",
            Regex("""setParameter\(PARAM_LAMP_GAIN,\s*ShipLamp\.DEFAULT_GAIN\)""").containsMatchIn(rig),
        )
    }

    // ─── 三、端口顺序：Kotlin ↔ usda ↔ GLSL ────────────────────────────────

    @Test
    fun `灯的灯心与增益端口必须与usda声明一致`() {
        val rig = source(rigFile)
        // 灯心 = cameraBody（船体位置），不是独立参数；增益是独立端口。
        assertTrue("rig 必须写灯心端口 CustomFunction_Default_8", rig.contains("\"CustomFunction_Default_8\""))
        assertTrue("rig 必须写增益端口 CustomFunction_Default_14", rig.contains("\"CustomFunction_Default_14\""))
        val scene = source(sceneFile)
        assertTrue("usda 必须声明 inputs:Default_8（灯心 = cameraBody）", scene.contains("inputs:Default_8"))
        assertTrue("usda 必须声明 inputs:Default_14（增益）", scene.contains("inputs:Default_14"))
        assertTrue(
            "reorder properties 必须同时列出灯心端口（缺一项编辑器里就会丢线）",
            Regex("""reorder\s+properties\s*=\s*\[[^\]]*"inputs:Default_8"[^\]]*\]""").containsMatchIn(scene),
        )
        assertTrue(
            "reorder properties 必须同时列出增益端口（缺一项编辑器里就会丢线）",
            Regex("""reorder\s+properties\s*=\s*\[[^\]]*"inputs:Default_14"[^\]]*\]""").containsMatchIn(scene),
        )
    }

    @Test
    fun `glsl形参的灯心与增益必须紧邻法线之前`() {
        // 端口按**声明顺序**映射：灯心（cameraBody）与增益（lampGain）必须排在 worldNormal 之前，
        // 顺序漂了会把后面所有参数整体错位（画面全错、不报错）。
        val text = source(shaderFile)
        val matches =
            Regex(
                """vec3\s+cameraBody,\s*float\s+radiusM,\s*vec3\s+sunDir,\s*float\s+bodySeed,\s*float\s+hasWater,\s*float\s+hasAtmosphere,\s*float\s+lampGain,\s*vec3\s+worldNormal,""",
            ).findAll(text).toList()
        assertEquals("cdlodVertex 的形参表里必须正好一份灯心 + 增益（在 worldNormal 之前）", 1, matches.size)
    }

    @Test
    fun `灯必须加在照度上且与自阴影无关`() {
        val text = source(shaderFile)
        assertTrue(
            "灯必须与直射项**并列**加进 litColor（乘进去会被山影掐掉）",
            Regex("""litColor\s*=\s*albedo\s*\*\s*\(ambient\s*\+\s*CD_DIFFUSE\s*\*\s*ndl\s*\+\s*shipLamp\)""")
                .containsMatchIn(text),
        )
        assertTrue(
            "关灯必须早退（gain <= 0.0001 一次指令都不付，顶点分支也不该有亮度差）",
            Regex("""if\s*\(gain\s*<=\s*0\.0001\)\s*return\s+0\.0;""").containsMatchIn(text),
        )
        assertTrue(
            "灯心到片元的距离必须用 `lampPos - fragPos`（与眼睛偏移同一框）",
            Regex("""vec3\s+toLamp\s*=\s*lampPos\s*-\s*fragPos;""").containsMatchIn(text),
        )
    }
}
