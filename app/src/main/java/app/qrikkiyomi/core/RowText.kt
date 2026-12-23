package app.qrikkiyomi.core

/**
 * The words of one list row (ART_DIRECTION v1.2: one row for every list).
 * The row's icon already says the kind, so the title does not repeat it.
 */
object RowText {
    fun title(raw: String, kind: CodeKind): String {
        val summary = CodeClassifier.summary(raw, kind)
        return when (kind) {
            CodeKind.WIFI -> summary.removePrefix("Wi-Fi: ")
            CodeKind.GEO -> summary.removePrefix("場所: ")
            else -> summary
        }
    }

    /**
     * The title where the note line is taken by other facts (the library):
     * a URL runs on past its host. It always starts with the host really
     * opened; a URL written to look like another site shows only that host.
     */
    fun fullTitle(raw: String, kind: CodeKind): String {
        val host = title(raw, kind)
        if (kind != CodeKind.URL) return host
        val line = raw.replace("\n", " ").trim().substringAfter("://").trimEnd('/')
        return if (line.startsWith(host, ignoreCase = true)) line.take(120) else host
    }

    /**
     * What tells two rows with the same title apart: the rest of the URL.
     * Null when the title is already everything. "https://" is left out as
     * the normal case; any other scheme stays visible.
     */
    fun urlDetail(raw: String, kind: CodeKind): String? {
        if (kind != CodeKind.URL) return null
        val line = raw.replace("\n", " ").trim()
        val short = if (line.startsWith("https://", ignoreCase = true)) line.drop(8) else line
        return short.takeIf { it.trimEnd('/') != title(raw, kind) }?.take(120)
    }
}
