package app.qrikkiyomi

import app.qrikkiyomi.ui.DetectedCode
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import android.media.ToneGenerator
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.qrikkiyomi.core.Backup
import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.CreateType
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.Origin
import app.qrikkiyomi.core.Store
import app.qrikkiyomi.core.pruneAgedScans
import app.qrikkiyomi.ui.LedgerView
import app.qrikkiyomi.ui.targetDigits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToneGenerator
import java.io.File

/** v0.6.0: defects of v0.5.4 that need the real Activity, or real files. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-night", application = QrTestApplication::class)
class RegressionUiTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun waitFor(text: String) {
        try {
            rule.waitUntil(10_000) {
                rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: ComposeTimeoutException) {
            val shown = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
                .fetchSemanticsNodes().map { it.config[SemanticsProperties.Text] }
            throw AssertionError("「$text」がない。画面: $shown", e)
        }
    }

    /** Acts like a user: waits for the thing, taps it, lets it settle. */
    private fun tap(text: String, scroll: Boolean = false) {
        waitFor(text)
        val node = rule.onNodeWithText(text)
        if (scroll) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    private fun model(scenario: ActivityScenario<MainActivity>): AppModel {
        lateinit var m: AppModel
        scenario.onActivity { m = ViewModelProvider(it)[AppModel::class.java] }
        return m
    }

    private fun scanned(id: String, raw: String, at: Long = System.currentTimeMillis()) = Entry(
        id = id, origin = Origin.SCANNED, rawValue = raw, formatName = "QR_CODE",
        kind = CodeKind.TEXT, createdAt = at,
    )

    private fun ledger(id: String, vararg raws: String) = LedgerSession(
        id = id, name = "受付", startedAt = 1L,
        entries = raws.map { LedgerEntry(rawValue = it, formatName = "QR_CODE", kind = CodeKind.TEXT) },
    )

    @Test
    fun reeditingKeepsMemoFolderAndFavorite() {
        Store(context).saveAll(
            listOf(
                Entry(
                    id = "a", origin = Origin.CREATED, rawValue = "https://example.com/1",
                    formatName = "QR_CODE", kind = CodeKind.URL, createType = CreateType.URL,
                    fields = mapOf("url" to "https://example.com/1"),
                    favorite = true, folder = "仕事", memo = "大事なメモ",
                )
            )
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("宝箱")
            tap("example.com/1")
            tap("再編集", scroll = true)
            rule.onNode(hasSetTextAction()).performTextReplacement("https://example.com/2")
            tap("変更を保存", scroll = true)
            rule.waitForIdle()
            val e = Store(context).load().single()
            assertEquals("https://example.com/2", e.rawValue)
            assertEquals("大事なメモ", e.memo)
            assertEquals("仕事", e.folder)
            assertTrue(e.favorite)
        }
    }

    @Test
    fun rebuildingTheScreenKeepsDraftAndTab() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("作る")
            rule.onNode(hasSetTextAction()).performTextInput("https://example.com/draft")
            scenario.recreate()
            rule.waitForIdle()
            waitFor("https://example.com/draft")
        }
    }

    @Test
    fun workInProgressSurvivesTheEndOfTheProcess() {
        val app = context as android.app.Application
        val before = AppModel(app)
        before.tab = 1
        before.createState.fields["url"] = "https://example.com/draft"
        val id = before.startLedger()
        before.scanState.enterContinuousMode(id)
        val saved = before.saveUi()
        assertTrue(before.flush())

        val after = AppModel(app)
        assertTrue(Store(context).loadLedgers().single().isOpen)
        after.restoreUi(saved)
        assertEquals(1, after.tab)
        assertEquals("https://example.com/draft", after.createState.fields["url"])
        assertTrue(after.scanState.continuousMode)
        assertEquals(id, after.scanState.activeSessionId)
    }

    @Test
    fun rebuildingTheScreenDoesNotRepeatAShare() {
        val share = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "共有した文")
        ActivityScenario.launch<MainActivity>(share).use { scenario ->
            assertEquals("共有した文", model(scenario).createState.fields["text"])
            model(scenario).createState.fields["text"] = "書き直した文"
            scenario.recreate()
            assertEquals("書き直した文", model(scenario).createState.fields["text"])
            assertNull(model(scenario).pendingDraft)
        }
    }

    @Test
    fun aSharedImageLeavesTheLedgerRunning() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            lateinit var id: String
            scenario.onActivity {
                id = m.startLedger()
                m.scanState.enterContinuousMode(id)
            }
            scenario.onActivity {
                val launched = it.intent
                it.intentForTest(
                    Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://nowhere/x.png"))
                )
                // ActivityScenario recognises its Activity by the intent.
                it.intent = launched
            }
            assertTrue(m.scanState.continuousMode)
            assertTrue(m.ledgers.single { it.id == id }.isOpen)
            // There is no such picture; the ledger says so and goes on.
            waitFor("画像を開けませんでした")
            waitFor("一時停止")
        }
    }

    private fun MainActivity.intentForTest(intent: Intent) =
        MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
            .apply { isAccessible = true }.invoke(this, intent)

    @Test
    fun backLeavesTheLedgerListNotTheApp() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("台帳（0）")
            assertEquals(LedgerView.LIST, model(scenario).scanState.ledgerView)
            scenario.onActivity {
                it.onBackPressedDispatcher.onBackPressed()
                assertFalse(it.isFinishing)
            }
            assertEquals(LedgerView.HIDDEN, model(scenario).scanState.ledgerView)
        }
    }

    @Test
    fun aLedgerRowIsDeletedFromInsideTheRow() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                m.applyImport(Backup(emptyList(), listOf(ledger("l", "one", "two"))))
                m.scanState.ledgerDetailId = "l"
                m.scanState.ledgerView = LedgerView.DETAIL
            }
            tap("two")
            assertEquals(2, m.ledgers.single().entries.size)
            tap("この行を削除")
            assertEquals(2, m.ledgers.single().entries.size)
            tap("削除")
            assertEquals(listOf("one"), m.ledgers.single().entries.map { it.rawValue })
        }
    }

    @Test
    fun anInventoryShowsHowManyOfEachAndTakesOneBack() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                m.applyImport(Backup(emptyList(), listOf(ledger("l", "can", "box", "can"))))
                m.scanState.ledgerDetailId = "l"
                m.scanState.ledgerView = LedgerView.DETAIL
            }
            waitFor("2個")
            waitFor("個数をCSVで書き出す")
            tap("can")
            tap("この行を削除")
            tap("削除")
            assertEquals(listOf("can", "box"), m.ledgers.single().entries.map { it.rawValue })
            tap("読んだ順")
            waitFor("CSVで書き出す")
        }
    }

    @Test
    fun theExpectedCountTakesOnlyDigits() {
        assertEquals("12", targetDigits("１2件"))
        assertEquals("", targetDigits("なし"))
        assertEquals("12345", targetDigits("1234567"))
    }

    // Typing it in is checked on the emulator (smoke-test.sh): a text field
    // in a dialog never comes to rest under Robolectric.
    @Test
    fun theExpectedCountShowsWhatIsLeft() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity { m.scanState.enterContinuousMode(m.startLedger()) }
            waitFor("予定の件数を入れる")
            val id = m.ledgers.single().id
            fun setTarget(target: Int?) {
                scenario.onActivity { m.setLedgerTarget(id, target) }
                // After other tests in the same JVM nothing announces a
                // change made from outside the screen.
                Snapshot.sendApplyNotifications()
            }
            setTarget(12)
            waitFor("あと12件")
            setTarget(null)
            waitFor("予定の件数を入れる")
        }
    }

    @Test
    fun aReceptionLedgerHasNoCountsToShow() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                val once = ledger("l", "ticket").copy(countMode = CountMode.ONCE)
                m.applyImport(Backup(emptyList(), listOf(once)))
                m.scanState.ledgerDetailId = "l"
                m.scanState.ledgerView = LedgerView.DETAIL
            }
            waitFor("CSVで書き出す")
            rule.onNodeWithText("種類ごと").assertDoesNotExist()
        }
    }

    private fun detected(raw: String, count: Int = 1) = DetectedCode(
        rawValue = raw, formatName = "QR_CODE", kind = CodeKind.TEXT, count = count,
        centerX = 10f, centerY = 10f, frameW = 100, frameH = 100,
    )

    /** What was found in a picture is counted from there, without re-reading. */
    private fun countFromPicture(mode: String): List<String> {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                m.scanState.imageBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                m.scanState.imageMode = true
                m.scanState.detections.addAll(listOf(detected("a"), detected("b", count = 2)))
            }
            tap("この3件から数える")
            assertTrue(m.ledgers.isEmpty())
            tap(mode)
            waitFor("一時停止")
            assertTrue(m.scanState.continuousMode)
            assertFalse(m.scanState.imageMode)
            val counted = m.ledgers.single().entries.map { it.rawValue }
            // What came in together goes back together.
            tap("${counted.size}件戻す")
            waitFor("1件戻す")
            assertTrue(m.ledgers.single().entries.isEmpty())
            return counted
        }
    }

    /** A picture shown while a ledger that has "a" is running, even paused. */
    private fun addPicture(mode: CountMode, button: String): List<String> {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                val id = m.startLedger(mode)
                m.addToLedger(id, LedgerEntry(rawValue = "a", formatName = "QR_CODE", kind = CodeKind.TEXT))
                m.scanState.enterContinuousMode(id)
                m.scanState.continuousPaused = true
                // On the desk, and already counted.
                m.scanState.ledgerReads.startFrom(mapOf("desk" to 1))
                m.scanState.imageBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                m.scanState.imageMode = true
                m.scanState.detections.addAll(listOf(detected("a"), detected("b", count = 2)))
            }
            Snapshot.sendApplyNotifications()
            tap(button)
            waitFor("再開する")
            assertTrue(m.scanState.continuousMode)
            assertFalse(m.scanState.imageMode)
            assertTrue(m.scanState.ledgerReads.onFrame(mapOf("desk" to 1), 1_000L).isEmpty())
            assertTrue(m.entries.isEmpty())
            return m.ledgers.single().entries.map { it.rawValue }
        }
    }

    @Test
    fun aPictureAddsEveryCopyToARunningLedger() =
        assertEquals(listOf("a", "a", "b", "b"), addPicture(CountMode.EACH, "台帳に3件足す"))

    @Test
    fun aPictureAddsOnlyWhatIsNewWhenCountingOnce() =
        assertEquals(listOf("a", "b"), addPicture(CountMode.ONCE, "台帳に1件足す"))

    @Test
    fun aLedgerShowsWhatItLacksComparedWithAnother() {
        Store(context).saveLedgers(
            listOf(ledger("now", "a", "c"), ledger("before", "a", "a", "b").copy(name = "先月")),
        )
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity {
                m.scanState.ledgerDetailId = "now"
                m.scanState.ledgerView = LedgerView.DETAIL
            }
            waitFor("個数をCSVで書き出す")
            rule.onNodeWithContentDescription("台帳の操作").performClick()
            tap("ほかの台帳と比べる")
            tap("先月")
            waitFor("「先月」と比べて")
            waitFor("足りない 2件")
            waitFor("増えた 1件")
        }
    }

    @Test
    fun aReadIsSilentUnlessTheSoundIsTurnedOn() {
        ShadowToneGenerator.reset()
        addPicture(CountMode.EACH, "台帳に3件足す")
        assertEquals(emptyList<Int>(), ShadowToneGenerator.getPlayedTones().map { it.type() })
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertFalse(Store(context).soundOnDetect)
            tap("設定")
            rule.onNodeWithContentDescription("検出時に音を鳴らす").performScrollTo().performClick()
            rule.waitForIdle()
            assertTrue(Store(context).soundOnDetect)
        }
        val beep = ToneGenerator.TONE_PROP_BEEP
        assertEquals(listOf(beep), ShadowToneGenerator.getPlayedTones().map { it.type() })
    }

    @Test
    fun aReadIsHeardOnceTheSoundIsOn() {
        Store(context).soundOnDetect = true
        ShadowToneGenerator.reset()
        addPicture(CountMode.EACH, "台帳に3件足す")
        // Three rows, one read.
        assertEquals(
            listOf(ToneGenerator.TONE_PROP_BEEP),
            ShadowToneGenerator.getPlayedTones().map { it.type() },
        )
    }

    @Test
    fun aPictureCanBeChosenWhileCounting() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity { m.scanState.enterContinuousMode(m.startLedger()) }
            waitFor("一時停止")
            rule.onNodeWithContentDescription("画像から読む").assertIsEnabled()
        }
    }

    @Test
    fun countingEachStartsWithEveryCopyFound() =
        assertEquals(listOf("a", "b", "b"), countFromPicture("個数を数える"))

    @Test
    fun countingOnceStartsWithEachContentFound() =
        assertEquals(listOf("a", "b"), countFromPicture("同じものは1回だけ"))

    @Test
    fun backDuringContinuousScanAsksBeforeEnding() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val m = model(scenario)
            scenario.onActivity { m.scanState.enterContinuousMode(m.startLedger()) }
            rule.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("連続スキャンを終了しますか")
            assertTrue(m.scanState.continuousMode)
            tap("続ける")
            assertTrue(m.scanState.continuousMode)
        }
    }

    @Test
    @Config(sdk = [26])
    fun settingsOpenOnTheOldestSupportedAndroid() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("設定")
            waitFor("バックアップを書き出す")
        }
    }

    // ---- Backup and files ----

    @Test
    fun backupCarriesTheLedgers() {
        val store = Store(context)
        val parsed = store.parseBackup(
            store.backupJson(listOf(scanned("a", "x")), listOf(ledger("l", "1", "2")))
        )!!
        assertEquals(listOf("a"), parsed.entries.map { it.id })
        assertEquals(listOf("1", "2"), parsed.ledgers!!.single().entries.map { it.rawValue })
    }

    @Test
    fun anOldBackupIsReadableAndLeavesTheLedgersAlone() {
        val store = Store(context)
        val old = """[{"id":"a","origin":"SCANNED","rawValue":"x","formatName":"QR_CODE","kind":"TEXT","createdAt":5}]"""
        val parsed = store.parseBackup(old)!!
        assertNull(parsed.ledgers)
        val m = AppModel(context as android.app.Application)
        m.startLedger()
        assertTrue(m.applyImport(parsed))
        assertEquals(1, m.ledgers.size)
        assertEquals(1, Store(context).loadLedgers().size)
        assertEquals("x", Store(context).load().single().rawValue)
    }

    @Test
    fun otherJsonFilesAreRefused() {
        val store = Store(context)
        listOf("{}", "[1]", "[{\"a\":1}]", "{\"entries\":[],\"ledgers\":[]}", "こんにちは", "")
            .forEach { assertNull(it, store.parseBackup(it)) }
        assertNotNull(store.parseBackup("[]"))
    }

    @Test
    fun aFailedSaveIsReportedAndCanBeRetried() {
        val m = AppModel(context as android.app.Application)
        // A directory where the temporary file belongs makes the write fail.
        val blocker = File(context.filesDir, "library.json.tmp").apply { mkdirs() }
        assertFalse(m.saveCreated(scanned("a", "x")))
        assertTrue(m.saveFailed)
        blocker.deleteRecursively()
        m.retrySave()
        assertTrue(m.flush())
        assertEquals("x", Store(context).load().single().rawValue)
    }

    @Test
    fun unreadableDataIsKeptAsideAndReported() {
        File(context.filesDir, "library.json").writeText("[{\"broken")
        val m = AppModel(context as android.app.Application)
        assertTrue(m.loadProblem)
        assertEquals("[{\"broken", File(context.filesDir, "library.json.corrupt").readText())
    }

    @Test
    fun aCodeReadAgainIsNotDeletedAsOld() {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        Store(context).saveAll(listOf(scanned("a", "x", at = now - 40 * day)))
        val m = AppModel(context as android.app.Application)
        assertFalse(m.saveScanned(scanned("b", "x")))
        val kept = m.entries.single()
        assertEquals("a", kept.id)
        assertEquals(1, pruneAgedScans(m.entries.toList(), 30, now).size)
        assertEquals(0, pruneAgedScans(listOf(kept.copy(lastReadAt = null)), 30, now).size)
    }

    @Test
    fun importReplacesBothWhenTheBackupHasBoth() {
        val m = AppModel(context as android.app.Application)
        val running = m.startLedger()
        m.scanState.enterContinuousMode(running)
        assertTrue(m.applyImport(Backup(listOf(scanned("n", "new")), listOf(ledger("l", "1")))))
        assertEquals(listOf("l"), m.ledgers.map { it.id })
        assertFalse(m.scanState.continuousMode)
    }

    @Test
    fun aSecondWindowNeverOverwritesTheFirst() {
        val app = context as android.app.Application
        val first = AppModel(app)
        val second = AppModel(app)
        second.saveScanned(scanned("a", "from the share sheet"))
        first.saveScanned(scanned("b", "from the camera"))
        assertTrue(first.flush())
        assertEquals(setOf("a", "b"), Store(context).load().map { it.id }.toSet())
    }

    @Test
    fun reeditingAfterAnImportOpensTheRestoredEntry() {
        fun created(url: String) = Entry(
            id = "x", origin = Origin.CREATED, rawValue = url, formatName = "QR_CODE",
            kind = CodeKind.URL, createType = CreateType.URL, fields = mapOf("url" to url),
        )
        val m = AppModel(context as android.app.Application)
        m.saveCreated(created("https://example.com/now"))
        m.requestDraft(PendingDraft.EditDraft(m.entries.single()))
        m.applyImport(Backup(listOf(created("https://example.com/restored")), null))
        assertNull(m.createState.editingId)
        m.createState.reset()
        assertTrue(m.requestDraft(PendingDraft.EditDraft(m.entries.single())))
        assertEquals("https://example.com/restored", m.createState.fields["url"])
        // Emptied by hand, then edited again: not an empty form.
        m.createState.fields["url"] = ""
        assertTrue(m.requestDraft(PendingDraft.EditDraft(m.entries.single())))
        assertEquals("https://example.com/restored", m.createState.fields["url"])
    }
}
