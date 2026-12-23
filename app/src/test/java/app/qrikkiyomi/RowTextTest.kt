package app.qrikkiyomi

import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.RowText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowTextTest {
    @Test
    fun theTitleLeavesTheKindToTheIcon() {
        assertEquals("CafeWifi", RowText.title("WIFI:T:WPA;S:CafeWifi;P:secret;;", CodeKind.WIFI))
        assertEquals("東京タワー", RowText.title("geo:0,0?q=東京タワー", CodeKind.GEO))
        assertEquals("example.com", RowText.title("https://example.com/a", CodeKind.URL))
    }

    @Test
    fun urlsOfOneSiteStayDistinguishable() {
        assertEquals("example.com/1", RowText.urlDetail("https://example.com/1", CodeKind.URL))
        assertEquals("http://example.com/1", RowText.urlDetail("http://example.com/1", CodeKind.URL))
        assertNull(RowText.urlDetail("https://example.com/", CodeKind.URL))
    }

    @Test
    fun theFullTitleStartsWithTheHostReallyOpened() {
        assertEquals("example.com/1", RowText.fullTitle("https://example.com/1", CodeKind.URL))
        assertEquals("example.com", RowText.fullTitle("http://example.com/", CodeKind.URL))
        assertEquals("evil.example", RowText.fullTitle("https://bank.example@evil.example/", CodeKind.URL))
    }

    /** A Wi-Fi password must have no way into a list row. */
    @Test
    fun onlyUrlsHaveADetailLine() {
        assertNull(RowText.urlDetail("WIFI:T:WPA;S:CafeWifi;P:secret;;", CodeKind.WIFI))
    }
}
