package app.qrikkiyomi.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.qrikkiyomi.core.CodeClassifier
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.KindCount
import app.qrikkiyomi.core.LedgerCsv
import app.qrikkiyomi.core.hasDefaultName
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.QrFactory
import app.qrikkiyomi.core.RowText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 2 (v0.5.0): the ledger list and ledger detail — where finished
 * (and interrupted) continuous-scan sessions live. They are hosted by
 * the scan tab as full-screen states (spec §4 keeps four tabs; the
 * ledger is the scan screen's own work record, not a fifth tab).
 */

/** HH:mm:ss — the working clock of a session, finer than the library's. */
private fun ledgerTime(millis: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.JAPAN).format(Date(millis))

/** Catalog: LedgerSessionRow — one session in the ledger list. */
@Composable
fun LedgerSessionRow(session: LedgerSession, onClick: () -> Unit) {
    val countLabel = remember(session.entries) { session.countLabel() }
    CodeRow(
        title = session.name,
        modifier = Modifier.clickable(onClick = onClick),
        badge = { IconBadge(Icons.AutoMirrored.Filled.ListAlt, contentDescription = null) },
        note = {
            RowNote(
                // A default name already is the start time.
                if (session.hasDefaultName()) {
                    countLabel
                } else {
                    "$countLabel ・ ${QrFactory.formatTimestamp(session.startedAt)}"
                },
            )
        },
    ) {
        if (session.isOpen) MiniChip("未終了")
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null, // the row itself is the action
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Catalog: LedgerRow — one scan inside a session, with its sequence number.
 * A repeated content says which one it is ("2個目") from the second on —
 * the same rows the CSV marks.
 */
@Composable
private fun LedgerRow(index: Int, entry: LedgerEntry, nth: Int, onClick: () -> Unit) {
    CodeRow(
        title = RowText.title(entry.rawValue, entry.kind),
        modifier = Modifier.clickable(onClick = onClick),
        badge = { NumberBadge(index + 1) },
        note = { KindNote(entry.rawValue, entry.kind, entry.formatName) },
    ) {
        if (nth > 1) RowNote("${nth}個目")
        RowNote(ledgerTime(entry.scannedAt))
    }
}

/** Catalog: KindCountRow — one content of a ledger and how many there are. */
@Composable
private fun KindCountRow(item: KindCount, onClick: (() -> Unit)?) {
    val entry = item.latest
    // A row that opens nothing has to say all of it here.
    val lines = if (onClick == null) Int.MAX_VALUE else 1
    CodeRow(
        title = RowText.title(entry.rawValue, entry.kind),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        badge = { IconBadge(kindIcon(entry.kind), entry.kind.label) },
        note = { RowNote(kindWords(entry.rawValue, entry.kind, entry.formatName), maxLines = lines) },
        trailingStays = true,
        titleLines = lines,
    ) {
        Text("${item.count}個", style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * The reads of a session. A tap opens one, and deleting lives in there: a
 * cross on every row sat right where a thumb scrolls the list. The opened
 * read is held here and not in its row, because a running session keeps
 * pushing rows down, and a row that leaves the screen loses its state.
 */
@Composable
fun LedgerRows(
    session: LedgerSession,
    newestFirst: Boolean,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** One row per content; a tap opens its latest read. */
    byKind: Boolean = false,
) {
    val nths = remember(session.entries) { session.occurrences() }
    var openId by remember(session.id) { mutableStateOf<String?>(null) }
    val last = session.entries.size - 1
    val kinds = remember(session.entries, byKind) { if (byKind) session.kindCounts() else emptyList() }
    LazyColumn(modifier = modifier.fillMaxWidth()) {
        if (byKind) {
            items(kinds, key = { it.latest.rawValue }) { k ->
                KindCountRow(k, onClick = { openId = k.latest.id })
            }
        } else items(session.entries.size, key = { session.entries[if (newestFirst) last - it else it].id }) {
            val index = if (newestFirst) last - it else it
            val entry = session.entries[index]
            LedgerRow(index, entry, nths[index], onClick = { openId = entry.id })
        }
    }
    val openIndex = session.entries.indexOfFirst { it.id == openId }
    if (openIndex >= 0) {
        val entry = session.entries[openIndex]
        LedgerEntrySheet(
            index = openIndex,
            entry = entry,
            nth = nths[openIndex],
            onDelete = {
                openId = null
                onDelete(entry.id)
            },
            onDismiss = { openId = null },
        )
    }
}

/** One read of a ledger in full, and the only place to take it out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LedgerEntrySheet(
    index: Int,
    entry: LedgerEntry,
    nth: Int,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LedgerEntryContent(index, entry, nth, onDelete)
    }
}

@Composable
internal fun LedgerEntryContent(
    index: Int,
    entry: LedgerEntry,
    nth: Int,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = QrSpacing.gutter).padding(bottom = QrSpacing.xl),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QrSpacing.sm),
        ) {
            NumberBadge(index + 1)
            TypeChip(entry.kind)
            if (nth > 1) RowNote("${nth}個目")
            RowNote(ledgerTime(entry.scannedAt))
        }
        Spacer(Modifier.height(QrSpacing.md))
        val title = RowText.title(entry.rawValue, entry.kind)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        val whole = CodeClassifier.maskedForDisplay(entry.rawValue).trim()
        if (whole != title) {
            Spacer(Modifier.height(QrSpacing.sm))
            Text(
                whole,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(QrSpacing.xl))
        TextButton(onClick = { confirmDelete = true }) {
            Text("この行を削除", color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("この行を削除しますか") },
            text = { Text("元に戻せません。") },
            confirmButton = {
                TextButton(onClick = onDelete) {
                    Text("削除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("やめる") }
            },
        )
    }
}

/** Catalog: CountModeChoice — asked once, right before counting starts. */
@Composable
internal fun CountModeContent(onChoose: (CountMode) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = QrSpacing.xl)) {
        Text(
            "どう数えますか",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.sm),
        )
        CodeRow(
            title = COUNT_ONCE,
            modifier = Modifier.clickable { onChoose(CountMode.ONCE) },
            badge = { IconBadge(Icons.Filled.ConfirmationNumber, contentDescription = null) },
            note = { RowNote("受付や入場に。2度目は足しません") },
        ) {}
        CodeRow(
            title = "個数を数える",
            modifier = Modifier.clickable { onChoose(CountMode.EACH) },
            badge = { IconBadge(Icons.Filled.Inventory2, contentDescription = null) },
            note = { RowNote("棚卸しに。同じ商品も足します") },
        ) {}
    }
}

private const val COUNT_ONCE = "同じものは1回だけ"

/** The bar is part of the page, not a band of its own colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun barColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerListView(
    sessions: List<LedgerSession>,
    onBack: () -> Unit,
    onOpen: (LedgerSession) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("台帳") },
            colors = barColors(),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                }
            },
        )
        if (sessions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyGuide("まだ台帳がありません。連続スキャンを始めると、ここに残ります")
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(sessions, key = { it.id }) { s -> LedgerSessionRow(s, onClick = { onOpen(s) }) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerDetailView(
    session: LedgerSession,
    /** The ledgers this one can be compared with. */
    others: List<LedgerSession>,
    onBack: () -> Unit,
    onResume: (LedgerSession) -> Unit,
    onEnd: (LedgerSession) -> Unit,
    onRename: (LedgerSession, String) -> Unit,
    onTarget: (LedgerSession, Int?) -> Unit,
    onDeleteEntry: (LedgerSession, String) -> Unit,
    onDeleteSession: (LedgerSession) -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var targetOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var compareOpen by remember { mutableStateOf(false) }
    val countLabel = listOfNotNull(
        remember(session.entries) { session.countLabel() },
        session.targetLabel(),
    ).joinToString(" ・ ")
    // An inventory is asked "how many of each"; a reception desk, "who came".
    val hasCounts = session.countMode == CountMode.EACH && session.entries.isNotEmpty()
    var showCounts by rememberSaveable(session.id) { mutableStateOf(true) }
    val byKind = hasCounts && showCounts
    // The file is the list on screen, and the button says which one that is.
    val csvLabel = if (byKind) "個数をCSVで書き出す" else "CSVで書き出す"
    val modeLabel = if (session.countMode == CountMode.ONCE) " ・ $COUNT_ONCE" else ""

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(session.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                }
            },
            actions = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "台帳の操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("名前を変える") },
                            onClick = {
                                menuOpen = false
                                renameOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("予定の件数") },
                            onClick = {
                                menuOpen = false
                                targetOpen = true
                            },
                        )
                        if (others.isNotEmpty() && session.entries.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("ほかの台帳と比べる") },
                                onClick = {
                                    menuOpen = false
                                    compareOpen = true
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("台帳を削除", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuOpen = false
                                deleteOpen = true
                            },
                        )
                    }
                }
            },
            colors = barColors(),
        )
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(
                // v0.5.1 (MINIMAL round 3, N3-3): same rule as the list
                // row — for a default-named session the title already
                // carries the start time, so the meta line starts from
                // the end / open state instead of repeating it.
                if (session.hasDefaultName()) {
                    (session.endedAt?.let { "${QrFactory.formatTimestamp(it)} 終了" } ?: "未終了") +
                        " ・ $countLabel$modeLabel"
                } else {
                    "${QrFactory.formatTimestamp(session.startedAt)} 開始" +
                        (session.endedAt?.let { " 〜 ${QrFactory.formatTimestamp(it)} 終了" } ?: " ・ 未終了") +
                        "\n$countLabel$modeLabel"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            // FR-EXPORT-02: the CSV leaves only through the user's own
            // share-sheet choice — the app itself sends nothing.
            if (session.isOpen) {
                PrimaryActionButton("この台帳で続ける") { onResume(session) }
                Spacer(Modifier.height(8.dp))
                val secondary: @Composable (Modifier) -> Unit = { width ->
                    SecondaryActionButton("終了する", onClick = { onEnd(session) }, modifier = width)
                    SecondaryActionButton(
                        csvLabel,
                        onClick = { shareLedgerCsv(context, session, byKind) },
                        modifier = width,
                        enabled = session.entries.isNotEmpty(),
                    )
                }
                // Half a row cannot hold the CSV label once the text is large.
                if (isLargeText()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        secondary(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        secondary(Modifier.weight(1f))
                    }
                }
            } else {
                PrimaryActionButton(csvLabel, enabled = session.entries.isNotEmpty()) {
                    shareLedgerCsv(context, session, byKind)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (session.entries.isEmpty()) {
            EmptyGuide("この台帳にはまだ何も読んでいません")
        } else {
            if (hasCounts) {
                Row(
                    modifier = Modifier.padding(horizontal = QrSpacing.gutter),
                    horizontalArrangement = Arrangement.spacedBy(QrSpacing.sm),
                ) {
                    FilterChip(byKind, onClick = { showCounts = true }, label = { Text("種類ごと") })
                    FilterChip(!byKind, onClick = { showCounts = false }, label = { Text("読んだ順") })
                }
            }
            LedgerRows(
                session,
                newestFirst = false,
                onDelete = { onDeleteEntry(session, it) },
                byKind = byKind,
            )
        }
    }

    if (compareOpen) {
        var other by remember { mutableStateOf<LedgerSession?>(null) }
        ModalBottomSheet(onDismissRequest = { compareOpen = false }) {
            LedgerCompareContent(session, others, other, onChoose = { other = it })
        }
    }

    if (targetOpen) {
        TargetDialog(session.target, onSet = { onTarget(session, it) }, onDismiss = { targetOpen = false })
    }

    if (renameOpen) {
        var draft by remember { mutableStateOf(session.name) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("台帳の名前") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = "台帳の名前"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = draft.trim()
                        if (name.isNotEmpty()) onRename(session, name)
                        renameOpen = false
                    },
                ) { Text("変える") }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("やめる") }
            },
        )
    }

    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("台帳を削除しますか") },
            text = { Text("「${session.name}」の ${session.entries.size} 件がすべて消えます。元に戻せません。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteOpen = false
                    onDeleteSession(session)
                }) { Text("削除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteOpen = false }) { Text("やめる") }
            },
        )
    }
}

