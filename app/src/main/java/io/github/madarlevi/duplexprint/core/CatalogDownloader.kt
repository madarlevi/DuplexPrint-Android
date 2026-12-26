package io.github.madarlevi.duplexprint.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Fetches the latest community catalog from one fixed HTTPS address, with a size limit. */
object CatalogDownloader {
    const val REPOSITORY_URL = "https://github.com/madarlevi/duplexprint-profiles"
    private const val CATALOG_URL = "$REPOSITORY_URL/releases/latest/download/catalog.json"

    fun download(appVersion: String): String {
        val connection = URL(CATALOG_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "DuplexPrint-Android/$appVersion")
            val status = connection.responseCode // follows GitHub's redirect, never to plain HTTP
            if (connection.url.protocol != "https") throw InvalidDataException("A profiladatbázis csak HTTPS-en tölthető le.")
            if (status != HttpURLConnection.HTTP_OK) throw IOException("A profiladatbázis nem tölthető le (HTTP $status).")
            return connection.inputStream.use { it.readLimited(ProfileJson.MAX_CATALOG_BYTES) }
        } finally {
            connection.disconnect()
        }
    }
}

/** Reads UTF-8 text, failing as soon as it is longer than [max] bytes. */
internal fun InputStream.readLimited(max: Int): String {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(16 * 1024)
    while (true) {
        val read = read(chunk)
        if (read < 0) break
        if (buffer.size() + read > max) throw InvalidDataException("A fájl túl nagy.")
        buffer.write(chunk, 0, read)
    }
    return buffer.toByteArray().decodeToString(throwOnInvalidSequence = true)
}
