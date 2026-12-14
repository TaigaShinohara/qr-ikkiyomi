package app.qrikkiyomi

import app.qrikkiyomi.core.AutoCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.5.4 (GAP_GAMMA): the auto-copy firing rule — on only by the
 * user's choice, never in ledger mode, and only for a single fresh
 * appearance (a crowd of codes has no "the" result to copy).
 */
class AutoCopyTest {

    @Test
    fun fires_for_a_single_fresh_code_when_enabled() {
        assertEquals(
            "https://example.com",
            AutoCopy.valueToCopy(
                enabled = true,
                continuousMode = false,
                freshRaws = listOf("https://example.com"),
            ),
        )
    }

    @Test
    fun silent_when_the_setting_is_off() {
        assertNull(
            AutoCopy.valueToCopy(
                enabled = false,
                continuousMode = false,
                freshRaws = listOf("https://example.com"),
            )
        )
    }

    @Test
    fun silent_in_ledger_mode() {
        // Continuous mode reads codes all shift long; each one seizing
        // the clipboard would destroy whatever the operator copied.
        assertNull(
            AutoCopy.valueToCopy(
                enabled = true,
                continuousMode = true,
                freshRaws = listOf("4901234567890"),
            )
        )
    }

    @Test
    fun silent_when_nothing_is_fresh() {
        assertNull(
            AutoCopy.valueToCopy(
                enabled = true,
                continuousMode = false,
                freshRaws = emptyList(),
            )
        )
    }

    @Test
    fun silent_when_several_codes_appear_together() {
        // The multi-scan case: two codes in one frame have no single
        // honest copy target, so the clipboard stays untouched.
        assertNull(
            AutoCopy.valueToCopy(
                enabled = true,
                continuousMode = false,
                freshRaws = listOf("https://example.com/a", "https://example.com/b"),
            )
        )
    }
}
