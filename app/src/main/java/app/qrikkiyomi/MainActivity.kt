package app.qrikkiyomi

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.qrikkiyomi.core.CodeClassifier
import app.qrikkiyomi.core.Origin
import app.qrikkiyomi.ui.CreateScreen
import app.qrikkiyomi.ui.LedgerView
import app.qrikkiyomi.ui.LibraryScreen
import app.qrikkiyomi.ui.OnboardingScreen
import app.qrikkiyomi.ui.OnboardingState
import app.qrikkiyomi.ui.QrTheme
import app.qrikkiyomi.ui.ScanScreen
import app.qrikkiyomi.ui.SettingsScreen
import app.qrikkiyomi.ui.WarningBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val model: AppModel by viewModels {
        viewModelFactory { initializer { AppModel(application) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 15+ draws every app behind the system bars; asking for
        // it here gives older versions the same layout, and status-bar
        // icons that match the light / dark theme.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (model.takeFirstUse()) {
            val saved = savedInstanceState?.getBundle(STATE_KEY)
            if (saved != null) model.restoreUi(saved) else handleIntent(intent)
        }
        setContent {
            QrTheme {
                val appContext = LocalContext.current
                val store = model.store
                val scanState = model.scanState
                var warnDuplicate by remember { mutableStateOf(store.warnOnLedgerDuplicate) }
                var autoSave by remember { mutableStateOf(store.autoSaveHistory) }
                var autoSaveOnDetect by remember { mutableStateOf(store.autoSaveOnDetect) }
                var autoCopy by remember { mutableStateOf(store.autoCopyOnDetect) }
                var vibrate by remember { mutableStateOf(store.vibrateOnDetect) }
                var sound by remember { mutableStateOf(store.soundOnDetect) }
                var autoDeleteDays by remember { mutableStateOf(store.autoDeleteDays) }
                var multiHintDone by remember { mutableStateOf(store.multiHintDone) }
                var cameraRequested by remember { mutableStateOf(store.cameraPermissionRequested) }
                // P2-9: backup file work runs off the main thread, with
                // a quiet progress state while it does.
                var backupBusy by remember { mutableStateOf(false) }
                val uiScope = rememberCoroutineScope()

                // FR-EXPORT-04 / UX-13-4: backup via the system file picker.
                val exportLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/json")
                ) { uri ->
                    if (uri != null) {
                        backupBusy = true
                        uiScope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val json = store.backupJson(
                                        model.entries.toList(), model.ledgers.toList(),
                                    )
                                    // "wt": overwriting a longer file must
                                    // not leave its old tail behind.
                                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                                        out.write(json.toByteArray(Charsets.UTF_8))
                                    } ?: throw IllegalStateException("no stream")
                                }.isSuccess
                            }
                            backupBusy = false
                            Toast.makeText(
                                appContext,
                                if (ok) "バックアップを書き出しました" else "書き出しに失敗しました",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                val importLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetContent()
                ) { uri ->
                    if (uri != null) {
                        backupBusy = true
                        uiScope.launch {
                            val parsed = withContext(Dispatchers.IO) {
                                runCatching {
                                    appContext.contentResolver.openInputStream(uri)
                                        ?.bufferedReader()?.use { it.readText() }
                                }.getOrNull()?.let { store.parseBackup(it) }
                            }
                            backupBusy = false
                            if (parsed != null) {
                                // R2-10: no replacement yet — the dialog
                                // below shows both counts and asks first.
                                model.pendingImport = parsed
                            } else {
                                Toast.makeText(appContext, "バックアップファイルを読めませんでした", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }

                // Back leads to the start screen before it leaves the app.
                // Registered before the screens, whose own steps win.
                BackHandler(enabled = model.tab != 0) { model.tab = 0 }

                val onboarding = model.onboarding
                if (onboarding != null) {
                    // The last page has explained why; whatever the answer,
                    // the scan screen knows how to go on from it.
                    val cameraLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { model.finishOnboarding() }
                    key(onboarding) {
                        OnboardingScreen(
                            state = onboarding,
                            onSkip = model::finishOnboarding,
                            onLater = {
                                model.finishOnboarding()
                                Toast.makeText(
                                    appContext, "スキャン画面で、いつでも試せます", Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onStart = {
                                cameraRequested = true
                                store.cameraPermissionRequested = true
                                cameraLauncher.launch(Manifest.permission.CAMERA)
                            },
                        )
                    }
                    return@QrTheme
                }

                Scaffold(
                    contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = model.tab == 0,
                                onClick = { model.tab = 0 },
                                icon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null) },
                                label = { Text("スキャン") },
                            )
                            NavigationBarItem(
                                selected = model.tab == 1,
                                onClick = { model.tab = 1 },
                                icon = { Icon(Icons.Filled.AddCircle, contentDescription = null) },
                                label = { Text("作る") },
                            )
                            NavigationBarItem(
                                selected = model.tab == 2,
                                onClick = { model.tab = 2 },
                                icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                                label = { Text("宝箱") },
                            )
                            NavigationBarItem(
                                selected = model.tab == 3,
                                onClick = { model.tab = 3 },
                                icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                label = { Text("設定") },
                            )
                        }
                    },
                ) { padding ->
                    Column(
                        modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
                    ) {
                        if (model.saveFailed) {
                            SaveFailedBanner(onRetry = { model.retrySave() })
                        }
                        when (model.tab) {
                            0 -> ScanScreen(
                                state = scanState,
                                sharedImageUri = model.sharedImageUri,
                                onSharedImageConsumed = { model.sharedImageUri = null },
                                autoSaveHistory = autoSave,
                                autoSaveOnDetect = autoSaveOnDetect,
                                autoCopyOnDetect = autoCopy,
                                vibrateOnDetect = vibrate,
                                soundOnDetect = sound,
                                multiHintDone = multiHintDone,
                                countFirst = store.countFirst,
                                onMultiHintDone = {
                                    multiHintDone = true
                                    store.multiHintDone = true
                                },
                                permissionRequestedBefore = cameraRequested,
                                onPermissionRequested = {
                                    cameraRequested = true
                                    store.cameraPermissionRequested = true
                                },
                                isInLibrary = model::isScanned,
                                onScanned = { e -> model.saveScanned(e) },
                                onSaveEntries = { list -> list.count { model.saveScanned(it) } },
                                ledgers = model.ledgers.toList(),
                                activeSession = model.ledgers.firstOrNull {
                                    it.id == scanState.activeSessionId
                                },
                                warnOnLedgerDuplicate = warnDuplicate,
                                onLedgerStart = model::startLedger,
                                onLedgerAdd = model::addToLedger,
                                onLedgerUndoLast = model::undoLastRead,
                                onLedgerDeleteEntry = model::deleteLedgerEntry,
                                onLedgerEnd = model::endLedger,
                                onLedgerRename = model::renameLedger,
                                onLedgerTarget = model::setLedgerTarget,
                                onLedgerDelete = model::deleteLedger,
                                onMakeQrFromText = { text ->
                                    if (model.requestDraft(PendingDraft.TextDraft(text))) model.tab = 1
                                },
                            )
                            1 -> CreateScreen(
                                state = model.createState,
                                onSaved = model::saveCreated,
                                onGoLibrary = { model.tab = 2 },
                            )
                            2 -> LibraryScreen(
                                entries = model.entries.toList(),
                                onUpdate = model::upsert,
                                onAdd = model::upsert,
                                onDelete = model::delete,
                                onEditCreated = { e ->
                                    if (model.requestDraft(PendingDraft.EditDraft(e))) model.tab = 1
                                },
                                onMakeQrFromText = { text ->
                                    if (model.requestDraft(PendingDraft.TextDraft(text))) model.tab = 1
                                },
                                onGoScan = { model.tab = 0 },
                            )
                            else -> SettingsScreen(
                                autoSaveOnDetect = autoSaveOnDetect,
                                onToggleAutoSaveOnDetect = { v ->
                                    autoSaveOnDetect = v
                                    store.autoSaveOnDetect = v
                                },
                                autoSaveHistory = autoSave,
                                onToggleAutoSave = { v ->
                                    autoSave = v
                                    store.autoSaveHistory = v
                                },
                                autoCopyOnDetect = autoCopy,
                                onToggleAutoCopyOnDetect = { v ->
                                    autoCopy = v
                                    store.autoCopyOnDetect = v
                                },
                                vibrateOnDetect = vibrate,
                                onToggleVibrate = { v ->
                                    vibrate = v
                                    store.vibrateOnDetect = v
                                },
                                soundOnDetect = sound,
                                onToggleSound = { v ->
                                    sound = v
                                    store.soundOnDetect = v
                                },
                                warnOnLedgerDuplicate = warnDuplicate,
                                onToggleWarnOnLedgerDuplicate = { v ->
                                    warnDuplicate = v
                                    store.warnOnLedgerDuplicate = v
                                },
                                autoDeleteDays = autoDeleteDays,
                                onSetAutoDeleteDays = { v ->
                                    autoDeleteDays = v
                                    store.autoDeleteDays = v
                                },
                                onExportBackup = { exportLauncher.launch("qr-ikkiyomi-backup.json") },
                                onImportBackup = {
                                    // Many file apps do not know .json by its
                                    // type; the content is checked instead.
                                    importLauncher.launch("*/*")
                                },
                                onDeleteAllHistory = model::deleteAllScanned,
                                onShowGuide = { model.onboarding = OnboardingState() },
                                entryCount = model.entries.size,
                                scannedCount = model.entries.count { it.origin == Origin.SCANNED },
                                ledgerCount = model.ledgers.size,
                            )
                        }
                    }
                }

                // R2-6: a draft is waiting because the create form holds
                // the user's own input. Replacing is their decision.
                val draft = model.pendingDraft
                if (draft != null) {
                    AlertDialog(
                        onDismissRequest = { model.pendingDraft = null },
                        title = { Text("入力中の内容があります") },
                        text = {
                            // v0.4.3 (MINIMAL N-16): the title already says
                            // there is input in progress; the body keeps
                            // only the question and the consequence.
                            Text("新しい内容で置き換えますか？入力中の内容は消えます。")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                model.applyDraft(draft)
                                model.pendingDraft = null
                                model.tab = 1
                            }) { Text("置き換える") }
                        },
                        dismissButton = {
                            TextButton(onClick = { model.pendingDraft = null }) { Text("やめる") }
                        },
                    )
                }

                // R2-10: backup import replaces the whole library — the
                // counts are shown and the user decides, before anything
                // is touched. Cancelling changes nothing.
                val import = model.pendingImport
                if (import != null) {
                    AlertDialog(
                        onDismissRequest = { model.pendingImport = null },
                        title = { Text("バックアップを読み込みますか") },
                        text = {
                            Text(
                                "現在の宝箱 ${model.entries.size} 件が、バックアップの " +
                                    "${import.entries.size} 件に置き換わります。\n" +
                                    (import.ledgers?.let {
                                        "台帳 ${model.ledgers.size} 件も、バックアップの ${it.size} 件に置き換わります。\n"
                                    } ?: "このバックアップに台帳は入っていないため、今の台帳は残ります。\n") +
                                    "現在の内容は元に戻せません。"
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val saved = model.applyImport(import)
                                model.pendingImport = null
                                // A failed save is announced by its banner.
                                if (saved) {
                                    Toast.makeText(appContext, "バックアップを読み込みました", Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("置き換える") }
                        },
                        dismissButton = {
                            TextButton(onClick = { model.pendingImport = null }) { Text("やめる") }
                        },
                    )
                }

                if (model.loadProblem) {
                    AlertDialog(
                        onDismissRequest = { model.loadProblem = false },
                        title = { Text("保存データの一部を読めませんでした") },
                        text = {
                            Text("宝箱か台帳に、足りないものがあるかもしれません。バックアップがあれば、設定から読み込めます。")
                        },
                        confirmButton = {
                            TextButton(onClick = { model.loadProblem = false }) { Text("閉じる") }
                        },
                    )
                }

                // P2-9: backup file work in flight.
                if (backupBusy) {
                    Dialog(onDismissRequest = { }) {
                        Surface(shape = MaterialTheme.shapes.medium) {
                            Row(
                                modifier = Modifier.padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator()
                                Spacer(Modifier.width(16.dp))
                                Text("バックアップを処理しています")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // From here on the system may end the process without a word.
        model.flush()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(STATE_KEY, model.saveUi())
    }

    // UX-13-8: with launchMode singleTop, shares that arrive while the app
    // is running come through here instead of a fresh onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // Reopening from the recent-apps list delivers the old share again.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        extractSharedImage(intent)?.let {
            // R2-2: an image share is handled on the scan screen, so go
            // there. A running ledger goes on: the picture's codes enter
            // it only when the user adds them.
            model.scanState.ledgerView = LedgerView.HIDDEN
            model.scanState.countStart = null
            // Someone who came with a picture or a text has a job to do.
            model.onboarding = null
            model.sharedImageUri = it
            model.tab = 0
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (text.isNotEmpty()) {
                model.onboarding = null
                // D-4: shared place text with coordinates becomes a GEO
                // draft; anything else becomes a text-QR draft. R2-6: if
                // the create form holds the user's own input, the draft
                // waits for their choice instead of replacing it.
                val geo = CodeClassifier.parseGeoText(text)
                val applied = if (geo != null) {
                    model.requestDraft(
                        PendingDraft.GeoDraft(
                            mapOf(
                                "lat" to geo.lat,
                                "lng" to geo.lng,
                                "query" to (geo.query ?: ""),
                            )
                        )
                    )
                } else {
                    model.requestDraft(PendingDraft.TextDraft(text))
                }
                if (applied) model.tab = 1
            }
        }
    }

    private fun extractSharedImage(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type?.startsWith("image/") != true) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private companion object {
        const val STATE_KEY = "ui"
    }
}

/** Stays until a save succeeds: a toast would be gone before it is read. */
@Composable
private fun SaveFailedBanner(onRetry: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        WarningBanner(
            "保存できていません。端末の空き容量を確認してください。",
            strong = true,
            announce = true,
        )
        TextButton(onClick = onRetry) { Text("もう一度保存する") }
    }
}