/**
 * Catalog: LedgerCompare — asks for the other ledger, then shows what this
 * one lacks first: that is what has to be looked for.
 */
@Composable
internal fun LedgerCompareContent(
    session: LedgerSession,
    others: List<LedgerSession>,
    other: LedgerSession?,
    onChoose: (LedgerSession) -> Unit,
) {
    val diff = remember(session, other) { other?.let { session.diffFrom(it) } }
    LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = QrSpacing.xl)) {
        item {
            Text(
                if (other == null) "どの台帳と比べますか" else "「${other.name}」と比べて",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.sm),
            )
        }
        if (diff == null) {
            items(others, key = { it.id }) { s -> LedgerSessionRow(s, onClick = { onChoose(s) }) }
        } else {
            if (diff.missing.isEmpty()) item { DiffHeading("足りないものはありません") }
            for ((label, rows) in listOf("足りない" to diff.missing, "増えた" to diff.extra)) {
                if (rows.isEmpty()) continue
                item { DiffHeading("$label ${rows.sumOf { it.count }}件") }
                items(rows) { KindCountRow(it, onClick = null) }
            }
        }
    }
}

@Composable
private fun DiffHeading(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.sm),
)

/** Asks how many reads are expected. An empty field means no such number. */
@Composable
fun TargetDialog(current: Int?, onSet: (Int?) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(current?.toString().orEmpty()) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("予定の件数") },
        text = {
            // The dialog has one thing to fill in: ready to type at once.
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = targetDigits(it) },
                placeholder = { Text("なし") },
                suffix = { Text("件") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    .semantics { contentDescription = "予定の件数" },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSet(draft.toIntOrNull()?.takeIf { it > 0 })
                    onDismiss()
                },
            ) { Text("決める") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("やめる") }
        },
    )
}

/** The digits of [text], full-width ones included; five are plenty. */
internal fun targetDigits(text: String): String =
    text.mapNotNull { it.digitToIntOrNull() }.joinToString("").take(5)

/**
 * Writes the session CSV into the share cache and hands it to the
 * system share sheet. The app has no INTERNET permission; the file
 * travels only through the app the user picks here.
 */
fun shareLedgerCsv(context: Context, session: LedgerSession, counts: Boolean) {
    shareFileAsync(
        context, LedgerCsv.fileName(session, counts), "text/csv", "台帳CSVを共有", subject = session.name,
    ) { out ->
        val csv = if (counts) LedgerCsv.buildCounts(session) else LedgerCsv.build(session)
        out.write(csv.toByteArray(Charsets.UTF_8))
        true
    }
}
