package app.qrikkiyomi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.CreateType
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.LedgerAddOutcome
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.Origin
import app.qrikkiyomi.ui.CountModeContent
import app.qrikkiyomi.ui.LedgerCompareContent
import app.qrikkiyomi.ui.CreateScreen
import app.qrikkiyomi.ui.CreateState
import app.qrikkiyomi.ui.DetectedCode
import app.qrikkiyomi.ui.LedgerEntryContent
import app.qrikkiyomi.ui.LedgerView
import app.qrikkiyomi.ui.LibraryScreen
import app.qrikkiyomi.ui.QrTheme
import app.qrikkiyomi.ui.ResultContent
import app.qrikkiyomi.ui.ScanScreen
import app.qrikkiyomi.ui.DetectionPin
import app.qrikkiyomi.ui.ScanState
import app.qrikkiyomi.ui.SettingsScreen
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pre-delivery UI verification (docs/VERIFICATION.md): the app's main
 * screens rendered on the JVM by Robolectric's native graphics and
 * pinned to golden screenshots by Roborazzi. There is no emulator in
 * the build VM, so this is what catches a collapsed / overflowing /
 * blank layout before an APK ships.
 *
 * Golden files live in src/test/screenshots/. Record them with
 * `./run-tests.sh record`, verify with `./run-tests.sh verify`.
 *
 * The shots are taken with Roborazzi's composable capture, which hosts
 * the content in its own Robolectric-registered activity — the Compose
 * test rule's ComponentActivity cannot be resolved by Robolectric
 * because no manifest declares it.
 *
 * The content is wrapped in a Surface with the theme background, the
 * same content-colour provision the real screens get from MainActivity's
 * Scaffold. Without it, LocalContentColor stays black in the capture
 * host and every Text without an explicit colour renders invisibly
 * black-on-black — a harness artifact, not app behaviour (checked
 * against the device-confirmed screens 2026-11-23).
 *
 * The night qualifier pins the dark colour scheme (the art direction's
 * primary presentation) so goldens are stable across machines.
 *
 * The scan screen is covered in the states that do not need a real
 * camera: the permission-rationale state (what the first-run pages lead
 * to when the camera is refused; those pages are in OnboardingTest) and
 * the image mode with detections.
 * The live-camera state itself cannot be rendered without a device.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [35],
    qualifiers = "w411dp-h891dp-night",
    application = QrTestApplication::class,
)
class ScreenScreenshotTest {

