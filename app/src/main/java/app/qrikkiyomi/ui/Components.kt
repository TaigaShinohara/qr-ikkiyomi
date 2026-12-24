package app.qrikkiyomi.ui

import android.graphics.Bitmap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.graphics.vector.ImageVector
import app.qrikkiyomi.core.CodeKind
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.QrFactory
import app.qrikkiyomi.core.RowText

/** Catalog: PrimaryActionButton — the one big recommended action. */
@Composable
fun PrimaryActionButton(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Catalog: SecondaryActionButton — every non-recommended action in the app
 * (v0.3.0). One height (48dp), one radius (shapes.medium), outlined style,
 * so buttons never change shape or wrap just because they sit side by side.
 * Use [danger] for destructive actions that are not the screen's main act
 * (deletion itself still goes through a confirmation dialog + TextButton
 * inside sheets; this variant is for standalone rows like settings).
 */
@Composable
fun SecondaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val borderColor = if (danger) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.outline
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        // Grows, rather than cutting the word off, when the text is large.
        modifier = modifier.heightIn(min = QrSize.touch),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = QrSpacing.lg, vertical = QrSpacing.sm),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (danger) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** Icon per content kind (R-5): kinds are told apart by shape, not colour. */
fun kindIcon(kind: CodeKind): ImageVector = when (kind) {
    CodeKind.URL -> Icons.Filled.Link
    CodeKind.WIFI -> Icons.Filled.Wifi
    CodeKind.CONTACT -> Icons.Filled.Person
    CodeKind.EVENT -> Icons.Filled.Event
    CodeKind.GEO -> Icons.Filled.Place
    CodeKind.EMAIL -> Icons.Filled.Email
    CodeKind.SMS -> Icons.AutoMirrored.Filled.Message
    CodeKind.PHONE -> Icons.Filled.Call
    CodeKind.TEXT -> Icons.AutoMirrored.Filled.Notes
}

/** Catalog: TypeChip — kind shown by icon + short word, not colour alone. */
@Composable
fun TypeChip(kind: CodeKind) {
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(kindIcon(kind), contentDescription = null, modifier = Modifier.size(QrSize.smallIcon))
        Text(kind.label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Small plain chip for counts etc. (kept visually below TypeChip). */
@Composable
fun MiniChip(text: String) {
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Catalog: WarningBanner — only present when there is something to warn
 * about. Colours come from the QrRoleColors tokens (Theme.kt), chosen per
 * light/dark so the banner does not glow against a dark surface.
 * [announce] is for warnings that appear while the user is busy elsewhere:
 * a screen reader then speaks them without being asked.
 */
@Composable
fun WarningBanner(text: String, strong: Boolean = false, announce: Boolean = false) {
    val (bg, fg) = warningColors(strong)
    Box(
        modifier = Modifier.fillMaxWidth()
            .then(
                if (announce) {
                    Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                } else {
                    Modifier
                }
            )
            .clip(MaterialTheme.shapes.medium).background(bg)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Catalog: EmptyGuide — one sentence + one next action, no illustration. */
@Composable
fun EmptyGuide(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            PrimaryActionButton(actionLabel, onClick = onAction)
        }
    }
}

/** Catalog: QrPreview — QR always on white so it stays scannable. */
@Composable
fun QrPreview(
    payload: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 240,
    ec: com.google.zxing.qrcode.decoder.ErrorCorrectionLevel =
        com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
    margin: Int = 2,
) {
    // B-28: render near the displayed size (3x for dense screens, capped
    // at 720) instead of always paying for a 720px bitmap — the preview in
    // the create form regenerates on every keystroke.
    val renderPx = (sizeDp * 3).coerceIn(240, 720)
    val bmp: Bitmap? = remember(payload, ec, margin, renderPx) {
        QrFactory.makeBitmap(payload, renderPx, ec, margin)
    }
    Box(
        // The white card is a deliberate, documented exception (readability
        // of the code itself); it borrows the app radius scale so it still
        // belongs to the same shape language.
        modifier = modifier.clip(MaterialTheme.shapes.medium).background(Color.White).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "QRコード",
                modifier = Modifier.size(sizeDp.dp),
            )
        } else {
            Text("QRを生成できませんでした", color = Color.Black)
        }
    }
}

/**
 * v0.6.0: under a QR drawn from a code that was not a QR. Without it, a
 * product barcode's page looks as if the QR were what is on the package.
 */
@Composable
fun ReencodedNote(formatName: String) {
    if (formatName == "QR_CODE") return
    Text(
        "元のコードは${friendlyFormatName(formatName)}です。内容をQRにして表示しています。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/**
 * Catalog: NumberBadge — a number the user counts by. The pin over the
 * camera, the result list and the ledger all draw this one part, so
 * "3" on the shelf and "3" in the list are visibly the same thing.
 */
@Composable
fun NumberBadge(number: Int, modifier: Modifier = Modifier) {
    val label = "$number"
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = QrSize.badge)
            .height(QrSize.badge)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onPrimary,
            style = if (label.length >= 3) {
                MaterialTheme.typography.labelMedium
            } else {
                MaterialTheme.typography.labelLarge
            },
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** Catalog: IconBadge — the NumberBadge's place in lists nobody counts. */
@Composable
fun IconBadge(icon: ImageVector, contentDescription: String?) {
    Box(
        modifier = Modifier.size(QrSize.badge).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, modifier = Modifier.size(QrSize.badgeIcon))
    }
}

/**
 * Catalog: CodeRow — the one list row of this app: a badge, what it is, one
 * quiet line, and on the right whatever the list is about (time, ×n, star).
 * Large text moves the words on the right under the note, so the title keeps
 * its width; [trailingStays] is for a star, which does not grow with text.
 */
@Composable
fun CodeRow(
    title: String,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit,
    note: @Composable () -> Unit,
    trailingStays: Boolean = false,
    titleLines: Int = 1,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val below = !trailingStays && isLargeText()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = QrSize.row)
            .padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QrSpacing.md),
    ) {
        badge()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
            )
            note()
            if (below) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QrSpacing.sm),
                    content = trailing,
                )
            }
        }
        if (!below) trailing()
    }
}

