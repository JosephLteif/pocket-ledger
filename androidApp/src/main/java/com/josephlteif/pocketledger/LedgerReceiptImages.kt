package com.josephlteif.pocketledger

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.util.Consumer
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ReceiptInput(
    val image: Uri?,
    val error: String?,
    val takePhoto: () -> Unit,
    val pickPhoto: () -> Unit,
    val clear: () -> Unit,
)

// Keep result launchers registered even when returning from the camera requires unlocking.
@Composable
internal fun MainActivity.rememberReceiptInput(): ReceiptInput {
    var image by rememberSaveable { mutableStateOf<Uri?>(null) }
    var capture by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val directory = remember { File(cacheDir, "receipt-camera") }
    fun uri(file: File) = FileProvider.getUriForFile(this, "$packageName.receipt-camera", file)
    fun clear() {
        capture?.let { File(directory, it).delete() }
        capture = null
        image = null
        error = null
    }
    DisposableEffect(Unit) {
        val incoming = Consumer<Intent> { request ->
            if (request.action == Intent.ACTION_SEND && request.type?.startsWith("image/") == true) {
                val stream = IntentCompat.getParcelableExtra(request, Intent.EXTRA_STREAM, Uri::class.java)
                request.removeExtra(Intent.EXTRA_STREAM)
                if (stream?.scheme == "content" && stream.authority != "$packageName.receipt-camera") {
                    clear()
                    image = stream
                }
            }
        }
        incoming.accept(intent)
        addOnNewIntentListener(incoming)
        onDispose { removeOnNewIntentListener(incoming) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) image = capture?.let { uri(File(directory, it)) } else clear()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
        if (picked != null) {
            clear()
            image = picked
        }
    }
    return ReceiptInput(image, error, takePhoto = {
        clear()
        try {
            directory.mkdirs()
            val file = File.createTempFile("scan", ".jpg", directory)
            capture = file.name
            camera.launch(uri(file))
        } catch (_: Exception) {
            clear()
            error = "Couldn’t open the camera. Choose a photo instead."
        }
    }, pickPhoto = {
        try {
            picker.launch("image/*")
        } catch (_: android.content.ActivityNotFoundException) {
            error = "No photo picker is available."
        }
    }, clear = ::clear)
}

internal fun receiptBitmap(bytes: ByteArray): Bitmap {
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        inSampleSize = 1
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth > 0 && options.outHeight > 0)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2560) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    val orientation = runCatching {
        ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    }.getOrDefault(1)
    val matrix = Matrix()
    when (orientation) {
        2 -> matrix.setScale(-1f, 1f)
        3 -> matrix.setRotate(180f)
        4 -> matrix.setScale(1f, -1f)
        5, 6, 7, 8 -> {
            matrix.setRotate(if (orientation == 5 || orientation == 6) 90f else -90f)
            if (orientation == 5 || orientation == 7) matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

internal suspend fun Context.scanReceipt(uri: Uri): Pair<String, LedgerReceiptEntity?> = withContext(Dispatchers.IO) {
    val bitmap = receiptBitmap(contentResolver.readDocument(uri, 24 * 1024 * 1024))
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val text = try {
        Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 45, TimeUnit.SECONDS).text
    } finally {
        recognizer.close()
    }
    val jpeg = ByteArrayOutputStream()
    for (quality in listOf(90, 75, 55)) {
        jpeg.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpeg))
        if (jpeg.size() <= MAX_RECEIPT_BYTES) break
    }
    val receipt = if (jpeg.size() > MAX_RECEIPT_BYTES) null else
        LedgerReceiptEntity(UUID.randomUUID().toString(), "", "Receipt.jpg", "image/jpeg", jpeg.toByteArray())
    text to receipt
}