    private fun shot(name: String, content: @Composable () -> Unit) {
        val dir = File("src/test/screenshots")
        dir.mkdirs()
        captureRoboImage(file = File(dir, name)) {
            QrTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
    }

    private fun scanScreenContent(
        state: ScanState,
        ledgers: List<LedgerSession> = emptyList(),
        activeSession: LedgerSession? = null,
    ): @Composable () -> Unit = {
        ScanScreen(
            state = state,
            sharedImageUri = null,
            onSharedImageConsumed = {},
            autoSaveHistory = true,
            autoSaveOnDetect = true,
            autoCopyOnDetect = false,
            vibrateOnDetect = true,
            soundOnDetect = false,
            multiHintDone = false,
            onMultiHintDone = {},
            permissionRequestedBefore = false,
            onPermissionRequested = {},
            isInLibrary = { false },
            onScanned = {},
            onSaveEntries = { 0 },
            onMakeQrFromText = {},
            ledgers = ledgers,
            activeSession = activeSession,
            warnOnLedgerDuplicate = true,
            onLedgerStart = { "shot-session" },
            onLedgerAdd = { _, _ -> LedgerAddOutcome.ADDED },
            onLedgerUndoLast = {},
            onLedgerDeleteEntry = { _, _ -> },
            onLedgerEnd = {},
            onLedgerRename = { _, _ -> },
            onLedgerTarget = { _, _ -> },
            onLedgerDelete = {},
        )
    }

    /** A finished-looking session fixture shared by the Phase 2 shots. */
    private fun ledgerFixture(): LedgerSession = LedgerSession(
        id = "shot-ledger",
        name = "倉庫 棚卸し",
        startedAt = 1763776800000L,
        endedAt = 1763780400000L,
        entries = listOf(
            LedgerEntry(
                id = "le-1",
                rawValue = "https://example.com/ticket/001",
                formatName = "QR_CODE",
                kind = CodeKind.URL,
                scannedAt = 1763776860000L,
            ),
            LedgerEntry(
                id = "le-2",
                rawValue = "4901234567890",
                formatName = "EAN_13",
                kind = CodeKind.TEXT,
                scannedAt = 1763776920000L,
            ),
            LedgerEntry(
                id = "le-3",
                rawValue = "https://example.com/ticket/001",
                formatName = "QR_CODE",
                kind = CodeKind.URL,
                scannedAt = 1763776980000L,
            ),
        ),
    )

    /** A reception desk that has just seen a ticket for the second time. */
    private fun receptionFixture(): LedgerSession = ledgerFixture().run {
        copy(name = "学祭 受付", endedAt = null, entries = entries.take(2), countMode = CountMode.ONCE)
    }

    /** First launch: no camera permission yet — reason first, then the ask. */
    @Test
    fun scan_permissionRationale() {
        shot("scan_permission.png", scanScreenContent(ScanState()))
    }

    /** Image mode: the still image, its pins, and the result list below. */
    @Test
    fun scan_imageModeWithDetections() {
        shot("scan_image_mode.png", scanScreenContent(imageModeFixture()))
    }

    /** The same picture while counting: one of its codes is already read. */
    @Test
    fun scan_ledgerPicture() {
        val session = receptionFixture().run {
            copy(entries = entries + entries.first().copy(id = "p", rawValue = "https://example.com/first"))
        }
        val state = imageModeFixture().apply {
            continuousMode = true
            activeSessionId = session.id
        }
        shot(
            "scan_ledger_picture.png",
            scanScreenContent(state, ledgers = listOf(session), activeSession = session),
        )
    }

    private fun imageModeFixture(): ScanState {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(0xFFDDDDDD.toInt())
            val paint = Paint().apply { color = 0xFF222222.toInt() }
            drawRect(150f, 120f, 350f, 320f, paint)
            drawRect(480f, 300f, 640f, 460f, paint)
        }
        return ScanState().apply {
            imageMode = true
            imageBitmap = bitmap
            // v0.4.3 (MINIMAL N-1): the real flow no longer sets a
            // success note for image scans — the list heading announces
            // the count — so the fixture does not set one either.
            detections.addAll(
                listOf(
                    DetectedCode(
                        rawValue = "https://example.com/first",
                        formatName = "QR_CODE",
                        kind = CodeKind.URL,
                        count = 1,
                        centerX = 250f, centerY = 220f,
                        frameW = 800, frameH = 600,
                    ),
                    DetectedCode(
                        rawValue = "WIFI:T:WPA;S:HomeWifi;P:secret123;;",
                        formatName = "QR_CODE",
                        kind = CodeKind.WIFI,
                        count = 2,
                        centerX = 560f, centerY = 380f,
                        frameW = 800, frameH = 600,
                    ),
                )
            )
        }
    }

    /**
     * Phase 2 (v0.5.0): continuous mode mid-session — the counter
     * (2件・読み済みの警告）, the desk actions, and the ledger rows
     * newest-first. (v0.5.1 MINIMAL
     * round 3: the counter's 直近 copy and 一時停止中 chip are gone —
     * the top ledger row and the pause button's label carry them.)
     * The preview area shows the permission rationale because
     * Robolectric has no camera permission; on a device it is the
     * live preview.
     */
    @Test
    fun scan_ledgerActive() {
        val session = receptionFixture()
        val state = ScanState().apply {
            continuousMode = true
            activeSessionId = session.id
            lastLedgerDuplicate = true
        }
        shot(
            "scan_ledger_active.png",
            scanScreenContent(state, ledgers = listOf(session), activeSession = session),
        )
    }

    /** Counting towards an expected number, and before one is given. */
    @Test
    fun scan_ledgerTarget() {
        for ((name, target) in listOf("scan_ledger_target.png" to 60, "scan_ledger_no_target.png" to null)) {
            val session = receptionFixture().copy(target = target)
            val state = ScanState().apply {
                continuousMode = true
                activeSessionId = session.id
            }
            shot(name, scanScreenContent(state, ledgers = listOf(session), activeSession = session))
        }
    }

