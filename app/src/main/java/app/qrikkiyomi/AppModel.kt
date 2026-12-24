package app.qrikkiyomi

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import app.qrikkiyomi.core.Backup
import app.qrikkiyomi.core.CreateType
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.LedgerAddOutcome
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.OnboardingFocus
import app.qrikkiyomi.core.Origin
import app.qrikkiyomi.core.defaultLedgerName
import app.qrikkiyomi.core.withScan
import app.qrikkiyomi.ui.CreateState
import app.qrikkiyomi.ui.LedgerView
import app.qrikkiyomi.ui.OnboardingState
import app.qrikkiyomi.ui.ScanState
import app.qrikkiyomi.ui.createFormKey

/**
 * R2-6: something that wants to become the create form's content — a
 * shared text/place, a "QRにする" from a result, a re-edit from the
 * library. When the form already holds the user's own input, the draft
 * is not applied silently; it waits for the user's choice.
 */
sealed interface PendingDraft {
    data class TextDraft(val text: String) : PendingDraft
    data class GeoDraft(val fields: Map<String, String>) : PendingDraft
    data class EditDraft(val entry: Entry) : PendingDraft
}

/**
 * v0.6.0: the app's data and work in progress, kept apart from the
 * Activity. Android rebuilds the Activity when the theme, the font size,
 * the language or the fold state changes; what the user was typing or
 * recording has to outlive that. [saveUi] / [restoreUi] cover the other
 * case, the system ending the whole process in the background.
 */
class AppModel(app: Application) : AndroidViewModel(app) {

    private val data = LibraryData.of(app)
    val store get() = data.store

    var tab by mutableStateOf(0)
    var sharedImageUri by mutableStateOf<Uri?>(null)
    var pendingDraft by mutableStateOf<PendingDraft?>(null)

    /** R2-10: a parsed backup waiting for the user's confirmation. */
    var pendingImport by mutableStateOf<Backup?>(null)

    /** The first-run pages while they are shown; null in normal use. */
    var onboarding by mutableStateOf(if (store.needsOnboarding()) OnboardingState() else null)

    val scanState = ScanState()
    val createState = CreateState()

    val entries get() = data.entries
    val ledgers get() = data.ledgers
    val saveFailed: Boolean get() = data.saveFailed
    var loadProblem: Boolean
        get() = data.loadProblem
        set(value) { data.loadProblem = value }

    init {
        data.pruneAged()
    }

    private fun persistLibrary() = data.persistLibrary()

    private fun persistLedgers() = data.persistLedgers()

    /** Waits for the saves in progress; true when all of them succeeded. */
    fun flush(): Boolean = data.flush()

    fun retrySave() {
        persistLibrary()
        persistLedgers()
    }

    override fun onCleared() {
        flush()
    }

    /** Closes the first-run pages for good and opens the scan screen. */
    fun finishOnboarding() {
        onboarding?.focus?.let { store.countFirst = it == OnboardingFocus.COUNT }
        store.finishOnboarding()
        onboarding = null
        tab = 0
    }

    // ---- Library ----

    /** Adds [entry], or replaces the one with the same id. */
    fun upsert(entry: Entry) {
        val idx = entries.indexOfFirst { it.id == entry.id }
        if (idx >= 0) {
            // B-20: replacing an entry must not reset its creation time —
            // the library is ordered newest-first by it.
            entries[idx] = entry.copy(createdAt = entries[idx].createdAt)
        } else {
            entries.add(0, entry)
        }
        persistLibrary()
    }

    /**
     * Saves what the create form holds and returns whether it reached the
     * disk. The form knows nothing about the memo, folder and star of the
     * entry being re-edited, so those come from the stored entry.
     */
    fun saveCreated(entry: Entry): Boolean {
        val old = entries.firstOrNull { it.id == entry.id }
        upsert(
            if (old == null) {
                entry
            } else {
                entry.copy(favorite = old.favorite, folder = old.folder, memo = old.memo)
            }
        )
        return flush()
    }

    fun isScanned(rawValue: String): Boolean =
        entries.any { it.origin == Origin.SCANNED && it.rawValue == rawValue }

