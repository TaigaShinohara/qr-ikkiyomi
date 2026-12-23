package app.qrikkiyomi.core

import kotlin.math.max

/**
 * v0.6.0: the camera preview fills its box and crops the rest of the
 * frame, but analysis sees the whole frame. Codes outside the visible
 * part are dropped, so nothing the user cannot see is ever recorded.
 */
object VisibleFrame {

    /** True when a frame point is inside the centre-cropped view. */
    fun contains(
        centerX: Float,
        centerY: Float,
        frameW: Int,
        frameH: Int,
        viewW: Int,
        viewH: Int,
    ): Boolean {
        // Unknown position or a view not measured yet: nothing to judge by.
        if (centerX < 0 || centerY < 0) return true
        if (frameW <= 0 || frameH <= 0 || viewW <= 0 || viewH <= 0) return true
        val scale = max(viewW.toFloat() / frameW, viewH.toFloat() / frameH)
        val halfW = viewW / scale / 2f
        val halfH = viewH / scale / 2f
        // The crop is centred, so a mirrored preview gives the same answer.
        return centerX in (frameW / 2f - halfW)..(frameW / 2f + halfW) &&
            centerY in (frameH / 2f - halfH)..(frameH / 2f + halfH)
    }
}