    /** The same with large text, where it goes under the count. */
    @Test
    @Config(qualifiers = "w320dp-h800dp-night", fontScale = 2f)
    fun large_text_ledger_target() {
        val session = receptionFixture().copy(target = 1)
        val state = ScanState().apply {
            continuousMode = true
            activeSessionId = session.id
        }
        shot(
            "large_text_ledger_target.png",
            scanScreenContent(state, ledgers = listOf(session), activeSession = session),
        )
    }

    /** v0.9.0: the one question before counting. */
    @Test
    fun count_modeChoice() {
        shot("count_mode_choice.png") { CountModeContent(onChoose = {}) }
    }

    @Test
    @Config(qualifiers = LIGHT)
    fun light_count_modeChoice() {
        shot("light_count_mode_choice.png") { CountModeContent(onChoose = {}) }
    }

    /** This month's inventory next to last month's: what has to be found. */
    private fun compareShot(name: String) {
        val before = ledgerFixture().copy(name = "先月の棚卸し")
        val now = before.copy(
            id = "now",
            entries = listOf(
                before.entries.first(),
                before.entries.first().copy(id = "new", rawValue = "4909876543210", kind = CodeKind.TEXT, formatName = "EAN_13"),
            ),
        )
        shot(name) { LedgerCompareContent(now, listOf(before), before, onChoose = {}) }
    }

    @Test
    fun ledger_compare() = compareShot("ledger_diff.png")

    @Test
    @Config(qualifiers = "w320dp-h800dp-night", fontScale = 2f)
    fun large_text_ledger_compare() = compareShot("large_text_ledger_diff.png")

    /** Phase 2: the ledger book — one finished, one unfinished session. */
    @Test
    fun ledger_list() {
        val open = LedgerSession(
            id = "shot-ledger-open",
            name = "11/22 10:00 の台帳",
            startedAt = 1763773200000L,
            endedAt = null,
            entries = ledgerFixture().entries,
        )
        val state = ScanState().apply { ledgerView = LedgerView.LIST }
        shot(
            "ledger_list.png",
            scanScreenContent(state, ledgers = listOf(ledgerFixture(), open)),
        )
    }

    /** Phase 2: one session's record — rows in scan order, CSV action. */
    @Test
    fun ledger_detail() {
        val session = ledgerFixture()
        val state = ScanState().apply {
            ledgerView = LedgerView.DETAIL
            ledgerDetailId = session.id
        }
        shot(
            "ledger_detail.png",
            scanScreenContent(state, ledgers = listOf(session)),
        )
    }

    /** Create: URL type with input — live QR preview pinned on top. */
    @Test
    fun create_urlForm() {
        val state = CreateState().apply {
            type = CreateType.URL
            fields["url"] = "https://example.com/qr-ikkiyomi"
        }
        shot("create_url.png") {
            CreateScreen(state = state, onSaved = { true }, onGoLibrary = {})
        }
    }

    /** Library with nothing in it: the centred empty guide. */
    @Test
    fun library_empty() {
        shot("library_empty.png") {
            LibraryScreen(
                entries = emptyList(),
                onUpdate = {}, onAdd = {}, onDelete = {},
                onEditCreated = {}, onMakeQrFromText = {}, onGoScan = {},
            )
        }
    }

