package io.github.madarlevi.duplexprint.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFormatTest {
    private fun kind(name: String, mime: String? = null, start: String = "PK") = DocumentFormat.detect(name, mime, start.toByteArray())?.kind

    @Test fun `the name decides, then the type`() {
        assertEquals(DocumentKind.Office, kind("Levél.DOCX", "application/octet-stream"))
        assertEquals(DocumentKind.Office, kind("melléklet", "application/vnd.ms-excel"))
        assertEquals(DocumentKind.Table, kind("adatok.csv", "text/plain"))
        assertEquals(DocumentKind.Image, kind("1000012", "image/jpeg"))
        assertEquals(DocumentKind.Text, kind("jegyzet", "text/plain; charset=utf-8"))
        assertNull(kind("oldal.html", "text/html"))
        assertNull(kind("app.apk", "application/vnd.android.package-archive"))
    }

    @Test fun `only the content makes a PDF`() {
        assertEquals(DocumentKind.Pdf, kind("letöltés.docx", null, "%PDF-1.7"))
        assertNull(kind("hamis.pdf", null, "PK"))
    }

    @Test fun `base name drops known extensions only`() {
        assertEquals("a.b", DocumentFormat.baseName("a.b.docx"))
        assertEquals("terv v1.2", DocumentFormat.baseName("terv v1.2"))
    }

    @Test fun `text encodings`() {
        val text = "Árvíztűrő tükörfúrógép"
        assertEquals(text, TextDocuments.decode(text.toByteArray()))
        assertEquals(text, TextDocuments.decode(("\uFEFF$text").toByteArray()))
        assertEquals(text, TextDocuments.decode(text.toByteArray(charset("windows-1250"))))
        assertEquals(text, TextDocuments.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
    }

    @Test fun `csv cells and separators`() {
        val hungarian = "név;ár\r\n\"Kovács; \"\"Pista\"\"\";1,5\r\nEgy\nKét;2,5"
        assertEquals(';', TextDocuments.separator(hungarian))
        assertEquals(listOf(listOf("név", "ár"), listOf("Kovács; \"Pista\"", "1,5"), listOf("Egy"), listOf("Két", "2,5")), TextDocuments.parse(hungarian, ';'))
        assertEquals(',', TextDocuments.separator("a,b,c\n1,2,3"))
        assertEquals(listOf(listOf("a\nb", "")), TextDocuments.parse("\"a\nb\",\n", ','))
    }

    @Test fun `spreadsheet is escaped and keeps the text`() {
        val sheet = TextDocuments.toSpreadsheet("kód;név\n007;<A&B>\u0001", tabs = false)
        assertTrue("<text:p>007</text:p>" in sheet && "<text:p>&lt;A&amp;B&gt;</text:p>" in sheet)
        assertThrows(InvalidDataException::class.java) { TextDocuments.toSpreadsheet("\n \n", tabs = false) }
    }
}
