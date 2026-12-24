package app.qrikkiyomi.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Phase 2 (v0.5.0): the continuous-scan ledger （台帳） — spec §2.3.
 *
 * A session is one stretch of on-site work (a reception desk, an
 * inventory sweep, a merch table): it starts, codes are read one
 * after another without any result sheet in between, and it ends as
 * one reviewable, CSV-exportable record.
 *
 * Decisions taken where the spec was silent (recorded in
 * docs/PHASE2_2026-11-27.md):
 * - What a repeated read means depends on the work, so it is chosen when
 *   a session starts ([CountMode], v0.9.0): an inventory adds a row, a
 *   reception desk is warned and the count stays as it is.
 * - Ledger scans are NOT written to the library history （宝箱）.
 *   The ledger is the record of the work; flooding the personal
 *   history with hundreds of work scans is exactly the "宝箱が汚れる"
 *   failure the history rules were written against, and keeping one
 *   home per scan means nothing is saved twice and nothing is lost.
 *   The ledger itself is persisted on every scan, so an app restart
 *   mid-shift loses nothing — an unfinished session simply waits in
 *   the ledger list to be resumed or closed.
 */

/** One read inside a [LedgerSession], in scan order. */
data class LedgerEntry(
    val id: String = UUID.randomUUID().toString(),
    val rawValue: String,
    val formatName: String,
    val kind: CodeKind,
    val scannedAt: Long = System.currentTimeMillis(),
)

/** What reading the same content again does to a session. */
enum class CountMode {
    /** 個数を数える: every read is a row (ten items, ten rows). */
    EACH,

    /** 同じものは1回だけ: a repeat is announced and not added. */
    ONCE,
}

/** One content of a session: its latest read, and how many there are. */
data class KindCount(val latest: LedgerEntry, val count: Int)

/** What a ledger lacks, and has on top, compared with another one. */
data class LedgerDiff(val missing: List<KindCount>, val extra: List<KindCount>)

/** One stretch of continuous scanning, start to finish. */
data class LedgerSession(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val startedAt: Long,
    /** Null while the session is still open (in progress or interrupted). */
    val endedAt: Long? = null,
    val entries: List<LedgerEntry> = emptyList(),
    /** Sessions saved before v0.9.0 kept every read, which is EACH. */
    val countMode: CountMode = CountMode.EACH,
    /** How many reads are expected, when the user has said so. */
    val target: Int? = null,
) {
    val isOpen: Boolean get() = endedAt == null

    /** True when [rawValue] already has a row in this session. */
    fun contains(rawValue: String): Boolean = entries.any { it.rawValue == rawValue }

    /** For each row, which read of its content it is: 1 for the first. */
    fun occurrences(): List<Int> {
        val seen = HashMap<String, Int>()
        return entries.map { e -> (seen[e.rawValue] ?: 0).plus(1).also { seen[e.rawValue] = it } }
    }

    /** The row number of each content's latest read, as the list shows it. */
    fun rowNumbers(): Map<String, Int> =
        entries.withIndex().associate { (index, e) -> e.rawValue to index + 1 }

    /**
     * How many rows the latest reading added. What is read together carries
     * one time, so this also holds after a restart.
     */
    fun lastReadSize(): Int = entries.takeLastWhile { it.scannedAt == entries.last().scannedAt }.size

    fun withoutLastRead(): LedgerSession = copy(entries = entries.dropLast(lastReadSize()))

    /** What is still missing from the expected count; null without one. */
    fun targetLabel(): String? = target?.let {
        val left = it - entries.size
        when {
            left > 0 -> "あと${left}件"
            left == 0 -> "予定どおり"
            else -> "予定より${-left}件多い"
        }
    }

    /** How often each content was read, in the order they were first read. */
    fun kindCounts(): List<KindCount> =
        entries.groupBy { it.rawValue }.values.map { KindCount(latest = it.last(), count = it.size) }

    /**
     * Compares the contents with those of [other]. Numbers count only when
     * both ledgers counted them; otherwise a content is there or it is not.
     */
    fun diffFrom(other: LedgerSession): LedgerDiff {
        val numbers = countMode == CountMode.EACH && other.countMode == CountMode.EACH
        fun surplus(of: LedgerSession, over: LedgerSession): List<KindCount> {
            val there = over.kindCounts().associate { it.latest.rawValue to it.count }
            return of.kindCounts().mapNotNull { k ->
                val has = there[k.latest.rawValue] ?: 0
                val more = if (numbers) k.count - has else if (has == 0) 1 else 0
                k.copy(count = more).takeIf { more > 0 }
            }
        }
        return LedgerDiff(missing = surplus(other, this), extra = surplus(this, other))
    }

    /**
     * v0.6.0: how many different contents were read. The row count
     * answers "how many reads"; an inventory also needs "how many
     * kinds", and a reception desk "how many tickets".
     */
    fun distinctCount(): Int = entries.distinctBy { it.rawValue }.size

    /** "12件" or, when something was read twice, "12件（8種類）". */
    fun countLabel(): String {
        val kinds = distinctCount()
        return if (kinds == entries.size) "${entries.size}件" else "${entries.size}件（${kinds}種類）"
    }

    /**
     * True when an earlier row (in scan order) already holds the same
     * content — i.e. this row is a 2nd-or-later occurrence.
     */
    fun isRepeat(entry: LedgerEntry): Boolean {
        val idx = entries.indexOfFirst { it.id == entry.id }
        if (idx <= 0) return false
        return entries.subList(0, idx).any { it.rawValue == entry.rawValue }
    }
}

