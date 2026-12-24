package app.qrikkiyomi.core

/**
 * v0.6.0: decides which reads become ledger rows, one camera frame at
 * a time. Pure (the clock is passed in), so the counting rules a
 * reception desk and an inventory depend on are unit-testable.
 *
 * Rules:
 * - A content that comes into view is one read, at once.
 * - Identical codes seen side by side are that many reads: three cans
 *   with the same EAN are three rows. The extra copies must be seen in
 *   [CONFIRM_FRAMES] frames in a row first, so a single misread frame
 *   cannot invent stock.
 * - A code that stays in view is never read again. It has to be missing
 *   from the frames for [absenceMs] before a return counts as a new
 *   read. The limit is time, not frames: the frame rate differs per
 *   device, and an item left on the desk must not collect rows because
 *   the camera lost it for a few frames. Time without any frames (another
 *   tab, the home screen) says nothing and does not count.
 */
class LedgerReadTracker(private val absenceMs: Long = ABSENCE_MS) {

    private class Seen(var counted: Int) {
        var missingMs = 0L
        var pendingCount = 0
        var pendingFrames = 0
    }

    private val present = LinkedHashMap<String, Seen>()
    private var lastFrameAt = 0L

    /**
     * [counts] is content → number of copies in this frame. Returns the
     * new reads in order; a content appears once per new copy.
     */
    fun onFrame(counts: Map<String, Int>, now: Long): List<String> {
        val elapsed = (now - lastFrameAt).coerceIn(0L, MAX_FRAME_GAP_MS)
        lastFrameAt = now
        present.entries.removeAll { (raw, seen) ->
            seen.missingMs = if (raw in counts) 0L else seen.missingMs + elapsed
            seen.missingMs >= absenceMs
        }
        val fresh = mutableListOf<String>()
        for ((raw, count) in counts) {
            var seen = present[raw]
            if (seen == null) {
                seen = Seen(counted = 1)
                present[raw] = seen
                fresh += raw
            }
            if (count > seen.counted) {
                // Only copies present in every confirming frame count.
                seen.pendingCount =
                    if (seen.pendingFrames == 0) count else minOf(seen.pendingCount, count)
                seen.pendingFrames++
                if (seen.pendingFrames >= CONFIRM_FRAMES) {
                    repeat(seen.pendingCount - seen.counted) { fresh += raw }
                    seen.counted = seen.pendingCount
                    seen.pendingFrames = 0
                }
            } else {
                seen.pendingFrames = 0
            }
        }
        return fresh
    }

    /**
     * Starts from codes that are already counted, so that the ones still in
     * view are not read a second time.
     */
    fun startFrom(counts: Map<String, Int>) {
        present.clear()
        counts.forEach { (raw, count) -> present[raw] = Seen(counted = count) }
    }

    fun reset() = present.clear()

    companion object {
        const val ABSENCE_MS = 1000L
        const val CONFIRM_FRAMES = 2

        /** A longer pause means the camera was stopped, not slow. */
        const val MAX_FRAME_GAP_MS = 300L
    }
}

/** What one frame did to the ledger; drives the vibration and banner. */
data class LedgerFeedResult(val added: Int, val duplicates: Int) {
    companion object {
        /**
         * Every outcome counts: when a new code and an already-read one
         * arrive together, the duplicate must still be announced.
         */
        fun of(outcomes: List<LedgerAddOutcome>) = LedgerFeedResult(
            added = outcomes.count { it == LedgerAddOutcome.ADDED },
            duplicates = outcomes.count { it == LedgerAddOutcome.DUPLICATE },
        )
    }
}
