package com.spacetraveler.predev.sky.flight

import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.max

/**
 * 交互演示窗口：键盘飞行 + 实时切换策略对比。
 *
 * ## 操作
 *
 * | 键 | 作用 |
 * | --- | --- |
 * | `W` / `S` | 油门加速 / 减速 |
 * | `A` / `D` | 偏航 |
 * | `↑` / `↓` | 俯仰 |
 * | `Q` / `E` | 滚转 |
 * | `1` / `2` / `3` | 物理连续 / 闪光换天 / 硬切 |
 * | `T` | 跳到边界前 2%（快速看切换） |
 * | `R` | 重置 |
 * | `Space` | 暂停 |
 * | `F` | 自动前进开关 |
 * | `H` | HUD 开关 |
 *
 * ## 为什么不放在 Swing 的 EDT 里渲染
 *
 * 一帧纯 CPU 渲染要 10–30 ms，放在 EDT 会让按键与窗口重绘都卡住。
 * 这里用一个渲染线程产出 `BufferedImage`，EDT 只负责把最后一帧画到面板上。
 */
object FlightDemoApp {

    /**
     * 打开窗口并开始循环；会在当前线程阻塞，直到窗口关闭。
     *
     * @param seed 星场种子
     * @param initialMode 初始切换策略
     * @param galaxySky 已烘焙的星系弥散天
     * @param voidSky 已烘焙的虚空弥散天
     * @param internalWidth 内部渲染宽（窗口可缩放，像素预算不变）
     * @param internalHeight 内部渲染高
     * @param verticalFovDegrees 垂直视场
     * @param starRangeLightYears 星点视程（光年）；交互窗口默认比离线短，保证帧率
     * @param approach 飞行路线：走廊（穿越多颗星系）或"飞出银河"
     */
    fun launch(
        seed: Long,
        initialMode: SkyTransitionMode,
        galaxySky: BakedCube,
        voidSky: BakedCube,
        internalWidth: Int,
        internalHeight: Int,
        verticalFovDegrees: Double,
        starRangeLightYears: Double = 320.0,
        worldGalaxyGain: Double = 1.2,
        approach: FlightApproach = FlightApproach.leaveGalaxy(),
    ) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("当前环境没有图形界面，不能打开 flight-demo；请用 flight-frames 出图。")
            return
        }
        val renderOptions = FlightRenderOptions(
            widthPixels = internalWidth,
            heightPixels = internalHeight,
            verticalFovDegrees = verticalFovDegrees,
            starRangeLightYears = starRangeLightYears,
            worldGalaxyGain = worldGalaxyGain,
        )
        val renderer = FlightRenderer(
            galaxySky = galaxySky,
            voidSky = voidSky,
            seed = seed,
            options = renderOptions,
            corridorScene = approach.corridorScene,
        )
        val simulation = FlightSimulation(
            seed = seed,
            initialMode = initialMode,
            corridor = approach.corridorScene?.corridor,
            cruiseSpeedLightYearsPerSecond = approach.cruiseSpeedLightYearsPerSecond,
            startCamera = approach.startCamera,
        )
        val panel = DemoPanel()
        val controls = FlightControls()

        val frame = JFrame("SpaceTraveler · 星辰倒退与天空球切换 demo")
        frame.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
        frame.contentPane.add(panel)
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        panel.requestFocusInWindow()

        panel.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(event: KeyEvent) {
                when (event.keyCode) {
                    KeyEvent.VK_W -> controls.throttleUp = true
                    KeyEvent.VK_S -> controls.throttleDown = true
                    KeyEvent.VK_A -> controls.yawLeft = true
                    KeyEvent.VK_D -> controls.yawRight = true
                    KeyEvent.VK_UP -> controls.pitchUp = true
                    KeyEvent.VK_DOWN -> controls.pitchDown = true
                    KeyEvent.VK_Q -> controls.rollLeft = true
                    KeyEvent.VK_E -> controls.rollRight = true
                    KeyEvent.VK_SPACE -> controls.paused = !controls.paused
                    KeyEvent.VK_F -> controls.autoForward = !controls.autoForward
                    KeyEvent.VK_H -> controls.showHud = !controls.showHud
                    KeyEvent.VK_R -> simulation.reset()
                    KeyEvent.VK_T -> simulation.jumpBeforeNextGalaxy()
                    KeyEvent.VK_1 -> simulation.setMode(SkyTransitionMode.PHYSICAL)
                    KeyEvent.VK_2 -> simulation.setMode(SkyTransitionMode.COVER_FLASH)
                    KeyEvent.VK_3 -> simulation.setMode(SkyTransitionMode.HARD_CUT)
                }
            }

            override fun keyReleased(event: KeyEvent) {
                when (event.keyCode) {
                    KeyEvent.VK_W -> controls.throttleUp = false
                    KeyEvent.VK_S -> controls.throttleDown = false
                    KeyEvent.VK_A -> controls.yawLeft = false
                    KeyEvent.VK_D -> controls.yawRight = false
                    KeyEvent.VK_UP -> controls.pitchUp = false
                    KeyEvent.VK_DOWN -> controls.pitchDown = false
                    KeyEvent.VK_Q -> controls.rollLeft = false
                    KeyEvent.VK_E -> controls.rollRight = false
                }
            }
        })
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(event: WindowEvent) {
                controls.running = false
            }
        })

        val renderThread = Thread({
            var lastNanos = System.nanoTime()
            var lastHudUpdateNanos = 0L
            var displayedFps = 0.0
            while (controls.running) {
                val now = System.nanoTime()
                val deltaSeconds = ((now - lastNanos) / 1e9).coerceIn(0.0, 0.1)
                lastNanos = now
                val throttle = when {
                    controls.throttleUp -> 1.8
                    controls.throttleDown -> 0.35
                    else -> 1.0
                }
                if (!controls.paused) {
                    simulation.advance(
                        deltaSeconds = deltaSeconds,
                        throttle = throttle,
                        yawRateDegreesPerSecond = if (controls.yawLeft) -26.0 else if (controls.yawRight) 26.0 else 0.0,
                        pitchRateDegreesPerSecond = if (controls.pitchUp) 20.0 else if (controls.pitchDown) -20.0 else 0.0,
                        rollRateDegreesPerSecond = if (controls.rollLeft) -38.0 else if (controls.rollRight) 38.0 else 0.0,
                        autoForward = controls.autoForward,
                    )
                }
                val tick = simulation.lastTick
                val result = renderer.render(
                    FlightRenderState(
                        camera = simulation.camera,
                        previousCamera = if (controls.paused) simulation.camera else simulation.previousCamera,
                        tick = tick,
                        speedLightYearsPerSecond = if (controls.paused) 0.0 else simulation.speedLightYearsPerSecond,
                        deck = simulation.deckTick,
                    ),
                )
                val image = result.buffer.toBufferedImage()
                if (controls.showHud) {
                    drawHud(
                        image,
                        simulation = simulation,
                        tick = tick,
                        starCount = result.starCount,
                        streakCount = result.streakCount,
                        meanStreakLengthPixels = result.meanStreakLengthPixels,
                        worldGalaxyCount = result.worldGalaxyCount,
                        displayedFps = displayedFps,
                        autoForward = controls.autoForward,
                        paused = controls.paused,
                    )
                }
                panel.submit(image)
                if (now - lastHudUpdateNanos > 500_000_000L) {
                    displayedFps = 1.0 / deltaSeconds.coerceAtLeast(1e-6)
                    lastHudUpdateNanos = now
                }
                val frameNanos = System.nanoTime() - now
                val sleepNanos = TARGET_FRAME_NANOS - frameNanos
                if (sleepNanos > 0) {
                    Thread.sleep(sleepNanos / 1_000_000L, (sleepNanos % 1_000_000L).toInt())
                }
            }
        }, "flight-demo-render")
        renderThread.isDaemon = true
        renderThread.start()
    }

    /** 键盘状态；渲染线程只读，EDT 只写，布尔读写本身是原子的。 */
    private class FlightControls {
        @Volatile var running: Boolean = true
        @Volatile var throttleUp: Boolean = false
        @Volatile var throttleDown: Boolean = false
        @Volatile var yawLeft: Boolean = false
        @Volatile var yawRight: Boolean = false
        @Volatile var pitchUp: Boolean = false
        @Volatile var pitchDown: Boolean = false
        @Volatile var rollLeft: Boolean = false
        @Volatile var rollRight: Boolean = false
        @Volatile var paused: Boolean = false
        @Volatile var autoForward: Boolean = true
        @Volatile var showHud: Boolean = true
    }

    /** 只负责把最后一帧等比画到面板上；不做任何渲染。 */
    private class DemoPanel : JPanel() {
        @Volatile private var frameImage: BufferedImage? = null

        init {
            isFocusable = true
            background = Color.BLACK
            preferredSize = Dimension(1280, 720)
        }

        fun submit(image: BufferedImage) {
            frameImage = image
            SwingUtilities.invokeLater { repaint() }
        }

        override fun paintComponent(graphics: Graphics) {
            super.paintComponent(graphics)
            val image = frameImage ?: return
            val g = graphics as Graphics2D
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            val scale = minOf(width.toDouble() / image.width, height.toDouble() / image.height)
            val drawWidth = max(1, (image.width * scale).toInt())
            val drawHeight = max(1, (image.height * scale).toInt())
            val x = (width - drawWidth) / 2
            val y = (height - drawHeight) / 2
            g.drawImage(image, x, y, drawWidth, drawHeight, null)
        }
    }

    /** 左上角状态 + 底部操作提示。 */
    private fun drawHud(
        image: BufferedImage,
        simulation: FlightSimulation,
        tick: SkyTransitionTick,
        starCount: Int,
        streakCount: Int,
        meanStreakLengthPixels: Double,
        worldGalaxyCount: Int,
        displayedFps: Double,
        autoForward: Boolean,
        paused: Boolean,
    ) {
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            val fontSize = max(12, image.height / 32)
            graphics.font = Font("Monospaced", Font.PLAIN, fontSize)
            val metrics = graphics.fontMetrics
            val padding = max(8, fontSize / 2)
            val corridor = simulation.corridor
            val deck = simulation.deckTick
            val routeLine: String
            val progressLine: String
            if (corridor == null) {
                routeLine = "route=leave  dome=%.2f  cover=%.2f  epoch=%d".format(
                    tick.domeBlend,
                    tick.coverOpacity,
                    tick.starEpoch,
                )
                progressLine = "distance=%7.0f ly   boundary=%s ly".format(
                    simulation.camera.positionLightYears.length(),
                    "%,.0f".format(simulation.boundaryDistanceLightYears),
                )
            } else {
                val nextIndex = corridor.nearestIndex(simulation.camera.positionLightYears)
                val near = corridor.galaxies.getOrNull(nextIndex)
                routeLine = "route=corridor  %s  sky=%.2f  cover=%.2f".format(
                    if (deck.isVoid) "void" else deck.galaxyName,
                    deck.weight,
                    tick.coverOpacity,
                )
                progressLine = "nearest=%s  d=%7.0f ly  r=%5.0f ly  galaxies=%d/%d".format(
                    near?.id ?: "-",
                    deck.distanceLightYears.takeIf { it.isFinite() && it < Double.MAX_VALUE } ?: 0.0,
                    near?.diskRadiusLightYears ?: 0.0,
                    (nextIndex + 1).coerceAtLeast(0),
                    corridor.galaxies.size,
                )
            }
            val lines = listOf(
                "MODE %s   t=%.1fs   fps=%.0f%s".format(
                    simulation.mode.commandName.uppercase(),
                    simulation.elapsedSeconds,
                    displayedFps,
                    if (paused) "   [PAUSED]" else "",
                ),
                "speed=%7.0f ly/s   %s".format(
                    simulation.speedLightYearsPerSecond,
                    if (corridor == null) "boundary=%s ly".format("%,.0f".format(simulation.boundaryDistanceLightYears))
                    else "drawn=%d".format(worldGalaxyCount),
                ),
                routeLine,
                "stars=%d  streaks=%d  trail=%.1f px  auto=%s".format(
                    starCount,
                    streakCount,
                    meanStreakLengthPixels,
                    if (autoForward) "ON" else "OFF",
                ),
                progressLine,
            )
            val boxWidth = lines.maxOf { metrics.stringWidth(it) } + padding * 2
            val boxHeight = metrics.height * lines.size + padding * 2
            graphics.color = Color(0, 0, 0, 150)
            graphics.fillRoundRect(10, 10, boxWidth, boxHeight, 12, 12)
            graphics.color = Color(226, 236, 255)
            lines.forEachIndexed { index, line ->
                graphics.drawString(line, 10 + padding, 10 + padding + metrics.ascent + index * metrics.height)
            }

            // 进度条：旧路线是"到边界的百分比"，走廊路线是"当前星系的天空融入程度"。
            val barWidth = minOf(360, image.width / 2)
            val barX = 10 + padding
            val barY = 10 + boxHeight + 10
            val progress: Double
            val barColor: Color
            if (corridor == null) {
                val distance = simulation.camera.positionLightYears.length()
                progress = (distance / simulation.boundaryDistanceLightYears).coerceIn(0.0, 1.0)
                barColor = if (tick.outsideSkyRange) Color(86, 160, 255) else Color(255, 176, 96)
            } else {
                progress = deck.weight.coerceIn(0.0, 1.0)
                barColor = if (deck.isVoid) Color(96, 120, 150) else Color(255, 196, 120)
            }
            graphics.color = Color(40, 46, 58)
            graphics.fillRoundRect(barX, barY, barWidth, 8, 6, 6)
            graphics.color = barColor
            graphics.fillRoundRect(barX, barY, (barWidth * progress).toInt(), 8, 6, 6)

            if (tick.coverOpacity > 0.01) {
                graphics.color = Color(255, 255, 255, (tick.coverOpacity * 200).toInt())
                graphics.fillRect(0, 0, image.width, image.height)
            }

            val hint = "W/S 油门  A/D 偏航  ↑↓ 俯仰  Q/E 滚转  1/2/3 切换  T 跳下一颗  R 重置  Space 暂停  F 自动  H 隐藏" +
                if (corridor != null) "   飞完最后一颗自动重飞" else ""
            graphics.font = Font("Monospaced", Font.PLAIN, max(10, image.height / 42))
            val hintMetrics = graphics.fontMetrics
            graphics.color = Color(0, 0, 0, 150)
            graphics.fillRoundRect(10, image.height - hintMetrics.height - 20, hintMetrics.stringWidth(hint) + 20, hintMetrics.height + 12, 10, 10)
            graphics.color = Color(190, 210, 235)
            graphics.drawString(hint, 20, image.height - 16)
        } finally {
            graphics.dispose()
        }
    }

    /** 目标帧间隔（约 30 fps）。 */
    private const val TARGET_FRAME_NANOS: Long = 33_000_000L
}
