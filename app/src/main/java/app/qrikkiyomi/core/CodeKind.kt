package app.qrikkiyomi.core

import java.net.IDN
import java.util.Locale
import java.util.TimeZone

/** Content kinds recognised by the result sheet (spec section 6). */
enum class CodeKind(val label: String) {
    URL("URL"),
    WIFI("Wi-Fi"),
    CONTACT("連絡先"),
    EVENT("予定"),
    GEO("場所"),
    EMAIL("メール"),
    SMS("SMS"),
    PHONE("電話"),
    TEXT("テキスト"),
}

data class WifiInfo(
    val ssid: String,
    val password: String,
    val encryption: String, // WPA / WEP / nopass
    val hidden: Boolean,
)

data class UrlInfo(
    val url: String,
    val host: String,
    /** Punycode form of the host when the visible host contains non-ASCII. */
    val punycodeHost: String?,
    val isShortener: Boolean,
    /**
     * v0.5.4 (GAP_GAMMA): the scheme exactly as written ("https" /
     * "http", lowercased), or null for a bare host — the sheet shows
     * it apart from the host so the connection kind is visible before
     * opening, without any online check.
     */
    val scheme: String? = null,
    /**
     * v0.5.4 (GAP_GAMMA): the authority carries userinfo ("user@host").
     * What a reader sees first in such a URL is NOT the destination —
     * the host is what follows the last "@" — so the sheet says so.
     */
    val hasUserInfo: Boolean = false,
    /**
     * v0.6.0: the host is not a well-formed name (odd characters, or an
     * international name that cannot be converted), so what is shown may
     * not be where a browser goes. The sheet says so.
     */
    val isMalformedHost: Boolean = false,
)

/** v0.6.0: what the Wi-Fi connect action can do with a code's "T:" field. */
enum class WifiSecurity { OPEN, WPA2, WPA3, UNSUPPORTED }

object CodeClassifier {

    private val SHORTENERS = setOf(
        "bit.ly", "t.co", "goo.gl", "tinyurl.com", "ow.ly", "is.gd", "buff.ly",
        "cutt.ly", "rb.gy", "s.id", "shorturl.at", "tiny.cc", "rebrand.ly",
        "bl.ink", "short.io", "lnkd.in", "qr.ae", "x.gd", "v.gd",
        // v0.6.0: the ones Japanese flyers and shops actually print.
        "lin.ee", "maps.app.goo.gl", "forms.gle", "g.co", "amzn.to", "amzn.asia",
        "t.ly", "j.mp", "qrco.de", "fb.me", "wp.me", "trib.al", "dlvr.it", "u.nu",
    )

    /** The payload without the whitespace / BOM some generators add. */
    private fun clean(raw: String): String = raw.trim().trim('\uFEFF').trim()

