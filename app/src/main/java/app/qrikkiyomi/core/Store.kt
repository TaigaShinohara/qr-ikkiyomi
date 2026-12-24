package app.qrikkiyomi.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class Origin { SCANNED, CREATED }

/**
 * One library entry: either a scan-history item or a created QR.
 * For CREATED entries, [createType] + [fields] keep the form input so the QR
 * can be re-edited and duplicated (spec FR-CREATE-05).
 */
data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val origin: Origin,
    val rawValue: String,
    val formatName: String, // e.g. QR_CODE, EAN_13; "QR_CODE" for created
    val kind: CodeKind,
    val createdAt: Long = System.currentTimeMillis(),
    val favorite: Boolean = false,
    val folder: String = "",
    val memo: String = "",
    val createType: CreateType? = null,
    val fields: Map<String, String> = emptyMap(),
    // P2-7: the drawing settings a created QR was made with, so re-editing
    // and PNG export from the library reproduce the same rendering.
    // All three are optional and absent in pre-v0.4.0 data (null = the
    // defaults M / 1024 / 2), which keeps old backups readable.
    val ecLevel: String? = null,
    val pngSize: Int? = null,
    val qrMargin: Int? = null,
    // v0.6.0: when a scanned code was last read again, if ever. Only the
    // auto-delete rule uses it; the row keeps its first date and place.
    val lastReadAt: Long? = null,
)

fun Entry.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("origin", origin.name)
    put("rawValue", rawValue)
    put("formatName", formatName)
    put("kind", kind.name)
    put("createdAt", createdAt)
    put("favorite", favorite)
    put("folder", folder)
    put("memo", memo)
    put("createType", createType?.name ?: JSONObject.NULL)
    put("fields", JSONObject(fields as Map<*, *>))
    // P2-7: written only when present, so files stay byte-compatible in
    // shape with what older versions wrote.
    ecLevel?.let { put("ecLevel", it) }
    pngSize?.let { put("pngSize", it) }
    qrMargin?.let { put("qrMargin", it) }
    lastReadAt?.let { put("lastReadAt", it) }
}

fun entryFromJson(o: JSONObject): Entry {
    val fieldsObj = o.optJSONObject("fields")
    val fields = mutableMapOf<String, String>()
    if (fieldsObj != null) {
        val keys = fieldsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            fields[k] = fieldsObj.optString(k)
        }
    }
    return Entry(
        id = o.optString("id", UUID.randomUUID().toString()),
        origin = runCatching { Origin.valueOf(o.optString("origin")) }.getOrDefault(Origin.SCANNED),
        rawValue = o.optString("rawValue"),
        formatName = o.optString("formatName", "QR_CODE"),
        kind = runCatching { CodeKind.valueOf(o.optString("kind")) }.getOrDefault(CodeKind.TEXT),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        favorite = o.optBoolean("favorite"),
        folder = o.optString("folder"),
        memo = o.optString("memo"),
        createType = if (o.isNull("createType")) null else
            runCatching { CreateType.valueOf(o.optString("createType")) }.getOrNull(),
        fields = fields,
        // P2-7: absent in pre-v0.4.0 files — read as null (defaults apply).
        ecLevel = if (o.has("ecLevel") && !o.isNull("ecLevel")) {
            o.optString("ecLevel").ifEmpty { null }
        } else {
            null
        },
        pngSize = if (o.has("pngSize") && !o.isNull("pngSize")) o.optInt("pngSize") else null,
        qrMargin = if (o.has("qrMargin") && !o.isNull("qrMargin")) o.optInt("qrMargin") else null,
        lastReadAt = o.optLong("lastReadAt", 0L).takeIf { it > 0 },
    )
}

/**
 * FR-LIB-02 pruning, as a pure function so the rule is testable: scanned
 * history older than [days] is dropped at startup. Created QRs are never
 * touched, and — R2-11 — neither are favourites: a star is the user's
 * explicit "keep this", and silently deleting starred items broke the
 * trust the library is built on. v0.6.0: a code read again counts from
 * that reading, so one in daily use is not "old".
 */
fun pruneAgedScans(entries: List<Entry>, days: Int, now: Long): List<Entry> {
    if (days <= 0) return entries
    val cutoff = now - days * 86_400_000L
    return entries.filter {
        it.origin != Origin.SCANNED || it.favorite ||
            maxOf(it.createdAt, it.lastReadAt ?: 0L) >= cutoff
    }
}

/**
 * What a backup file holds. [ledgers] is null for files written before
 * v0.6.0, which had no ledgers in them: importing one leaves the current
 * ledgers alone instead of deleting them.
 */
data class Backup(val entries: List<Entry>, val ledgers: List<LedgerSession>?)

/**
 * Local persistence.
 *
 * NOTE (deviation from spec section 11, decided at Phase 1 implementation):
 * the spec names Room, but Room needs KSP/kapt annotation processing which is
 * not reliably available in the author's build VM. Following the precedent of
 * the "Uroboe" app, Phase 1 stores everything in a single on-device JSON file
 * instead. Data shape is kept Room-like (flat entries + fields map) so a later
 * migration is mechanical. Everything stays on the device; nothing is sent out.
 */
