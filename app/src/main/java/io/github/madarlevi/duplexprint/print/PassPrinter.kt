package io.github.madarlevi.duplexprint.print

import android.app.Activity
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintAttributes.MediaSize
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintJob
import android.print.PrintManager
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A pass handed over to Android's print queue. */
class SentPass(private val job: PrintJob) {
    val printerId: String? get() = job.info.printerId?.localId

    /** Choices in the system dialog that break manual duplex printing, in the user's words. */
    fun problems(): List<String> = buildList {
        if (job.info.copies > 1) add("Több példányt választottál: a két adag lapjai így nem párosíthatók össze.")
        val duplex = job.info.attributes.duplexMode
        if (duplex and (PrintAttributes.DUPLEX_MODE_LONG_EDGE or PrintAttributes.DUPLEX_MODE_SHORT_EDGE) != 0)
            add("A nyomtatóablakban a kétoldalas mód be volt kapcsolva. Kapcsold ki, mert itt minden adag egyoldalas.")
    }

    /** The print service reports this; it does not prove that paper has left the printer. */
    fun status(): String = when {
        job.isCompleted -> "A nyomtatószolgáltatás szerint kész."
        job.isFailed -> "⚠ A nyomtatás nem sikerült. Ellenőrizd a nyomtatót és a már kijött lapokat."
        job.isCancelled -> "⚠ A nyomtatást megszakították. Ellenőrizd a már kijött lapokat."
        job.isBlocked -> "⚠ A nyomtató figyelmet kér (papír, festék vagy elakadás)."
        job.isStarted -> "Nyomtatás folyamatban…"
        else -> "Sorban áll…"
    }

    val isFinal get() = job.isCompleted || job.isFailed || job.isCancelled
}

/** Hands one prepared PDF to the system print dialog and waits for the user's decision there. */
object PassPrinter {
    /** While our own dialog is open, [DuplexPrintService] keeps the DuplexPrint printer out of it. */
    @Volatile var dialogOpen = false
        private set

    const val JOB_PREFIX = "DuplexPrint – "

    /** Returns null if the user closed the dialog without printing. */
    suspend fun print(activity: Activity, name: String, pdf: File): SentPass? {
        val jobName = JOB_PREFIX + name
        val manager = activity.getSystemService(PrintManager::class.java)
            ?: throw IOException("Ezen a készüléken nincs nyomtatási szolgáltatás.")
        val (pageCount, mediaSize) = describe(pdf)
        val attributes = PrintAttributes.Builder().setDuplexMode(PrintAttributes.DUPLEX_MODE_NONE).apply {
            if (mediaSize != null) setMediaSize(mediaSize)
        }.build()
        val adapter = FileAdapter(pdf, jobName, pageCount)
        dialogOpen = true
        try {
            val job = manager.print(jobName, adapter, attributes)
            var closedChecks = 0
            while (true) {
                delay(250)
                when {
                    job.isCancelled -> return null
                    job.isFailed -> throw IOException("A nyomtatási feladat hibával leállt.")
                    job.isQueued || job.isStarted || job.isBlocked || job.isCompleted -> return SentPass(job)
                    // A cancelled job may vanish from the queue before its last state can be read.
                    adapter.finished && ++closedChecks > 8 -> return null
                }
            }
        } finally {
            dialogOpen = false
        }
    }

    private fun describe(pdf: File): Pair<Int, MediaSize?> =
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(0).use { page -> renderer.pageCount to mediaSizeFor(page.width, page.height) }
            }
        }

    private val sizes = listOf(
        MediaSize.ISO_A4, MediaSize.ISO_A3, MediaSize.ISO_A5, MediaSize.ISO_A6, MediaSize.ISO_B5,
        MediaSize.NA_LETTER, MediaSize.NA_LEGAL, MediaSize.NA_TABLOID,
    )

    /** The standard paper within 3 points of a page measured in points; null leaves the choice to the dialog. */
    fun mediaSizeFor(width: Int, height: Int): MediaSize? {
        fun points(mils: Int) = mils * 72 / 1000f
        val match = sizes.firstOrNull {
            abs(points(min(it.widthMils, it.heightMils)) - min(width, height)) <= 3 &&
                abs(points(max(it.widthMils, it.heightMils)) - max(width, height)) <= 3
        } ?: return null
        return if (width > height) match.asLandscape() else match.asPortrait()
    }
}

private class FileAdapter(private val pdf: File, private val jobName: String, private val pageCount: Int) : PrintDocumentAdapter() {
    @Volatile var finished = false
        private set

    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes, cancellation: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancellation.isCanceled) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder("$jobName.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pageCount).build()
        callback.onLayoutFinished(info, old != new)
    }

    override fun onWrite(
        pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellation: CancellationSignal, callback: WriteResultCallback,
    ) {
        thread(name = "print-write") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                    pdf.inputStream().use { input ->
                        val chunk = ByteArray(64 * 1024)
                        while (true) {
                            if (cancellation.isCanceled) return@thread callback.onWriteCancelled()
                            val read = input.read(chunk)
                            if (read < 0) break
                            output.write(chunk, 0, read)
                        }
                    }
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: IOException) {
                callback.onWriteFailed(e.message)
            }
        }
    }

    override fun onFinish() { finished = true }
}