    /** Adds a scanned code; false when the history already has it (P2-5). */
    fun saveScanned(entry: Entry): Boolean {
        val idx = entries.indexOfFirst {
            it.origin == Origin.SCANNED && it.rawValue == entry.rawValue
        }
        if (idx < 0) {
            entries.add(0, entry)
            persistLibrary()
            return true
        }
        val old = entries[idx]
        val now = System.currentTimeMillis()
        // Auto-deletion counts in days, so hourly is precise enough.
        if (now - maxOf(old.createdAt, old.lastReadAt ?: 0L) > HOUR_MS) {
            entries[idx] = old.copy(lastReadAt = now)
            persistLibrary()
        }
        return false
    }

    fun delete(id: String) {
        entries.removeAll { it.id == id }
        persistLibrary()
    }

    fun deleteAllScanned() {
        entries.removeAll { it.origin == Origin.SCANNED }
        persistLibrary()
    }

    // ---- Ledgers ----

    private fun updateLedger(id: String, change: (LedgerSession) -> LedgerSession) {
        val idx = ledgers.indexOfFirst { it.id == id }
        if (idx < 0) return
        ledgers[idx] = change(ledgers[idx])
        persistLedgers()
    }

    fun startLedger(mode: CountMode = CountMode.EACH): String {
        val now = System.currentTimeMillis()
        val session = LedgerSession(name = defaultLedgerName(now), startedAt = now, countMode = mode)
        ledgers.add(0, session)
        persistLedgers()
        return session.id
    }

    fun addToLedger(id: String, entry: LedgerEntry): LedgerAddOutcome {
        var outcome = LedgerAddOutcome.ADDED
        updateLedger(id) { s -> s.withScan(entry).also { outcome = it.second }.first }
        return outcome
    }

    fun undoLastRead(id: String) = updateLedger(id) { it.withoutLastRead() }

    fun deleteLedgerEntry(id: String, entryId: String) =
        updateLedger(id) { s -> s.copy(entries = s.entries.filterNot { it.id == entryId }) }

    fun endLedger(id: String) =
        updateLedger(id) { if (it.isOpen) it.copy(endedAt = System.currentTimeMillis()) else it }

    fun renameLedger(id: String, name: String) = updateLedger(id) { it.copy(name = name) }

    fun setLedgerTarget(id: String, target: Int?) = updateLedger(id) { it.copy(target = target) }

    fun deleteLedger(id: String) {
        ledgers.removeAll { it.id == id }
        persistLedgers()
    }

    // ---- Backup ----

    /** Replaces the current data with [backup]; true when it is on disk. */
    fun applyImport(backup: Backup): Boolean {
        entries.clear()
        entries.addAll(backup.entries)
        persistLibrary()
        // The open form belongs to the replaced data: its input stays, but
        // saving it makes a new entry instead of overwriting a restored one.
        createState.editingId = null
        createState.lastSavedKey = null
        if (backup.ledgers != null) {
            ledgers.clear()
            ledgers.addAll(backup.ledgers)
            persistLedgers()
            val active = scanState.activeSessionId
            if (active != null && ledgers.none { it.id == active }) scanState.leaveContinuousMode()
        }
        return flush()
    }

    // ---- Create form drafts ----

    private fun hasUnsavedInput(): Boolean = createState.fields.values.any { it.isNotBlank() } &&
        createState.lastSavedKey != createFormKey(
            createState.type, createState.fields.toMap(), createState.ecLabel,
            createState.pngSize, createState.margin,
        )

    /** Applies a draft to the create form, replacing what is there. */
    fun applyDraft(draft: PendingDraft) {
        when (draft) {
            is PendingDraft.TextDraft -> {
                createState.reset()
                createState.type = CreateType.TEXT
                createState.fields["text"] = draft.text
            }
            is PendingDraft.GeoDraft -> {
                createState.reset()
                createState.type = CreateType.GEO
                createState.fields.putAll(draft.fields)
            }
            is PendingDraft.EditDraft -> {
                val e = draft.entry
                val t = e.createType ?: return
                createState.reset()
                createState.type = t
                createState.fields.putAll(e.fields)
                createState.editingId = e.id
                // P2-7: the drawing settings travel with the entry.
                createState.ecLabel = e.ecLevel ?: "M"
                createState.pngSize = e.pngSize ?: 1024
                createState.margin = e.qrMargin ?: 2
                createState.lastSavedKey = createFormKey(
                    t, e.fields, createState.ecLabel, createState.pngSize, createState.margin,
                )
            }
        }
    }

