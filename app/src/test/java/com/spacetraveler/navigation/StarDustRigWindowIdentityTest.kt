package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逐窗星尘状态必须**按窗 id 对齐**，不能按列表下标（BUG-0053）。
 *
 * ## 为什么要单独锁这一件事
 *
 * `StarDustRig` 的逐窗状态（`secondsSinceBake` / `bakeForced` / `bakeCountsByWindow`）
 * 存在按下标索引的数组里。只要"下标 i 一直对应同一扇窗"这条隐含前提破了，
 * 状态就会串窗，而**画面不会立刻坏** —— 表现是"某扇窗的星尘节拍明显不对、遥测数字对不上"，
 * 极难定位到"删了一扇窗"这个动作上。
 *
 * 破前提的路径有两条，都真实存在：
 *
 * 1. 删掉一扇窗 ⇒ `skyRigs` 里它后面的所有窗下标减一；
 * 2. 把窗拖到另一面墙 ⇒ 组合根 `skyRigs.remove(rig)` 之后再 `add`，窗跑到列表末尾。
 *
 * ## 断言口径
 *
 * 用**累计烘焙次数**当证据：它跟着窗走才对。
 * 为了让"串窗"必然可观测，先让其中一扇窗休眠一段时间 —— 它的次数会明显落后于活跃窗。
 * 于是"按 id 对齐"与"按下标前缀复制"给出**不同的**数字，测试才有杀伤力。
 */
class StarDustRigWindowIdentityTest {

    private val frameSeconds = 1f / 60f

    /** 巡航速度（km/s，船体）：足以越过烘焙的活动度门限。 */
    private val forwardFull = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)

    /** 下一扇墙窗的 id；`1..3` 分别对应前 / 后 / 左窗。 */
    private var nextWindowId = 1L

    private fun wallWindow(center: Vec3, rightAxis: Vec3, upAxis: Vec3, normalAxis: Vec3) =
        StarDustWindowFrame(
            windowId = nextWindowId++,
            centerStageM = center,
            rightAxis = rightAxis,
            upAxis = upAxis,
            outwardAxis = normalAxis * -1f,
            rotation = FlightQuat.quatFromBasis(rightAxis, upAxis, normalAxis),
            apertureHalfWidthM = 0.3f,
            apertureHalfHeightM = 0.3f,
        )

    /** 三扇窗（id = 1 前、2 后、3 左）。 */
    private fun threeWindows(): List<StarDustWindowFrame> =
        listOf(
            wallWindow(Vec3(0f, 1.4f, -2.4f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f)),
            wallWindow(Vec3(0f, 1.4f, 2.4f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, -1f)),
            wallWindow(Vec3(-2.4f, 1.4f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f)),
        )

    private fun StarDustRig.step(
        windows: List<StarDustWindowFrame>,
        dormantWindowFlags: List<Boolean> = emptyList(),
    ) {
        advance(
            frameSeconds,
            forwardFull,
            Vec3.ZERO,
            FlightQuat.IDENTITY,
            Vec3.ZERO,
            Vec3.ZERO,
            windows,
            dormantWindowFlags = dormantWindowFlags,
        )
    }

    @Test
    fun `删窗后烘焙计数跟着窗走而不是留在下标上`() {
        val rig = StarDustRig()
        val windows = threeWindows()
        // 先让三扇窗都烘起来（轮转，每帧最多一扇）
        repeat(120) {
            rig.step(windows)
            rig.takeBake()
        }
        // 让左窗（id=3）休眠一段时间：它的累计次数会明显落后
        repeat(90) {
            rig.step(windows, dormantWindowFlags = listOf(false, false, true))
            rig.takeBake()
        }
        val frontBefore = rig.bakeCountOf(0)
        val backBefore = rig.bakeCountOf(1)
        val leftBefore = rig.bakeCountOf(2)
        assertTrue("前窗必须有烘焙，实际 $frontBefore", frontBefore > 0)
        assertTrue(
            "休眠过的左窗次数必须明显少于活跃窗（否则本测试证明不了串窗）：左=$leftBefore 后=$backBefore",
            leftBefore < backBefore,
        )

        // 删掉中间那扇（后窗 id=2）：左窗的下标从 2 变成 1
        val remaining = listOf(windows[0], windows[2])
        rig.step(remaining)

        assertEquals("前窗仍在下标 0，计数不能变", frontBefore, rig.bakeCountOf(0))
        assertEquals(
            "左窗跟着窗走：下标 1 必须是左窗自己的计数，而不是被删掉的后窗的",
            leftBefore,
            rig.bakeCountOf(1),
        )
    }

    @Test
    fun `新窗从零开始不继承它顶替的那个下标的状态`() {
        val rig = StarDustRig()
        val windows = threeWindows()
        repeat(120) {
            rig.step(windows)
            rig.takeBake()
        }
        val leftCount = rig.bakeCountOf(2)
        assertTrue("左窗必须有烘焙，实际 $leftCount", leftCount > 0)

        // 左窗被删、同时新加一扇窗填在同一个下标 2（窗数不变）：
        // 旧实现只在"窗数变了"时对齐，这种情况下会直接早退 ⇒ 新窗**继承**左窗的计数与时钟。
        val replacement = wallWindow(Vec3(2.4f, 1.4f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f), Vec3(-1f, 0f, 0f))
        rig.step(listOf(windows[0], windows[1], replacement))

        assertEquals("新窗的累计次数必须从 0 起（不能继承同下标的那扇窗）", 0L, rig.bakeCountOf(2))
        assertTrue(
            "新窗必须立刻标脏：否则要等一个轮转周期才有几何（吸附后窗内是空的）",
            rig.hasForcedBakePending(),
        )
        assertEquals("窗数必须仍是 3", 3, rig.windowCount)
    }

    @Test
    fun `窗集合与顺序都没变时不重置任何逐窗状态`() {
        val rig = StarDustRig()
        val windows = threeWindows()
        repeat(120) {
            rig.step(windows)
            rig.takeBake()
        }
        val before = List(3) { rig.bakeCountOf(it) }
        // 同一批窗、同一顺序：只是再推进一帧（常态路径，每帧都会走）
        rig.step(windows)
        assertEquals(
            "顺序没变就不该动逐窗状态（这一帧还没烘，计数必须一模一样）",
            before,
            List(3) { rig.bakeCountOf(it) },
        )
    }
}
