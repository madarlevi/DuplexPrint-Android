package io.github.madarlevi.duplexprint.print

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import io.github.madarlevi.duplexprint.core.InvalidDataException
import io.github.madarlevi.duplexprint.core.PagePlan
import io.github.madarlevi.duplexprint.core.PrintProfile
import java.io.File
import java.io.IOException

/**
 * Splits a PDF into the two passes. Pages are copied as they are (text and vectors stay sharp);
 * the source file is never changed.
 */
class PdfPasses(private val context: Context) {
    init { PDFBoxResourceLoader.init(context) }

    /** The page count, after checking that the document may be printed at all. */
    fun inspect(source: File): Int = open(source) { it.numberOfPages }

    fun prepare(source: File, profile: PrintProfile, fronts: File, backs: File) = open(source) { document ->
        val plan = PagePlan.create(document.numberOfPages, profile)
        write(document, plan.fronts, 0, fronts)
        if (plan.backs.isEmpty()) backs.delete() else write(document, plan.backs, profile.backRotationDegrees, backs)
    }

    private fun write(source: PDDocument, numbers: List<Int?>, rotation: Int, target: File) = PDDocument(memory()).use { output ->
        // Without it, layers the author hid would be printed.
        source.documentCatalog.cosObject.getDictionaryObject(COSName.OCPROPERTIES)
            ?.let { output.documentCatalog.cosObject.setItem(COSName.OCPROPERTIES, it) }
        for (number in numbers) {
            if (number == null) {
                // The blank back takes the unpaired front's paper geometry, including non-A4 pages.
                val front = source.getPage(source.numberOfPages - 1)
                output.addPage(PDPage(front.mediaBox).apply {
                    cropBox = front.cropBox
                    this.rotation = turn(front.rotation, rotation)
                })
                continue
            }
            val page = source.getPage(number - 1)
            detach(page)
            output.importPage(page).apply {
                resources = page.resources // may be inherited from the page tree
                this.rotation = turn(page.rotation, rotation)
            }
        }
        output.save(target)
    }

    /** Drops links to other pages: through them every page of the source would be saved again. */
    private fun detach(page: PDPage) {
        page.cosObject.removeItem(COSName.getPDFName("B"))
        for (annotation in page.annotations) annotation.cosObject.run {
            for (key in listOf("P", "Dest", "A", "AA", "Popup", "Parent", "IRT")) removeItem(COSName.getPDFName(key))
        }
    }

    private fun turn(rotation: Int, by: Int) = Math.floorMod(rotation + by, 360)

    private fun memory() = MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir)

    private fun <T> open(source: File, action: (PDDocument) -> T): T = try {
        PDDocument.load(source, memory()).use { document ->
            if (document.numberOfPages == 0) throw InvalidDataException("A PDF nem tartalmaz nyomtatható oldalt.")
            // Never bypass a document's print restrictions by copying its pages.
            val permission = document.currentAccessPermission
            if (!permission.canPrint() || !permission.canPrintFaithful()) throw InvalidDataException(
                "A PDF biztonsági beállításai korlátozzák a nyomtatást. Használj nyomtatásra jogosító példányt.",
            )
            action(document)
        }
    } catch (e: InvalidPasswordException) {
        throw InvalidDataException("A PDF jelszóval védett. Használj jelszó nélküli példányt.", e)
    } catch (e: IOException) {
        throw InvalidDataException("A PDF nem olvasható vagy sérült: ${e.message}", e)
    } catch (e: RuntimeException) {
        // PdfBox reports some kinds of damage as cast or index errors.
        throw InvalidDataException("A PDF nem olvasható vagy sérült.", e)
    } catch (e: OutOfMemoryError) {
        throw InvalidDataException("A PDF túl nagy ehhez a készülékhez.", e)
    }
}

/** Four numbered A4 pages: sheet 1 carries 1 and 2, sheet 2 carries 3 and 4. */
object PrinterTestSheet {
    fun create(target: File) {
        val document = PdfDocument()
        try {
            for (number in 1..4) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create())
                draw(page.canvas, number)
                document.finishPage(page)
            }
            target.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
    }

    private fun draw(canvas: Canvas, number: Int) {
        val center = canvas.width / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        // An arrow towards the top edge, so "upside down" can be seen at a glance.
        canvas.drawPath(Path().apply {
            moveTo(center, 60f); lineTo(center - 45, 125f); lineTo(center - 15, 125f); lineTo(center - 15, 185f)
            lineTo(center + 15, 185f); lineTo(center + 15, 125f); lineTo(center + 45, 125f); close()
        }, paint)
        fun text(value: String, size: Float, baseline: Float, bold: Boolean = true) {
            paint.textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(value, center, baseline, paint)
        }
        text("FELÜL", 30f, 226f)
        text("$number", 300f, 525f)
        text("${(number + 1) / 2}. lap · ${if (number % 2 == 1) "előoldal" else "hátoldal"}", 30f, 630f)
        text("DuplexPrint nyomtatóteszt · a varázsló kérdéseihez", 13f, 776f, bold = false)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        canvas.drawRect(30f, 30f, canvas.width - 30f, canvas.height - 30f, paint)
    }
}
