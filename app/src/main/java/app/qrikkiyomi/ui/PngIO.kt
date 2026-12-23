package app.qrikkiyomi.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.qrikkiyomi.core.QrFactory
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

// B-19: generating a large bitmap (up to 2048px) and writing it runs off
// the main thread, and the user is always told the outcome. (Toasts and
// the share sheet stay on the main thread; file work does not.)

private const val TOO_LONG = "内容が長すぎてQRを生成できませんでした"

private suspend fun toast(context: Context, text: String) = withContext(Dispatchers.Main) {
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

private fun writePng(bitmap: Bitmap, out: OutputStream): Boolean =
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)

/** Writes [bitmap] as a PNG into Pictures/QRいっき読み. Returns success. */
private fun writePngToPictures(context: Context, bitmap: Bitmap, name: String): Boolean =
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/QRいっき読み")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            // B-13: a stream that cannot be opened, or a failed compress,
            // is a failed save — never report success for it. Nor may the
            // empty picture it leaves behind stay in the gallery.
            val ok = runCatching {
                resolver.openOutputStream(uri)?.use { writePng(bitmap, it) } == true
            }.getOrDefault(false)
            if (ok) {
                resolver.update(
                    uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null,
                )
            } else {
                resolver.delete(uri, null, null)
            }
            ok
        } else {
            @Suppress("DEPRECATION")
            val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val file = File(File(pictures, "QRいっき読み").apply { mkdirs() }, "$name.png")
            val ok = FileOutputStream(file).use { writePng(bitmap, it) }
            if (ok) {
                // Without a media scan the file stays invisible to galleries.
                MediaScannerConnection.scanFile(
                    context, arrayOf(file.absolutePath), arrayOf("image/png"), null,
                )
            } else {
                file.delete()
            }
            ok
        }
    }.getOrDefault(false)

/** Generates the QR and saves it where the gallery shows it. */
private fun saveQrPngAsync(
    context: Context,
    payload: String,
    sizePx: Int,
    ec: ErrorCorrectionLevel,
    margin: Int,
) {
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        val bitmap = QrFactory.makeBitmap(payload, sizePx, ec, margin)
        toast(
            appContext,
            when {
                bitmap == null -> TOO_LONG
                writePngToPictures(appContext, bitmap, "qr_${System.currentTimeMillis()}") ->
                    "写真に保存しました"
                else -> "保存に失敗しました"
            },
        )
    }
}

/**
 * The "PNGを保存" action. Android 9 and older only let an app write into
 * the shared Pictures folder with the user's permission, so there it asks
 * first; before v0.6.0 the picture silently went to a folder no gallery
 * shows, under a message saying it had been saved to the photos.
 */
@Composable
fun rememberPngSaver(): (String, Int, ErrorCorrectionLevel, Int) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            waiting?.invoke()
        } else {
            Toast.makeText(
                context, "写真への保存が許可されていません。「PNGを共有」は使えます", Toast.LENGTH_LONG,
            ).show()
        }
        waiting = null
    }
    return { payload, sizePx, ec, margin ->
        val save = { saveQrPngAsync(context, payload, sizePx, ec, margin) }
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        ) {
            save()
        } else {
            waiting = save
            launcher.launch(permission)
        }
    }
}

private const val SHARE_KEEP_MS = 24L * 60 * 60 * 1000

/**
 * A new file in the share cache. B-27: every share gets a folder of its
 * own, because an app may still be reading the previous file of the same
 * name. Shares older than a day are cleared out on the way.
 */
private fun newShareFile(context: Context, name: String): File {
    val root = File(context.cacheDir, "shared")
    val now = System.currentTimeMillis()
    root.listFiles()?.filter { now - it.lastModified() > SHARE_KEEP_MS }
        ?.forEach { it.deleteRecursively() }
    val dir = File(root, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
    return File(dir, name)
}

/**
 * Writes a file into the share cache with [write] and opens the system
 * share sheet for it. [write] returns whether it succeeded.
 */
fun shareFileAsync(
    context: Context,
    name: String,
    mimeType: String,
    title: String,
    subject: String? = null,
    write: (OutputStream) -> Boolean,
) {
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        val intent = runCatching {
            val file = newShareFile(appContext, name)
            check(FileOutputStream(file).use(write))
            val uri = FileProvider.getUriForFile(
                appContext, appContext.packageName + ".fileprovider", file,
            )
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()
        val opened = intent != null && withContext(Dispatchers.Main) {
            runCatching {
                appContext.startActivity(
                    Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
        }
        if (!opened) toast(appContext, "共有に失敗しました")
    }
}

/** Generates the QR and shares it as a PNG. */
fun shareQrPngAsync(
    context: Context,
    payload: String,
    sizePx: Int,
    ec: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
    margin: Int = 2,
) {
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.Default).launch {
        val bitmap = QrFactory.makeBitmap(payload, sizePx, ec, margin)
        if (bitmap == null) {
            toast(appContext, TOO_LONG)
        } else {
            shareFileAsync(
                appContext, "qr_${System.currentTimeMillis()}.png", "image/png", "QRコードを共有",
            ) { writePng(bitmap, it) }
        }
    }
}
