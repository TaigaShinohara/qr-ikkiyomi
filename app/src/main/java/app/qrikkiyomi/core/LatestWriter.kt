package app.qrikkiyomi.core

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * v0.6.0: runs file writes off the main thread, one at a time. When
 * several are waiting only the newest runs: each job writes a complete
 * snapshot, so an older one has nothing to add.
 */
class LatestWriter(name: String) {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, name).apply { isDaemon = true }
    }
    private val pending = AtomicReference<(() -> Unit)?>(null)

    fun submit(job: () -> Unit) {
        if (pending.getAndSet(job) == null) {
            executor.execute { pending.getAndSet(null)?.invoke() }
        }
    }

    /** Waits until everything submitted so far is written. */
    fun flush(timeoutMs: Long = 3000L): Boolean = runCatching {
        executor.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS)
    }.isSuccess
}
