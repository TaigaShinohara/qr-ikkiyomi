package app.qrikkiyomi.core

/**
 * v0.5.4 (GAP_GAMMA): the firing rule for 設定「読んだら自動でコピー」,
 * cut out as pure logic so the conditions are testable without a
 * clipboard.
 *
 * A copy fires only when ALL of these hold:
 * - the user turned the setting on (it is off by default — silently
 *   rewriting the clipboard is not something an app may assume);
 * - the scan screen is NOT feeding a ledger: in continuous mode every
 *   read would seize the clipboard mid-shift, which is exactly the
 *   desk work the mode exists for;
 * - exactly one code has just appeared. This app's headline is
 *   reading many codes at once; when several appear together there
 *   is no honest "the" result to copy, so nothing is copied and the
 *   user picks from the list instead.
 *
 * Appearances are AppearanceTracker's unit (once per appearance, not
 * per frame), the same unit auto-save uses (FR-SCAN-07).
 */
object AutoCopy {

    /** The raw value to copy, or null when auto-copy must not fire. */
    fun valueToCopy(
        enabled: Boolean,
        continuousMode: Boolean,
        freshRaws: List<String>,
    ): String? {
        if (!enabled || continuousMode) return null
        return freshRaws.singleOrNull()
    }
}
