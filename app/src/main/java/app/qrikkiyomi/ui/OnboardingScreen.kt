package app.qrikkiyomi.ui

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.DotWindow
import app.qrikkiyomi.core.Onboarding
import app.qrikkiyomi.core.OnboardingFocus
import app.qrikkiyomi.core.OnboardingPage
import app.qrikkiyomi.core.QrFactory
import app.qrikkiyomi.core.RowText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the user is in the first-run pages; held by AppModel. */
class OnboardingState(page: Int = 0, focus: OnboardingFocus? = null) {
    var page by mutableIntStateOf(page.coerceIn(OnboardingPage.entries.indices))
    var focus by mutableStateOf(focus)
    var lastPraise: String? = null
}

/** A praise line on show, and what happens once it has been read. */
private class Pending(val praise: String, val holdMs: Long, val then: () -> Unit)

/**
 * v0.8.0: the first-run pages (docs/ONBOARDING.md is their page map). One
 * claim a page, drawn with the app's own pins, rows and buttons, ending in
 * the live camera. Dots on top, picture, words, action: always that order.
 */
@Composable
fun OnboardingScreen(
    state: OnboardingState,
    onSkip: () -> Unit,
    onLater: () -> Unit,
    onStart: () -> Unit,
) {
    val pages = OnboardingPage.entries
    val pager = rememberPagerState(initialPage = state.page) { pages.size }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Pending?>(null) }
    val current = pages[pager.currentPage]

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { state.page = it }
    }

    fun go(page: Int) {
        pending = null
        scope.launch {
            pager.animateScrollToPage(
                page.coerceIn(pages.indices), animationSpec = tween(300, easing = FastOutSlowInEasing),
            )
        }
    }

    /** Answers on this page first; the next one comes when that was read. */
    fun react(options: List<String>, holdMs: Long, then: () -> Unit) {
        val praise = Onboarding.praise(options, state.lastPraise)
        state.lastPraise = praise
        success(view)
        pending = Pending(praise, if (isScreenReaderOn(context)) 4_000 else holdMs, then)
    }

    fun release() {
        val p = pending ?: return
        pending = null
        p.then()
    }
    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        delay(p.holdMs)
        release()
    }

    BackHandler(enabled = pager.currentPage > 0) { go(pager.currentPage - 1) }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .padding(horizontal = QrSpacing.xs),
            ) {
                if (pager.currentPage > 0) {
                    IconButton(
                        onClick = { go(pager.currentPage - 1) },
                        modifier = Modifier.align(Alignment.CenterStart),
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                }
                ProgressDots(
                    page = pager.currentPage,
                    total = pages.size,
                    // Makes room for a large スキップ instead of running into it.
                    modifier = Modifier.align(
                        if (largeText()) BiasAlignment(-0.35f, 0f) else Alignment.Center,
                    ),
                )
                TextButton(
                    onClick = {
                        pending = null
                        onSkip()
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) { Text("スキップ", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    // While a praise line is held, any touch cuts the wait short.
                    .pointerInput(pending != null) {
                        if (pending == null) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                .consume()
                            release()
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = !current.needsAnswer && pending == null,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { index ->
                    OnboardingPageContent(
                        page = pages[index],
                        focus = state.focus,
                        active = pager.currentPage == index,
                        finishing = pending != null,
                        onChoose = { focus ->
                            if (pending == null) {
                                state.focus = focus
                                react(Onboarding.choicePraise, 1_100) { go(index + 1) }
                            }
                        },
                        onTried = {
                            if (pending == null) react(Onboarding.tryPraise, 1_200) { go(index + 1) }
                        },
                    )
                }

                Box(
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 84.dp)
                        .padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    val praise = pending?.praise
                    when {
                        praise != null -> Text(
                            praise,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        current == OnboardingPage.CHOICE -> Unit
                        current == OnboardingPage.TRY -> TextButton(onClick = onLater) {
                            Text("あとで試す", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        current == OnboardingPage.START -> BouncyButton("カメラで読む") {
                            react(Onboarding.startPraise, 800, onStart)
                        }
                        else -> BouncyButton("次へ") {
                            tick(view)
                            go(pager.currentPage + 1)
                        }
                    }
                }
            }
        }
    }
}

/** The app's main button, giving way a little under the finger. */
@Composable
private fun BouncyButton(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(100), label = "press")
    PrimaryActionButton(
        text, modifier = Modifier.scale(scale), interactionSource = source, onClick = onClick,
    )
}

/**
 * Catalog: ProgressDots — where you are, never how many there are. The lit
 * dot moves one step a page; the row slides under it in the middle part.
 */
@Composable
private fun ProgressDots(page: Int, total: Int, modifier: Modifier = Modifier) {
    val lit by animateFloatAsState(page.toFloat(), tween(300), label = "lit")
    val start by animateFloatAsState(
        DotWindow.start(page, total).toFloat(), tween(300), label = "window",
    )
    val on = MaterialTheme.colorScheme.onSurface
    val off = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.width((SLOT * DotWindow.SIZE).dp).height(8.dp)) {
        for (i in 0 until total) {
            val slot = i - start
            // Fades out just past either end of the window.
            val inside = 1f - maxOf(-slot, slot - (DotWindow.SIZE - 1), 0f)
            if (inside <= 0f) continue
            val near = (1f - abs(i - lit)).coerceIn(0f, 1f)
            // The end dots shrink where more pages follow.
            val more = (slot < 0.5f && start > 0.01f) ||
                (slot > DotWindow.SIZE - 1.5f && start < total - DotWindow.SIZE - 0.01f)
            val h = (if (more) 4f else 6f) + near * 2f
            val w = h + near * 10f
            drawRoundRect(
                color = if (near > 0.5f) on else off,
                alpha = inside.coerceIn(0f, 1f),
                topLeft = Offset(
                    ((slot + 0.5f) * SLOT).dp.toPx() - w.dp.toPx() / 2,
                    size.height / 2 - h.dp.toPx() / 2,
                ),
                size = Size(w.dp.toPx(), h.dp.toPx()),
                cornerRadius = CornerRadius(h.dp.toPx() / 2),
            )
        }
    }
}

private const val SLOT = 20

/** 0..1 within one page's timeline: [from] ms after it appeared, for [ms]. */
private fun phase(t: Float, from: Int, ms: Int): Float =
    FastOutSlowInEasing.transform(((t - from) / ms).coerceIn(0f, 1f))

private const val TIMELINE_MS = 1_600

@Composable
private fun largeText(): Boolean = LocalDensity.current.fontScale > 1.3f

@Composable
private fun OnboardingPageContent(
    page: OnboardingPage,
    focus: OnboardingFocus?,
    active: Boolean,
    finishing: Boolean,
    onChoose: (OnboardingFocus) -> Unit,
    onTried: () -> Unit,
) {
    // One clock a page. With animations off in the system it is at its end
    // at once, so every page is complete without moving.
    val clock = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            clock.animateTo(TIMELINE_MS.toFloat(), tween(TIMELINE_MS, easing = LinearEasing))
        } else {
            clock.snapTo(0f)
        }
    }
    val t = clock.value
    // After an answer the page builds up in reading order: words, picture,
    // reason. Ordinary pages have their words from the start.
    val afterAnswer = page == OnboardingPage.MATCH || page == OnboardingPage.TRY_RESULT
    val words = Onboarding.text(page, focus)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().semantics {
            paneTitle = words.spoken
            isTraversalGroup = true
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        // With large text on a small screen the words come first: the answers
        // are the point of the question, and the try-out needs its one line.
        val tight = largeText() && maxHeight < 560.dp
        val share = when (page) {
            OnboardingPage.CHOICE -> 0.36f
            OnboardingPage.TRY -> if (tight) 0.5f else 0.68f
            else -> 0.68f
        }
        val heroHeight = (maxHeight * share).coerceIn(168.dp, 520.dp)
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = QrSpacing.gutter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!(tight && page == OnboardingPage.CHOICE)) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(heroHeight),
                    contentAlignment = Alignment.Center,
                ) { Hero(page, focus, t, active, finishing, onTried) }
                Spacer(Modifier.height(QrSpacing.xl))
            }
            Text(
                words.title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .alpha(if (afterAnswer) phase(t, 0, 200) else 1f)
                    .semantics {
                        heading()
                        contentDescription = words.spoken
                        traversalIndex = -2f
                    },
            )
            if (words.note != null) {
                Spacer(Modifier.height(QrSpacing.sm))
                Text(
                    words.note,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .alpha(if (afterAnswer) phase(t, 500, 200) else 1f)
                        .semantics { traversalIndex = -1f },
                )
            }
            if (page == OnboardingPage.CHOICE) {
                Spacer(Modifier.height(QrSpacing.xl))
                Column(verticalArrangement = Arrangement.spacedBy(QrSpacing.sm)) {
                    CHOICES.forEach { (value, label) ->
                        ChoiceButton(label, focusIcon(value), focus == value) { onChoose(value) }
                    }
                }
            }
            Spacer(Modifier.height(QrSpacing.sm))
        }
    }
}

