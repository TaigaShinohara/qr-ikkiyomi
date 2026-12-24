package app.qrikkiyomi.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import app.qrikkiyomi.core.AppearanceTracker
import app.qrikkiyomi.core.AutoCopy
import app.qrikkiyomi.core.CodeClassifier
import app.qrikkiyomi.core.CodeKind
import app.qrikkiyomi.core.CountMode
import app.qrikkiyomi.core.Entry
import app.qrikkiyomi.core.LedgerAddOutcome
import app.qrikkiyomi.core.LedgerEntry
import app.qrikkiyomi.core.LedgerSession
import app.qrikkiyomi.core.LedgerFeedResult
import app.qrikkiyomi.core.LedgerReadTracker
import app.qrikkiyomi.core.LensPlan
import app.qrikkiyomi.core.Origin
import app.qrikkiyomi.core.PhysicalLens
import app.qrikkiyomi.core.VisibleFrame
import app.qrikkiyomi.core.ZoomControl
import app.qrikkiyomi.core.RowText
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Phase 2: the ledger sub-views hosted by the scan tab. */
enum class LedgerView { HIDDEN, LIST, DETAIL }

/** One detected code in the current frame (duplicates already merged). */
data class DetectedCode(
    val rawValue: String,
    val formatName: String,
    val kind: CodeKind,
    val count: Int,
    val centerX: Float, // in rotated-frame coordinates, -1 when unknown (image import)
    val centerY: Float,
    val frameW: Int,
    val frameH: Int,
)

/**
 * R2-6: the scan screen's working state, held at Activity level so a
 * tab switch no longer discards unsaved detections (or an image being
 * examined). Camera resources are still released when the screen
 * leaves — only the *results* are kept.
 */
class ScanState {
    val detections: SnapshotStateList<DetectedCode> = mutableStateListOf()
    val missCounts: MutableMap<String, Int> = mutableMapOf()
    var selected by mutableStateOf<DetectedCode?>(null)
    /** P2-10: the code whose sheet was opened last, kept highlighted. */
    var openedRaw by mutableStateOf<String?>(null)
    /** P2-5: whether [selected] was already in the library when opened. */
    var selectedAlreadySaved by mutableStateOf(false)
    var torchOn by mutableStateOf(false)
    /** v0.4.7: which camera is bound — false = back (the startup
     * default), true = front （インカメ）. Held here, alongside the
     * detections, so leaving the tab and coming back — or a lens
     * rebind — never silently flips back to the rear camera. An app
     * restart starts on the back camera again (nothing persists it). */
    var frontCamera by mutableStateOf(false)
    var zoom by mutableStateOf(1f)
    /** v0.4.5: the bound camera's real zoom range, adopted from its
     * zoomState at bind time; the defaults apply until then (and on
     * cameras that never report one). All three zoom controls —
     * preset chips, pinch, slider — clamp to this range. */
    var zoomMin by mutableStateOf(ZoomControl.DEFAULT_MIN)
    var zoomMax by mutableStateOf(ZoomControl.DEFAULT_MAX)
    /** v0.4.6: the device's physical back lenses, enumerated once
     * from CameraManager (empty = single-lens device, pre-28 API, or
     * enumeration failed → the v0.4.5 logical-camera behaviour). */
    var lenses: List<PhysicalLens> by mutableStateOf(emptyList())
    var lensEnumDone: Boolean = false
    /** v0.4.6: the physical lens currently bound, or null while the
     * logical camera is bound. The logical camera's 1× position IS
     * the base lens, so null doubles as "on the base lens". */
    var activeLensId: String? by mutableStateOf(null)
    /** v0.4.6: native ratio of the bound lens (base lens = 1×); 1
     * while the logical camera is bound. [zoom] is always the
     * EFFECTIVE ratio (lens ratio × the bound camera's own ratio). */
    var activeLensRatio: Float = 1f
    /** v0.4.6: the bound camera's own zoom range (its zoomState),
     * before the lens ratio is applied. [zoomMin]/[zoomMax] remain
     * the effective range = [activeLensRatio] × this range. */
    var localZoomMin: Float = ZoomControl.DEFAULT_MIN
    var localZoomMax: Float = ZoomControl.DEFAULT_MAX
    /** v0.4.6: whether the bound lens has a flash unit. A lens
     * without one disables the torch honestly instead of pretending
     * it can light (the torch lives on specific lenses). */
    var torchAvailable: Boolean by mutableStateOf(true)
    /** Phase 2 (v0.5.0): continuous-scan mode (§2.3) is running —
     * detections feed the active ledger instead of the result list,
     * and no result sheet opens. Held here so a tab round-trip keeps
     * the session going (the ledger data itself lives in MainActivity
     * and is persisted on every scan). */
    var continuousMode by mutableStateOf(false)
    /** The ledger session currently being fed, or null. */
    var activeSessionId by mutableStateOf<String?>(null)
    /** Phase 2: while paused, the camera keeps running (pins stay
     * live, the appearance tracker keeps tracking) but nothing is
     * added to the ledger — stepping away from the desk must not
     * record the room. */
    var continuousPaused by mutableStateOf(false)
    /** Phase 2: the most recent ledger feed was a duplicate — the
     * SessionCounter's warning state (§2.3). */
    var lastLedgerDuplicate by mutableStateOf(false)
    /** Phase 2: which ledger sub-view covers the scan tab. */
    var ledgerView by mutableStateOf(LedgerView.HIDDEN)
    var ledgerDetailId by mutableStateOf<String?>(null)
    /** v0.9.0: what was in view when counting was asked for — it is what
     * the ledger starts with. Non-null while the count mode is chosen. */
    var countStart by mutableStateOf<List<DetectedCode>?>(null)
    var fromImageNote by mutableStateOf<String?>(null)
    /** R2-1: while true, the still image (not the live camera) is shown
     * and its results are never overwritten by camera analysis. */
    var imageMode by mutableStateOf(false)
    var imageBitmap by mutableStateOf<Bitmap?>(null)
    /** P2-9: an image decode/scan is in flight. */
    var imageScanning by mutableStateOf(false)
    /** v0.4.2: which raw values are currently "present", so auto-save
     * on detection fires once per appearance, not per frame. */
    val appearanceTracker = AppearanceTracker()
    /** v0.6.0: the ledger's own counting rules (core/LedgerFeed.kt). */
    val ledgerReads = LedgerReadTracker()

    /** Drops what belongs to the scene the camera was looking at. */
    fun clearDetections() {
        detections.clear()
        missCounts.clear()
        openedRaw = null
        fromImageNote = null
        appearanceTracker.reset()
        // While counting, what is in front of the camera stays counted: a
        // look at a picture must not make it a new read.
        if (!continuousMode) ledgerReads.reset()
    }

    fun enterContinuousMode(sessionId: String) {
        activeSessionId = sessionId
        continuousMode = true
        continuousPaused = false
        lastLedgerDuplicate = false
        ledgerView = LedgerView.HIDDEN
        clearDetections()
        ledgerReads.reset()
    }

    /** Stops feeding the ledger; the session itself is left as it is. */
    fun leaveContinuousMode() {
        continuousMode = false
        activeSessionId = null
        continuousPaused = false
        lastLedgerDuplicate = false
    }
}

private fun formatNameOf(format: Int): String = when (format) {
    Barcode.FORMAT_QR_CODE -> "QR_CODE"
    Barcode.FORMAT_AZTEC -> "AZTEC"
    Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_EAN_13 -> "EAN_13"
    Barcode.FORMAT_EAN_8 -> "EAN_8"
    Barcode.FORMAT_UPC_A -> "UPC_A"
    Barcode.FORMAT_UPC_E -> "UPC_E"
    Barcode.FORMAT_CODE_128 -> "CODE_128"
    Barcode.FORMAT_CODE_39 -> "CODE_39"
    Barcode.FORMAT_CODE_93 -> "CODE_93"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_CODABAR -> "CODABAR"
    else -> "UNKNOWN"
}

private fun mergeBarcodes(
    barcodes: List<Barcode>,
    frameW: Int,
    frameH: Int,
    visible: (Float, Float) -> Boolean = { _, _ -> true },
): List<DetectedCode> {
    val byRaw = LinkedHashMap<String, MutableList<Barcode>>()
    for (b in barcodes) {
        val raw = b.rawValue ?: continue
        val at = b.boundingBox
        if (at != null && !visible(at.exactCenterX(), at.exactCenterY())) continue
        byRaw.getOrPut(raw) { mutableListOf() }.add(b)
    }
    return byRaw.entries.map { (raw, list) ->
        val first = list.first()
        val box: Rect? = first.boundingBox
        DetectedCode(
            rawValue = raw,
            formatName = formatNameOf(first.format),
            kind = CodeClassifier.classify(raw),
            count = list.size,
            centerX = box?.exactCenterX() ?: -1f,
            centerY = box?.exactCenterY() ?: -1f,
            frameW = frameW,
            frameH = frameH,
        )
    }
}

