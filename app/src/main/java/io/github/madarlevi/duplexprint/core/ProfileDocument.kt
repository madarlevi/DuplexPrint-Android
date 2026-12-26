package io.github.madarlevi.duplexprint.core

import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Community profile format 2, shared with the Windows app and madarlevi/duplexprint-profiles.
// Data only: every value is shown as plain text or mapped onto the four print settings.

@Serializable
enum class ModelStatus {
    @SerialName("untested") Untested,
    @SerialName("testing") Testing,
    @SerialName("verified") Verified,
}

@Serializable
enum class TestResult {
    @SerialName("pass") Pass,
    @SerialName("fail") Fail,
}

@Serializable
data class ProfileSettings(
    val frontOrder: PageOrder,
    val backOrder: PageOrder,
    val backRotationDegrees: Int,
    val reinsertionInstructions: String,
)

@Serializable
data class ProfileTest(
    val date: String,
    val tester: String,
    val appVersion: String,
    val tray: String = "",
    val paper: String = "",
    val pages: Int,
    val result: TestResult,
    val notes: String = "",
)

@Serializable
data class PrinterCompatibility(val model: String, val status: ModelStatus, val tests: List<ProfileTest>)

@Serializable
data class ProfileReference(val id: String, val version: Int)

@Serializable
data class ProfileDocument(
    @Required val formatVersion: Int = CURRENT_FORMAT,
    val id: String,
    val version: Int,
    val name: String,
    val description: String = "",
    val authors: List<String>,
    val minAppVersion: String,
    val basedOn: ProfileReference? = null,
    val settings: ProfileSettings,
    val printers: List<PrinterCompatibility>,
) {
    /** The best status of any listed model, for sorting and badges. */
    val bestStatus: ModelStatus get() = printers.maxOfOrNull { it.status } ?: ModelStatus.Untested
    val models: String get() = printers.joinToString(", ") { it.model }

    fun toPrintProfile(): PrintProfile = PrintProfile(
        id = id,
        name = name,
        printerModel = if (models.length > 150) models.take(149) + "…" else models,
        frontOrder = settings.frontOrder,
        backOrder = settings.backOrder,
        backRotationDegrees = settings.backRotationDegrees,
        reinsertionInstructions = settings.reinsertionInstructions,
    ).also { it.validate() }

    companion object {
        const val CURRENT_FORMAT = 2

        /** A format-1 profile as an untested format-2 profile. */
        fun fromPrintProfile(profile: PrintProfile, author: String? = null) = ProfileDocument(
            id = profile.id,
            version = 1,
            name = profile.name,
            authors = listOfNotNull(author),
            minAppVersion = "1.0.0",
            settings = ProfileSettings(
                profile.frontOrder, profile.backOrder, profile.backRotationDegrees, profile.reinsertionInstructions,
            ),
            printers = listOf(
                PrinterCompatibility(profile.printerModel.trim().ifEmpty { "Ismeretlen nyomtató" }, ModelStatus.Untested, emptyList()),
            ),
        )

        val BuiltIn = fromPrintProfile(PrintProfile.Default, "madarlevi").copy(
            description = "A szerző eredeti munkamenete: páratlan oldalak növekvő, páros oldalak növekvő sorrendben. " +
                "A tálca nincs megadva; fizikai teszt még nincs rögzítve.",
        )
    }
}

@Serializable
data class RevokedEntry(val id: String, val upToVersion: Int, val reason: String)

@Serializable
data class ProfileCatalog(
    @Required val formatVersion: Int = ProfileDocument.CURRENT_FORMAT,
    val sequence: Long,
    val generatedAt: String,
    val profiles: List<ProfileDocument>,
    val revoked: List<RevokedEntry>,
) {
    fun findRevocation(id: String, version: Int) = revoked.firstOrNull { it.id == id && version <= it.upToVersion }
}
