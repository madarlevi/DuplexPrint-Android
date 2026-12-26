package io.github.madarlevi.duplexprint.core

import java.net.URLEncoder
import java.time.LocalDate

/** What the user tells about a profile they send to the community repository. */
data class SubmissionReport(
    val gitHubUser: String = "",
    /** Send as a new version of the profile this one is based on, instead of as a new profile. */
    val asFix: Boolean = false,
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val model: String = "",
    val tray: String = "",
    val paper: String = "A4",
    val pages: Int = 4,
    val passed: Boolean = true,
    val notes: String = "",
    /** Further models the profile probably fits; they are listed as untested. */
    val otherModels: List<String> = emptyList(),
)

/**
 * Builds the profile for a submission and the address of the repository's issue form. The app holds no token
 * and calls no GitHub API: the user submits in the browser, with their own account.
 */
object ProfileSubmission {
    private const val MAX_URL_LENGTH = 7500
    private val gitHubUser = Regex("[A-Za-z0-9](?:[A-Za-z0-9]|-(?=[A-Za-z0-9])){0,38}")

    /** The community profile a personal one was made from, if it is still listed. */
    fun originalOf(personal: ProfileDocument, catalog: ProfileCatalog?): ProfileDocument? =
        personal.basedOn?.let { basis -> catalog?.profiles?.firstOrNull { it.id == basis.id } }

    fun build(personal: ProfileDocument, report: SubmissionReport, catalog: ProfileCatalog?, appVersion: String): ProfileDocument {
        val user = report.gitHubUser.trim().trimStart('@')
        if (!gitHubUser.matches(user)) throw InvalidDataException("Add meg a GitHub-felhasználóneved (betűk, számok, kötőjel).")
        val model = report.model.trim()
        if (model.isEmpty()) throw InvalidDataException("Add meg a nyomtató pontos típusát (például HP LaserJet 4250tn).")
        val printers = mutableListOf(
            PrinterCompatibility(
                model = model,
                status = if (report.passed) ModelStatus.Verified else ModelStatus.Testing,
                tests = listOf(
                    ProfileTest(
                        date = LocalDate.now().toString(), tester = user, appVersion = appVersion,
                        tray = report.tray.trim(), paper = report.paper.trim(), pages = report.pages,
                        result = if (report.passed) TestResult.Pass else TestResult.Fail,
                        // The driver differs from the Windows one, so the reviewer must see where it was tested.
                        notes = ("Android. " + report.notes.trim()).trim(),
                    ),
                ),
            ),
        )
        val description = report.description.trim()
        val base: ProfileDocument
        if (report.asFix) {
            val original = originalOf(personal, catalog)
                ?: throw InvalidDataException("Javításként csak olyan saját profil küldhető be, amely egy közösségi profilból készült.")
            // A fix replaces the settings: earlier results of other models no longer apply to them.
            original.printers.filterNot { same(it.model, model) }
                .mapTo(printers) { it.copy(status = ModelStatus.Untested, tests = emptyList()) }
            base = personal.copy(
                id = original.id, version = original.version + 1, basedOn = ProfileReference(original.id, original.version),
                name = report.name.trim().ifEmpty { original.name }, description = description.ifEmpty { original.description },
            )
        } else {
            val id = report.id.trim()
            if (!ProfileValidator.isSafeId(id)) throw InvalidDataException(
                "Az azonosító csak kisbetűket, számokat és kötőjelet tartalmazhat (például hp-laserjet-4250-talca2).",
            )
            if (id == ProfileDocument.BuiltIn.id || catalog?.profiles.orEmpty().any { it.id == id }) throw InvalidDataException(
                "A(z) „$id” azonosító már foglalt a közösségi profilok között. Válassz másikat, vagy küldd be javításként.",
            )
            base = personal.copy(id = id, version = 1, name = report.name.trim(), description = description)
        }
        for (other in report.otherModels.map { it.trim() }.filter { it.isNotEmpty() })
            if (printers.none { same(it.model, other) }) printers += PrinterCompatibility(other, ModelStatus.Untested, emptyList())
        return base.copy(authors = listOf(user), minAppVersion = "1.1.0", printers = printers).also(ProfileValidator::validate)
    }

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

    /** The issue form with the profile filled in; null if the address would be too long (then paste it). */
    fun issueUrl(profile: ProfileDocument): String? =
        "${formUrl(profile)}&profile=${encode(ProfileJson.serialize(profile))}".takeIf { it.length <= MAX_URL_LENGTH }

    fun formUrl(profile: ProfileDocument) = "${CatalogDownloader.REPOSITORY_URL}/issues/new?template=profile-submission.yml&title=" +
        encode("[Profil] ${profile.id} ${profile.version}. változat")

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
