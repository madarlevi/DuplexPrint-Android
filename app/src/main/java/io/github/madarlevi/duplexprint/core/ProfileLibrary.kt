package io.github.madarlevi.duplexprint.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
enum class ProfileKind {
    @SerialName("builtIn") BuiltIn,
    @SerialName("community") Community,
    @SerialName("personal") Personal,
    @SerialName("other") Other,
}

/** Where the profile in settings.json came from, so updates and revocations can be shown. */
@Serializable
data class ActiveProfile(val kind: ProfileKind, val id: String = "", val version: Int = 0)

/**
 * All profiles the app knows: the built-in one, the community catalog (the newer of the copy shipped with
 * the app and the last download) and the user's own. Catalog files are only replaced as a whole by a newer
 * validated download; changes always go to the personal folder.
 */
class ProfileLibrary(private val directory: File, private val bundledCatalog: String?, val appVersion: String) {
    private val personalDirectory = File(directory, "Personal")
    private val downloadedCatalog = File(directory, "community-catalog.json")
    private val activeFile = File(directory, "active-profile.json")

    var catalog: ProfileCatalog? = null; private set
    var catalogIsBundled = false; private set
    var personal: List<ProfileDocument> = emptyList(); private set
    var warnings: List<String> = emptyList(); private set

    init { load() }

    /** The catalog's profiles, plus the built-in one when the catalog lacks it. */
    val community: List<ProfileDocument>
        get() {
            val listed = catalog?.profiles.orEmpty()
            return if (listed.any { it.id == ProfileDocument.BuiltIn.id }) listed else listOf(ProfileDocument.BuiltIn) + listed
        }

    fun load() {
        val problems = mutableListOf<String>()
        fun read(what: String, text: () -> String?): ProfileCatalog? = try {
            text()?.let(ProfileJson::parseCatalog)
        } catch (e: IOException) {
            problems += "$what nem használható: ${e.message}"; null
        } catch (e: InvalidDataException) {
            problems += "$what nem használható: ${e.message}"; null
        }
        val bundled = read("A programmal érkezett profiladatbázis") { bundledCatalog }
        val downloaded = read("A letöltött profiladatbázis") {
            downloadedCatalog.takeIf { it.exists() }?.readLimited(ProfileJson.MAX_CATALOG_BYTES)
        }
        // The higher sequence is newer; an older download never hides a newer bundled catalog.
        catalogIsBundled = downloaded == null || (bundled != null && bundled.sequence > downloaded.sequence)
        catalog = if (catalogIsBundled) bundled else downloaded
        personal = personalDirectory.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }.mapNotNull { file ->
            try {
                ProfileJson.parseProfileFile(file.readLimited(ProfileJson.MAX_PROFILE_BYTES)).also {
                    if (it.id != file.nameWithoutExtension) throw InvalidDataException("a fájlnév és az id eltér")
                }
            } catch (e: IOException) {
                problems += "Saját profil kihagyva (${file.name}): ${e.message}"; null
            } catch (e: InvalidDataException) {
                problems += "Saját profil kihagyva (${file.name}): ${e.message}"; null
            }
        }
        warnings = problems
    }

    fun revocation(profile: ProfileDocument) = catalog?.findRevocation(profile.id, profile.version)
    fun isCompatible(profile: ProfileDocument) = ProfileValidator.compareAppVersions(profile.minAppVersion, appVersion) <= 0

    /** A personal id that is free, based on the wanted one. */
    fun freePersonalId(wanted: String): String {
        val base = (if (ProfileValidator.isSafeId(wanted)) wanted else "sajat-profil").take(70).trimEnd('-')
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }
            .first { id -> personal.none { it.id == id } && !personalFile(id).exists() }
    }

    fun savePersonal(profile: ProfileDocument): ProfileDocument {
        ProfileValidator.validate(profile)
        personalFile(profile.id).writeAtomic(ProfileJson.serialize(profile))
        load()
        return profile
    }

    fun deletePersonal(id: String) {
        if (!ProfileValidator.isSafeId(id)) throw InvalidDataException("Érvénytelen profilazonosító.")
        personalFile(id).delete()
        load()
    }

    /** Copies a profile into the personal folder; an id already in use gets a new one. */
    fun importPersonal(text: String): ProfileDocument {
        val profile = ProfileJson.parseProfileFile(text)
        val taken = (personal + community).any { it.id == profile.id }
        return savePersonal(if (taken) profile.copy(id = freePersonalId(profile.id + "-sajat")) else profile)
    }

    private fun personalFile(id: String) = File(personalDirectory, "$id.json")

    fun readActive(): ActiveProfile? = try {
        if (!activeFile.exists()) null
        else ProfileJson.decode<ActiveProfile>(activeFile.readLimited(4096), "aktív profil")
            .takeIf { it.kind == ProfileKind.Other || ProfileValidator.isSafeId(it.id) }
    } catch (_: IOException) { null } catch (_: InvalidDataException) { null }

    fun writeActive(active: ActiveProfile) = activeFile.writeAtomic(ProfileJson.json.encodeToString(active))

    /** The origin to remember when a listed profile is applied. */
    fun originOf(profile: ProfileDocument, isPersonal: Boolean) = ActiveProfile(
        when {
            isPersonal -> ProfileKind.Personal
            catalog?.profiles.orEmpty().any { it.id == profile.id } -> ProfileKind.Community
            else -> ProfileKind.BuiltIn
        },
        profile.id, profile.version,
    )

    /** A warning for the main screen, if the active community profile was withdrawn or updated. */
    fun activeNotice(): String? {
        val active = readActive()?.takeIf { it.kind == ProfileKind.Community } ?: return null
        catalog?.findRevocation(active.id, active.version)?.let {
            return "A használt közösségi profilt visszavonták: ${it.reason} Válassz másikat a Profilok között."
        }
        val current = community.firstOrNull { it.id == active.id } ?: return null
        return if (current.version > active.version)
            "A használt közösségi profilnak újabb változata van (${current.version}.). A Profilok között alkalmazhatod." else null
    }

    /**
     * Stores a downloaded catalog if it is valid and newer. Returns null when the one in use is already the
     * newest; an older one is an error (rollback protection).
     */
    fun acceptDownload(text: String): ProfileCatalog? {
        val downloaded = ProfileJson.parseCatalog(text)
        val current = catalog?.sequence ?: 0
        if (downloaded.sequence < current) throw InvalidDataException(
            "A letöltött profiladatbázis (${downloaded.sequence}.) régebbi a használtnál ($current.); nem cseréltem le.",
        )
        if (downloaded.sequence == current) return null
        downloadedCatalog.writeAtomic(text)
        load()
        return downloaded
    }

    companion object {
        /** Search by model or name (case, accent and spacing insensitive), keeping the chosen statuses. */
        fun search(profiles: List<ProfileDocument>, query: String, statuses: Set<ModelStatus>): List<ProfileDocument> {
            val needle = fold(query)
            return profiles.filter { p ->
                val shown = p.printers.filter { it.status in statuses }
                shown.isNotEmpty() && (needle in fold(p.name) || shown.any { needle in fold(it.model) })
            }.sortedWith(compareByDescending<ProfileDocument> { it.bestStatus }.thenBy { it.name.lowercase() })
        }

        private fun fold(text: String) = withoutAccents(text).filterNot { it.isWhitespace() || it in "-_" }.lowercase()
    }
}

