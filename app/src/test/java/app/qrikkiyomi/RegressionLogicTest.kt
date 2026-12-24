package app.qrikkiyomi

import app.qrikkiyomi.core.CodeClassifier
import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.CreateType
import app.qrikkiyomi.core.LedgerAddOutcome
import app.qrikkiyomi.core.LedgerCsv
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerFeedResult
import app.qrikkiyomi.core.LedgerReadTracker
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.LatestWriter
import app.qrikkiyomi.core.LensPlan
import app.qrikkiyomi.core.PhysicalLens
import app.qrikkiyomi.core.QrFactory
import app.qrikkiyomi.core.VisibleFrame
import app.qrikkiyomi.core.WifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** v0.6.0: each test is a defect found in the strict review of v0.5.4. */
class RegressionLogicTest {

    // ---- Ledger counting ----

    @Test
    fun codeInViewIsReadOnceAndAgainOnlyAfterARealAbsence() {
        val t = LedgerReadTracker(absenceMs = 1000)
        assertEquals(listOf("A"), t.onFrame(mapOf("A" to 1), 0))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 1), 100))
        // The camera loses it for a few frames: not a new read.
        assertEquals(emptyList<String>(), t.onFrame(emptyMap(), 200))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 1), 900))
        for (at in 1000L..1900L step 100) assertEquals(emptyList<String>(), t.onFrame(emptyMap(), at))
        assertEquals(listOf("A"), t.onFrame(mapOf("A" to 1), 2000))
    }

    @Test
    fun timeAwayFromTheCameraIsNotAnAbsence() {
        val t = LedgerReadTracker(absenceMs = 1000)
        t.onFrame(mapOf("A" to 1), 0)
        // Another tab for a minute, then the item is still on the desk.
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 1), 60_000))
        t.onFrame(emptyMap(), 60_100)
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 1), 120_000))
    }

    @Test
    fun identicalCodesSideBySideAreOneReadEach() {
        val t = LedgerReadTracker()
        assertEquals(listOf("A"), t.onFrame(mapOf("A" to 3), 0))
        assertEquals(listOf("A", "A"), t.onFrame(mapOf("A" to 3), 33))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 3), 66))
    }

    @Test
    fun codesTheLedgerStartsWithAreNotReadAgainWhileInView() {
        val t = LedgerReadTracker(absenceMs = 1000)
        t.startFrom(mapOf("A" to 2, "B" to 1))
        assertEquals(listOf("C"), t.onFrame(mapOf("A" to 2, "B" to 1, "C" to 1), 5000))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 2, "B" to 1, "C" to 1), 5033))
    }

    @Test
    fun aSingleMisreadFrameAddsNoStock() {
        val t = LedgerReadTracker()
        t.onFrame(mapOf("A" to 1), 0)
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 2), 33))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 1), 66))
        assertEquals(emptyList<String>(), t.onFrame(mapOf("A" to 2), 99))
    }

    @Test
    fun aDuplicateArrivingWithANewCodeIsStillAnnounced() {
        val r = LedgerFeedResult.of(listOf(LedgerAddOutcome.DUPLICATE, LedgerAddOutcome.ADDED))
        assertEquals(1, r.duplicates)
        assertEquals(1, r.added)
    }

    @Test
    fun countLabelNamesTheKindsOnlyWhenTheyDiffer() {
        assertEquals("2件", ledger("a", "b").countLabel())
        assertEquals("3件（2種類）", ledger("a", "b", "a").countLabel())
    }

    // ---- CSV ----

    @Test
    fun csvCellsAreNeitherFormulasNorRewrittenNumbers() {
        val csv = LedgerCsv.build(
            ledger("=HYPERLINK(\"http://x\",\"a\")", "4901234567894", "0012345", "普通の文字")
        )
        assertFalse(csv.contains(",\"=HYPERLINK"))
        assertFalse(csv.contains(",=HYPERLINK"))
        assertTrue(csv.contains("\"=\"\"4901234567894\"\"\""))
        assertTrue(csv.contains("\"=\"\"0012345\"\"\""))
        assertTrue(csv.contains("普通の文字"))
        assertFalse(csv.contains("=\"\"普通の文字"))
    }

    // ---- Camera ----

    @Test
    fun onlyTheVisiblePartOfTheFrameCounts() {
        // A 1080x1440 frame in a 1000x1000 box: 180px are cropped above and below.
        fun at(x: Float, y: Float) = VisibleFrame.contains(x, y, 1080, 1440, 1000, 1000)
        assertTrue(at(540f, 720f))
        assertTrue(at(10f, 200f))
        assertFalse(at(540f, 100f))
        assertFalse(at(540f, 1400f))
        assertTrue(VisibleFrame.contains(540f, 100f, 1080, 1440, 0, 0))
    }

    @Test
    fun lensesTheSystemHidesAreNotOffered() {
        fun lens(id: String, mm: Float) = PhysicalLens(id, mm, hasFlash = true)
        val lenses = listOf(lens("0", 24f), lens("2", 13f), lens("5", 70f))
        assertEquals(
            listOf("0", "2"),
            LensPlan.bindable(lenses, setOf("0", "1", "2")).map { it.cameraId },
        )
    }

    // ---- URL ----

    @Test
    fun backslashCannotHideTheRealHost() {
        val info = CodeClassifier.parseUrl("https://evil.com\\@google.com/")
        assertEquals("evil.com", info?.host)
    }

    @Test
    fun shortenersCommonInJapanAreRecognised() {
        listOf("https://lin.ee/abc", "https://maps.app.goo.gl/x", "https://forms.gle/x", "https://www.bit.ly/x")
            .forEach { assertTrue(it, CodeClassifier.parseUrl(it)!!.isShortener) }
        assertFalse(CodeClassifier.parseUrl("https://example.com/")!!.isShortener)
        assertFalse(CodeClassifier.parseUrl("https://example.com/")!!.isMalformedHost)
    }

    @Test
    fun hostsThatAreNotProperNamesAreFlagged() {
        listOf("https://exa_mple..com/", "https://.example.com/", "https://exam%70le.com/")
            .forEach { assertTrue(it, CodeClassifier.parseUrl(it)!!.isMalformedHost) }
        listOf("https://my_shop.example.com/", "https://example.com./", "https://例え.jp/")
            .forEach { assertFalse(it, CodeClassifier.parseUrl(it)!!.isMalformedHost) }
    }

    // ---- SMS / Wi-Fi / events ----

    @Test
    fun smsBodyKeepsItsQuestionMark() {
        val payload = QrFactory.buildPayload(
            CreateType.SMS_PHONE, mapOf("number" to "09012345678", "body" to "明日空いてる?"),
        )!!
        assertEquals("明日空いてる?", CodeClassifier.smsBody(payload))
        assertEquals("09012345678", CodeClassifier.phoneNumber(payload))
        assertEquals("+81312345678", CodeClassifier.phoneNumber("tel:+81312345678"))
    }

    @Test
    fun wifiPasswordIsMaskedWhereverItStands() {
        listOf("WIFI:P:secret123;T:WPA;S:Home;;", "WIFI:S:Home;T:WPA;P:secret123;;")
            .forEach { assertFalse(it, CodeClassifier.maskedForDisplay(it).contains("secret123")) }
    }

    @Test
    fun unknownWifiSecurityIsNeverTreatedAsOpen() {
        assertEquals(WifiSecurity.OPEN, CodeClassifier.wifiSecurity(""))
        assertEquals(WifiSecurity.OPEN, CodeClassifier.wifiSecurity("nopass"))
        assertEquals(WifiSecurity.WPA2, CodeClassifier.wifiSecurity("WPA"))
        assertEquals(WifiSecurity.WPA3, CodeClassifier.wifiSecurity("SAE"))
        assertEquals(WifiSecurity.UNSUPPORTED, CodeClassifier.wifiSecurity("WEP"))
        assertNotEquals(WifiSecurity.OPEN, CodeClassifier.wifiSecurity("なにか"))
    }

    @Test
    fun eventTimeComesFromTheEventAndItsTimeZone() {
        val raw = """
            BEGIN:VCALENDAR
            BEGIN:VTIMEZONE
            TZID:America/New_York
            BEGIN:STANDARD
            DTSTART:19701101T020000
            END:STANDARD
            END:VTIMEZONE
            BEGIN:VEVENT
            SUMMARY:x
            DTSTART;TZID=America/New_York:20261224T100000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        assertEquals("20261224T100000", CodeClassifier.eventField(raw, "DTSTART"))
        assertEquals(
            QrFactory.parseIcalDateTime("20261224T100000", TimeZone.getTimeZone("America/New_York")),
            CodeClassifier.eventTime(raw, "DTSTART"),
        )
        assertEquals(
            QrFactory.parseIcalDateTime("20261224T150000Z"), CodeClassifier.eventTime(raw, "DTSTART"),
        )
    }

    // ---- Saving ----

    @Test
    fun theNewestSnapshotIsAlwaysTheLastOneWritten() {
        val writer = LatestWriter("test")
        val written = Collections.synchronizedList(mutableListOf<Int>())
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        writer.submit { started.countDown(); gate.await(); written += 0 }
        // Until it runs, the first write is itself a stale snapshot to skip.
        assertTrue(started.await(10, TimeUnit.SECONDS))
        (1..100).forEach { n -> writer.submit { written += n } }
        gate.countDown()
        assertTrue(writer.flush())
        assertEquals(100, written.last())
        assertEquals(written.sorted(), written.toList())
        assertTrue("skips stale snapshots", written.size <= 3)
    }

    private fun ledger(vararg raws: String) = LedgerSession(
        name = "n",
        startedAt = 0,
        entries = raws.map {
            LedgerEntry(rawValue = it, formatName = "QR_CODE", kind = CodeKind.TEXT, scannedAt = 0)
        },
    )
}
