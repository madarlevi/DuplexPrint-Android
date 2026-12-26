package io.github.madarlevi.duplexprint.core

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** The format-2 rules. The Windows app and scripts/validate.py of the profile repository check the same. */
object ProfileValidator {
    private val idPattern = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    private val versionPattern = Regex("(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})")
    private val datePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private const val FORBIDDEN = "\u2028\u2029\u202E\u202D"

    fun isSafeId(id: String) = id.length <= 80 && idPattern.matches(id)

    /** Negative, zero or positive, like compareTo. */
    fun compareAppVersions(a: String, b: String): Int {
        fun parts(v: String) =
            if (versionPattern.matches(v)) v.split('.').map { it.toInt() } else throw InvalidDataException("Érvénytelen verziószám: $v")
        return parts(a).zip(parts(b)).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0
    }

    fun validate(p: ProfileDocument) {
        val errors = mutableListOf<String>()
        fun check(ok: Boolean, message: String) { if (!ok) errors += message }
        check(p.formatVersion == ProfileDocument.CURRENT_FORMAT, "formatVersion: csak a 2-es formátum támogatott")
        check(isSafeId(p.id), "id: kisbetűk, számok és kötőjel, legfeljebb 80 karakter")
        check(p.version in 1..1_000_000, "version: 1 és 1000000 közötti egész")
        text(p.name, "name", 1, 150, false, errors)
        text(p.description, "description", 0, 1000, true, errors)
        check(p.authors.size <= 10, "authors: legfeljebb 10 név")
        p.authors.forEach { text(it, "authors", 1, 60, false, errors) }
        check(versionPattern.matches(p.minAppVersion), "minAppVersion: major.minor.patch alakú verzió")
        p.basedOn?.let { check(isSafeId(it.id) && it.version >= 1, "basedOn: érvényes id és version kell") }
        check(p.settings.backRotationDegrees in setOf(0, 180), "settings.backRotationDegrees: 0 vagy 180")
        text(p.settings.reinsertionInstructions, "settings.reinsertionInstructions", 1, 2500, true, errors)
        check(p.printers.size in 1..20, "printers: 1–20 nyomtatómodell")
        check(
            p.printers.distinctBy { it.model.trim().lowercase() }.size == p.printers.size,
            "printers: minden modell csak egyszer szerepelhet",
        )
        p.printers.forEach { validateModel(it, errors) }
        if (errors.isNotEmpty()) {
            val which = if (isSafeId(p.id)) " (${p.id})" else ""
            throw InvalidDataException("Érvénytelen profil$which:\n• " + errors.joinToString("\n• "))
        }
    }

    private fun validateModel(model: PrinterCompatibility, errors: MutableList<String>) {
        text(model.model, "printers.model", 1, 150, false, errors)
        if (model.tests.size > 20) errors += "printers.tests: legfeljebb 20 teszt"
        for (test in model.tests) {
            if (!isRealDate(test.date)) errors += "tests.date: létező dátum ÉÉÉÉ-HH-NN alakban"
            text(test.tester, "tests.tester", 1, 60, false, errors)
            if (!versionPattern.matches(test.appVersion)) errors += "tests.appVersion: major.minor.patch"
            text(test.tray, "tests.tray", 0, 80, false, errors)
            text(test.paper, "tests.paper", 0, 80, false, errors)
            if (test.pages !in 1..1000) errors += "tests.pages: 1–1000"
            text(test.notes, "tests.notes", 0, 500, true, errors)
        }
        // Only real tests earn a status: Verified needs a passed test of this very model.
        if (model.status == ModelStatus.Verified && model.tests.none { it.result == TestResult.Pass })
            errors += "„${model.model}”: verified állapothoz legalább egy sikeres (pass) teszt kell ezen a modellen"
        if (model.status == ModelStatus.Testing && model.tests.isEmpty())
            errors += "„${model.model}”: testing állapothoz legalább egy teszt kell"
    }

    private fun isRealDate(value: String): Boolean {
        if (!datePattern.matches(value)) return false
        val date = try { LocalDate.parse(value) } catch (_: DateTimeParseException) { return false }
        return date.year >= 2020 && !date.isAfter(LocalDate.now(ZoneOffset.UTC).plusDays(1))
    }

    fun validate(catalog: ProfileCatalog) {
        fun check(ok: Boolean, message: String) { if (!ok) throw InvalidDataException(message) }
        check(catalog.formatVersion == ProfileDocument.CURRENT_FORMAT, "A profiladatbázis formátuma nem támogatott.")
        check(catalog.sequence >= 1, "A profiladatbázis sorszáma érvénytelen.")
        try { OffsetDateTime.parse(catalog.generatedAt) } catch (e: DateTimeParseException) {
            throw InvalidDataException("A profiladatbázis dátuma érvénytelen.", e)
        }
        check(catalog.profiles.size <= 2000 && catalog.revoked.size <= 2000, "A profiladatbázis túl sok elemet tartalmaz.")
        catalog.profiles.forEach(::validate)
        check(catalog.profiles.distinctBy { it.id }.size == catalog.profiles.size, "A profiladatbázisban egy azonosító többször szerepel.")
        for (entry in catalog.revoked) {
            val problems = mutableListOf<String>()
            if (!isSafeId(entry.id)) problems += "id"
            if (entry.upToVersion < 1) problems += "upToVersion"
            text(entry.reason, "reason", 1, 500, true, problems)
            check(problems.isEmpty(), "Érvénytelen visszavonási bejegyzés: " + problems.joinToString(", "))
        }
    }

    /** Plain text only: no control characters; line breaks only where a paragraph makes sense. */
    private fun text(value: String, field: String, min: Int, max: Int, multiline: Boolean, errors: MutableList<String>) {
        if (value.trim().length < min || value.length > max) errors += "$field: $min–$max karakter"
        else if (value.any { (it.isISOControl() && !(multiline && it == '\n')) || it in FORBIDDEN })
            errors += "$field: nem tartalmazhat vezérlőkaraktert"
    }
}