/** The outcome of feeding one freshly-read code; DUPLICATE was not added. */
enum class LedgerAddOutcome { ADDED, DUPLICATE }

/**
 * Returns the session with [entry] appended, or unchanged when its
 * [CountMode] does not count a repeat. Pure, so the rule is unit-testable.
 */
fun LedgerSession.withScan(entry: LedgerEntry): Pair<LedgerSession, LedgerAddOutcome> =
    if (countMode == CountMode.ONCE && contains(entry.rawValue)) {
        this to LedgerAddOutcome.DUPLICATE
    } else {
        copy(entries = entries + entry) to LedgerAddOutcome.ADDED
    }

/** The automatic name a new session starts with: "11/27 14:52 の台帳". */
fun defaultLedgerName(startedAt: Long): String =
    SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date(startedAt)) + " の台帳"

/**
 * v0.5.1 (MINIMAL round 3, N3-3): while a session still carries its
 * automatic name, the name itself IS the start timestamp — meta lines
 * that also print "M/d HH:mm 開始" would say the same fact twice.
 * Views use this to drop the start segment for default-named sessions
 * only; a renamed session keeps the full meta line.
 */
fun LedgerSession.hasDefaultName(): Boolean = name == defaultLedgerName(startedAt)

// ---- JSON persistence (same flat shape discipline as Store's Entry) ----

fun LedgerEntry.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("rawValue", rawValue)
    put("formatName", formatName)
    put("kind", kind.name)
    put("scannedAt", scannedAt)
}

fun ledgerEntryFromJson(o: JSONObject): LedgerEntry = LedgerEntry(
    id = o.optString("id", UUID.randomUUID().toString()),
    rawValue = o.optString("rawValue"),
    formatName = o.optString("formatName", "QR_CODE"),
    kind = runCatching { CodeKind.valueOf(o.optString("kind")) }.getOrDefault(CodeKind.TEXT),
    scannedAt = o.optLong("scannedAt", 0L),
)

fun LedgerSession.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("startedAt", startedAt)
    if (endedAt != null) put("endedAt", endedAt) else put("endedAt", JSONObject.NULL)
    put("countMode", countMode.name)
    target?.let { put("target", it) }
    val arr = JSONArray()
    entries.forEach { arr.put(it.toJson()) }
    put("entries", arr)
}

fun ledgerSessionFromJson(o: JSONObject): LedgerSession {
    val arr = o.optJSONArray("entries")
    val list = mutableListOf<LedgerEntry>()
    val seenIds = HashSet<String>()
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val e = runCatching { ledgerEntryFromJson(arr.getJSONObject(i)) }.getOrNull()
            if (e != null && seenIds.add(e.id)) list += e
        }
    }
    return LedgerSession(
        id = o.optString("id", UUID.randomUUID().toString()),
        name = o.optString("name", ""),
        startedAt = o.optLong("startedAt", 0L),
        endedAt = if (o.isNull("endedAt")) null else o.optLong("endedAt").takeIf { it > 0 },
        entries = list,
        target = o.optInt("target", 0).takeIf { it > 0 },
        countMode = CountMode.entries.firstOrNull { it.name == o.optString("countMode") }
            ?: CountMode.EACH,
    )
}