    fun classify(raw: String): CodeKind {
        // B-30: a leading BOM (some generators prepend one) must not hide
        // the payload's real prefix.
        val t = clean(raw)
        val lower = t.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("wifi:") -> CodeKind.WIFI
            lower.startsWith("begin:vcard") || lower.startsWith("mecard:") -> CodeKind.CONTACT
            lower.startsWith("begin:vevent") || lower.startsWith("begin:vcalendar") -> CodeKind.EVENT
            lower.startsWith("geo:") -> CodeKind.GEO
            lower.startsWith("mailto:") || lower.startsWith("matmsg:") -> CodeKind.EMAIL
            lower.startsWith("smsto:") || lower.startsWith("sms:") -> CodeKind.SMS
            lower.startsWith("tel:") -> CodeKind.PHONE
            lower.startsWith("http://") || lower.startsWith("https://") -> CodeKind.URL
            // Bare URLs printed without a scheme are still URLs in practice.
            isBareUrl(t) -> CodeKind.URL
            else -> CodeKind.TEXT
        }
    }

    /**
     * Extensions that make a bare string a file name, not a URL (UX-12).
     * A bare "report.pdf" must not be offered as "ブラウザで開く".
     */
    private val FILE_EXTENSIONS = setOf(
        "pdf", "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "txt", "csv",
        "mp3", "mp4", "mov", "apk",
    )

    private fun isBareUrl(t: String): Boolean {
        if (t.contains(' ') || t.contains('\n')) return false
        // Anything with "@" is an e-mail address (or contains credentials),
        // never a bare URL worth opening blindly (UX-12).
        if (t.contains('@')) return false
        // Strings ending in a known file extension are file names (UX-12).
        val lastSegment = t.substringBefore('?').substringAfterLast('/')
        val ext = lastSegment.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in FILE_EXTENSIONS) return false
        val hostPart = t.substringBefore('/').substringBefore('?')
        if (!hostPart.contains('.')) return false
        // B-05: drop an optional ":port" before judging the TLD, so
        // "example.com:8080/path" is recognised as a URL too.
        val hostNoPort = hostPart.substringBefore(':')
        val tld = hostNoPort.substringAfterLast('.')
        return tld.length in 2..24 && tld.all { it.isLetter() }
    }

    // ---- Shared-place parsing (D-4: build a GEO draft from shared text) ----

    /** A latitude/longitude pair extracted from shared text, if any. */
    data class GeoPoint(val lat: String, val lng: String, val query: String?)

    private fun validLatLng(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0

    /**
     * Finds coordinates in text shared from a maps app etc. Handles a geo:
     * URI, Google Maps URLs (the "@lat,lng" viewport form and the
     * q=/query=/ll= parameter forms), and a bare "lat, lng" line.
     * Shortened map links (maps.app.goo.gl/...) carry no coordinates and
     * cannot be resolved offline, so they return null here.
     */
    fun parseGeoText(text: String): GeoPoint? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val coord = """(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)"""

        Regex("""geo:\s*$coord""").find(t)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lng = m.groupValues[2].toDouble()
            if (validLatLng(lat, lng)) return GeoPoint(m.groupValues[1], m.groupValues[2], null)
        }
        Regex("""@$coord""").find(t)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lng = m.groupValues[2].toDouble()
            if (validLatLng(lat, lng)) {
                // A textual q= parameter next to the viewport coords is the place name.
                val q = Regex("""[?&](?:q|query)=([^&]+)""").find(t)?.groupValues?.get(1)
                    ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                    ?.takeIf { it.isNotBlank() && !it.matches(Regex("""-?\d+(\.\d+)?\s*,\s*-?\d+(\.\d+)?""")) }
                return GeoPoint(m.groupValues[1], m.groupValues[2], q)
            }
        }
        Regex("""[?&](?:q|query|ll)=$coord""").find(t)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lng = m.groupValues[2].toDouble()
            if (validLatLng(lat, lng)) return GeoPoint(m.groupValues[1], m.groupValues[2], null)
        }
        // maps URLs percent-encode the comma in q=lat%2Clng.
        Regex("""[?&](?:q|query|ll)=(-?\d+(?:\.\d+)?)%2C(-?\d+(?:\.\d+)?)""").find(t)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lng = m.groupValues[2].toDouble()
            if (validLatLng(lat, lng)) return GeoPoint(m.groupValues[1], m.groupValues[2], null)
        }
        Regex("""^\s*$coord\s*$""", RegexOption.MULTILINE).find(t)?.let { m ->
            val lat = m.groupValues[1].toDouble()
            val lng = m.groupValues[2].toDouble()
            // Bare pairs need decimals on both sides to avoid matching dates etc.
            if (m.groupValues[1].contains('.') && m.groupValues[2].contains('.') && validLatLng(lat, lng)) {
                return GeoPoint(m.groupValues[1], m.groupValues[2], null)
            }
        }
        return null
    }

    /** One-line human summary shown as the headline of the result sheet. */
    fun summary(raw: String, kind: CodeKind): String = when (kind) {
        CodeKind.URL -> parseUrl(raw)?.host ?: raw
        CodeKind.WIFI -> parseWifi(raw)?.let { "Wi-Fi: ${it.ssid}" } ?: "Wi-Fi"
        CodeKind.CONTACT -> contactName(raw) ?: "連絡先"
        CodeKind.EVENT -> eventField(raw, "SUMMARY") ?: "予定"
        CodeKind.GEO -> geoSummary(raw)
        CodeKind.EMAIL -> emailAddress(raw) ?: raw
        CodeKind.SMS, CodeKind.PHONE -> phoneNumber(raw)
        CodeKind.TEXT -> raw.lineSequence().firstOrNull()?.take(80) ?: raw
    }

    /**
     * P2-12: a geo: URI often carries the place name in its q= parameter
     * ("geo:0,0?q=東京タワー"); the name is far more recognisable in lists
     * than the bare coordinates, so it wins when present. A q= that is
     * itself a coordinate pair is not a name and falls through.
     */
    private fun geoSummary(raw: String): String {
        val body = raw.replaceFirst(Regex("(?i)^geo:"), "")
        val q = Regex("""[?&]q=([^&;]+)""").find(raw)?.groupValues?.get(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.trim()
        val qIsCoords = q != null &&
            q.matches(Regex("""-?\d+(\.\d+)?\s*,\s*-?\d+(\.\d+)?"""))
        return if (!q.isNullOrEmpty() && !qIsCoords) {
            "場所: $q"
        } else {
            "場所: " + body.substringBefore(";").substringBefore("?")
        }
    }

    /**
     * R2-3: display-safe form of a raw payload. A Wi-Fi code's password
     * (the "P:" field) is masked; every other kind is returned unchanged.
     * Internal processing (copy, connect, re-create) always uses the
     * original raw value — this is only for what is shown on screen.
     */
    fun maskedForDisplay(raw: String): String =
        if (classify(raw) == CodeKind.WIFI) maskWifiPassword(raw) else raw

    /**
     * Replaces the value of the WIFI format's "P:" field with bullets,
     * honouring backslash escapes when splitting fields (an escaped ';'
     * inside the password must not end the field early). Field order,
     * separators and trailing ";;" are preserved.
     */
    fun maskWifiPassword(raw: String): String {
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        // v0.6.0: the prefix is set apart first. Left on, it hid a
        // password that comes as the very first field ("WIFI:P:…").
        val prefix = Regex("^[\\s\\uFEFF]*wifi:", RegexOption.IGNORE_CASE).find(raw)?.value.orEmpty()
        var i = prefix.length
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\\' && i + 1 < raw.length -> { sb.append(c); sb.append(raw[i + 1]); i += 2 }
                c == ';' -> { tokens += sb.toString(); sb.clear(); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        tokens += sb.toString()
        return prefix + tokens.joinToString(";") { tok ->
            val idx = tok.indexOf(':')
            if (idx > 0 && tok.substring(0, idx).trim().equals("P", ignoreCase = true) &&
                tok.substring(idx + 1).isNotEmpty()
            ) {
                tok.substring(0, idx + 1) + "••••••"
            } else {
                tok
            }
        }
    }

    /**
     * True when a one-line raw preview would add nothing next to the
     * summary (UX-11's rule, shared by the library rows and — since
     * P2-2 — the scan result list): plain text's summary IS its first
     * line, and a line that merely restates the summary is noise.
     */
    fun rawLineRedundant(raw: String, kind: CodeKind, summary: String): Boolean {
        if (kind == CodeKind.TEXT) return true
        val line = raw.replace("\n", " ").trim()
        if (line.isEmpty()) return true
        return line.startsWith(summary) || summary.startsWith(line.take(60))
    }

    fun parseUrl(raw: String): UrlInfo? {
        // v0.6.0: read the text the way a browser does, or the host shown
        // is not the host opened. Browsers drop tabs and line breaks, and
        // take "\" as "/": "https://evil.example\@bank.example/" opens
        // evil.example. [UrlInfo.url] is this same normalised text, so
        // what the sheet shows and what is opened cannot differ.
        val stripped = clean(raw).filterNot { it == '\t' || it == '\n' || it == '\r' }
        val pathStart = stripped.indexOfFirst { it == '?' || it == '#' }
            .let { if (it < 0) stripped.length else it }
        val t = stripped.substring(0, pathStart).replace('\\', '/') + stripped.substring(pathStart)
        // NOTE: java.net.URI.getHost() returns null for non-ASCII (IDN) hosts,
        // which are exactly the ones we must warn about, so the host is
        // extracted manually here instead.
        val afterScheme = t.substringAfter("://", t)
        val hostPort = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        // v0.5.4 (GAP_GAMMA): userinfo ("user@host") — the host is what
        // follows the LAST "@", and the sheet warns because the visible
        // head of such a URL is not the destination.
        val hasUserInfo = hostPort.contains('@')
        val host = hostPort.substringAfterLast('@').substringBefore(':')
        if (host.isEmpty() || !host.contains('.')) return null
        // v0.5.4 (GAP_GAMMA): the scheme as written, for the sheet's
        // scheme/host split display; a bare host has none (the openable
        // URL below assumes https, but the sheet does not pretend the
        // code said so).
        val scheme = if (t.contains("://")) {
            t.substringBefore("://").lowercase(Locale.ROOT).ifEmpty { null }
        } else {
            null
        }
        val lowerHost = host.lowercase(Locale.ROOT)
        val puny = if (host.any { it.code > 127 }) {
            try { IDN.toASCII(host) } catch (e: Exception) { null }
        } else {
            null
        }
        val asciiHost = puny ?: host
        val malformed = asciiHost.any { c ->
            c.code > 127 || !(c.isLetterOrDigit() || c == '-' || c == '.' || c == '_')
        } || asciiHost.removeSuffix(".").split('.').any { it.isEmpty() || it.length > 63 }
        // B-04: a bare host ("example.com/path") has no scheme, and an
        // ACTION_VIEW with a scheme-less URI finds no app. Normalise the
        // openable URL here so every caller gets one that can be opened.
        val openable = if (t.contains("://")) t else "https://$t"
        return UrlInfo(
            url = openable,
            host = host,
            punycodeHost = puny,
            isShortener = lowerHost.removePrefix("www.").removeSuffix(".") in SHORTENERS,
            scheme = scheme,
            hasUserInfo = hasUserInfo,
            isMalformedHost = malformed,
        )
    }

    fun parseWifi(raw: String): WifiInfo? {
        // WIFI:T:WPA;S:ssid;P:pass;H:false;;
        // B-03: classification accepts any case of the prefix ("Wifi:" etc.),
        // so stripping it must be case-insensitive too — otherwise the first
        // field is misread and the encryption comes out as "nopass".
        val body = clean(raw).replaceFirst(Regex("(?i)^wifi:"), "")
        val fields = parseEscapedFields(body)
        val ssid = fields["S"] ?: return null
        return WifiInfo(
            ssid = ssid,
            password = fields["P"] ?: "",
            encryption = fields["T"] ?: "nopass",
            hidden = fields["H"]?.equals("true", ignoreCase = true) == true,
        )
    }

    /**
     * v0.6.0: maps the code's encryption name to what Android can be
     * asked for. "SAE" is WPA3's name in Wi-Fi codes; it used to match
     * nothing and was sent as an open network. A name this app does not
     * know is refused instead of being sent as something else.
     */
    fun wifiSecurity(encryption: String): WifiSecurity {
        val e = encryption.trim().uppercase(Locale.ROOT)
        return when {
            e.isEmpty() || e == "NOPASS" || e == "NONE" -> WifiSecurity.OPEN
            e.contains("EAP") || e.contains("ENTERPRISE") -> WifiSecurity.UNSUPPORTED
            e.contains("WPA2") || e == "WPA" || e == "WPA/WPA3" -> WifiSecurity.WPA2
            e.contains("SAE") || e.contains("WPA3") -> WifiSecurity.WPA3
            e.contains("WPA") -> WifiSecurity.WPA2
            else -> WifiSecurity.UNSUPPORTED
        }
    }

    /** Splits "K:v;K:v;;" honouring backslash escapes used by the WIFI/MeCard formats. */
    internal fun parseEscapedFields(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                c == '\\' && i + 1 < body.length -> { sb.append(body[i + 1]); i += 2 }
                c == ';' -> { tokens += sb.toString(); sb.clear(); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        if (sb.isNotEmpty()) tokens += sb.toString()
        for (tok in tokens) {
            val idx = tok.indexOf(':')
            if (idx > 0) out[tok.substring(0, idx).uppercase(Locale.ROOT)] = tok.substring(idx + 1)
        }
        return out
    }

    fun contactName(raw: String): String? {
        val t = raw.trim()
        return if (t.startsWith("MECARD:", ignoreCase = true)) {
            parseEscapedFields(t.substringAfter(':'))["N"]?.replace(',', ' ')
        } else {
            // vCard: FN wins, fall back to N ("山田;太郎;;;").
            lineValue(t, "FN") ?: rawLine(t, "N")?.let { line ->
                splitEscaped(line.substringAfter(':'), ';')
                    .map { unescapeTextValue(it).trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .ifEmpty { null }
            }
        }
    }

    fun contactField(raw: String, key: String): String? {
        val t = raw.trim()
        return if (t.startsWith("MECARD:", ignoreCase = true)) {
            parseEscapedFields(t.substringAfter(':'))[key]
        } else {
            lineValue(t, key)
        }
    }

    /**
     * v0.5.4 (GAP_GAMMA): the contact's postal address as one plain
     * string a maps app can search for, or null when the code carries
     * none. A vCard ADR is structured (PO box; extended; street; city;
     * region; postal code; country) — the non-empty components join
     * with spaces, in the order written. A MECARD ADR is free text and
     * is used as written. Escaped separators inside a component
     * ("\;") must not split it, so the split honours backslashes and
     * each component is unescaped afterwards.
     */
    fun contactAddress(raw: String): String? {
        val t = raw.trim()
        return if (t.startsWith("MECARD:", ignoreCase = true)) {
            parseEscapedFields(t.substringAfter(':'))["ADR"]
                ?.trim()?.ifEmpty { null }
        } else {
            val line = rawLine(t, "ADR") ?: return null
            splitEscaped(line.substringAfter(':'), ';')
                .map { unescapeTextValue(it).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .ifEmpty { null }
        }
    }

    /** Splits on [sep] occurrences that are not backslash-escaped. */
    internal fun splitEscaped(value: String, sep: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '\\' && i + 1 < value.length -> { sb.append(c); sb.append(value[i + 1]); i += 2 }
                c == sep -> { out += sb.toString(); sb.clear(); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        out += sb.toString()
        return out
    }

    fun eventField(raw: String, key: String): String? = lineValue(eventBlock(raw), key)

    /**
     * v0.6.0: DTSTART / DTEND as epoch millis, in the time zone the code
     * names (TZID). An unknown zone name falls back to the device's own.
     */
    fun eventTime(raw: String, key: String): Long? {
        val line = rawLine(eventBlock(raw), key) ?: return null
        val tzid = line.substringBefore(':').split(';').drop(1)
            .firstOrNull { it.startsWith("TZID=", ignoreCase = true) }
            ?.substringAfter('=')?.trim('"')
        val zone = tzid?.takeIf { it in TimeZone.getAvailableIDs() }?.let { TimeZone.getTimeZone(it) }
        return QrFactory.parseIcalDateTime(line.substringAfter(':'), zone)
    }

    /**
     * The first event's own lines. A calendar file can describe its time
     * zone before the event and an alarm inside it, and both carry fields
     * with the same names (a VTIMEZONE's DTSTART is typically 1970).
     */
    private fun eventBlock(raw: String): String {
        val out = mutableListOf<String>()
        var inEvent = false
        var nested = 0
        for (line in unfold(raw).lineSequence()) {
            val l = line.trim().trim('\uFEFF')
            when {
                !inEvent -> if (l.equals("BEGIN:VEVENT", ignoreCase = true)) inEvent = true
                l.equals("END:VEVENT", ignoreCase = true) -> return out.joinToString("\n")
                l.startsWith("BEGIN:", ignoreCase = true) -> nested++
                l.startsWith("END:", ignoreCase = true) -> nested--
                nested == 0 -> out += l
            }
        }
        // No VEVENT at all: look at the whole text, as before.
        return if (inEvent) out.joinToString("\n") else raw
    }

    /** Joins the continuation lines long vCard / iCalendar values are cut into. */
    private fun unfold(text: String): String = text.replace(Regex("\r?\n[ \t]"), "")

    /** The whole "NAME;PARAM=…:value" line for [key], or null. */
    private fun rawLine(text: String, key: String): String? =
        unfold(text).lineSequence().map { it.trim() }.firstOrNull { line ->
            // "item1.TEL" is a TEL that belongs to a group.
            val name = line.substringBefore(':').substringBefore(';').substringAfterLast('.')
            line.contains(':') && name.equals(key, ignoreCase = true)
        }

    private fun lineValue(text: String, key: String): String? =
        // B-08: vCard / iCalendar text values arrive escaped
        // ("FN:山田\\,太郎"); hand callers the real text, the same
        // way parseEscapedFields does for MECARD/WIFI values.
        rawLine(text, key)?.substringAfter(':')?.trim()?.ifEmpty { null }
            ?.let { unescapeTextValue(it) }

    /** Reverses the escaping used for vCard / iCalendar text values. */
    internal fun unescapeTextValue(v: String): String {
        val sb = StringBuilder(v.length)
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) {
                when (val n = v[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    fun emailAddress(raw: String): String? {
        val t = raw.trim()
        return when {
            t.startsWith("mailto:", ignoreCase = true) ->
                t.substringAfter(':').substringBefore('?').ifEmpty { null }
            t.startsWith("MATMSG:", ignoreCase = true) ->
                parseEscapedFields(t.substringAfter(':'))["TO"]
            else -> null
        }
    }

    /** Subject of a MATMSG: payload ("SUB:"), or null for other formats. */
    fun emailSubject(raw: String): String? {
        val t = raw.trim()
        return if (t.startsWith("MATMSG:", ignoreCase = true)) {
            parseEscapedFields(t.substringAfter(':'))["SUB"]?.ifEmpty { null }
        } else {
            null
        }
    }

    /** Body of a MATMSG: payload ("BODY:"), or null for other formats. */
    fun emailBody(raw: String): String? {
        val t = raw.trim()
        return if (t.startsWith("MATMSG:", ignoreCase = true)) {
            parseEscapedFields(t.substringAfter(':'))["BODY"]?.ifEmpty { null }
        } else {
            null
        }
    }

    /**
     * The message body carried by an SMS code (B-06): the part after the
     * second colon in "smsto:number:body", or the "body=" parameter of an
     * "sms:number?body=..." URI. Null when the code carries no body.
     */
    fun smsBody(raw: String): String? {
        val t = clean(raw)
        val lower = t.lowercase(Locale.ROOT)
        if (!lower.startsWith("smsto:") && !lower.startsWith("sms:")) return null
        val rest = t.substringAfter(':')
        // v0.6.0: whichever separator comes first decides the form. A "?"
        // inside the message ("smsto:090…:明日空いてる?") is just text.
        val sep = rest.indexOfFirst { it == ':' || it == '?' }
        if (sep < 0) return null
        val tail = rest.substring(sep + 1)
        if (rest[sep] == ':') return tail.ifEmpty { null }
        // URI form: sms:number?body=... (percent-encoded; "+" is a plus)
        return tail.split('&')
            .firstOrNull { it.startsWith("body=", ignoreCase = true) }
            ?.let { param ->
                runCatching {
                    java.net.URLDecoder.decode(param.substringAfter('=').replace("+", "%2B"), "UTF-8")
                }.getOrNull()
            }?.ifEmpty { null }
    }

    /** The number an SMS / phone code carries, without body or parameters. */
    fun phoneNumber(raw: String): String =
        clean(raw).substringAfter(':').substringBefore(':').substringBefore('?').substringBefore(';')
}
