package app.qrikkiyomi

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.LatestWriter
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.Store
import app.qrikkiyomi.core.pruneAgedScans

/**
 * v0.6.0: the library and the ledgers, once per process. Sharing into the
 * app can open a second MainActivity in another task; with a list each,
 * the older one's next save would erase what the newer one had added,
 * because a save always writes the whole list.
 */
class LibraryData private constructor(private val app: Application) {

    val store = Store(app)
    val entries = mutableStateListOf<Entry>()
    val ledgers = mutableStateListOf<LedgerSession>()

    // Every read is saved, and at a busy desk reads come several times a
    // second, so the writing happens off the main thread. [flush] makes
    // sure it is finished before the app may be stopped.
    private val libraryWriter = LatestWriter("save-library")
    private val ledgerWriter = LatestWriter("save-ledgers")
    private var libraryFailed by mutableStateOf(false)
    private var ledgersFailed by mutableStateOf(false)

    /** True while what is on screen has not reached the disk. */
    val saveFailed: Boolean get() = libraryFailed || ledgersFailed

    /** True until the user has been told that stored data was unreadable. */
    var loadProblem by mutableStateOf(false)

    init {
        entries.addAll(store.load())
        ledgers.addAll(store.loadLedgers())
        loadProblem = store.loadProblem
    }

    /**
     * FR-LIB-02 / UX-13-3: drops aged scan history when the user enabled
     * auto-deletion. R2-11: favourites are exempt.
     */
    fun pruneAged() {
        val kept = pruneAgedScans(entries.toList(), store.autoDeleteDays, System.currentTimeMillis())
        if (kept.size == entries.size) return
        entries.clear()
        entries.addAll(kept)
        persistLibrary()
    }

    fun persistLibrary() {
        val snapshot = entries.toList()
        libraryWriter.submit { libraryFailed = !store.saveAll(snapshot) }
    }

    fun persistLedgers() {
        val snapshot = ledgers.toList()
        ledgerWriter.submit { ledgersFailed = !store.saveLedgers(snapshot) }
    }

    /** Waits for the saves in progress; true when all of them succeeded. */
    fun flush(): Boolean {
        val done = libraryWriter.flush() and ledgerWriter.flush()
        return done && !saveFailed
    }

    companion object {
        private var current: LibraryData? = null

        /** Main thread only, like everything that touches the lists. */
        fun of(app: Application): LibraryData =
            current?.takeIf { it.app === app } ?: LibraryData(app).also { current = it }
    }
}