    /**
     * Offers a draft to the create form. Applies it immediately (and
     * returns true) when the form is empty; when the user has input of
     * their own, the draft is parked in [pendingDraft] for the
     * confirmation dialog instead of silently replacing it (R2-6).
     */
    fun requestDraft(draft: PendingDraft): Boolean {
        if (draft is PendingDraft.EditDraft) {
            // B-22: an entry with no create type (hand-made backup) has
            // nothing to re-edit; consume the request without a fuss.
            if (draft.entry.createType == null) return false
            // Re-editing the entry already open in the form keeps the
            // changes made there so far.
            // Without changes the stored entry is what counts.
            if (draft.entry.id == createState.editingId) {
                if (!hasUnsavedInput()) applyDraft(draft)
                return true
            }
        }
        if (!createState.hasContent()) {
            applyDraft(draft)
            return true
        }
        pendingDraft = draft
        return false
    }

    // ---- Surviving process death ----

    private var uiInUse = false

    /**
     * True only for the first Activity of this model: a rebuilt one finds
     * everything still here and must not act on its old intent again.
     */
    fun takeFirstUse(): Boolean = !uiInUse.also { uiInUse = true }

    fun saveUi(): Bundle = Bundle().apply {
        putInt("tab", tab)
        onboarding?.let {
            putInt("onboardingPage", it.page)
            putString("onboardingFocus", it.focus?.name)
        }
        // The system refuses oversized state and ends the app for it.
        if (createState.fields.values.sumOf { it.length } <= MAX_SAVED_CHARS) {
            putBundle("fields", Bundle().apply {
                createState.fields.forEach { (k, v) -> putString(k, v) }
            })
            putString("type", createState.type.name)
            putString("ec", createState.ecLabel)
            putInt("pngSize", createState.pngSize)
            putInt("margin", createState.margin)
            putString("editingId", createState.editingId)
            putString("lastSavedKey", createState.lastSavedKey)
        }
        putString("ledger", scanState.activeSessionId.takeIf { scanState.continuousMode })
        putBoolean("paused", scanState.continuousPaused)
        putString("ledgerView", scanState.ledgerView.name)
        putString("ledgerDetail", scanState.ledgerDetailId)
    }

    fun restoreUi(b: Bundle) {
        tab = b.getInt("tab")
        onboarding = if (b.containsKey("onboardingPage")) {
            OnboardingState(
                page = b.getInt("onboardingPage"),
                focus = OnboardingFocus.entries
                    .firstOrNull { it.name == b.getString("onboardingFocus") },
            )
        } else {
            null
        }
        b.getBundle("fields")?.let { f ->
            f.keySet().forEach { k -> f.getString(k)?.let { createState.fields[k] = it } }
            createState.type =
                CreateType.entries.firstOrNull { it.name == b.getString("type") } ?: CreateType.URL
            createState.ecLabel = b.getString("ec") ?: "M"
            createState.pngSize = b.getInt("pngSize", createState.pngSize)
            createState.margin = b.getInt("margin", createState.margin)
            createState.editingId = b.getString("editingId")
            createState.lastSavedKey = b.getString("lastSavedKey")
        }
        val active = b.getString("ledger")
        if (active != null && ledgers.any { it.id == active && it.isOpen }) {
            scanState.enterContinuousMode(active)
            scanState.continuousPaused = b.getBoolean("paused")
        }
        scanState.ledgerDetailId = b.getString("ledgerDetail")
        scanState.ledgerView = LedgerView.entries
            .firstOrNull { it.name == b.getString("ledgerView") } ?: LedgerView.HIDDEN
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
        const val MAX_SAVED_CHARS = 100_000
    }
}