    /** Library with a created QR, a favourite scan, and a folder. */
    @Test
    fun library_entries() {
        val entries = listOf(
            Entry(
                id = "shot-1",
                origin = Origin.CREATED,
                rawValue = "https://example.com/my-qr",
                formatName = "QR_CODE",
                kind = CodeKind.URL,
                createdAt = 1763676000000L,
                createType = CreateType.URL,
                fields = mapOf("url" to "https://example.com/my-qr"),
            ),
            Entry(
                id = "shot-2",
                origin = Origin.SCANNED,
                rawValue = "WIFI:T:WPA;S:CafeWifi;P:coffee123;;",
                formatName = "QR_CODE",
                kind = CodeKind.WIFI,
                createdAt = 1763589600000L,
                favorite = true,
                folder = "お店",
                memo = "レジ横のWi-Fi",
            ),
            Entry(
                id = "shot-3",
                origin = Origin.SCANNED,
                rawValue = "4901234567890",
                formatName = "EAN_13",
                kind = CodeKind.TEXT,
                createdAt = 1763503200000L,
            ),
        )
        shot("library_entries.png") {
            LibraryScreen(
                entries = entries,
                onUpdate = {}, onAdd = {}, onDelete = {},
                onEditCreated = {}, onMakeQrFromText = {}, onGoScan = {},
            )
        }
    }

    /** Settings: defaults as a fresh install shows them, with 3 entries. */
    @Test
    fun settings_defaults() {
        shot("settings.png") {
            SettingsScreen(
                autoSaveOnDetect = true,
                onToggleAutoSaveOnDetect = {},
                autoSaveHistory = true,
                onToggleAutoSave = {},
                autoCopyOnDetect = false,
                onToggleAutoCopyOnDetect = {},
                vibrateOnDetect = true,
                onToggleVibrate = {},
                soundOnDetect = false,
                onToggleSound = {},
                warnOnLedgerDuplicate = true,
                onToggleWarnOnLedgerDuplicate = {},
                autoDeleteDays = 0,
                onSetAutoDeleteDays = {},
                onExportBackup = {},
                onImportBackup = {},
                onDeleteAllHistory = {},
                onShowGuide = {},
                entryCount = 3,
                scannedCount = 3,
                ledgerCount = 1,
            )
        }
    }

    /**
     * Result sheet content for a shortened URL: host first, warning
     * shown. v0.4.4 (J-1): rendered as the scan sheet renders it —
     * raw block folded, only the "生データを表示" button is present.
     * v0.5.4 (GAP_GAMMA): the scheme is split out before the host and
     * the read code itself is shown as a QR under the actions.
     */
    @Test
    fun resultSheet_shortUrl() {
        shot("result_short_url.png") {
            ResultContent(
                rawValue = "https://bit.ly/3AbCdEf",
                formatName = "QR_CODE",
                onMakeQrFromText = {},
                collapseRawByDefault = true,
                showQrPreview = true,
            )
        }
    }

    /**
     * v0.5.4 (GAP_GAMMA): a contact carrying an address — the address
     * field row (Place glyph) and the "住所を地図で開く" auxiliary
     * action join the sheet; without an ADR neither appears.
     */
    @Test
    fun resultSheet_contactWithAddress() {
        shot("result_contact.png") {
            ResultContent(
                rawValue = "BEGIN:VCARD\nVERSION:3.0\nFN:山田太郎\n" +
                    "TEL:09012345678\nEMAIL:taro@example.com\n" +
                    "ADR;TYPE=HOME:;;千代田1-1;千代田区;東京都;100-0001;日本\nEND:VCARD",
                formatName = "QR_CODE",
                onMakeQrFromText = {},
                collapseRawByDefault = true,
                showQrPreview = true,
            )
        }
    }

    // ---- v0.6.0 ----

    /** A product barcode, re-drawn as a QR: the sheet says it is not the original. */
    @Test
    fun resultSheet_barcode() {
        shot("result_barcode.png") {
            ResultContent(
                rawValue = "4901234567894",
                formatName = "EAN_13",
                onMakeQrFromText = {},
                collapseRawByDefault = true,
                showQrPreview = true,
            )
        }
    }

    /** A host that is not a well-formed name: the strong warning. */
    @Test
    fun resultSheet_malformedHost() {
        shot("result_malformed_host.png") {
            ResultContent(
                rawValue = "https://exa_mple..com/login",
                formatName = "QR_CODE",
                onMakeQrFromText = {},
                collapseRawByDefault = true,
                showQrPreview = true,
            )
        }
    }

    // The light theme is what most phones show by day; until v0.6.0 no
    // picture of it was checked at all.

