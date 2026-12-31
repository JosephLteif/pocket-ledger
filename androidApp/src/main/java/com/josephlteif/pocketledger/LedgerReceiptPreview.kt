package com.josephlteif.pocketledger

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ReceiptPreview(receipt: LedgerReceiptEntity, dismiss: () -> Unit) {
    val cache = LocalContext.current.cacheDir
    var index by remember(receipt.id) { mutableIntStateOf(0) }
    var pages by remember(receipt.id) { mutableIntStateOf(1) }
    var bitmap by remember(receipt.id, index) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(receipt.id, index) { mutableStateOf(false) }
    LaunchedEffect(receipt.id, index) {
        try {
            val (image, count) = withContext(Dispatchers.IO) {
                if (receipt.mimeType == "application/pdf") renderReceiptPage(cache, receipt.bytes, index)
                else receiptBitmap(receipt.bytes) to 1
            }
            pages = count
            bitmap = image
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(receipt.fileName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = dismiss) { Text("Close") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { clip = true }, contentAlignment = Alignment.Center) {
                    val image = bitmap
                    when {
                        failed -> Text("Preview unavailable. Save a copy to open it in another app.")
                        image == null -> CircularProgressIndicator()
                        else -> {
                            var scale by remember { mutableFloatStateOf(1f) }
                            var offset by remember { mutableStateOf(Offset.Zero) }
                            Image(image.asImageBitmap(), receipt.fileName, Modifier.fillMaxSize()
                                .pointerInput(image) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        scale = (scale * zoom).coerceIn(1f, 6f)
                                        val dx = size.width * (scale - 1) / 2
                                        val dy = size.height * (scale - 1) / 2
                                        offset = Offset((offset.x + pan.x).coerceIn(-dx, dx), (offset.y + pan.y).coerceIn(-dy, dy))
                                    }
                                }.graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                })
                        }
                    }
                }
                if (pages > 1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    TextButton(enabled = index > 0, onClick = { index-- }) { Text("Previous") }
                    Text("${index + 1} / $pages")
                    TextButton(enabled = index < pages - 1, onClick = { index++ }) { Text("Next") }
                }
            }
        }
    }
}

private fun renderReceiptPage(cache: File, bytes: ByteArray, index: Int): Pair<Bitmap, Int> {
    val file = File.createTempFile("preview", ".pdf", cache)
    val descriptor = try {
        file.writeBytes(bytes)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    } finally {
        file.delete()
    }
    descriptor.use {
        PdfRenderer(it).use { pdf ->
            pdf.openPage(index).use { page ->
                val scale = 2400f / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bitmap to pdf.pageCount
            }
        }
    }
}
