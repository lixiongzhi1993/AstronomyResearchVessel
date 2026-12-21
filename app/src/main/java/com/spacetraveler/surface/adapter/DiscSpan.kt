package com.spacetraveler.surface.adapter

/** 隐藏时与半径无关。保留非零尺度，恢复时重新使用实际直径。 */
internal fun discSpan(visible: Boolean, halfSpan: Float): Float =
    if (visible) halfSpan * 2f else 0.001f