// ---- CSV (FR-EXPORT-02, ledger form) ----

/**
 * The ledger CSV: one row per scan, in scan order, so a spreadsheet
 * opens it as the paper ledger it replaces.
 *
 * Columns: 日時， 形式， 種別， 内容， 重複. FR-EXPORT-02 names
 * 日時, 形式, 種別, 内容, メモ, フォルダ for history export; ledger
 * rows carry no memo or folder, and 重複 takes their place because
 * duplicate visibility is the ledger's whole point. UTF-8 with BOM
 * so Excel does not mangle the Japanese (FR-EXPORT-02).
 *
 * 内容 is the raw payload (see [LedgerCsv.spreadsheetSafe] for the
 * values a spreadsheet would otherwise change) — the CSV is the work record (a Wi-Fi
 * password scanned for a venue setup is the data the operator needs),
 * and the file only leaves the device when the user shares it.
 */
object LedgerCsv {

    const val HEADER = "日時,形式,種別,内容,重複"

    /** Excel refuses string literals longer than this inside a formula. */
    private const val MAX_LITERAL = 255

    /** Characters a spreadsheet reads as numbers, dates or times. */
    private const val NUMERIC_CHARS = "0123456789.,+-/:eE% "

    /**
     * v0.6.0: keeps a scanned value what it was when a spreadsheet opens
     * the file. Left alone, "=…" / "+…" / "-…" / "@…" runs as a formula
     * (the content of a code is not trusted), "0012345" loses its zeros,
     * a 13-digit EAN becomes 4.90E+12 and "1-2" becomes a date. Such
     * values are written as a text literal (="0012345"), which shows the
     * exact original. Plain small numbers and ordinary text stay as is.
     */
    internal fun spreadsheetSafe(value: String): String {
        if (value.isEmpty()) return value
        val formula = value[0] in "=+-@\t\r"
        val reinterpreted = value.any { it.isDigit() } &&
            value.all { it in NUMERIC_CHARS } &&
            !value.matches(Regex("0|[1-9][0-9]{0,10}"))
        if (!formula && !reinterpreted) return value
        val literalOk = value.length <= MAX_LITERAL && value.none { it == '\n' || it == '\r' }
        return if (literalOk) "=\"" + value.replace("\"", "\"\"") + "\"" else "'$value"
    }

    private fun escape(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + field.replace("\"", "\"\"") + "\""
        } else {
            field
        }

    fun build(session: LedgerSession): String {
        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.JAPAN)
        val sb = StringBuilder()
        sb.append('\uFEFF') // BOM (FR-EXPORT-02)
        sb.append(HEADER).append("\r\n")
        val seen = HashSet<String>()
        for (e in session.entries) {
            val repeat = !seen.add(e.rawValue)
            sb.append(escape(fmt.format(Date(e.scannedAt)))).append(',')
                .append(escape(e.formatName)).append(',')
                .append(escape(e.kind.label)).append(',')
                .append(escape(spreadsheetSafe(e.rawValue))).append(',')
                .append(if (repeat) "重複" else "")
                .append("\r\n")
        }
        return sb.toString()
    }

    const val COUNT_HEADER = "内容,個数,形式,種別"

    /** v0.10.0: one row per content — the finished tally of an inventory. */
    fun buildCounts(session: LedgerSession): String = buildString {
        append('\uFEFF').append(COUNT_HEADER).append("\r\n")
        for ((e, count) in session.kindCounts()) {
            append(escape(spreadsheetSafe(e.rawValue))).append(',')
                .append(count).append(',')
                .append(escape(e.formatName)).append(',')
                .append(escape(e.kind.label)).append("\r\n")
        }
    }

    /** ASCII-safe: ledger_20261127_1452.csv, or ledger_20261127_1452_counts.csv. */
    fun fileName(session: LedgerSession, counts: Boolean = false): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmm", Locale.JAPAN)
        return "ledger_" + fmt.format(Date(session.startedAt)) + (if (counts) "_counts.csv" else ".csv")
    }
}
