package io.github.madarlevi.duplexprint.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** How a document becomes a PDF. */
enum class DocumentKind { Pdf, Image, Text, Table, Office }

data class DocumentFormat(val kind: DocumentKind, val extension: String) {
    companion object {
        private val images = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        private val texts = setOf("txt", "text", "log", "md", "json", "xml", "yml", "yaml", "ini")
        private val tables = setOf("csv", "tsv")
        private val office = setOf(
            "doc", "docx", "docm", "dot", "dotx", "dotm", "odt", "ott", "fodt", "rtf",
            "xls", "xlsx", "xlsm", "xlsb", "xlt", "xltx", "xltm", "ods", "ots", "fods",
            "ppt", "pptx", "pptm", "pps", "ppsx", "ppsm", "pot", "potx", "potm", "odp", "otp", "fodp",
            "odg", "otg", "fodg", "svg", "tif", "tiff",
        )

        /** For documents whose name has no usable extension. */
        private val mimeTypes = mapOf(
            "application/pdf" to "pdf",
            "application/msword" to "doc",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
            "application/vnd.ms-excel" to "xls",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
            "application/vnd.ms-powerpoint" to "ppt",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow" to "ppsx",
            "application/vnd.oasis.opendocument.text" to "odt",
            "application/vnd.oasis.opendocument.spreadsheet" to "ods",
            "application/vnd.oasis.opendocument.presentation" to "odp",
            "application/vnd.oasis.opendocument.graphics" to "odg",
            "application/rtf" to "rtf", "text/rtf" to "rtf",
            "text/csv" to "csv", "text/comma-separated-values" to "csv", "text/tab-separated-values" to "tsv",
            "image/svg+xml" to "svg", "image/tiff" to "tiff",
        )

        fun ofExtension(extension: String): DocumentFormat? = when (val it = extension.lowercase()) {
            "pdf" -> DocumentFormat(DocumentKind.Pdf, it)
            in images -> DocumentFormat(DocumentKind.Image, it)
            in texts -> DocumentFormat(DocumentKind.Text, it)
            in tables -> DocumentFormat(DocumentKind.Table, it)
            in office -> DocumentFormat(DocumentKind.Office, it)
            else -> null
        }

        /** The content decides about PDFs; otherwise the name, then the type the sending app gave. Null: not printable. */
        fun detect(name: String, mimeType: String?, start: ByteArray): DocumentFormat? {
            // A web page needs a browser (which can print to the DuplexPrint printer), not its source text.
            if (name.substringAfterLast('.', "").lowercase() in setOf("html", "htm", "mhtml")) return null
            val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
            return when {
                String(start, Charsets.ISO_8859_1).contains("%PDF-") -> DocumentFormat(DocumentKind.Pdf, "pdf")
                else -> ofExtension(name.substringAfterLast('.', ""))?.takeIf { it.kind != DocumentKind.Pdf }
                    ?: mimeTypes[mime]?.let(::ofExtension)
                    ?: DocumentFormat(DocumentKind.Image, "img").takeIf { mime?.startsWith("image/") == true }
                    ?: DocumentFormat(DocumentKind.Text, "txt").takeIf { mime?.startsWith("text/") == true && mime != "text/html" }
            }
        }

        /** The name without the extension of a known format: "a.docx" → "a", but "v1.2" stays. */
        fun baseName(name: String) = if (ofExtension(name.substringAfterLast('.', "")) != null) name.substringBeforeLast('.') else name
    }
}

/** Plain text and CSV, turned into something with only one possible reading for the converter. */
object TextDocuments {
    /** UTF-8 or UTF-16 with a mark, UTF-8, or else the Windows code page of Hungarian and its neighbours. */
    fun decode(bytes: ByteArray): String {
        fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
        val text = when {
            starts(0xFF, 0xFE) -> String(bytes, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> String(bytes, Charsets.UTF_16BE)
            else -> try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1250"))
            }
        }
        return text.removePrefix("\uFEFF")
    }

    /** The separator that splits the first lines into the most even columns. */
    fun separator(text: String): Char = listOf(';', '\t', ',', '|').maxByOrNull { candidate ->
        val widths = parse(text.lineSequence().take(20).joinToString("\n"), candidate).map { it.size }
        val common = widths.groupingBy { it }.eachCount().maxByOrNull { it.value }
        if (common == null || common.key < 2) 0 else common.value * 100 + common.key.coerceAtMost(99)
    } ?: ','

    fun parse(text: String, separator: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        fun endCell() { row += cell.toString(); cell.clear() }
        fun endRow() { endCell(); rows += row; row = mutableListOf() }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == separator -> endCell()
                c == '\n' -> endRow()
                c == '\r' -> if (text.getOrNull(i + 1) != '\n') endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /**
     * A flat OpenDocument sheet. Cells stay text, so that "007" or "1-2" is printed as it was written;
     * all columns fit the width of the paper.
     */
    fun toSpreadsheet(text: String, tabs: Boolean): String {
        val rows = parse(text, if (tabs) '\t' else separator(text))
        val columns = rows.maxOfOrNull { it.size } ?: 0
        if (columns == 0 || rows.all { row -> row.all(String::isBlank) }) throw InvalidDataException("A táblázat üres.")
        if (columns > 1000) throw InvalidDataException("A táblázatnak túl sok oszlopa van.")
        val widths = List(columns) { column -> rows.maxOf { it.getOrNull(column)?.length ?: 0 }.coerceIn(4, 45) }
        return buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?><office:document xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" office:version="1.3" office:mimetype="application/vnd.oasis.opendocument.spreadsheet"><office:automatic-styles>""")
            widths.forEachIndexed { i, width -> append("""<style:style style:name="c$i" style:family="table-column"><style:table-column-properties style:column-width="${width * 2 + 4}mm"/></style:style>""") }
            append("""<style:style style:name="t" style:family="table" style:master-page-name="Default"/><style:style style:name="x" style:family="table-cell"><style:table-cell-properties fo:wrap-option="wrap" fo:border="0.5pt solid #808080" fo:padding="0.7mm"/></style:style>""")
            val landscape = widths.sumOf { it * 2 + 4 } > 190
            append("""<style:page-layout style:name="p"><style:page-layout-properties fo:page-width="${if (landscape) 297 else 210}mm" fo:page-height="${if (landscape) 210 else 297}mm" style:print-orientation="${if (landscape) "landscape" else "portrait"}" fo:margin="10mm" style:scale-to-X="1" style:scale-to-Y="0"/></style:page-layout></office:automatic-styles>""")
            append("""<office:master-styles><style:master-page style:name="Default" style:page-layout-name="p"/></office:master-styles><office:body><office:spreadsheet><table:table table:name="CSV" table:style-name="t">""")
            for (i in widths.indices) append("""<table:table-column table:style-name="c$i" table:default-cell-style-name="x"/>""")
            for (row in rows) {
                append("<table:table-row>")
                for (i in 0 until columns) {
                    append("""<table:table-cell table:style-name="x" office:value-type="string">""")
                    for (line in row.getOrElse(i) { "" }.lines()) append("<text:p>").append(escape(line)).append("</text:p>")
                    append("</table:table-cell>")
                }
                append("</table:table-row>")
            }
            append("</table:table></office:spreadsheet></office:body></office:document>")
        }
    }

    /** Characters XML does not allow are dropped. */
    private fun escape(value: String) = buildString {
        for (c in value) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '\t' -> append(' ')
            c >= ' ' && c != '\uFFFE' && c != '\uFFFF' -> append(c)
        }
    }
}
