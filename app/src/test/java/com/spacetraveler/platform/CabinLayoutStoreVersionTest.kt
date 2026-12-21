package com.spacetraveler.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 舱内布局存档的**坐标口径**守卫。
 *
 * 锁定这件事：只有当前口径写下的位置才允许直接放回场景。
 * 旧口径（2026-12-09 之前）的数整体差一个 `Stage → 内容空间` 的平移量（实测 0.256 m），
 * 这个差落在 `isPlausible` 的容差里，用数值检查拦不住，只能靠版本号。
 */
class CabinLayoutStoreVersionTest {

    @Test
    fun `当前口径的存档可以采用`() {
        assertTrue(CabinLayoutStore.isVersionCurrent(CabinLayoutStore.LAYOUT_SPACE_VERSION))
    }

    @Test
    fun `没有版本号的旧存档按 0 处理并被拒绝`() {
        // 偏好里没有这个键时 `getInt` 的默认值就是 0
        assertFalse(CabinLayoutStore.isVersionCurrent(0))
    }

    @Test
    fun `以后抬口径时旧版本一律被拒绝`() {
        assertFalse(CabinLayoutStore.isVersionCurrent(CabinLayoutStore.LAYOUT_SPACE_VERSION - 1))
        assertFalse(CabinLayoutStore.isVersionCurrent(CabinLayoutStore.LAYOUT_SPACE_VERSION + 1))
    }
}
