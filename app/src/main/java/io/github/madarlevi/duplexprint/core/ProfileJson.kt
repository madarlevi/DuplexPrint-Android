package io.github.madarlevi.duplexprint.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Reading and writing of format-2 profiles and catalogs. Unknown and duplicate properties are errors. */
object ProfileJson {
    const val MAX_PROFILE_BYTES = 64 * 1024
    const val MAX_CATALOG_BYTES = 2 * 1024 * 1024

    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        explicitNulls = false // an absent basedOn is left out, as in the profile repository
    }

    fun serialize(profile: ProfileDocument) = json.encodeToString(profile)
    fun serialize(catalog: ProfileCatalog) = json.encodeToString(catalog)

    fun parseProfile(text: String): ProfileDocument {
        limit(text, MAX_PROFILE_BYTES, "A profil túl nagy (legfeljebb 64 KiB).")
        return decode<ProfileDocument>(text, "profil").also(ProfileValidator::validate)
    }

    fun parseCatalog(text: String): ProfileCatalog {
        limit(text, MAX_CATALOG_BYTES, "A profiladatbázis túl nagy (legfeljebb 2 MiB).")
        return decode<ProfileCatalog>(text, "profiladatbázis").also(ProfileValidator::validate)
    }

    /** A profile file of either format: format 2, or a format-1 export of the Windows app. */
    fun parseProfileFile(text: String): ProfileDocument {
        limit(text, MAX_PROFILE_BYTES, "A profilfájl túl nagy (legfeljebb 64 KiB).")
        val clean = text.removePrefix("\uFEFF")
        val root = try { json.parseToJsonElement(clean) } catch (e: SerializationException) {
            throw InvalidDataException("A profilfájl nem érvényes JSON.", e)
        }
        if (root is JsonObject && "formatVersion" in root) return parseProfile(clean)
        val legacy = decode<PrintProfile>(clean, "DuplexPrint-profil")
        legacy.validate()
        return ProfileDocument.fromPrintProfile(legacy).also(ProfileValidator::validate)
    }

    inline fun <reified T> decode(text: String, what: String): T {
        try {
            rejectDuplicateKeys(text)
            return json.decodeFromString<T>(text)
        } catch (e: IllegalArgumentException) { // SerializationException is one
            throw InvalidDataException("Hibás $what: ${e.message?.lineSequence()?.firstOrNull()}", e)
        }
    }

    private fun limit(text: String, max: Int, message: String) {
        if (text.length > max || text.toByteArray().size > max) throw InvalidDataException(message)
    }

    /** kotlinx.serialization keeps the last of two equal keys; the format forbids them. */
    fun rejectDuplicateKeys(text: String) {
        val scopes = ArrayDeque<MutableSet<String>?>() // null: array
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '{' -> scopes.addLast(mutableSetOf())
                '[' -> scopes.addLast(null)
                '}', ']' -> scopes.removeLastOrNull()
                '"' -> {
                    val start = i++
                    while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
                    var next = i + 1
                    while (next < text.length && text[next].isWhitespace()) next++
                    if (next < text.length && text[next] == ':') {
                        val key = json.decodeFromString<String>(text.substring(start, i + 1))
                        if (scopes.lastOrNull()?.add(key) == false) throw SerializationException("ismétlődő mező: $key")
                    }
                }
            }
            i++
        }
    }
}