    @Test
    @Config(qualifiers = LIGHT)
    fun light_scan_ledgerActive() {
        val session = receptionFixture()
        val state = ScanState().apply {
            continuousMode = true
            activeSessionId = session.id
            lastLedgerDuplicate = true
        }
        shot(
            "light_scan_ledger_active.png",
            scanScreenContent(state, ledgers = listOf(session), activeSession = session),
        )
    }

    @Test
    @Config(qualifiers = LIGHT)
    fun light_createForm() {
        val state = CreateState().apply {
            type = CreateType.URL
            fields["url"] = "https://example.com/qr-ikkiyomi"
        }
        shot("light_create_url.png") {
            CreateScreen(state = state, onSaved = { true }, onGoLibrary = {})
        }
    }

    @Test
    @Config(qualifiers = LIGHT)
    fun light_resultSheet_shortUrl() {
        shot("light_result_short_url.png") {
            ResultContent(
                rawValue = "https://bit.ly/3AbCdEf",
                formatName = "QR_CODE",
                onMakeQrFromText = {},
                collapseRawByDefault = true,
                showQrPreview = true,
            )
        }
    }

    // ---- v0.7.0 ----

    @Test
    @Config(qualifiers = LIGHT)
    fun light_ledger_detail() {
        val session = ledgerFixture()
        val state = ScanState().apply {
            ledgerView = LedgerView.DETAIL
            ledgerDetailId = session.id
        }
        shot("light_ledger_detail.png", scanScreenContent(state, ledgers = listOf(session)))
    }

    /** Pins over the camera: counted as rows 12 and 128, and not counted. */
    @Test
    fun detection_pins() {
        val code = DetectedCode(
            rawValue = "4901234567890", formatName = "EAN_13", kind = CodeKind.TEXT,
            count = 1, centerX = 0f, centerY = 0f, frameW = 1, frameH = 1,
        )
        shot("detection_pins.png") {
            Row(modifier = Modifier.background(Color.Gray)) {
                listOf(12, 128, null).forEach { DetectionPin(it, code, opened = false, onClick = null) }
            }
        }
    }

    /** The reception form: who came, in order, with no counts. */
    @Test
    fun ledger_detailOnce() {
        val session = receptionFixture().copy(endedAt = 1763780400000L)
        val state = ScanState().apply {
            ledgerView = LedgerView.DETAIL
            ledgerDetailId = session.id
        }
        shot("ledger_detail_once.png", scanScreenContent(state, ledgers = listOf(session)))
    }

    /** An unfinished inventory with large text: the longest button labels. */
    @Test
    @Config(qualifiers = "w320dp-h800dp-night", fontScale = 2f)
    fun large_text_ledger_detail() {
        val session = ledgerFixture().copy(name = "倉庫 棚卸し", endedAt = null)
        val state = ScanState().apply {
            ledgerView = LedgerView.DETAIL
            ledgerDetailId = session.id
        }
        shot("large_text_ledger_detail.png", scanScreenContent(state, ledgers = listOf(session)))
    }

    /** One read opened from its row: the only place to delete it. */
    @Test
    fun ledger_entry() {
        val entry = ledgerFixture().entries[2]
        shot("ledger_entry.png") {
            LedgerEntryContent(index = 2, entry = entry, nth = 2, onDelete = {})
        }
    }

    /** A narrow phone, large text, a four-digit count: nothing may fall off. */
    @Test
    @Config(qualifiers = "w320dp-h800dp-night", fontScale = 2f)
    fun large_text_ledger_active() {
        val session = ledgerFixture().copy(
            endedAt = null,
            entries = List(1234) {
                LedgerEntry(
                    id = "n-$it", rawValue = "https://example.com/ticket/${it % 1200}",
                    formatName = "QR_CODE", kind = CodeKind.URL,
                    // Twelve at a time; the last reading brought ten.
                    scannedAt = 1763776860000L + it / 12,
                )
            },
        )
        val state = ScanState().apply {
            continuousMode = true
            activeSessionId = session.id
            lastLedgerDuplicate = true
        }
        shot(
            "large_text_ledger_active.png",
            scanScreenContent(state, ledgers = listOf(session), activeSession = session),
        )
    }

    private companion object {
        const val LIGHT = "w411dp-h891dp-notnight"
    }
}
