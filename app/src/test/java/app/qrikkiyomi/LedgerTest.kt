package app.qrikkiyomi

import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.KindCount
import app.qrikkiyomi.core.LedgerAddOutcome
import app.qrikkiyomi.core.LedgerCsv
import app.qrikkiyomi.core.LedgerDiff
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.defaultLedgerName
import app.qrikkiyomi.core.hasDefaultName
import app.qrikkiyomi.core.ledgerSessionFromJson
import app.qrikkiyomi.core.toJson
import app.qrikkiyomi.core.withScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 (§2.3): the ledger's pure rules — duplicates are kept as
 * rows and marked, the CSV is a faithful scan-order record with a
 * BOM, and sessions survive their JSON round-trip (an interrupted
 * session must lose nothing).
 */
class LedgerTest {

    private val t0 = 1_800_000_000_000L

    private fun entry(raw: String, at: Long, id: String = raw + "@" + at) = LedgerEntry(
        id = id,
        rawValue = raw,
        formatName = if (raw.startsWith("490")) "EAN_13" else "QR_CODE",
        kind = if (raw.startsWith("http")) CodeKind.URL else CodeKind.TEXT,
        scannedAt = at,
    )

    private fun session(entries: List<LedgerEntry> = emptyList()) = LedgerSession(
        id = "s1",
        name = "テスト台帳",
        startedAt = t0,
        entries = entries,
    )

    @Test
    fun withScan_firstReadIsAdded() {
        val (s, outcome) = session().withScan(entry("https://example.com", t0))
        assertEquals(LedgerAddOutcome.ADDED, outcome)
        assertEquals(1, s.entries.size)
    }

    @Test
    fun withScan_eachCountsARepeatAsOneMore() {
        val first = session().withScan(entry("4901234567890", t0)).first
        val (s, outcome) = first.withScan(entry("4901234567890", t0 + 1000))
        assertEquals(LedgerAddOutcome.ADDED, outcome)
        assertEquals(2, s.entries.size)
    }

    @Test
    fun withScan_onceReportsARepeatAndLeavesTheCountAlone() {
        val first = session().copy(countMode = CountMode.ONCE).withScan(entry("ticket", t0)).first
        val (s, outcome) = first.withScan(entry("ticket", t0 + 1000))
        assertEquals(LedgerAddOutcome.DUPLICATE, outcome)
        assertEquals(first, s)
    }

    @Test
    fun countModeIsSavedAndOlderSessionsCountEach() {
        val once = session(listOf(entry("A", t0))).copy(countMode = CountMode.ONCE)
        assertEquals(once, ledgerSessionFromJson(once.toJson()))
        val old = once.toJson().apply { remove("countMode") }
        assertEquals(CountMode.EACH, ledgerSessionFromJson(old).countMode)
    }

    @Test
    fun occurrences_and_isRepeat_markSecondOccurrenceOnwards() {
        val a1 = entry("A", t0, "a1")
        val b1 = entry("B", t0 + 1, "b1")
        val a2 = entry("A", t0 + 2, "a2")
        val s = session(listOf(a1, b1, a2))
        assertEquals(listOf(1, 1, 2), s.occurrences())
        assertFalse(s.isRepeat(a1))
        assertFalse(s.isRepeat(b1))
        assertTrue(s.isRepeat(a2))
    }

