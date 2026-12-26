package io.github.madarlevi.duplexprint.office

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import io.github.madarlevi.duplexprint.core.DocumentFormat
import io.github.madarlevi.duplexprint.core.DocumentKind
import io.github.madarlevi.duplexprint.core.InvalidDataException
import io.github.madarlevi.duplexprint.core.TextDocuments
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** Turns any supported document into a PDF, on the device. */
class DocumentConverter(private val context: Context) {
    private val one = Mutex()

    /** [directory] is for temporary files. The result is [source] itself if that is already a PDF. */
    suspend fun toPdf(source: File, format: DocumentFormat, directory: File): File {
        if (format.kind == DocumentKind.Pdf) return source
        val target = File(directory, "converted.pdf")
        if (format.kind == DocumentKind.Image) {
            withContext(Dispatchers.IO) { imageToPdf(source, target) }
            return target
        }
        val input = withContext(Dispatchers.IO) {
            when (format.kind) {
                // The byte order mark tells the engine that the text is UTF-8.
                DocumentKind.Text -> File(directory, "input.txt").apply { writeText("\uFEFF" + readText(source)) }
                DocumentKind.Table -> File(directory, "input.fods").apply { writeText(TextDocuments.toSpreadsheet(readText(source), format.extension == "tsv")) }
                // The engine takes the format from the name too; the original name may hold anything.
                else -> File(directory, "input.${format.extension}").also { source.copyTo(it, overwrite = true) }
            }
        }
        one.withLock { withContext(Dispatchers.Main) { engine(input, target) } }
        return target
    }

    private fun readText(file: File): String {
        if (file.length() > MAX_TEXT) throw InvalidDataException("A szövegfájl túl nagy a nyomtatáshoz.")
        return TextDocuments.decode(file.readBytes()).also { if (it.isBlank()) throw InvalidDataException("A dokumentum üres.") }
    }

    private suspend fun engine(source: File, target: File) {
        val result = CompletableDeferred<String?>()
        val replies = Messenger(Handler(Looper.getMainLooper()) { result.complete(it.data.getString(OfficeService.ERROR)); true })
        val death = CompletableDeferred<Unit>()
        var started = false
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                started = true
                try { service.linkToDeath({ death.complete(Unit) }, 0) } catch (_: RemoteException) { death.complete(Unit) }
                val request = Message.obtain().apply {
                    replyTo = replies
                    data = Bundle().apply {
                        putString(OfficeService.SOURCE, source.path)
                        putString(OfficeService.TARGET, target.path)
                    }
                }
                try { Messenger(service).send(request) } catch (_: RemoteException) { result.complete("crashed") }
            }
            // The engine's process died; without this, Android would start it again and again.
            override fun onServiceDisconnected(name: ComponentName) { result.complete("crashed") }
        }
        try {
            if (!context.bindService(Intent(context, OfficeService::class.java), connection, Context.BIND_AUTO_CREATE))
                throw IOException("A dokumentumátalakító nem indítható.")
            val finished = withTimeoutOrNull(TIMEOUT) { result.await(); true }
                ?: throw InvalidDataException("A dokumentum átalakítása túl sokáig tartott, ezért leállítottam.")
            val error = if (finished) result.await() else null
            if (error != null) throw InvalidDataException(
                if ("password" in error.lowercase()) "A dokumentum jelszóval védett. Használj jelszó nélküli példányt."
                else "A dokumentumot nem sikerült megnyitni: sérült, jelszóval védett, vagy nem támogatott a formátuma.",
            )
        } finally {
            context.unbindService(connection)
            // The service ends its process now. The next document must not be sent to the dying one.
            if (started) withContext(NonCancellable) { withTimeoutOrNull(3000) { death.await() } }
        }
    }

    /** One A4 page, turned to suit the picture, with a 10 mm margin. */
    private fun imageToPdf(source: File, target: File) {
        val bitmap = try { decode(source) } catch (_: IOException) { null } catch (_: OutOfMemoryError) { null }
            ?: throw InvalidDataException("A kép nem olvasható vagy sérült.")
        val landscape = bitmap.width > bitmap.height
        val width = if (landscape) 842 else 595
        val height = if (landscape) 595 else 842
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, 1).create())
            val margin = 28f
            // Small pictures are not blown up beyond 100 dots per inch.
            val scale = min(min((width - 2 * margin) / bitmap.width, (height - 2 * margin) / bitmap.height), 72f / 100)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = (width - w) / 2
            val top = (height - h) / 2
            page.canvas.drawBitmap(bitmap, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
            document.finishPage(page)
            target.outputStream().use(document::writeTo)
        } finally {
            document.close()
            bitmap.recycle()
        }
    }

    /** Upright, and at most about 300 dots per inch on A4. */
    private fun decode(source: File): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longer = max(info.size.width, info.size.height)
            if (longer > MAX_PIXELS) decoder.setTargetSize(
                max(1, (info.size.width.toLong() * MAX_PIXELS / longer).toInt()), max(1, (info.size.height.toLong() * MAX_PIXELS / longer).toInt()),
            )
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, options)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_PIXELS) options.inSampleSize *= 2
        val bitmap = BitmapFactory.decodeFile(source.path, options) ?: return null
        val orientation = try {
            ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) { ExifInterface.ORIENTATION_NORMAL }
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
        }
        return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private companion object {
        const val TIMEOUT = 5 * 60_000L
        const val MAX_TEXT = 10L * 1024 * 1024
        const val MAX_PIXELS = 3500
    }
}
