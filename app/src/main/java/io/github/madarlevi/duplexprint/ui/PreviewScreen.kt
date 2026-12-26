package io.github.madarlevi.duplexprint.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.madarlevi.duplexprint.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Draws the pages of a PDF; the renderer allows only one open page at a time. */
private class PageRenderer(file: File) {
    private val renderer = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).let { descriptor ->
        try { PdfRenderer(descriptor) } catch (e: Exception) { descriptor.close(); throw e }
    }
    private var closed = false
    val pageCount = renderer.pageCount

    /** Null once the preview is closed, or if the page cannot be drawn. */
    @Synchronized
    fun draw(index: Int, width: Int): Bitmap? = if (closed) null else try {
        renderer.openPage(index).use { page ->
            val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, 4 * width)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                it.eraseColor(AndroidColor.WHITE)
                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            }
        }
    } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }

    @Synchronized
    fun close() { closed = true; renderer.close() }
}

@Composable
fun PreviewScreen(model: AppViewModel) = Column(Modifier.fillMaxSize()) {
    var zoomed by remember { mutableStateOf<Int?>(null) }
    val file = model.previewFile
    val renderer = remember(file) {
        try { PageRenderer(file) } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }
    DisposableEffect(renderer) { onDispose { renderer?.close() } }
    val list = rememberLazyListState()

    Column(
        Modifier.fillMaxWidth().background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) { SubHeader(model, "Előnézet") }

    if (renderer == null) {
        Text("Az előnézet nem jeleníthető meg.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
        return@Column
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        Alignment.TopCenter,
    ) {
        val width = constraints.maxWidth.coerceIn(1, 1400)
        val page = zoomed
        if (page != null) {
            BackHandler { zoomed = null }
            ZoomedPage(renderer, page, (width * 2).coerceAtMost(2400)) { zoomed = null }
        } else LazyColumn(
            Modifier.widthIn(max = 640.dp).fillMaxSize(), list,
            contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 64.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(renderer.pageCount) { index ->
                val bitmap by produceState<Bitmap?>(null, renderer, index, width) { value = withContext(Dispatchers.IO) { renderer.draw(index, width) } }
                Column {
                    Note("${index + 1}. oldal · ${index / 2 + 1}. lap, ${if (index % 2 == 0) "előoldal" else "hátoldal"}", Modifier.padding(bottom = 6.dp))
                    val shown = bitmap
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(if (shown == null) 0.707f else shown.width.toFloat() / shown.height)
                            .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            .clickable(onClickLabel = "Nagyítás") { zoomed = index },
                    ) {
                        if (shown != null) Image(shown.asImageBitmap(), "${index + 1}. oldal", Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** One page: pinch to zoom, drag to move, tap to return to the list. */
@Composable
private fun ZoomedPage(renderer: PageRenderer, index: Int, width: Int, close: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, renderer, index, width) { value = withContext(Dispatchers.IO) { renderer.draw(index, width) } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 6f)
                    // Keeps the point under the fingers in place.
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    val moved = (offset - (centroid - middle)) * (next / scale) + (centroid - middle) + pan
                    val x = size.width * (next - 1) / 2
                    val y = size.height * (next - 1) / 2
                    offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
                    scale = next
                }
            }
            .clickable(onClickLabel = "Vissza az oldalakhoz", onClick = close),
    ) {
        bitmap?.let {
            Image(
                it.asImageBitmap(), "${index + 1}. oldal",
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                contentScale = ContentScale.Fit,
            )
        }
    }
}
