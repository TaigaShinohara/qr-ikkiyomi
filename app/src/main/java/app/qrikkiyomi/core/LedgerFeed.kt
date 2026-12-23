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
 * - A code that stays in view is never read again. It has to be out of
 *   sight for [absenceMs] before a return counts as a new read. The
 *   limit is time, not frames: the frame rate differs per device, and
 *   an item left on the desk must not collect rows because the camera
 *   lost it for a few frames.
 */
class LedgerReadTracker(private val absenceMs: Long = ABSENCE_MS) {

    private class Seen(var counted: Int, var lastSeenAt: Long) {
        var pendingCount = 0
        var pendingFrames = 0
    }

    private val present = LinkedHashMap<String, Seen>()

    /**
     * [counts] is content → number of copies in this frame. Returns the
     * new reads in order; a content appears once per new copy.
     */
    fun onFrame(counts: Map<String, Int>, now: Long): List<String> {
        present.entries.removeAll { (raw, seen) ->
            raw !in counts && now - seen.lastSeenAt >= absenceMs
        }
        val fresh = mutableListOf<String>()
        for ((raw, count) in counts) {
            var seen = present[raw]
            if (seen != null && now - seen.lastSeenAt >= absenceMs) seen = null
            if (seen == null) {
                seen = Seen(counted = 1, lastSeenAt = now)
                present[raw] = seen
                fresh += raw
            }
            seen.lastSeenAt = now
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

    fun reset() = present.clear()

    companion object {
        const val ABSENCE_MS = 1000L
        const val CONFIRM_FRAMES = 2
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