    @Test
    fun csv_hasBomHeaderAndScanOrderRows() {
        val s = session(
            listOf(
                entry("https://example.com", t0, "e1"),
                entry("4901234567890", t0 + 60_000, "e2"),
            )
        )
        val csv = LedgerCsv.build(s)
        assertTrue(csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").split("\r\n").filter { it.isNotEmpty() }
        assertEquals(LedgerCsv.HEADER, lines[0])
        assertEquals(3, lines.size)
        assertTrue(lines[1].endsWith("https://example.com,"))
        assertTrue(lines[2].contains("EAN_13"))
    }

    @Test
    fun csv_marksOnlyRepeatRowsAsDuplicate() {
        val s = session(
            listOf(
                entry("A", t0, "a1"),
                entry("B", t0 + 1, "b1"),
                entry("A", t0 + 2, "a2"),
            )
        )
        val lines = LedgerCsv.build(s).removePrefix("\uFEFF")
            .split("\r\n").filter { it.isNotEmpty() }
        assertTrue(lines[1].endsWith(",A,"))
        assertTrue(lines[2].endsWith(",B,"))
        assertTrue(lines[3].endsWith(",A,重複"))
    }

    @Test
    fun rowNumbers_pointAtTheLatestRowOfEachContent() {
        val s = session(listOf(entry("A", t0, "1"), entry("B", t0 + 1, "2"), entry("A", t0 + 2, "3")))
        assertEquals(mapOf("A" to 3, "B" to 2), s.rowNumbers())
    }

    @Test
    fun undo_takesBackEverythingReadTogether() {
        val s = session(
            listOf(entry("A", t0, "1"), entry("B", t0 + 5, "2"), entry("C", t0 + 5, "3")),
        )
        assertEquals(2, s.lastReadSize())
        val once = s.withoutLastRead()
        assertEquals(listOf("A"), once.entries.map { it.rawValue })
        assertTrue(once.withoutLastRead().entries.isEmpty())
        assertEquals(0, session(emptyList()).withoutLastRead().lastReadSize())
    }

    @Test
    fun diffFrom_countsWhatIsMissingAndWhatIsNew() {
        fun ledger(vararg raws: String) = session(raws.mapIndexed { i, r -> entry(r, t0 + i) })
        fun List<KindCount>.pairs() = map { it.latest.rawValue to it.count }
        val before = ledger("A", "A", "A", "B", "C")
        val now = ledger("A", "C", "D")
        assertEquals(listOf("A" to 2, "B" to 1), now.diffFrom(before).missing.pairs())
        assertEquals(listOf("D" to 1), now.diffFrom(before).extra.pairs())
        assertEquals(LedgerDiff(emptyList(), emptyList()), now.diffFrom(now))
        // A list of who is expected has no numbers to compare.
        val once = now.copy(countMode = CountMode.ONCE).diffFrom(before)
        assertEquals(listOf("B" to 1), once.missing.pairs())
        assertEquals(listOf("D" to 1), once.extra.pairs())
    }

    @Test
    fun target_saysWhatIsMissingAndSurvivesSaving() {
        val s = session(listOf(entry("A", t0), entry("B", t0 + 1)))
        assertEquals(null, s.targetLabel())
        assertEquals("あと3件", s.copy(target = 5).targetLabel())
        assertEquals("予定どおり", s.copy(target = 2).targetLabel())
        assertEquals("予定より1件多い", s.copy(target = 1).targetLabel())
        assertEquals(5, ledgerSessionFromJson(s.copy(target = 5).toJson()).target)
        assertEquals(null, ledgerSessionFromJson(s.toJson()).target)
    }

    @Test
    fun countCsv_hasOneRowPerContentInTheOrderFirstRead() {
        val s = session(
            listOf(
                entry("4901234567890", t0, "1"), entry("B", t0 + 1, "2"),
                entry("4901234567890", t0 + 2, "3"),
            )
        )
        assertEquals(listOf("3" to 2, "2" to 1), s.kindCounts().map { it.latest.id to it.count })
        val lines = LedgerCsv.buildCounts(s).removePrefix("\uFEFF").split("\r\n")
        assertEquals(LedgerCsv.COUNT_HEADER, lines[0])
        assertTrue(lines[1].contains("4901234567890") && lines[1].contains(",2,EAN_13,"))
        assertTrue(lines[2].startsWith("B,1,QR_CODE,"))
        assertEquals(listOf(""), lines.drop(3))
        assertTrue(LedgerCsv.fileName(s, counts = true).endsWith("_counts.csv"))
    }

    @Test
    fun csv_escapesCommasQuotesAndNewlines() {
        val nasty = "he said \"hi, there\"\nbye"
        val s = session(listOf(entry(nasty, t0, "n1")))
        val csv = LedgerCsv.build(s)
        assertTrue(csv.contains("\"he said \"\"hi, there\"\"\nbye\""))
    }

    @Test
    fun session_jsonRoundTrip_keepsEntriesAndOpenState() {
        val s = session(listOf(entry("A", t0, "a1"), entry("B", t0 + 5, "b1")))
        val back = ledgerSessionFromJson(s.toJson())
        assertEquals(s, back)
        assertTrue(back.isOpen)
    }

    @Test
    fun session_jsonRoundTrip_keepsEndedAt() {
        val s = session().copy(endedAt = t0 + 3600_000)
        val back = ledgerSessionFromJson(s.toJson())
        assertEquals(t0 + 3600_000, back.endedAt)
        assertFalse(back.isOpen)
    }

    @Test
    fun defaultName_readsAsDateTimeLedger() {
        // 2026-11-27 14:52 JST (the test JVM is pinned to Asia/Tokyo).
        val name = defaultLedgerName(1_798_000_000_000L)
        assertTrue(name.endsWith(" の台帳"))
        assertTrue(name.contains(":"))
    }

    @Test
    fun hasDefaultName_trueOnlyWhileTheAutomaticNameIsKept() {
        // v0.5.1 (MINIMAL round 3, N3-3): the list/detail meta lines
        // drop their "開始" segment only for sessions whose name still
        // IS the start timestamp.
        val auto = LedgerSession(
            id = "s2",
            name = defaultLedgerName(t0),
            startedAt = t0,
        )
        assertTrue(auto.hasDefaultName())
        assertFalse(session().hasDefaultName())
        assertFalse(auto.copy(name = defaultLedgerName(t0 + 60_000L)).hasDefaultName())
    }
}