/** Text large enough that side-by-side words no longer fit a phone. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale > 1.3f

/** A quiet line of a [CodeRow]. */
@Composable
fun RowNote(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** The details under a row's title: the rest of a URL, or what it is. */
internal fun kindWords(raw: String, kind: CodeKind, formatName: String): String =
    RowText.urlDetail(raw, kind)
        ?: if (kind == CodeKind.TEXT && formatName != "QR_CODE") friendlyFormatName(formatName) else kind.label

/** The quiet line of a numbered row: the kind's icon, then the details. */
@Composable
fun KindNote(raw: String, kind: CodeKind, formatName: String) {
    val words = kindWords(raw, kind, formatName)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QrSpacing.xs),
    ) {
        Icon(
            kindIcon(kind),
            // Named only where the words beside it are not already the kind.
            contentDescription = if (words == kind.label) null else kind.label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(QrSize.smallIcon),
        )
        RowNote(words)
    }
}

/** Catalog: HistoryRow — one library entry in the 宝箱 list. */
@Composable
fun HistoryRow(entry: Entry, onClick: () -> Unit, onToggleFavorite: () -> Unit) {
    CodeRow(
        title = RowText.fullTitle(entry.rawValue, entry.kind),
        modifier = Modifier.clickable(onClick = onClick),
        trailingStays = true,
        badge = { IconBadge(kindIcon(entry.kind), entry.kind.label) },
        note = {
            RowNote(
                listOf(
                    if (entry.origin.name == "CREATED") "作成" else "読取",
                    QrFactory.formatTimestamp(entry.createdAt),
                    entry.folder,
                ).filter { it.isNotEmpty() }.joinToString(" ・ "),
            )
        },
    ) {
        Box(
            modifier = Modifier.size(QrSize.touch).clip(CircleShape).clickable(onClick = onToggleFavorite),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (entry.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = if (entry.favorite) "お気に入りを外す" else "お気に入りにする",
                tint = if (entry.favorite) favoriteColor() else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Catalog: QrSwitch — on is slate, not navy: a settings page full of navy
 * would outshout the numbers and the main action.
 */
@Composable
fun QrSwitch(checked: Boolean, modifier: Modifier = Modifier, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
            checkedTrackColor = MaterialTheme.colorScheme.secondary,
        ),
    )
}

/** Catalog: FolderChipRow — folder filter chips; hidden when there are no folders. */
@Composable
fun FolderChipRow(
    folders: List<String>,
    selected: String?, // null = all, "" special handled by caller via label
    onSelect: (String?) -> Unit,
    // P2-12: with folders but zero favourites, an "お気に入り" chip that
    // always leads to an empty list is a dead end; show it only when it
    // can match something.
    hasFavorites: Boolean = true,
) {
    Row(
        // B-23: with several folders the row overflowed the screen and the
        // chips past the edge could not be reached; scroll horizontally.
        modifier = Modifier.fillMaxWidth()
            .horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("すべて") })
        if (hasFavorites) {
            // v0.5.2 (MINIMAL round 4, R4-4): the favourites filter is
            // the star glyph alone — the star is this app's fixed sign
            // for お気に入り (the rows' toggle, in the favourite
            // colour), so the word added nothing next to it. The chip
            // keeps お気に入り as its contentDescription, so TalkBack
            // hears the same name the text used to show.
            FilterChip(
                selected = selected == FAVORITES,
                onClick = { onSelect(FAVORITES) },
                label = {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.semantics { contentDescription = "お気に入り" },
            )
        }
        folders.forEach { f ->
            FilterChip(selected = selected == f, onClick = { onSelect(f) }, label = { Text(f) })
        }
    }
}

const val FAVORITES = " FAVORITES "
