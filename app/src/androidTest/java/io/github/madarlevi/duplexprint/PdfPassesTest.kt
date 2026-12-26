package io.github.madarlevi.duplexprint

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes.MediaSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import io.github.madarlevi.duplexprint.core.InvalidDataException
import io.github.madarlevi.duplexprint.core.PageOrder
import io.github.madarlevi.duplexprint.core.PrintProfile
import io.github.madarlevi.duplexprint.print.Inbox
import io.github.madarlevi.duplexprint.print.PassPrinter
import io.github.madarlevi.duplexprint.print.PdfPasses
import io.github.madarlevi.duplexprint.print.PrinterTestSheet
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Prepares passes from real PDFs and looks at them with Android's own renderer. No printer is contacted. */
@RunWith(AndroidJUnit4::class)
class PdfPassesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "passes-test")
    private val source = File(directory, "source.pdf")
    private val fronts = File(directory, "fronts.pdf")
    private val backs = File(directory, "backs.pdf")
    private val passes = PdfPasses(context)

    @Before fun setUp() { directory.deleteRecursively(); directory.mkdirs() }
    @After fun tearDown() { directory.deleteRecursively() }

    /** Page n has a black band in its top-left corner, n x 20 points wide. */
    private fun createSource(pages: Int, size: PDRectangle = PDRectangle.A4, change: (PDDocument) -> Unit = {}) = PDDocument().use { document ->
        for (number in 1..pages) {
            val page = PDPage(size)
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.addRect(0f, size.height - 40, number * 20f, 40f)
                it.fill()
            }
        }
        change(document)
        document.save(source)
    }

    /** The page number read back from each page's band; 0 is blank, negative is upside down. */
    private fun read(file: File): List<Int> = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
        (0 until renderer.pageCount).map { index ->
            renderer.openPage(index).use { page ->
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                fun dark(y: Int) = (0 until bitmap.width).count { Color.red(bitmap.getPixel(it, y)) < 128 }
                val top = Math.round(dark(20) / 20f)
                val bottom = Math.round(dark(bitmap.height - 20) / 20f)
                if (bottom > 0) -bottom else top
            }
        }
    }

    @Test fun oddCountGetsABlankLastBackAndTheSourceIsUntouched() {
        createSource(5)
        val before = source.readBytes()
        assertEquals(5, passes.inspect(source))
        passes.prepare(source, PrintProfile.Default, fronts, backs)
        assertEquals(listOf(1, 3, 5), read(fronts))
        assertEquals(listOf(2, 4, 0), read(backs))
        assertArrayEquals(before, source.readBytes())
    }

    @Test fun ordersAndRotationFollowTheProfile() {
        createSource(6)
        passes.prepare(source, PrintProfile.Default.copy(frontOrder = PageOrder.Descending, backOrder = PageOrder.Descending, backRotationDegrees = 180), fronts, backs)
        assertEquals(listOf(5, 3, 1), read(fronts))
        assertEquals(listOf(-6, -4, -2), read(backs))
    }

    @Test fun onePageHasNoSecondPass() {
        backs.writeText("left over from another document")
        createSource(1)
        passes.prepare(source, PrintProfile.Default, fronts, backs)
        assertEquals(listOf(1), read(fronts))
        assertFalse(backs.exists())
    }

    @Test fun rotatedPagesAndTheBlankKeepTheirGeometry() {
        createSource(3, PDRectangle.A5) { document -> document.pages.forEach { it.rotation = 90 } }
        passes.prepare(source, PrintProfile.Default.copy(backRotationDegrees = 180), fronts, backs)
        PDDocument.load(backs).use { document ->
            assertEquals(listOf(270, 270), document.pages.map { it.rotation })
            assertEquals(PDRectangle.A5.width, document.getPage(1).mediaBox.width, 0.1f)
        }
    }

    @Test fun protectedOrBrokenDocumentsAreRefused() {
        fun protect(user: String, canPrint: Boolean) = createSource(2) {
            it.protect(StandardProtectionPolicy("owner", user, AccessPermission().apply { setCanPrint(canPrint) }))
        }
        protect("", canPrint = false)
        assertThrows(InvalidDataException::class.java) { passes.inspect(source) }
        protect("secret", canPrint = true)
        assertThrows(InvalidDataException::class.java) { passes.inspect(source) }
        source.writeText("ez nem pdf")
        assertThrows(InvalidDataException::class.java) { passes.inspect(source) }
        protect("", canPrint = true)
        passes.prepare(source, PrintProfile.Default, fronts, backs)
        assertEquals(listOf(2), read(backs))
    }

    @Test fun testSheetHasFourA4Pages() {
        PrinterTestSheet.create(source)
        assertEquals(4, passes.inspect(source))
        passes.prepare(source, PrintProfile.Default, fronts, backs)
        assertEquals(2, read(fronts).size)
    }

    @Test fun paperSizesAreRecognised() {
        assertEquals(MediaSize.ISO_A4.id, PassPrinter.mediaSizeFor(595, 842)?.id)
        assertTrue(PassPrinter.mediaSizeFor(842, 595)!!.widthMils > PassPrinter.mediaSizeFor(842, 595)!!.heightMils)
        assertEquals(MediaSize.NA_LETTER.id, PassPrinter.mediaSizeFor(612, 792)?.id)
        assertEquals(null, PassPrinter.mediaSizeFor(300, 300))
    }

    @Test fun inboxNamesCannotLeaveTheirFolder() {
        assertEquals("etc passwd.pdf", Inbox.safeName("../../etc/passwd"))
        assertEquals("Számla 12.pdf", Inbox.safeName("Számla 12.PDF"))
        assertEquals("dokumentum.pdf", Inbox.safeName("///"))
    }
}