private val CHOICES = listOf(
    OnboardingFocus.READ to "1つずつ読むのが面倒",
    OnboardingFocus.COUNT to "件数が分からなくなる",
    OnboardingFocus.UNDECIDED to "まだわからない",
)

private fun focusIcon(focus: OnboardingFocus?): ImageVector = when (focus) {
    OnboardingFocus.READ -> Icons.Filled.LooksOne
    OnboardingFocus.COUNT -> Icons.Filled.Numbers
    else -> Icons.Filled.TouchApp
}

/** Catalog: ChoiceButton — one answer; pressing it is also "next". */
@Composable
private fun ChoiceButton(text: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // Gives way under the finger, and the chosen one stays a little larger.
    val scale by animateFloatAsState(
        if (pressed) 0.96f else if (selected) 1.02f else 1f, tween(300), label = "choice",
    )
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        interactionSource = source,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.secondaryContainer else scheme.background,
        contentColor = if (selected) scheme.onSecondaryContainer else scheme.onBackground,
        border = BorderStroke(1.dp, if (selected) scheme.onSurface else scheme.outline),
        modifier = Modifier.fillMaxWidth().scale(scale).semantics {
            role = Role.Button
            onClick(label = "選んで次へ進む", action = null)
        },
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp)
                .padding(horizontal = QrSpacing.lg, vertical = QrSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QrSpacing.md),
        ) {
            Icon(if (selected) Icons.Filled.Check else icon, contentDescription = null)
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// ---- Pictures ---------------------------------------------------------------
// No illustrations (ART_DIRECTION §4): everything below is the app itself —
// codes, pins, rows, the count — at the size of a picture.

private class Sample(val raw: String, val kind: CodeKind, val format: String = "QR_CODE")

private val SAMPLES = listOf(
    Sample("https://example.com/menu", CodeKind.URL),
    Sample("WIFI:T:WPA;S:Shop-WiFi;;", CodeKind.WIFI),
    Sample("4901234567894", CodeKind.TEXT, "EAN_13"),
    Sample("https://example.com/ticket/104", CodeKind.URL),
    Sample("4909876543210", CodeKind.TEXT, "EAN_13"),
    Sample("tel:0312345678", CodeKind.PHONE),
)

@Composable
private fun Hero(
    page: OnboardingPage,
    focus: OnboardingFocus?,
    t: Float,
    active: Boolean,
    finishing: Boolean,
    onTried: () -> Unit,
) {
    fun Modifier.described(text: String) = clearAndSetSemantics { contentDescription = text }
    when (page) {
        OnboardingPage.HOOK -> Shelf(
            pins = phase(t, 500, 250),
            modifier = Modifier.described("並んだ6つのコードに、番号がいっせいに付く様子"),
        )
        OnboardingPage.CHOICE -> Shelf(pins = 0f, modifier = Modifier.clearAndSetSemantics { })
        OnboardingPage.MATCH -> MatchPicture(focus, phase(t, 200, 500))
        OnboardingPage.IDENTITY -> MiniScreen(
            Modifier.described("カメラに写った3つのコードと、番号付きの一覧"),
        )
        OnboardingPage.VALUE_FIRST, OnboardingPage.VALUE_SECOND ->
            if (Onboarding.showsCount(page, focus)) {
                CountPicture(phase(t, 200, 900), Modifier.described("24件と大きく表示した連続スキャンの画面"))
            } else {
                PhotoPicture(phase(t, 500, 250), Modifier.described("1枚の写真の中で、3つのコードに番号が付く様子"))
            }
        OnboardingPage.TRY -> TryStage(t, active, onTried)
        OnboardingPage.TRY_RESULT -> PhoneOverShelf(
            offset = 0f, pins = 1f, modifier = Modifier.described("6つのコードすべてに番号が付いた画面"),
        )
        OnboardingPage.STEP_POINT -> MiniScreen(
            Modifier.described("カメラにコードを写した画面"),
            // The codes come into view the way they do when the phone moves.
            slide = 1f - phase(t, 200, 500), pins = 0f, rows = 0f,
        )
        OnboardingPage.STEP_TELL -> {
            val found = phase(t, 200, 250)
            MiniScreen(
                Modifier.described("コードの上と一覧に、同じ番号が付いた画面"), pins = found, rows = found,
            )
        }
        OnboardingPage.STEP_OPEN -> MiniScreen(
            Modifier.described("1番を押して、リンクの中身が開いた画面"), sheet = phase(t, 400, 350),
        )
        OnboardingPage.HOPE -> BoxWithConstraints(contentAlignment = Alignment.Center) {
            HopePicture(
                t, rows = ((maxHeight - 16.dp) / QrSize.row).toInt().coerceIn(2, 5),
                modifier = Modifier.described("受付、棚卸しなどの記録が並んだ一覧"),
            )
        }
        OnboardingPage.START -> Viewfinder(
            Modifier.fillMaxSize().described("カメラに写した商品のバーコード"),
        ) {
            val found by animateFloatAsState(if (finishing) 1f else 0f, tween(300), label = "found")
            CodeTile(SAMPLES[2], 1, 200.dp, found)
        }
    }
}

/** The camera's black, with the app's radius. */
@Composable
private fun Viewfinder(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier.clip(MaterialTheme.shapes.large).background(Color.Black),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** A code on its white label; [pin] 0..1 is how far its number has popped up. */
@Composable
private fun CodeTile(
    sample: Sample, number: Int, size: Dp, pin: Float, opened: Boolean = false,
) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.small).background(Color.White)
                .padding(QrSpacing.xs),
            contentAlignment = Alignment.Center,
        ) {
            if (sample.format == "QR_CODE") {
                val bitmap = remember(sample) { QrFactory.makeBitmap(sample.raw, 132, margin = 1) }
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), null, modifier = Modifier.fillMaxSize())
                }
            } else {
                Bars(sample.raw, Modifier.fillMaxWidth(0.86f).fillMaxHeight(0.56f))
            }
        }
        if (pin > 0f) {
            NumberBadge(
                number,
                modifier = Modifier.scale(0.6f + 0.4f * pin).alpha(pin)
                    .then(if (opened) Modifier.border(2.dp, Color.White, CircleShape) else Modifier),
            )
        }
    }
}

