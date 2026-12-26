package io.github.madarlevi.duplexprint.print

import android.content.Context
import java.io.File
import java.io.InputStream

/** PDFs waiting for a manual duplex job: printed to the DuplexPrint printer, or shared while another job was open. */
class Inbox(context: Context) {
    data class Item(val file: File, val name: String)

    private val directory = File(context.filesDir, "Inbox")

    /** Oldest first. The file name is "<time>_<document name>.pdf". */
    fun items(): List<Item> = directory.listFiles { f -> f.extension == "pdf" }.orEmpty().sortedBy { it.name }
        .map { Item(it, it.name.substringAfter('_')) }

    fun add(name: String, input: InputStream): Item {
        directory.mkdirs()
        val safe = safeName(name)
        val partial = File.createTempFile("incoming", ".part", directory)
        try {
            partial.outputStream().use { input.copyTo(it) }
            val target = File(directory, "${System.currentTimeMillis()}_$safe")
            check(partial.renameTo(target)) { "A beérkezett PDF nem menthető." }
            return Item(target, safe)
        } finally {
            partial.delete()
        }
    }

    companion object {
        /** A document name another app gave, reduced to something that is safe as a file name. */
        fun safeName(name: String): String {
            val base = name.map { if (it.isISOControl() || it in "/\\:*?\"<>|") ' ' else it }.joinToString("")
                .trim().removeSuffix(".pdf").removeSuffix(".PDF").trim(' ', '.').take(60).trim()
            return base.ifEmpty { "dokumentum" } + ".pdf"
        }
    }
}