/**
 * R-1 smoothing: a code that stays in view keeps (nearly) its previous pin
 * position instead of jumping with every frame's bounding-box jitter.
 * Tiny movements are ignored entirely; larger ones are halved per frame.
 */
private fun smoothPosition(old: DetectedCode, fresh: DetectedCode): DetectedCode {
    if (old.centerX < 0 || fresh.centerX < 0) return fresh
    if (old.frameW != fresh.frameW || old.frameH != fresh.frameH) return fresh
    val threshold = old.frameW * 0.015f
    val dx = fresh.centerX - old.centerX
    val dy = fresh.centerY - old.centerY
    val nx = if (abs(dx) < threshold) old.centerX else old.centerX + dx * 0.5f
    val ny = if (abs(dy) < threshold) old.centerY else old.centerY + dy * 0.5f
    return fresh.copy(centerX = nx, centerY = ny)
}

/**
 * Decodes a picked/shared image upright (photos store their rotation
 * separately), downsampled so a huge photo cannot OOM. Any failure,
 * running out of memory included, returns null.
 */
private fun decodeSampledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? =
    runCatching {
        fun sampleFor(w: Int, h: Int): Int {
            var sample = 1
            while (w / sample > maxDim || h / sample > maxDim) sample *= 2
            return sample
        }
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Applies the photo's rotation by itself, HEIC included.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleFor(info.size.width, info.size.height))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight)
            }
            val bitmap = resolver.openInputStream(uri)
                ?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
            val degrees = resolver.openInputStream(uri)?.use {
                when (
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            if (degrees == 0f) {
                bitmap
            } else {
                Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height,
                    Matrix().apply { postRotate(degrees) }, true,
                )
            }
        }
    }.getOrNull()

/**
 * The longest side used for reading: a photo of a whole sheet of codes
 * needs its detail. What is kept on screen afterwards is smaller.
 */
private const val SCAN_MAX_DIM = 4096
private const val SHOWN_MAX_DIM = 2048

/** The bitmap to keep on screen; frees the large one when it shrinks it. */
private fun shrinkForDisplay(bitmap: Bitmap): Bitmap {
    val longest = max(bitmap.width, bitmap.height)
    if (longest <= SHOWN_MAX_DIM) return bitmap
    val scale = SHOWN_MAX_DIM.toFloat() / longest
    return runCatching {
        Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true,
        ).also { bitmap.recycle() }
    }.getOrDefault(bitmap)
}

/**
 * v0.6.0: preview and analysis share one aspect ratio, so that pins land
 * on their codes. The analysis size replaces CameraX's 640x480 default,
 * in which a small or distant code has less than the two pixels per
 * module ML Kit needs — and reading many codes at once makes each small.
 */
private fun resolutionSelector(size: Size? = null): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .apply {
            if (size != null) {
                setResolutionStrategy(
                    ResolutionStrategy(
                        size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                    )
                )
            }
        }
        .build()

private val ANALYSIS_SIZE = Size(1440, 1080)

/**
 * v0.4.6: the physical lenses behind the back logical multi-camera,
 * with 35mm-equivalent focal lengths and per-lens flash availability
 * — the table the preset chips switch lenses by (the mapping rules
 * themselves are the pure [LensPlan]). Returns an empty list on any
 * problem (single-lens device, pre-28 API, missing characteristics):
 * the caller then keeps the v0.4.5 logical-camera behaviour.
 */
private fun enumerateBackLenses(context: Context): List<PhysicalLens> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptyList()
    return runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val logicalId = manager.cameraIdList.firstOrNull { id ->
            val ch = manager.getCameraCharacteristics(id)
            ch.get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK &&
                ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
                    ) == true
        } ?: return emptyList()
        val logical = manager.getCameraCharacteristics(logicalId)
        logical.physicalCameraIds.mapNotNull { pid ->
            val ch = manager.getCameraCharacteristics(pid)
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull()
            val size = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (focal == null || size == null) {
                null
            } else {
                PhysicalLens(
                    cameraId = pid,
                    equivFocalMm = LensPlan.equivFocalMm(focal, size.width, size.height),
                    hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
                )
            }
        }.filter { it.equivFocalMm > 0f }
            .let { LensPlan.bindable(it, manager.cameraIdList.toSet()) }
    }.getOrDefault(emptyList())
}