/** Stripes that read as a product barcode; a picture, not a scannable one. */
@Composable
private fun Bars(digits: String, modifier: Modifier) {
    Canvas(modifier) {
        val widths = listOf(1, 1, 1) + digits.flatMap { d ->
            val n = d.digitToInt()
            listOf(1 + n % 3, 1 + n / 4, 1 + (n + 1) % 2, 1)
        } + listOf(1, 1, 1)
        val unit = size.width / widths.sum()
        var x = 0f
        widths.forEachIndexed { i, w ->
            if (i % 2 == 0) drawRect(Color.Black, Offset(x, 0f), Size(w * unit, size.height))
            x += w * unit
        }
    }
}

/** Six codes at once: the scene this app is for. */
@Composable
private fun Shelf(pins: Float, modifier: Modifier = Modifier) {
    Viewfinder(modifier.fillMaxSize()) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val columns = if (maxHeight > maxWidth) 2 else 3
            val tile = minOf(maxWidth / columns, maxHeight / (SAMPLES.size / columns)) * 0.72f
            CodeGrid(columns, size = tile, pins = pins)
        }
    }
}

@Composable
private fun CodeGrid(columns: Int, size: Dp, pins: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(size * 0.2f)) {
        SAMPLES.withIndex().chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(size * 0.2f)) {
                row.forEach { (i, sample) -> CodeTile(sample, i + 1, size, pins) }
            }
        }
    }
}