/** The profile in use and the name of the printer it was last tested with; same file as on Windows. */
@Serializable
data class AppSettings(val schemaVersion: Int = 1, val printerName: String = "", val profile: PrintProfile = PrintProfile.Default) {
    fun validate() {
        if (schemaVersion != 1 || printerName.length > 500) throw InvalidDataException("Nem támogatott beállításfájl.")
        profile.validate()
    }
}

class SettingsStore(private val file: File) {
    /** The settings, and a warning when the file could not be used. The unreadable file is left alone. */
    fun load(): Pair<AppSettings, String?> {
        if (!file.exists()) return AppSettings() to null
        return try {
            ProfileJson.decode<AppSettings>(file.readLimited(128 * 1024), "beállításfájl").also { it.validate() } to null
        } catch (e: IOException) {
            AppSettings() to "A beállítások nem olvashatók, az eredeti HP-profil aktív. ${e.message}"
        } catch (e: InvalidDataException) {
            AppSettings() to "A beállítások nem olvashatók, az eredeti HP-profil aktív. ${e.message}"
        }
    }

    fun save(settings: AppSettings) {
        settings.validate()
        file.writeAtomic(ProfileJson.json.encodeToString(settings))
    }
}

internal fun File.readLimited(max: Int): String {
    if (length() > max) throw InvalidDataException("túl nagy fájl")
    return readText()
}

internal fun File.writeAtomic(text: String) {
    Files.createDirectories(parentFile!!.toPath())
    val temporary = File.createTempFile(name, ".tmp", parentFile)
    try {
        temporary.writeText(text)
        Files.move(temporary.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        temporary.delete()
    }
}