/** A CameraSelector that binds exactly one physical camera. */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun selectorForLens(lensId: String): CameraSelector =
    CameraSelector.Builder()
        .requireLensFacing(CameraSelector.LENS_FACING_BACK)
        .addCameraFilter { infos ->
            infos.filter { Camera2CameraInfo.from(it).cameraId == lensId }
        }
        .build()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    state: ScanState,
    sharedImageUri: Uri?,
    onSharedImageConsumed: () -> Unit,
    autoSaveHistory: Boolean,
    autoSaveOnDetect: Boolean,
    autoCopyOnDetect: Boolean,
    vibrateOnDetect: Boolean,
    soundOnDetect: Boolean,
    multiHintDone: Boolean,
    onMultiHintDone: () -> Unit,
    // v0.8.0: the first-run hint points to 連続スキャン instead.
    countFirst: Boolean = false,
    permissionRequestedBefore: Boolean,
    onPermissionRequested: () -> Unit,
    isInLibrary: (String) -> Boolean,
    onScanned: (Entry) -> Unit,
    onSaveEntries: (List<Entry>) -> Int,
    onMakeQrFromText: (String) -> Unit,
    // Phase 2 (v0.5.0): the ledger book, held and persisted by
    // MainActivity. [activeSession] is the session [ScanState] says
    // is being fed (null when none); the callbacks mutate + persist.
    ledgers: List<LedgerSession>,
    activeSession: LedgerSession?,
    warnOnLedgerDuplicate: Boolean,
    onLedgerStart: (CountMode) -> String,
    onLedgerAdd: (String, LedgerEntry) -> LedgerAddOutcome,
    onLedgerUndoLast: (String) -> Unit,
    onLedgerDeleteEntry: (String, String) -> Unit,
    onLedgerEnd: (String) -> Unit,
    onLedgerRename: (String, String) -> Unit,
    onLedgerTarget: (String, Int?) -> Unit,
    onLedgerDelete: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    // UX-6: no automatic permission request on start. The reason is shown
    // in the camera area and the request goes out only from its button.

    // B-24: the permission can also change while the app is away (the user
    // grants it in system Settings after a denial); re-check on resume so
    // the screen does not keep asking for what it already has.
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // R2-7: "denied once, and the system will not show the dialog again"
    // is the state that used to dead-end at the same button. It is told
    // apart by (asked before) + (no rationale to show now).
    val activity = context as? Activity
    val permanentlyDenied = !hasPermission && permissionRequestedBefore && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)

    val detections = state.detections
    val sheetOpen by rememberUpdatedState(state.selected != null)
    // Phase 2: while a ledger view covers the tab, camera frames are
    // dropped unread — the operator is reviewing records, not scanning.
    val ledgerOpen by rememberUpdatedState(state.ledgerView != LedgerView.HIDDEN)
    var camera by remember { mutableStateOf<Camera?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // The preview before it makes room for the result list. In normal mode
    // it decides which codes count as visible: judged by the shrunken
    // preview, a code near the edge would be dropped the moment it is
    // found, the preview would grow back, find it again, and so on.
    var fullViewSize by remember { mutableStateOf(IntSize.Zero) }
    // R2-7 / P2-9: camera start is a visible state, and a failed start is
    // a recoverable one — not a silent black rectangle.
    var cameraBound by remember { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }
    var cameraRetryKey by remember { mutableStateOf(0) }

    fun entryOf(d: DetectedCode) = Entry(
        origin = Origin.SCANNED,
        rawValue = d.rawValue,
        formatName = d.formatName,
        kind = d.kind,
    )

    // The one door every zoom control goes through (v0.4.5), now
    // lens-aware (v0.4.6): state.zoom is the EFFECTIVE ratio (base
    // lens = 1×), but the bound camera only ever hears its own local
    // ratio, so every change translates effective → local through
    // the bound lens's native ratio and clamps to that lens's own
    // range. Publishing the achieved effective ratio to state keeps
    // the slider, the chips' selected state and the next pinch in
    // sync. The pinch handler inside the PreviewView factory cannot
    // call this (it is bound to the composition that created the
    // view), so it performs the same steps inline there.
    fun applyZoom(effective: Float) {
        val local = ZoomControl.clamp(
            effective / state.activeLensRatio,
            state.localZoomMin, state.localZoomMax,
        )
        state.zoom = state.activeLensRatio * local
        camera?.cameraControl?.setZoomRatio(local)
    }

    // v0.4.6: a preset chip is a lens switch first and a zoom second
    // — the way the device's own camera treats 0.5×／1×／5×. LensPlan
    // picks the closest physical lens at or below the preset and
    // covers the rest with that lens's zoom ratio. When the plan's
    // lens is the one already in effect (or there is no plan), the
    // preset is a plain zoom within the bound camera. Switching to
    // the base lens goes back to the logical camera — the app's
    // startup state — rather than binding the wide lens directly.
    fun applyPreset(preset: Float) {
        // v0.4.7: the lens plan is a back-camera affair. On the front
        // camera a preset is a plain zoom inside its one lens.
        val choice = if (state.frontCamera) {
            null
        } else {
            LensPlan.choose(preset, state.lenses)
        }
        val baseId = LensPlan.base(state.lenses)?.cameraId
        val currentKey = state.activeLensId ?: baseId
        if (choice == null || choice.lens.cameraId == currentKey) {
            applyZoom(preset)
            return
        }
        // The bind below adopts the new lens's range, clamps this
        // target into it and pushes it to the camera.
        state.zoom = preset
        if (choice.lens.cameraId == baseId) {
            state.activeLensId = null
            state.activeLensRatio = 1f
            state.torchAvailable = true
        } else {
            state.activeLensId = choice.lens.cameraId
            state.activeLensRatio = choice.lensRatio
            state.torchAvailable = choice.lens.hasFlash
            if (!choice.lens.hasFlash) state.torchOn = false
        }
        cameraBound = false
        cameraFailed = false
    }

    // v0.4.7: back ⇄ front. Facing is a fresh start for the lens
    // machinery: the front camera has no lens plan, and returning to
    // the back starts from the logical camera (the startup state)
    // rather than whatever physical lens was bound. Detections are
    // dropped too — they belong to the scene the other camera was
    // looking at, and their pins would sit at stale (and, across the
    // front camera's mirror, flipped) positions until the miss
    // counter aged them out. The rebind itself happens through the
    // AndroidView key below, which includes the facing.
    fun switchCamera() {
        state.frontCamera = !state.frontCamera
        state.activeLensId = null
        state.activeLensRatio = 1f
        state.zoom = 1f
        state.torchOn = false
        // The front camera has no flash unit; the bind below also
        // derives this, but the toolbar reads the state immediately.
        state.torchAvailable = !state.frontCamera
        state.clearDetections()
        cameraBound = false
        cameraFailed = false
    }

    // v0.4.2 (FR-SCAN-07 revised): with auto-save-on-detect on, a code is
    // written to history the moment it appears in the detection set —
    // once per appearance (AppearanceTracker), never per frame. The
    // store layer still dedupes against existing history, so a code that
    // leaves and returns does not produce a duplicate row, and a code
    // saved this way reads as "保存済み" everywhere (P2-5).
    /** The codes in [current] that have just appeared (once per appearance). */
    fun freshAppeared(current: List<DetectedCode>): List<DetectedCode> {
        val byRaw = current.associateBy { it.rawValue }
        return state.appearanceTracker.onDetections(current.map { it.rawValue })
            .mapNotNull { byRaw[it] }
    }

    val sounds = rememberReadSounds()

    /** Tells the hand, and the ear if asked to, that something was read. */
    fun signalRead() {
        if (vibrateOnDetect) vibrateOnce(context)
        if (soundOnDetect) sounds.read()
    }

    fun signalDuplicate() {
        vibrateDuplicate(context)
        if (soundOnDetect) sounds.duplicate()
    }

    fun saveAppeared(fresh: List<DetectedCode>) {
        // A picture for the ledger is ledger work, too: not history.
        if (!autoSaveOnDetect || state.continuousMode) return
        fresh.forEach { onScanned(entryOf(it)) }
    }

    // v0.5.4 (GAP_GAMMA): auto-copy on read, the clipboard counterpart
    // of saveAppeared. The firing rule is core/AutoCopy's (setting on,
    // not in ledger mode, exactly one fresh code); the feedback is the
    // same "コピーしました" toast the manual copy actions use. The
    // app is in the foreground whenever this runs, which is what
    // Android 10+'s clipboard rules require of the writer.
    fun autoCopyAppeared(fresh: List<DetectedCode>) {
        val value = AutoCopy.valueToCopy(
            enabled = autoCopyOnDetect,
            continuousMode = state.continuousMode,
            freshRaws = fresh.map { it.rawValue },
        ) ?: return
        copyToClipboard(context, value)
    }

    // ---- Phase 2: continuous-scan / ledger mode (§2.3) ----

    /**
     * Feeds freshly-appeared codes into the active ledger, in the
     * order they appeared, and gives the read a body-level answer:
     * one short vibration for a new code, the stronger duplicate
     * pattern + the counter's warning state for a repeat that the
     * session does not count (CountMode.ONCE). While paused, the camera
     * feeds nothing; [asked] is a read the user asked for by hand.
     * Ledger scans never touch the library history: the ledger is
     * the record (see core/Ledger.kt).
     */
    fun ledgerFeed(reads: List<DetectedCode>, asked: Boolean = false) {
        val sessionId = state.activeSessionId ?: return
        if ((state.continuousPaused && !asked) || reads.isEmpty()) return
        // One time for all of them: they are taken back together, too.
        val now = System.currentTimeMillis()
        val result = LedgerFeedResult.of(
            reads.map { d ->
                onLedgerAdd(
                    sessionId,
                    LedgerEntry(
                        rawValue = d.rawValue,
                        formatName = d.formatName,
                        kind = d.kind,
                        scannedAt = now,
                    ),
                )
            }
        )
        val duplicate = result.duplicates > 0
        state.lastLedgerDuplicate = duplicate
        when {
            duplicate && warnOnLedgerDuplicate -> signalDuplicate()
            result.added > 0 -> signalRead()
        }
    }

    /** Starts counting with [found], the codes the user was looking at. */
    fun startLedger(mode: CountMode, found: List<DetectedCode>) {
        if (countFirst && !multiHintDone) onMultiHintDone()
        val fromImage = state.imageMode
        state.imageMode = false
        state.imageBitmap = null
        state.enterContinuousMode(onLedgerStart(mode))
        val counts = found.associate { it.rawValue to countedCopies(it, mode) }
        // A picture's codes are not in front of the camera.
        if (!fromImage) state.ledgerReads.startFrom(counts)
        ledgerFeed(found.flatMap { d -> List(counts.getValue(d.rawValue)) { d } })
    }

    fun endLedger() {
        val id = state.activeSessionId ?: return
        onLedgerEnd(id)
        state.leaveContinuousMode()
        // Ending lands on the finished ledger: review it, export the
        // CSV, rename it — the desk work is done there.
        state.ledgerDetailId = id
        state.ledgerView = LedgerView.DETAIL
    }

    fun handleDetected(list: List<DetectedCode>, fromImage: Boolean) {
        // R2-1: in image mode the still image's results are the state;
        // a live camera frame must never replace them.
        if (state.imageMode && !fromImage) return
        // A frame that was already being read when the view changed.
        if (!fromImage && ledgerOpen) return
        // Back from choosing a picture, the camera is not aimed at anything.
        if (!fromImage && state.continuousMode && state.imageScanning) return
        val prevRaws = detections.map { it.rawValue }.toSet()
        val grew = list.any { it.rawValue !in prevRaws }
        // R-2 / UX-2: vibrate once when the set grows, never per code.
        // Phase 2: in continuous mode the ledger feed owns the
        // feedback (a read must be felt as "recorded", not "seen").
        if (grew && !state.continuousMode) signalRead()

        if (fromImage) {
            // A still image is a single shot: replace wholesale.
            detections.clear()
            detections.addAll(list)
            state.missCounts.clear()
            state.openedRaw = null
            // v0.4.3 (MINIMAL N-1): no success note — the result list's
            // heading already announces the count, and saying it twice
            // was a re-display. Notes remain for the empty case, where
            // the note is the only signal.
            state.fromImageNote = if (list.isEmpty()) "画像の中にコードは見つかりませんでした" else null
            // A fresh image is a fresh appearance for everything in it.
            state.appearanceTracker.reset()
            val freshFromImage = freshAppeared(list)
            saveAppeared(freshFromImage)
            autoCopyAppeared(freshFromImage)
            return
        }

        // B-26: a note from image reading ("画像から○件…") should not
        // linger once the camera is finding codes on its own again.
        // An empty frame leaves it: it may say why a picture did not open.
        if (list.isNotEmpty() && state.fromImageNote != null) state.fromImageNote = null

        // R-1 / UX-1: diff update. Codes already shown keep their slot in
        // the list (first-seen order) and a smoothed position; brand-new
        // codes append at the end; briefly-missing codes are held for up
        // to 2 frames before dropping out.
        val freshByRaw = list.associateBy { it.rawValue }
        val merged = mutableListOf<DetectedCode>()
        for (old in detections) {
            val fresh = freshByRaw[old.rawValue]
            if (fresh != null) {
                state.missCounts.remove(old.rawValue)
                merged += smoothPosition(old, fresh)
            } else {
                val misses = (state.missCounts[old.rawValue] ?: 0) + 1
                if (misses <= 2) {
                    state.missCounts[old.rawValue] = misses
                    merged += old
                } else {
                    state.missCounts.remove(old.rawValue)
                }
            }
        }
        for (fresh in list) {
            if (fresh.rawValue !in prevRaws) merged += fresh
        }
        detections.clear()
        detections.addAll(merged)
        // The tracker sees the merged set (including briefly-held codes),
        // so a 1–2 frame flicker does not count as a new appearance.
        // Phase 2: in continuous mode the appearances go to the ledger
        // instead of the history — one scan, one home (core/Ledger.kt).
        val fresh = freshAppeared(merged)
        if (state.continuousMode) {
            // The ledger counts from the frame itself, not from the held
            // set: how many copies, and since when a code has been gone.
            val byRaw = list.associateBy { it.rawValue }
            val reads = state.ledgerReads.onFrame(
                list.associate { it.rawValue to countedCopies(it, activeSession?.countMode) },
                SystemClock.elapsedRealtime(),
            )
            ledgerFeed(reads.mapNotNull { byRaw[it] })
        } else {
            saveAppeared(fresh)
            autoCopyAppeared(fresh)
        }
    }

    // The analyzer outlives the composition that created it; going through
    // this it always sees the current settings.
    val onFrame by rememberUpdatedState<(List<DetectedCode>) -> Unit> {
        handleDetected(it, fromImage = false)
    }

    // R-2 (revised in v0.4.2): opening a code still saves it when the
    // "開いたコードを履歴に保存" setting is on; with auto-save-on-detect
    // on (the default) the code is normally in history already by then.
    fun openResult(d: DetectedCode) {
        // P2-5: capture "was already saved" before the auto-save below
        // makes the question meaningless.
        state.selectedAlreadySaved = isInLibrary(d.rawValue)
        state.selected = d
        state.openedRaw = d.rawValue
        // P2-1: the first-run hint's job is done once the user has
        // actually opened a result — single-code users included.
        if (!multiHintDone) onMultiHintDone()
        if (autoSaveHistory && !state.continuousMode) onScanned(entryOf(d))
    }

    fun saveAllDetected() {
        if (detections.isEmpty()) return
        val added = onSaveEntries(detections.map { entryOf(it) })
        // P2-5: say what really happened, including "nothing was new".
        val message = when {
            added == detections.size -> "履歴に保存しました"
            added == 0 -> "すべて保存済みです"
            else -> "${added}件を保存しました（${detections.size - added}件は保存済み）"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun exitImageMode() {
        state.imageMode = false
        state.imageBitmap = null
        state.clearDetections()
    }

    /** Adds the picture's codes to the running ledger and goes on counting. */
    fun addPictureToLedger(reads: List<DetectedCode>) {
        exitImageMode()
        ledgerFeed(reads, asked = true)
    }

    // D-5: the first-run hint also retires itself the moment a multi
    // detection actually happens. It also stays for people who skipped the onboarding.
    LaunchedEffect(detections.size) {
        if (!multiHintDone && detections.size >= 2) onMultiHintDone()
    }

    val scanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
        BarcodeScanning.getClient(options)
    }

    // B-12: the camera is bound to the Activity lifecycle, so without an
    // explicit release it keeps analysing (and vibrating) while the user
    // is on another tab. These are hoisted so DisposableEffect below can
    // unbind the camera and stop the analyzer executor when this screen
    // leaves the composition; cameraGone also covers the race where the
    // provider future completes after disposal.
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val cameraGone = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    val scanScope = rememberCoroutineScope()
    suspend fun scanImage(uri: Uri) {
        state.imageScanning = true
        try {
            // B-15: decoding a picked/shared photo (possibly tens of
            // megapixels) on the main thread can freeze or OOM the UI;
            // read it on IO, scan afterwards.
            val full = withContext(Dispatchers.IO) {
                decodeSampledBitmap(context, uri, SCAN_MAX_DIM)
                    ?: decodeSampledBitmap(context, uri, SHOWN_MAX_DIM)
            }
            if (full == null) {
                state.fromImageNote = "画像を開けませんでした"
                return
            }
            val barcodes = scanner.process(InputImage.fromBitmap(full, 0)).awaitResult()
            val width = full.width
            val height = full.height
            // R2-1: from here the still image is the state — it is shown,
            // its results are kept, and the live camera stays out of it.
            state.imageBitmap = withContext(Dispatchers.Default) { shrinkForDisplay(full) }
            state.imageMode = true
            if (barcodes == null) {
                state.clearDetections()
                state.fromImageNote = "画像の読み取りに失敗しました"
            } else {
                handleDetected(mergeBarcodes(barcodes, width, height), fromImage = true)
            }
        } finally {
            // Also when the user leaves the tab halfway.
            state.imageScanning = false
        }
    }

    LaunchedEffect(sharedImageUri) {
        if (sharedImageUri != null) {
            scanImage(sharedImageUri)
            // Only once it is read: leaving the tab halfway must not lose
            // the picture, so coming back starts it again.
            onSharedImageConsumed()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) scanScope.launch { scanImage(uri) } }

    val imageModeActive = state.imageMode && state.imageBitmap != null

    // B-12 cleanup, hoisted above the ledger branch below: the camera,
    // analyzer executor and ML Kit client are released when this
    // screen leaves the composition — and ONLY then. The ledger views
    // return early from this composable, so this effect must already
    // be registered before that return, or opening a ledger would
    // tear the camera down and close the scanner for good.
    DisposableEffect(Unit) {
        onDispose {
            cameraGone.set(true)
            cameraProvider?.unbindAll()
            analysisExecutor.shutdown()
            scanner.close()
        }
    }

    // While a ledger view or a still image covers the preview, the camera
    // is let go: nobody is looking through it, and it would only heat the
    // phone. The preview binds it again when it comes back.
    val cameraParked = ledgerOpen || imageModeActive
    val parkedNow by rememberUpdatedState(cameraParked)
    LaunchedEffect(cameraParked) {
        if (cameraParked) {
            cameraProvider?.unbindAll()
            camera = null
            cameraBound = false
        }
    }

    // A desk that reads one ticket every few minutes must not find the
    // screen asleep. Paused or on another view, the normal timeout applies.
    val view = LocalView.current
    val keepAwake = state.continuousMode && !state.continuousPaused && !cameraParked
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    // v0.6.0: the system back gesture takes one step out of whatever covers
    // the camera, instead of closing the app from there.
    var confirmEnd by remember { mutableStateOf(false) }
    BackHandler(
        enabled = state.ledgerView != LedgerView.HIDDEN || imageModeActive || state.continuousMode,
    ) {
        when {
            state.ledgerView == LedgerView.DETAIL -> state.ledgerView = LedgerView.LIST
            state.ledgerView == LedgerView.LIST -> state.ledgerView = LedgerView.HIDDEN
            imageModeActive -> exitImageMode()
            else -> confirmEnd = true
        }
    }

    // Phase 2: the ledger list / detail cover the whole tab. The
    // session data is MainActivity's; this screen only routes.
    if (state.ledgerView == LedgerView.LIST) {
        LedgerListView(
            sessions = ledgers,
            onBack = { state.ledgerView = LedgerView.HIDDEN },
            onOpen = { s ->
                state.ledgerDetailId = s.id
                state.ledgerView = LedgerView.DETAIL
            },
        )
        return
    }
    if (state.ledgerView == LedgerView.DETAIL) {
        val detail = ledgers.firstOrNull { it.id == state.ledgerDetailId }
        if (detail == null) {
            LedgerListView(
                sessions = ledgers,
                onBack = { state.ledgerView = LedgerView.HIDDEN },
                onOpen = { s -> state.ledgerDetailId = s.id },
            )
        } else {
            LedgerDetailView(
                session = detail,
                others = ledgers.filter { it.id != detail.id && it.entries.isNotEmpty() },
                onBack = { state.ledgerView = LedgerView.LIST },
                onResume = { state.enterContinuousMode(it.id) },
                onEnd = { onLedgerEnd(it.id) },
                onRename = { s, name -> onLedgerRename(s.id, name) },
                onTarget = { s, target -> onLedgerTarget(s.id, target) },
                onDeleteEntry = { s, entryId -> onLedgerDeleteEntry(s.id, entryId) },
                onDeleteSession = { s ->
                    onLedgerDelete(s.id)
                    state.ledgerDetailId = null
                    state.ledgerView = LedgerView.LIST
                },
            )
        }
        return
    }

    // v0.4.2: once codes are on screen in camera mode, the result list —
    // not the preview — gets the larger share of the screen (preview
    // ≈ 2 : list ≈ 3 of the flexible height), so a full sweep can be
    // read at a glance. Pin mapping is unaffected: pins are positioned
    // from the preview box's measured size (viewSize) either way.
    // Image mode keeps the previous layout, as does the empty state.
    // Phase 2: continuous mode always takes the wide split — the
    // ledger being built is the point of the mode, camera second.
    val wideList = !imageModeActive && (detections.isNotEmpty() || state.continuousMode)

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth()
                .weight(if (wideList) 2f else 1f)
                .background(Color.Black)
                .clipToBounds()
                .onSizeChanged {
                    viewSize = it
                    if (!wideList || it.width != fullViewSize.width) fullViewSize = it
                },
        ) {
            if (imageModeActive) {
                // ---- R2-1: image mode — the still image and its pins ----
                val bitmap = state.imageBitmap!!
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "読み取り中の画像",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                // Placed in the same pass that measures the picture, so the
                // numbers are there from its first frame.
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    detections.forEachIndexed { index, d ->
                        if (d.centerX >= 0 && d.frameW > 0) {
                            // Fit letterboxing: the whole image is visible.
                            val scale = min(
                                constraints.maxWidth.toFloat() / d.frameW,
                                constraints.maxHeight.toFloat() / d.frameH,
                            )
                            val drawnW = d.frameW * scale
                            val drawnH = d.frameH * scale
                            val offX = (constraints.maxWidth - drawnW) / 2f
                            val offY = (constraints.maxHeight - drawnH) / 2f
                            val px = offX + d.centerX * scale
                            val py = offY + d.centerY * scale
                            val pinSizePx = with(density) { QrSize.touch.toPx() } // pin touch box (DetectionPin)
                            DetectionPin(
                                number = index + 1,
                                d = d,
                                opened = state.openedRaw == d.rawValue,
                                modifier = Modifier.offset {
                                    IntOffset(
                                        (px - pinSizePx / 2).roundToInt(),
                                        (py - pinSizePx / 2).roundToInt(),
                                    )
                                },
                                onClick = { openResult(d) },
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                ) {
                    // v0.5.2 (MINIMAL round 4, R4-2): the way back to
                    // the camera is the standard close glyph — the
                    // visible words are gone, the spoken name keeps
                    // the full instruction for TalkBack.
                    IconButton(onClick = { exitImageMode() }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "カメラに戻る",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else if (hasPermission) {
                // v0.4.6: the active lens is part of the key — a
                // preset that resolves to another physical lens
                // recreates the view, and the factory below binds
                // that lens instead (the retry key works the same).
                // v0.4.7: the facing is part of the key for the same
                // reason — switching to the front camera recreates
                // the view and binds DEFAULT_FRONT_CAMERA.
                key(cameraRetryKey, state.activeLensId, state.frontCamera) {
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                // v0.4.6: enumerate the physical
                                // lenses once, before the first bind.
                                if (!state.lensEnumDone) {
                                    state.lensEnumDone = true
                                    state.lenses = enumerateBackLenses(ctx)
                                }
                                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                                providerFuture.addListener({
                                    val provider = runCatching { providerFuture.get() }.getOrNull()
                                    cameraProvider = provider
                                    if (provider == null) {
                                        cameraFailed = true
                                    } else if (cameraGone.get() || parkedNow) {
                                        // Covered or disposed while the provider was loading.
                                        provider.unbindAll()
                                    } else {
                                        val preview = Preview.Builder()
                                            .setResolutionSelector(resolutionSelector())
                                            .build().also {
                                            it.setSurfaceProvider(surfaceProvider)
                                        }
                                        val analysis = ImageAnalysis.Builder()
                                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                            .setResolutionSelector(resolutionSelector(ANALYSIS_SIZE))
                                            .build()
                                        analysis.setAnalyzer(analysisExecutor) { proxy ->
                                            if (sheetOpen || ledgerOpen) {
                                                proxy.close()
                                            } else {
                                                analyzeProxy(
                                                    scanner, proxy,
                                                    visible = { x, y, w, h ->
                                                        val area =
                                                            if (state.continuousMode) viewSize else fullViewSize
                                                        VisibleFrame.contains(
                                                            x, y, w, h, area.width, area.height,
                                                        )
                                                    },
                                                ) { list ->
                                                    // On the main thread (ML Kit's listeners run there).
                                                    if (!cameraGone.get()) {
                                                        onFrame(list)
                                                    }
                                                }
                                            }
                                        }
                                        try {
                                            provider.unbindAll()
                                            // v0.4.7: the front camera
                                            // binds as itself — no lens
                                            // plan, no physical-lens
                                            // selector (switchCamera has
                                            // already cleared both).
                                            // v0.4.6: otherwise bind the
                                            // physical lens a preset
                                            // selected, or the logical
                                            // camera (startup state /
                                            // no lens plan).
                                            val selector = when {
                                                state.frontCamera ->
                                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                                state.activeLensId != null ->
                                                    selectorForLens(state.activeLensId!!)
                                                else ->
                                                    CameraSelector.DEFAULT_BACK_CAMERA
                                            }
                                            camera = provider.bindToLifecycle(
                                                lifecycleOwner,
                                                selector,
                                                preview,
                                                analysis,
                                            )
                                            val bound = camera
                                            // v0.4.6: adopt the bound
                                            // camera's own zoom range
                                            // first (reset to the
                                            // defaults, so a previous
                                            // lens's range cannot
                                            // linger), then derive the
                                            // effective range the UI
                                            // clamps to (lens ratio ×
                                            // local range) and push the
                                            // target effective zoom
                                            // through the translation.
                                            // B-25's rule stands: a
                                            // freshly bound camera
                                            // starts at torch off / zoom
                                            // 1x, so the state the UI
                                            // shows is re-applied here.
                                            state.localZoomMin = ZoomControl.DEFAULT_MIN
                                            state.localZoomMax = ZoomControl.DEFAULT_MAX
                                            bound?.cameraInfo?.zoomState?.value?.let { zs ->
                                                if (zs.maxZoomRatio > zs.minZoomRatio) {
                                                    state.localZoomMin = zs.minZoomRatio
                                                    state.localZoomMax = zs.maxZoomRatio
                                                }
                                            }
                                            state.zoomMin = state.activeLensRatio * state.localZoomMin
                                            state.zoomMax = state.activeLensRatio * state.localZoomMax
                                            val local = ZoomControl.clamp(
                                                state.zoom / state.activeLensRatio,
                                                state.localZoomMin, state.localZoomMax,
                                            )
                                            state.zoom = state.activeLensRatio * local
                                            if (local != 1f) {
                                                bound?.cameraControl?.setZoomRatio(local)
                                            }
                                            // Torch availability is a
                                            // property of the bound
                                            // lens; a lens without a
                                            // flash unit turns the
                                            // state off honestly
                                            // instead of lighting
                                            // nothing.
                                            // v0.4.7: the front camera
                                            // has no flash unit at all,
                                            // so the torch is unavailable
                                            // for the whole time it is
                                            // bound — the same honest
                                            // state as a flash-less lens.
                                            state.torchAvailable = if (state.frontCamera) {
                                                false
                                            } else {
                                                state.activeLensId?.let { id ->
                                                    state.lenses.firstOrNull { it.cameraId == id }
                                                        ?.hasFlash ?: true
                                                } ?: true
                                            }
                                            if (state.torchOn && state.torchAvailable) {
                                                bound?.cameraControl?.enableTorch(true)
                                            } else if (!state.torchAvailable) {
                                                state.torchOn = false
                                            }
                                            cameraBound = true
                                            cameraFailed = false
                                            // v0.6.0: a camera that was closed in
                                            // the background reopens at 1x with
                                            // the light off. Every time it opens,
                                            // what the controls show is applied
                                            // again; a camera that cannot open
                                            // says so instead of staying black.
                                            bound?.cameraInfo?.cameraState?.removeObservers(lifecycleOwner)
                                            bound?.cameraInfo?.cameraState?.observe(lifecycleOwner) { cs ->
                                                if (camera === bound) {
                                                    if (cs.type == CameraState.Type.OPEN) {
                                                        cameraFailed = false
                                                        applyZoom(state.zoom)
                                                        bound.cameraControl.enableTorch(
                                                            state.torchOn && state.torchAvailable,
                                                        )
                                                    }
                                                    if (cs.error?.type == CameraState.ErrorType.CRITICAL) {
                                                        cameraFailed = true
                                                    }
                                                }
                                            }
                                        } catch (e: Exception) {
                                            if (state.activeLensId != null) {
                                                // v0.4.6: a physical lens
                                                // that will not bind must
                                                // not dead-end the camera
                                                // — fall back to the
                                                // logical camera (the
                                                // v0.4.5 behaviour) and
                                                // bind once more. A
                                                // failure there is the
                                                // real failure state.
                                                // The lens leaves the plan, so the
                                                // next tap does not fail the same way.
                                                val failed = state.activeLensId
                                                state.lenses = state.lenses.filterNot { it.cameraId == failed }
                                                state.activeLensId = null
                                                state.activeLensRatio = 1f
                                                state.torchAvailable = true
                                                cameraRetryKey++
                                            } else {
                                                // R2-7: a busy/broken camera is a
                                                // state the user can act on, not
                                                // a silent black rectangle.
                                                cameraFailed = true
                                            }
                                        }
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                // v0.4.5: pinch zoom on the preview. The
                                // detector and the tap-to-focus share this
                                // one listener; any touch sequence that
                                // involved a second finger (or an actual
                                // scale) is marked, and its final ACTION_UP
                                // must not fall through to focusing.
                                var pinchZoom = state.zoom
                                var sawMultiTouch = false
                                val scaleDetector = ScaleGestureDetector(
                                    ctx,
                                    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                                        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                                            pinchZoom = state.zoom
                                            sawMultiTouch = true
                                            return true
                                        }

                                        override fun onScale(detector: ScaleGestureDetector): Boolean {
                                            // The same steps as applyZoom in
                                            // the composable (scale the
                                            // effective ratio within the
                                            // effective range → translate
                                            // to the bound lens's local
                                            // ratio → state → camera),
                                            // inlined: this listener is
                                            // bound to the composition that
                                            // created the view. Pinch stays
                                            // a plain zoom-ratio scaling
                                            // inside the bound lens
                                            // (v0.4.6) — it never switches
                                            // lenses on its own.
                                            pinchZoom = ZoomControl.scaled(
                                                pinchZoom, detector.scaleFactor,
                                                state.zoomMin, state.zoomMax,
                                            )
                                            val local = ZoomControl.clamp(
                                                pinchZoom / state.activeLensRatio,
                                                state.localZoomMin, state.localZoomMax,
                                            )
                                            state.zoom = state.activeLensRatio * local
                                            pinchZoom = state.zoom
                                            camera?.cameraControl?.setZoomRatio(local)
                                            return true
                                        }
                                    },
                                )
                                setOnTouchListener { v, event ->
                                    scaleDetector.onTouchEvent(event)
                                    when (event.actionMasked) {
                                        MotionEvent.ACTION_POINTER_DOWN -> sawMultiTouch = true
                                        MotionEvent.ACTION_UP -> {
                                            if (!sawMultiTouch && !scaleDetector.isInProgress) {
                                                val cam = camera
                                                if (cam != null) {
                                                    // v0.4.7: meteringPointFactory
                                                    // is PreviewView's own — it
                                                    // inverts the very display
                                                    // transform (rotation AND
                                                    // the front camera's mirror)
                                                    // that produced the tapped
                                                    // pixels, so tap-to-focus
                                                    // needs no facing adjustment
                                                    // here. The detection pins
                                                    // are different: they are
                                                    // placed from raw analysis
                                                    // coordinates by our own
                                                    // maths, which flips X for
                                                    // the front camera (see the
                                                    // pin block in the composable).
                                                    val point = meteringPointFactory.createPoint(event.x, event.y)
                                                    val action = FocusMeteringAction.Builder(point).build()
                                                    cam.cameraControl.startFocusAndMetering(action)
                                                }
                                                v.performClick()
                                            }
                                            sawMultiTouch = false
                                        }
                                        MotionEvent.ACTION_CANCEL -> sawMultiTouch = false
                                    }
                                    true
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Detection pins (catalog: DetectionPin)
                val density = LocalDensity.current
                val rowNumbers = remember(activeSession?.entries) { activeSession?.rowNumbers().orEmpty() }
                detections.forEachIndexed { index, d ->
                    if (d.centerX >= 0 && d.frameW > 0 && viewSize.width > 0) {
                        val scale = max(
                            viewSize.width.toFloat() / d.frameW,
                            viewSize.height.toFloat() / d.frameH,
                        )
                        val drawnW = d.frameW * scale
                        val drawnH = d.frameH * scale
                        val offX = (viewSize.width - drawnW) / 2f
                        val offY = (viewSize.height - drawnH) / 2f
                        // v0.4.7: PreviewView mirrors the front
                        // camera's preview (it reads like a mirror),
                        // but analysis frames arrive unmirrored — so
                        // on the front camera the pin's X flips, or
                        // every pin would sit on the mirror-opposite
                        // side of its code. Y is unaffected.
                        val px = if (state.frontCamera) {
                            offX + drawnW - d.centerX * scale
                        } else {
                            offX + d.centerX * scale
                        }
                        val py = offY + d.centerY * scale
                        val pinSizePx = with(density) { QrSize.touch.toPx() } // pin touch box (DetectionPin)
                        DetectionPin(
                            // While counting, the number is the one the
                            // ledger below gives it.
                            number = if (state.continuousMode) rowNumbers[d.rawValue] else index + 1,
                            d = d,
                            opened = state.openedRaw == d.rawValue,
                            modifier = Modifier.offset {
                                IntOffset(
                                    (px - pinSizePx / 2).roundToInt(),
                                    (py - pinSizePx / 2).roundToInt(),
                                )
                            },
                            // Phase 2 (§2.3): in continuous mode a pin
                            // tap must not open the result sheet — the
                            // whole point of the mode is never stopping.
                            onClick = if (state.continuousMode) null else ({ openResult(d) }),
                        )
                    }
                }

                // D-5: first-run only, one quiet line over the camera.
                if (!multiHintDone) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            if (countFirst) {
                                "下のボタンで数え始めます"
                            } else {
                                "複数のQRも一度に読めます"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // v0.4.5: preset zoom chips along the preview's lower
                // edge — one tap to a fixed ratio. The selected chip is
                // the only place the current ratio is spelled out (the
                // slider's thumb position says the same thing in shape);
                // no separate numeric readout is added. Shown only
                // while a live camera is actually bound.
                // v0.4.6: with a usable lens plan the chips are the
                // lenses the plan can honestly reach (LensPlan's list,
                // not the bound lens's zoom range — the 1× chip must
                // stay visible while the tele lens is bound, or there
                // is no way back), and a tap goes through applyPreset:
                // a lens switch when the preset lives on another lens.
                // v0.4.7: on the front camera there is no lens plan —
                // the chips are whatever the front camera's own zoom
                // range honestly contains (on most devices just 1×,
                // and where the range is a single point the row
                // simply does not appear).
                val presets = if (!state.frontCamera && LensPlan.isUsable(state.lenses)) {
                    LensPlan.visiblePresets(state.lenses)
                } else {
                    ZoomControl.visiblePresets(state.zoomMin, state.zoomMax)
                }
                if (cameraBound && !cameraFailed && presets.isNotEmpty()) {
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { preset ->
                            val selected = ZoomControl.isSelected(state.zoom, preset)
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                        }
                                    )
                                    .clickable(role = Role.Button) { applyPreset(preset) }
                                    .semantics {
                                        contentDescription = "ズーム ${ZoomControl.label(preset)}"
                                    }
                                    // v0.4.6 (BEGINNER): a taller
                                    // touch target — the chips are
                                    // operated one-handed, often
                                    // while aiming at a far code.
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    ZoomControl.label(preset),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.surface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }

                // P2-9: camera start is a visible, quiet state.
                if (!cameraBound && !cameraFailed) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Text("カメラを起動しています", color = Color.White)
                    }
                }
                // R2-7: failed start — say so, and offer the two ways out.
                if (cameraFailed) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "カメラを起動できませんでした",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrimaryActionButton("もう一度試す") {
                            cameraFailed = false
                            cameraBound = false
                            cameraRetryKey++
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { imagePicker.launch("image/*") }) {
                            Text("画像から読む", color = Color.White)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    // UX-6: the reason comes before the permission request.
                    Text(
                        "QRを読むためにカメラを使います。画像は端末の外に送りません。",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "許可するとその場で読み取れます。許可しなくても「画像から読む」「作る」「宝箱」は使えます。",
                        color = Color.White,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (permanentlyDenied) {
                        // R2-7: the system dialog will never appear again;
                        // the only honest route is the system Settings.
                        Text(
                            "カメラの許可がオフになっています。端末の設定で許可すると読み取れるようになります。",
                            color = Color.White,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrimaryActionButton("端末の設定を開く") {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                )
                            }
                        }
                    } else {
                        PrimaryActionButton("カメラを許可する") {
                            onPermissionRequested()
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                }
            }

            // P2-9: image work in flight, whichever mode we are in.
            if (state.imageScanning) {
                Column(
                    modifier = Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text("画像を読み取り中", color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        // Catalog: ScanToolbar — torch / zoom / image, kept at the edge.
        // v0.3.0: flat surface (no tonal lift) separated by one hairline,
        // both side tools get the same width and a small label, and the
        // slider takes the theme colours instead of stock Material.
        // v0.5.2 (MINIMAL round 4, R4-1): the visible labels under the
        // three icon tools are gone, and the slider's "ズーム" word is
        // a ZoomIn glyph beside the track. All four glyphs are the
        // platform's fixed-meaning camera icons (flashlight, magnifier,
        // photo library, camera switch) — the same set every camera
        // app shows unlabelled — and each control keeps its spoken
        // name (ライト／ズーム／画像から読む／カメラ切替) as its
        // contentDescription, so nothing non-visual was removed. The
        // toolbar also gets shorter, which returns height to the
        // preview and the result list.
        // R2-7: with no live camera (no permission, image mode, failed
        // start) the torch and zoom are disabled rather than decorative.
        val cameraLive = hasPermission && !imageModeActive && !cameraFailed
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.width(QrSize.touch),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = {
                                state.torchOn = !state.torchOn
                                camera?.cameraControl?.enableTorch(state.torchOn)
                            },
                            // v0.4.6: a bound lens without a flash unit
                            // disables the torch (greyed, not tappable)
                            // — the honest state, per the R2-7 policy
                            // for tools that cannot work right now.
                            enabled = cameraLive && state.torchAvailable,
                        ) {
                            Icon(
                                imageVector = if (state.torchOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                                // v0.4.6 (BEGINNER): the spoken name is
                                // the control's name. v0.5.2: it no
                                // longer has a visible twin (R4-1) and
                                // remains the name TalkBack uses.
                                contentDescription = "ライト",
                                tint = if (state.torchOn) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.ZoomIn,
                            contentDescription = null, // the slider carries the name
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(4.dp))
                        Slider(
                            value = state.zoom,
                            // v0.4.5: the slider spans the bound
                            // camera's real range and goes through
                            // applyZoom, so chips and pinch follow it
                            // (and it follows them) via state.zoom.
                            onValueChange = { applyZoom(it) },
                            valueRange = state.zoomMin..state.zoomMax,
                            enabled = cameraLive,
                            modifier = Modifier.weight(1f)
                                .semantics { contentDescription = "ズーム" },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.onSurface,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                                inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        )
                    }
                    Box(
                        modifier = Modifier.width(QrSize.touch),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = { imagePicker.launch("image/*") },
                            // While counting, the picture's codes go into
                            // the ledger (addPictureToLedger).
                            enabled = !state.imageScanning,
                        ) {
                            Icon(
                                Icons.Filled.PhotoLibrary,
                                contentDescription = "画像から読む",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // v0.4.7: back ⇄ front, in the toolbar's own
                    // idiom (same 52dp slot as the other tools).
                    // Disabled under the same conditions as the
                    // torch and zoom (cameraLive): no permission,
                    // image mode, or a failed start — a switch offered
                    // while no camera is live would be decorative.
                    // v0.5.2: icon only, like the rest of the toolbar
                    // (R4-1); the spoken name below is unchanged.
                    Box(
                        modifier = Modifier.width(QrSize.touch),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = { switchCamera() },
                            // Phase 2: switching cameras clears the
                            // detections the session is watching, so it
                            // is disabled while continuous mode runs.
                            enabled = cameraLive && !state.continuousMode,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Cameraswitch,
                                contentDescription = "カメラ切替",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (state.fromImageNote != null) {
                    Text(
                        state.fromImageNote!!,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }

        // Phase 2 (§2.3): the mode strip. Idle, it is the way into
        // continuous mode and into the ledger book; running, it is
        // the SessionCounter — count, most recent read, duplicate
        // warning, and the desk's three actions (pause / undo /
        // finish). Image mode shows neither: it has its own state.
        val pictureReads = if (state.continuousMode && imageModeActive) {
            ledgerReadsOf(detections, activeSession)
        } else {
            emptyList()
        }
        if (state.continuousMode && imageModeActive) {
            if (detections.isNotEmpty()) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    PrimaryActionButton(
                        if (pictureReads.isEmpty()) "すべて読み済みです" else "台帳に${pictureReads.size}件足す",
                        enabled = pictureReads.isNotEmpty() && !state.imageScanning,
                    ) { addPictureToLedger(pictureReads) }
                }
            }
        } else if (state.continuousMode) {
            SessionCounter(
                session = activeSession,
                paused = state.continuousPaused,
                duplicateWarning = state.lastLedgerDuplicate && warnOnLedgerDuplicate,
                onTogglePause = { state.continuousPaused = !state.continuousPaused },
                onUndo = {
                    // The warning was about the read that is now gone.
                    state.lastLedgerDuplicate = false
                    state.activeSessionId?.let { onLedgerUndoLast(it) }
                },
                onEnd = { endLedger() },
                onTarget = { target -> state.activeSessionId?.let { onLedgerTarget(it, target) } },
            )
        } else if (imageModeActive) {
            if (detections.isNotEmpty()) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    PrimaryActionButton(countFromLabel(detections), enabled = !state.imageScanning) {
                        state.countStart = detections.toList()
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    PrimaryActionButton(
                        countFromLabel(detections),
                        enabled = hasPermission && !cameraFailed,
                    ) { state.countStart = detections.toList() }
                }
                SecondaryActionButton(
                    "台帳（${ledgers.size}）",
                    onClick = { state.ledgerView = LedgerView.LIST },
                )
            }
        }

        // Result list: number + kind + preview; tap opens the result sheet.
        // v0.4.3 (MINIMAL N-2): in image mode the empty-state line ("aim
        // at a code…") describes the wrong scene — the image note above
        // already carries the state there, so the line is camera-only.
        // v0.4.5 (MINIMAL round 2, N2-1): the list block renders only
        // when it has something in it. Image mode with zero hits used
        // to fall into the list branch anyway and show a "0件見つけま
        // した（タップで開く）" heading — nothing there to tap, and
        // the toolbar note already carries that state.
        if (state.continuousMode && !imageModeActive) {
            // Phase 2: the ledger being built replaces the result
            // list. Newest first — the read just made is the one to
            // check — while the sequence numbers keep the true order
            // (the detail view and the CSV are chronological).
            val session = activeSession
            Column(modifier = Modifier.weight(3f)) {
                if (session == null || session.entries.isEmpty()) {
                    Text(
                        if (session?.countMode == CountMode.ONCE) {
                            "かざすと数えます。同じものは1回だけです"
                        } else {
                            "かざすと数えます。同じ商品も足します"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    LedgerRows(
                        session,
                        newestFirst = true,
                        onDelete = { entryId ->
                            state.lastLedgerDuplicate = false
                            onLedgerDeleteEntry(session.id, entryId)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else if (detections.isNotEmpty()) {
          Column(modifier = if (wideList) Modifier.weight(3f) else Modifier) {
            // UX-6: the heading says how many were found.
            // R2-9: it is a live region, so TalkBack announces the count
            // as it changes instead of leaving the user in silence.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    foundLabel(detections),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                // v0.4.3 (MINIMAL N-3): with auto-save-on-detect on,
                // every code here is already in history, so the button
                // could only ever report "all saved" — it is shown only
                // when it is a real save path (auto-save off).
                if (!autoSaveOnDetect && !state.continuousMode) {
                    TextButton(onClick = { saveAllDetected() }) { Text("全部を履歴に保存") }
                }
            }
            // P2-2: height follows the count (up to a cap) instead of a
            // fixed two-row window, so a full sweep can be eyeballed.
            // v0.4.2: in wide-list mode the cap is gone — the list fills
            // its share of the screen and scrolls within it.
            LazyColumn(
                modifier = if (wideList) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().heightIn(max = 304.dp)
                },
            ) {
                itemsIndexed(detections, key = { _, d -> d.rawValue }) { index, d ->
                    CodeRow(
                        title = RowText.title(d.rawValue, d.kind),
                        modifier = Modifier
                            .background(
                                if (state.openedRaw == d.rawValue) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    Color.Transparent
                                }
                            )
                            // R2-9: one row = one operable, announceable
                            // node for assistive technology.
                            .clickable { openResult(d) },
                        badge = { NumberBadge(index + 1) },
                        note = { KindNote(d.rawValue, d.kind, d.formatName) },
                    ) {
                        if (state.continuousMode && pictureReads.none { it.rawValue == d.rawValue }) {
                            MiniChip("読み済み")
                        }
                        if (d.count > 1) {
                            Text("×${d.count}", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
          }
        } else if (!imageModeActive) {
            Text(
                "コードにかざすと、見つけたものがここに並びます",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        // Image mode with no detections renders nothing here: the note
        // in the toolbar already says what happened (N2-1).
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("連続スキャンを終了しますか") },
            text = { Text("ここまでの記録は台帳に残ります。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnd = false
                    endLedger()
                }) { Text("終了") }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnd = false }) { Text("続ける") }
            },
        )
    }

    state.countStart?.let { found ->
        ModalBottomSheet(onDismissRequest = { state.countStart = null }) {
            CountModeContent(onChoose = { mode ->
                state.countStart = null
                startLedger(mode, found)
            })
        }
    }

    if (state.selected != null) {
        ModalBottomSheet(onDismissRequest = { state.selected = null }) {
            ResultContent(
                rawValue = state.selected!!.rawValue,
                formatName = state.selected!!.formatName,
                alreadySaved = state.selectedAlreadySaved,
                // v0.4.4 (MINIMAL J-1): the sheet's raw block starts folded.
                collapseRawByDefault = true,
                // v0.5.4 (GAP_GAMMA): the read code itself, as a QR,
                // under the actions.
                showQrPreview = true,
                onMakeQrFromText = { text ->
                    state.selected = null
                    onMakeQrFromText(text)
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** How many of the copies in view count: one, where a repeat does not. */
private fun countedCopies(d: DetectedCode, mode: CountMode?): Int =
    if (mode == CountMode.ONCE) 1 else d.count

/**
 * The reads a picture adds to [session]: every copy when counting items,
 * otherwise only the contents it does not have yet.
 */
private fun ledgerReadsOf(found: List<DetectedCode>, session: LedgerSession?): List<DetectedCode> =
    found.filterNot { session?.countMode == CountMode.ONCE && session.contains(it.rawValue) }
        .flatMap { d -> List(countedCopies(d, session?.countMode)) { d } }

/** The way into counting: it takes along what is already found. */
private fun countFromLabel(detections: List<DetectedCode>): String =
    if (detections.isEmpty()) "連続スキャンを開始" else "この${detections.sumOf { it.count }}件から数える"

/** How many codes were found, counted the way a ledger counts them. */
private fun foundLabel(detections: List<DetectedCode>): String {
    val total = detections.sumOf { it.count }
    return if (total == detections.size) "${total}件" else "${total}件（${detections.size}種類）"
}

/**
 * Catalog: DetectionPin — the list's NumberBadge, over the code it belongs
 * to. How often the content occurs is said in the list, so the pin stays a
 * plain number that matches its row. The opened code's pin has a white ring.
 * The circle is 32dp, the touch target around it 48dp; call sites centre
 * the pin by that box.
 */
@Composable
internal fun DetectionPin(
    /** Null while counting: this code is not in the ledger. */
    number: Int?,
    d: DetectedCode,
    opened: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    Box(
        modifier = modifier
            .size(QrSize.touch)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .clearAndSetSemantics {
                contentDescription =
                    (if (number != null) "${number}番目" else "数に入っていません") +
                    " ${d.kind.label} ${RowText.title(d.rawValue, d.kind)}" +
                    if (d.count > 1) " ${d.count}個" else ""
            },
        contentAlignment = Alignment.Center,
    ) {
        if (number != null) {
            NumberBadge(
                number,
                modifier = if (opened) Modifier.border(2.dp, Color.White, CircleShape) else Modifier,
            )
        } else {
            // Seen, but an empty place where the number would be.
            Box(
                modifier = Modifier.size(QrSize.badge).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .border(2.dp, Color.White, CircleShape),
            )
        }
    }
}

private const val DUPLICATE_WARNING = "読み済みです。数に入れていません"

/**
 * Catalog: SessionCounter — the continuous mode's home base, fixed under
 * the toolbar. The count is the hero, large enough to check at a glance
 * from the phone's place on the desk. The duplicate warning sits beside it,
 * in room that is always there, so the list below does not jump when it
 * comes and goes (it goes underneath when there is no such room). While the
 * mode runs the recommended action is "keep scanning", which needs no
 * button: the three actions are all secondary.
 */
@Composable
private fun SessionCounter(
    session: LedgerSession?,
    paused: Boolean,
    duplicateWarning: Boolean,
    onTogglePause: () -> Unit,
    onUndo: () -> Unit,
    onEnd: () -> Unit,
    onTarget: (Int?) -> Unit,
) {
    var targetOpen by remember { mutableStateOf(false) }
    val targetLabel = session?.targetLabel()
    // One place for both: a warning takes it over while it lasts.
    val aside: @Composable () -> Unit = {
        if (duplicateWarning) {
            WarningBanner(DUPLICATE_WARNING, announce = true)
        } else {
            TextButton(onClick = { targetOpen = true }) {
                Text(
                    targetLabel ?: "予定の件数を入れる",
                    style = if (targetLabel != null) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                )
            }
        }
    }
    val count = session?.entries?.size ?: 0
    val kinds = remember(session?.entries) { session?.distinctCount() ?: 0 }
    val countLabel = remember(session?.entries) { session?.countLabel() ?: "0件" }
    val undoSize = remember(session?.entries) { session?.takeIf { count > 0 }?.lastReadSize() ?: 1 }
    // Four digits, or large text, take the whole width.
    val asideBelow = count >= 1000 || isLargeText()
    Column(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = QrSpacing.gutter, vertical = QrSpacing.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QrSpacing.lg),
        ) {
            Row(
                modifier = Modifier.clearAndSetSemantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = listOfNotNull("台帳の件数 $countLabel", targetLabel).joinToString("、")
                },
                horizontalArrangement = Arrangement.spacedBy(QrSpacing.xs),
            ) {
                // Already far larger than any text setting asks for; growing
                // all the way with it would push the warning off the screen.
                val scale = LocalDensity.current.fontScale
                val display = MaterialTheme.typography.displayLarge
                val shrink = min(scale, 1.2f) / scale
                Text(
                    "$count",
                    style = display.copy(
                        fontSize = display.fontSize * shrink,
                        lineHeight = display.lineHeight * shrink,
                    ),
                    modifier = Modifier.alignByBaseline(),
                    maxLines = 1,
                )
                // Stacked, so three digits still leave the warning its room.
                Column(modifier = Modifier.alignBy(LastBaseline)) {
                    if (kinds != count) {
                        Text(
                            "${kinds}種類",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Text("件", style = MaterialTheme.typography.titleLarge)
                }
            }
            if (!asideBelow) {
                Box(modifier = Modifier.weight(1f)) { aside() }
            }
        }
        if (asideBelow) {
            Spacer(Modifier.height(QrSpacing.xs))
            aside()
        }
        Spacer(Modifier.height(QrSpacing.sm))
        Row(
            // One height, also when large text wraps one of the labels.
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(QrSpacing.sm),
        ) {
            SecondaryActionButton(
                if (paused) "再開する" else "一時停止",
                onClick = onTogglePause,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            SecondaryActionButton(
                // It says how many go: what was read together goes together.
                "${undoSize}件戻す",
                onClick = onUndo,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                enabled = count > 0,
            )
            SecondaryActionButton(
                "終了",
                onClick = onEnd,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
    if (targetOpen) {
        TargetDialog(session?.target, onSet = onTarget, onDismiss = { targetOpen = false })
    }
}

/** Waits for an ML Kit task; null when it failed. */
private suspend fun <T : Any> Task<T>.awaitResult(): T? = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { if (cont.isActive) cont.resume(if (it.isSuccessful) it.result else null) }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun analyzeProxy(
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    proxy: ImageProxy,
    visible: (Float, Float, Int, Int) -> Boolean,
    onResult: (List<DetectedCode>) -> Unit,
) {
    // B-31: the proxy must be closed on every path — if converting the
    // frame throws, an unclosed proxy stalls the analyzer for good.
    try {
        val mediaImage = proxy.image
        if (mediaImage == null) {
            proxy.close()
            return
        }
        val rotation = proxy.imageInfo.rotationDegrees
        val image = InputImage.fromMediaImage(mediaImage, rotation)
        // Frame size in rotated (upright) coordinates for pin mapping.
        val frameW = if (rotation % 180 == 0) proxy.width else proxy.height
        val frameH = if (rotation % 180 == 0) proxy.height else proxy.width
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                onResult(mergeBarcodes(barcodes, frameW, frameH) { x, y -> visible(x, y, frameW, frameH) })
            }
            .addOnCompleteListener { proxy.close() }
    } catch (e: Exception) {
        runCatching { proxy.close() }
    }
}

/**
 * Phase 2 (§2.3): the duplicate warning's vibration — two clear
 * pulses, unmistakably different from the single short tick of a
 * normal read, so "already read" is felt without looking.
 */
private fun vibrateDuplicate(context: Context) {
    try {
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 70, 60, 70), -1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(effect)
        }
    } catch (e: Exception) {
        // Vibration is a hint only; never let it break scanning.
    }
}

private fun vibrateOnce(context: Context) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    } catch (e: Exception) {
        // Vibration is a hint only; never let it break scanning.
    }
}