/** The user's trouble and the app come together: they fit. */
@Composable
private fun MatchPicture(focus: OnboardingFocus?, together: Float) {
    val apart = 56.dp + 48.dp * (1f - together)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.clearAndSetSemantics { }) {
        MatchDisc(focusIcon(focus), MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurface, Modifier.offset(x = -apart))
        MatchDisc(Icons.Filled.QrCodeScanner, MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.surface, Modifier.offset(x = apart))
    }
}

@Composable
private fun MatchDisc(icon: ImageVector, fill: Color, ink: Color, modifier: Modifier) {
    Box(
        modifier = modifier.size(128.dp).clip(CircleShape).background(fill),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(56.dp)) }
}

/** The scan screen in small: codes above, the same numbers in the list. */
@Composable
private fun MiniScreen(
    modifier: Modifier = Modifier,
    slide: Float = 0f,
    pins: Float = 1f,
    rows: Float = 1f,
    sheet: Float = 0f,
) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, outline, MaterialTheme.shapes.large),
    ) {
        val listed = SAMPLES.take(if (maxHeight >= 336.dp) 3 else if (maxHeight >= 260.dp) 2 else 1)
        val full = maxHeight
        val width = maxWidth
        Column {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.offset(x = width * slide),
                    horizontalArrangement = Arrangement.spacedBy(QrSpacing.lg),
                ) {
                    val tile = minOf(width / 3 - 24.dp, 88.dp)
                    SAMPLES.take(3).forEachIndexed { i, s ->
                        // The opened code's pin has the white ring it really gets.
                        CodeTile(s, i + 1, tile, pins, opened = i == 0 && sheet > 0f)
                    }
                }
            }
            Box(contentAlignment = Alignment.TopStart) {
                if (rows < 1f) {
                    Text(
                        "コードにかざすと、見つけたものがここに並びます",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alpha(1f - rows).padding(QrSpacing.lg),
                    )
                }
                Column(modifier = Modifier.alpha(rows)) {
                    listed.forEachIndexed { i, s ->
                        CodeRow(
                            title = RowText.title(s.raw, s.kind),
                            badge = { NumberBadge(i + 1) },
                            note = { KindNote(s.raw, s.kind, s.format) },
                        )
                    }
                }
            }
        }
        if (sheet > 0f) {
            // The result sheet, risen from the lower edge as the real one does.
            val height = minOf(full * 0.62f, 208.dp)
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).offset(y = height * (1f - sheet))
                    .fillMaxWidth().height(height)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(QrSpacing.lg),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("example.com", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                    Text(
                        "https://example.com/menu",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                // Looks like the button; it is part of the picture.
                Box(
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "ブラウザで開く",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

/** One still photo, three codes in it. */
@Composable
private fun PhotoPicture(pins: Float, modifier: Modifier) {
    BoxWithConstraints(
        modifier = modifier.fillMaxHeight(0.86f).fillMaxWidth(0.86f)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val tile = minOf(maxWidth, maxHeight) * 0.32f
        Icon(
            Icons.Filled.Image,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.TopEnd).padding(QrSpacing.lg),
        )
        listOf(0.10f to 0.10f, 0.56f to 0.34f, 0.18f to 0.60f).forEachIndexed { i, (x, y) ->
            Box(modifier = Modifier.offset(maxWidth * x, maxHeight * y)) {
                CodeTile(SAMPLES[i], i + 1, tile, pins)
            }
        }
    }
}

/** The running count of 連続スキャン, as large as it really is. */
@Composable
private fun CountPicture(progress: Float, modifier: Modifier) {
    val count = 1 + (23 * progress).roundToInt()
    BoxWithConstraints(
        modifier = modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
    ) {
        val rows = if (maxHeight >= 320.dp) 3 else if (maxHeight >= 230.dp) 2 else 1
        Column {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(QrSpacing.xs)) {
                    // A picture of the number: it does not grow with the text size.
                    val scale = LocalDensity.current.fontScale
                    val display = MaterialTheme.typography.displayLarge
                    Text(
                        "$count",
                        style = display.copy(
                            fontSize = display.fontSize / scale, lineHeight = display.lineHeight / scale,
                        ),
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text("件", style = MaterialTheme.typography.titleLarge, modifier = Modifier.alignByBaseline())
                }
            }
            // Newest first, like the ledger.
            for (i in 0 until rows) {
                val s = SAMPLES[(count - i).mod(SAMPLES.size)]
                CodeRow(
                    title = RowText.title(s.raw, s.kind),
                    badge = { NumberBadge((count - i).coerceAtLeast(1)) },
                    note = { KindNote(s.raw, s.kind, s.format) },
                )
            }
        }
    }
}

/** What the record book looks like after a few jobs. */
@Composable
private fun HopePicture(t: Float, rows: Int, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            .padding(vertical = QrSpacing.sm),
    ) {
        listOf(
            "学祭 受付" to "128件", "倉庫の棚卸し" to "342件", "備品チェック" to "57件",
            "物販の在庫" to "86件", "機材の貸し出し" to "31件",
        ).take(rows)
            .forEachIndexed { i, (name, count) ->
                CodeRow(
                    title = name,
                    modifier = Modifier.alpha(phase(t, 200 + i * 180, 250)),
                    badge = { IconBadge(Icons.AutoMirrored.Filled.ListAlt, contentDescription = null) },
                    note = { RowNote(count) },
                )
            }
    }
}