class Store(context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val ledgerFile = File(context.filesDir, "ledgers.json")
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val lock = Any()

    /**
     * v0.6.0: true when a load found data it could not read. The screen
     * says so; an empty library must not look like a normal one.
     */
    var loadProblem: Boolean = false
        private set

    /** Keeps the unreadable file for recovery before a save replaces it. */
    private fun keepCorrupt(source: File) {
        loadProblem = true
        runCatching {
            source.copyTo(File(source.parentFile, source.name + ".corrupt"), overwrite = true)
        }
    }

    /**
     * Writes [text] beside [target], forces it to the disk, then swaps it
     * in: a crash or a power cut leaves the old file or the new one, never
     * half of one. Returns false when the write failed (disk full etc.);
     * it never throws, because saves are triggered from UI handlers (B-02).
     */
    private fun writeAtomically(target: File, text: String): Boolean = runCatching {
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }.isSuccess

    private fun entriesJson(entries: List<Entry>): JSONArray =
        JSONArray().apply { entries.forEach { put(it.toJson()) } }

    private fun ledgersJson(sessions: List<LedgerSession>): JSONArray =
        JSONArray().apply { sessions.forEach { put(it.toJson()) } }

    fun load(): MutableList<Entry> = synchronized(lock) {
        if (!file.exists()) return mutableListOf()
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            // B-01: convert per element so one broken row cannot empty the
            // whole library (which the next save would then make permanent),
            // and drop duplicate ids — the library list keys rows by id, so
            // a duplicate would crash the screen.
            val out = mutableListOf<Entry>()
            val seenIds = HashSet<String>()
            for (i in 0 until arr.length()) {
                val entry = runCatching { entryFromJson(arr.getJSONObject(i)) }.getOrNull()
                if (entry != null && seenIds.add(entry.id)) out += entry
                if (entry == null && !loadProblem) keepCorrupt(file)
            }
            out.sortByDescending { it.createdAt }
            out
        } catch (e: Exception) {
            // The file itself is unreadable: keep a copy for recovery
            // instead of letting the next save overwrite it silently.
            keepCorrupt(file)
            mutableListOf()
        }
    }

    /** Returns whether the library really reached the disk. */
    fun saveAll(entries: List<Entry>): Boolean = synchronized(lock) {
        writeAtomically(file, entriesJson(entries).toString())
    }

    var autoSaveHistory: Boolean
        get() = prefs.getBoolean("autoSaveHistory", true)
        set(v) { prefs.edit().putBoolean("autoSaveHistory", v).apply() }

    /**
     * v0.4.2 (FR-SCAN-07 revised): save a code to history the moment it is
     * detected, not only when opened. Default on — the behaviour the user
     * asked for after trying v0.4.1 on a real device. When off, saving
     * falls back to the pre-0.4.2 rule (opened codes + "全部を履歴に保存").
     */
    var autoSaveOnDetect: Boolean
        get() = prefs.getBoolean("autoSaveOnDetect", true)
        set(v) { prefs.edit().putBoolean("autoSaveOnDetect", v).apply() }

    /**
     * v0.5.4 (GAP_GAMMA): copy a freshly read code to the clipboard
     * automatically. Default OFF — unlike auto-save (which writes to
     * this app's own history), the clipboard is shared with every
     * other app, so taking it over is the user's explicit choice.
     * The firing rule itself is core/AutoCopy.
     */
    var autoCopyOnDetect: Boolean
        get() = prefs.getBoolean("autoCopyOnDetect", false)
        set(v) { prefs.edit().putBoolean("autoCopyOnDetect", v).apply() }

    /** Vibrate once when the detection set grows (UX-2 / R-2). Default on. */
    var vibrateOnDetect: Boolean
        get() = prefs.getBoolean("vibrateOnDetect", true)
        set(v) { prefs.edit().putBoolean("vibrateOnDetect", v).apply() }

    /** Beep when a code is read. Off unless asked for: most places are quiet. */
    var soundOnDetect: Boolean
        get() = prefs.getBoolean("soundOnDetect", false)
        set(v) { prefs.edit().putBoolean("soundOnDetect", v).apply() }

    /** Days after which scanned history is pruned at startup; 0 = never (FR-LIB-02). */
    var autoDeleteDays: Int
        get() = prefs.getInt("autoDeleteDays", 0)
        set(v) { prefs.edit().putInt("autoDeleteDays", v).apply() }

    /** True once the user has seen the first-run multi-scan hint (D-5). */
    var multiHintDone: Boolean
        get() = prefs.getBoolean("multiHintDone", false)
        set(v) { prefs.edit().putBoolean("multiHintDone", v).apply() }

    /**
     * R2-7: whether the camera permission has ever been requested. Together
     * with the system's rationale flag this distinguishes "not asked yet"
     * from "permanently denied", which needs a route into system Settings
     * instead of another request that can never show a dialog.
     */
    var cameraPermissionRequested: Boolean
        get() = prefs.getBoolean("cameraPermissionRequested", false)
        set(v) { prefs.edit().putBoolean("cameraPermissionRequested", v).apply() }

    /**
     * v0.8.0: whether the first-run pages are due. Someone updating from a
     * version without them already knows the app: any stored setting or
     * data means "not a first run".
     */
    fun needsOnboarding(): Boolean =
        if (prefs.contains(ONBOARDING)) {
            prefs.getInt(ONBOARDING, 0) < Onboarding.VERSION
        } else {
            prefs.all.isEmpty() && !file.exists() && !ledgerFile.exists()
        }

    /**
     * The pages were finished, skipped or put off. That is not the same as
     * having read a first code, which [multiHintDone] stands for.
     */
    fun finishOnboarding() {
        prefs.edit().putInt(ONBOARDING, Onboarding.VERSION).apply()
    }

    /** Losing count is the user's main trouble: point to 連続スキャン first. */
    var countFirst: Boolean
        get() = prefs.getBoolean("countFirst", false)
        set(v) { prefs.edit().putBoolean("countFirst", v).apply() }

    // ---- Phase 2: continuous-scan ledgers (spec §2.3) ----
    //
    // Ledgers live in their own file, apart from the library: a work
    // session is not history, and the two never mix (the decision is
    // recorded at the top of core/Ledger.kt). Same discipline as the
    // library — one broken row cannot empty the file, writes are
    // atomic, and a failed write never crashes the caller. Sessions
    // come back newest-first.

    fun loadLedgers(): MutableList<LedgerSession> = synchronized(lock) {
        if (!ledgerFile.exists()) return mutableListOf()
        try {
            val arr = JSONArray(ledgerFile.readText(Charsets.UTF_8))
            val out = mutableListOf<LedgerSession>()
            val seenIds = HashSet<String>()
            var broken = false
            for (i in 0 until arr.length()) {
                val s = runCatching { ledgerSessionFromJson(arr.getJSONObject(i)) }.getOrNull()
                if (s != null && seenIds.add(s.id)) out += s
                if (s == null) broken = true
            }
            if (broken) keepCorrupt(ledgerFile)
            out.sortByDescending { it.startedAt }
            out
        } catch (e: Exception) {
            keepCorrupt(ledgerFile)
            mutableListOf()
        }
    }

    /** Returns whether the ledgers really reached the disk. */
    fun saveLedgers(sessions: List<LedgerSession>): Boolean = synchronized(lock) {
        writeAtomically(ledgerFile, ledgersJson(sessions).toString())
    }

    /**
     * Phase 2 (§2.3): warn — vibration pattern + banner — when a code
     * that is already in the active ledger is read again. The spec
     * makes the warning optional ("設定でオフ可"); default on, because
     * at a reception desk the warning IS the feature.
     */
    var warnOnLedgerDuplicate: Boolean
        get() = prefs.getBoolean("warnOnLedgerDuplicate", true)
        set(v) { prefs.edit().putBoolean("warnOnLedgerDuplicate", v).apply() }

    /** Everything the user made, as the backup JSON (FR-EXPORT-04). */
    fun backupJson(entries: List<Entry>, ledgers: List<LedgerSession>): String =
        JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", 2)
            .put("entries", entriesJson(entries))
            .put("ledgers", ledgersJson(ledgers))
            .toString()

    /**
     * Parses a backup JSON, or returns null when it is not one.
     * B-01: import replaces the current data, so be strict — every element
     * must carry the keys this app always writes; anything else is some
     * other JSON file and is refused before anything is touched. Duplicate
     * ids are dropped for the same reason as in load(). Files from before
     * v0.6.0 are a bare array of entries.
     */
    fun parseBackup(text: String): Backup? = try {
        val body = text.trim().removePrefix("\uFEFF")
        if (body.startsWith("[")) {
            Backup(parseEntries(JSONArray(body)), ledgers = null)
        } else {
            val root = JSONObject(body)
            require(root.optString("format") == BACKUP_FORMAT)
            Backup(
                parseEntries(root.getJSONArray("entries")),
                parseLedgers(root.getJSONArray("ledgers")),
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun parseEntries(arr: JSONArray): List<Entry> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            require(o.has("rawValue"))
            entryFromJson(o)
        }.distinctBy { it.id }.sortedByDescending { it.createdAt }

    private fun parseLedgers(arr: JSONArray): List<LedgerSession> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            require(o.has("startedAt") && o.has("entries"))
            ledgerSessionFromJson(o)
        }.distinctBy { it.id }.sortedByDescending { it.startedAt }

    private companion object {
        const val ONBOARDING = "onboardingVersion"
        const val BACKUP_FORMAT = "qr-ikkiyomi-backup"
    }
}
