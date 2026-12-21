package com.spacetraveler.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸播放「从哪来、回哪去」的回归锁（2026-12-07 需求第 4 条）。
 *
 * 复现的现象：在天体表面播放 180° 3D 视频，退出后场景退化回房间。
 * 根因是 `MediaStageTransition` 把"退出时打开哪个 Stage"写死成舱内宇宙 Stage，
 * 而不是"进沉浸之前那个 Stage"。本测试锁的是账本这一层的契约：
 *
 * 1. 没记账 → 兜底舱内（保持旧行为）；
 * 2. 记了地表 → 还原地表；
 * 3. 脏输入（空串）不覆盖已有记账（否则会把 Stage 切到空 id）。
 */
class MediaOriginBookkeeperTest {

    private val universe = "UniverseStage"
    private val surface = "SurfaceStage"

    @Test
    fun `没记账时兜底舱内`() {
        val book = MediaOriginBookkeeper(fallbackStageId = universe)
        assertEquals(universe, book.stageToRestore())
    }

    @Test
    fun `从地表进沉浸就回地表`() {
        val book = MediaOriginBookkeeper(fallbackStageId = universe)
        book.note(surface)
        assertEquals(surface, book.stageToRestore())
    }

    @Test
    fun `从舱内进沉浸就回舱内`() {
        val book = MediaOriginBookkeeper(fallbackStageId = universe)
        book.note(surface)
        book.note(universe)
        assertEquals(universe, book.stageToRestore())
    }

    @Test
    fun `空来源不覆盖已有记账`() {
        val book = MediaOriginBookkeeper(fallbackStageId = universe)
        book.note(surface)
        book.note(null)
        book.note("")
        book.note("   ")
        assertEquals(surface, book.stageToRestore())
    }

    @Test
    fun `读数同时给出记账与兜底`() {
        val book = MediaOriginBookkeeper(fallbackStageId = universe)
        book.note(surface)
        val line = book.describe()
        assertTrue("读数里要能看出当前来源：$line", line.contains("origin=$surface"))
        assertTrue("读数里要能看出兜底：$line", line.contains("fallback=$universe"))
    }
}