// ---- The try-out ------------------------------------------------------------

/**
 * The real gesture in small: bring the phone over the shelf, and every code
 * in view gets its number at once. [offset] 1 = beside the shelf, 0 = over it.
 */
@Composable
private fun PhoneOverShelf(offset: Float, pins: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val size = stageSize(maxWidth, maxHeight)
            CodeGrid(columns = 2, size = size.tile, pins = pins)
            Box(
                modifier = Modifier.offset(x = size.travel * offset)
                    .size(size.phoneWidth, size.phoneHeight)
                    .border(6.dp, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.extraLarge),
            )
        }
    }
}

private class StageSize(val tile: Dp, val phoneWidth: Dp, val phoneHeight: Dp, val travel: Dp)

private fun stageSize(width: Dp, height: Dp): StageSize {
    // Three rows and their gaps have to fit, and beside the shelf enough of
    // the waiting phone must show to be seen and taken.
    val tile = minOf((height * 0.94f - 40.dp) / 3.4f, width * 0.28f)
    val phone = tile * 3.4f + 40.dp
    val grid = tile * 2.2f
    val across = grid + 36.dp
    return StageSize(tile, across, phone, travel = (grid + across) / 2 + 4.dp)
}

@Composable
private fun TryStage(t: Float, active: Boolean, onTried: () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val settle = remember { Animatable(1f) }
    var dragged by remember { mutableFloatStateOf(1f) }
    var done by remember { mutableStateOf(false) }
    val tried by rememberUpdatedState(onTried)
    // Coming back to this page starts it over.
    LaunchedEffect(active) {
        if (active) {
            done = false
            dragged = 1f
            settle.snapTo(1f)
        }
    }

    fun finish() {
        if (done) return
        done = true
        scope.launch {
            settle.snapTo(dragged)
            settle.animateTo(0f, tween(200))
        }
        tried()
    }

    val pins by animateFloatAsState(if (done) 1f else 0f, tween(250), label = "pins")
    // Once, a small pull toward the shelf: this is what moves, and this way.
    val pull = 0.08f * (phase(t, 600, 300) - phase(t, 900, 300))
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().clearAndSetSemantics {
            contentDescription = "棚に並んだ6つのコードと、その横のスマホ"
            role = Role.Button
            onClick(label = "スマホを棚にかざす") {
                finish()
                true
            }
        },
    ) {
        val travel = with(density) { stageSize(maxWidth, maxHeight).travel.toPx() }
        PhoneOverShelf(
            offset = if (done) settle.value else dragged - if (dragged == 1f) pull else 0f,
            pins = pins,
            // Anywhere on the picture will do; the phone need not be hit.
            modifier = Modifier
                // The phone waits at the screen's edge, where pulling it in
                // would mean "back". The system gives up 200dp at most: the
                // middle, where a thumb takes hold.
                .systemGestureExclusion { area ->
                    val half = with(density) { 100.dp.toPx() }
                    val middle = area.size.height / 2f
                    Rect(0f, middle - half, area.size.width.toFloat(), middle + half)
                }
                .pointerInput(travel) {
                    detectDragGestures { change, amount ->
                        change.consume()
                        if (!done) {
                            dragged = (dragged + amount.x / travel).coerceIn(-0.3f, 1f)
                            if (abs(dragged) < 0.2f) finish()
                        }
                    }
                },
        )
    }
}

// ---- Feedback ---------------------------------------------------------------
// performHapticFeedback, unlike the vibrator, follows the system's setting.

private fun tick(view: View) {
    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

private fun success(view: View) {
    view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
    )
}

private fun isScreenReaderOn(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
        ?.isTouchExplorationEnabled == true
