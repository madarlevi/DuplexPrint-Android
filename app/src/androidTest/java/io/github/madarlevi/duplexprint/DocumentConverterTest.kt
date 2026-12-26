package io.github.madarlevi.duplexprint

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.github.madarlevi.duplexprint.core.DocumentFormat
import io.github.madarlevi.duplexprint.core.InvalidDataException
import io.github.madarlevi.duplexprint.office.DocumentConverter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Converts real documents with the engine that ships in the APK, and reads the text of the resulting PDF. */
@RunWith(AndroidJUnit4::class)
class DocumentConverterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "converter-test")
    private val converter = DocumentConverter(context)

    @Before fun setUp() { directory.deleteRecursively(); directory.mkdirs(); PDFBoxResourceLoader.init(context) }
    @After fun tearDown() { directory.deleteRecursively() }

    private fun convert(name: String, bytes: ByteArray): Pair<Int, String> {
        val source = File(directory, "original").apply { writeBytes(bytes) }
        val pdf = runBlocking { converter.toPdf(source, DocumentFormat.detect(name, null, bytes.copyOf(1024))!!, directory) }
        return PDDocument.load(pdf).use { it.numberOfPages to PDFTextStripper().getText(it) }
    }

    private fun convert(asset: String) =
        convert(asset, InstrumentationRegistry.getInstrumentation().context.assets.open(asset).use { it.readBytes() })

    private fun check(result: Pair<Int, String>, pages: Int, vararg texts: String) {
        for (text in texts) assertTrue("$text is missing from: ${result.second}", text in result.second)
        assertEquals(pages, result.first)
    }

    @Test fun word() = check(convert("minta.docx"), 3, "Árvíztűrő tükörfúrógép", "3. fejezet", "3/3")
    @Test fun excelWithEverySheet() = check(convert("minta.xlsx"), 2, "Tétel 7", "1400", "Második munkalap")
    @Test fun oldExcel() = check(convert("regi.xls"), 1, "Régi Excel: őű")
    @Test fun powerPoint() = check(convert("minta.pptx"), 2, "2. dia: Őszi terv", "Második pont")
    @Test fun richText() = check(convert("minta.rtf"), 1, "Hello")

    @Test fun textAndCsvInTheHungarianCodePage() {
        val codePage = charset("windows-1250")
        check(convert("jegyzet.txt", "Első sor: őű\n\nMásodik".toByteArray(codePage)), 1, "Első sor: őű", "Második")
        check(convert("adatok.csv", "Név;Ár\r\nKörte őű;1,5\r\n007;2,5".toByteArray(codePage)), 1, "Körte őű", "1,5", "007")
    }

    @Test fun photoBecomesAnUprightPage() {
        convert("foto.jpg")
        PDDocument.load(File(directory, "converted.pdf")).use {
            assertEquals(1, it.numberOfPages)
            // Wide pixels, but its EXIF data turns it upright.
            assertTrue(it.getPage(0).mediaBox.height > it.getPage(0).mediaBox.width)
        }
    }

    @Test fun damagedDocumentIsRefusedAndTheNextOneWorks() {
        assertThrows(InvalidDataException::class.java) { convert("rossz.docx") }
        check(convert("minta.rtf"), 1, "Hello")
    }
}
