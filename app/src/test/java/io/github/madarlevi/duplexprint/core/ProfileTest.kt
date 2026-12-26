package io.github.madarlevi.duplexprint.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files

private val passed = ProfileTest("2026-12-20", "tester", "1.1.0", "2. tálca", "A4", 4, TestResult.Pass, "jó")

internal fun sample(id: String, version: Int = 1, status: ModelStatus = ModelStatus.Verified, model: String = "HP LaserJet 4250tn") = ProfileDocument(
    id = id, version = version, name = "Minta $id", authors = listOf("tester"), minAppVersion = "1.1.0",
    settings = ProfileSettings(PageOrder.Ascending, PageOrder.Descending, 180, "Fordítsd meg a köteget úgy, hogy az írás felül legyen."),
    printers = listOf(PrinterCompatibility(model, status, if (status == ModelStatus.Untested) emptyList() else listOf(passed))),
)

private fun catalog(sequence: Long, vararg profiles: ProfileDocument) =
    ProfileCatalog(sequence = sequence, generatedAt = "2026-12-22T10:00:00Z", profiles = profiles.toList(), revoked = emptyList())

internal fun withLibrary(bundled: String? = null, test: (ProfileLibrary) -> Unit) = withDirectory { test(ProfileLibrary(it, bundled, "1.1.0")) }

private fun withDirectory(test: (File) -> Unit) {
    val directory = Files.createTempDirectory("duplexprint").toFile()
    try { test(directory) } finally { directory.deleteRecursively() }
}

private fun rejects(action: () -> Unit) { assertThrows(InvalidDataException::class.java) { action() } }

/** The same expectations as CommunityProfileTests of the Windows app. */
class ProfileFormatTest {
    @Test fun `format 2 round-trips and stays readable`() {
        val json = ProfileJson.serialize(sample("minta"))
        assertEquals(sample("minta"), ProfileJson.parseProfile(json))
        assertTrue("\"backOrder\": \"descending\"" in json && "tálca" in json && "basedOn" !in json)
        ProfileValidator.validate(ProfileDocument.BuiltIn)
        assertEquals(PrintProfile.Default, ProfileDocument.BuiltIn.toPrintProfile())
    }

    @Test fun `verified needs a passed test and bad values are rejected`() {
        val good = sample("minta")
        val printer = good.printers[0]
        fun bad(change: ProfileDocument) = rejects { ProfileValidator.validate(change) }
        bad(good.copy(printers = listOf(printer.copy(tests = listOf(passed.copy(result = TestResult.Fail))))))
        bad(good.copy(printers = listOf(printer.copy(tests = emptyList()))))
        bad(good.copy(printers = listOf(printer.copy(status = ModelStatus.Testing, tests = emptyList()))))
        bad(good.copy(printers = listOf(printer, printer.copy(model = " hp laserjet 4250TN "))))
        bad(good.copy(printers = (1..21).map { printer.copy(model = "M$it") }))
        bad(good.copy(printers = listOf(printer.copy(tests = listOf(passed.copy(date = "2026-02-30"))))))
        bad(good.copy(id = "Rossz ID"))
        bad(good.copy(settings = good.settings.copy(backRotationDegrees = 90)))
        bad(good.copy(name = "név\u0007csengő"))
        bad(good.copy(name = "két\nsor"))
        bad(good.copy(minAppVersion = "1.1"))
    }

    @Test fun `unknown, duplicate, mistyped and oversized json is rejected`() {
        val json = ProfileJson.serialize(sample("minta"))
        assertTrue("\"version\": 1," in json)
        rejects { ProfileJson.parseProfile(json.replace("\"version\": 1,", "\"version\": 1, \"script\": \"calc.exe\",")) }
        rejects { ProfileJson.parseProfile(json.replace("\"version\": 1,", "\"version\": 1, \"version\": 2,")) }
        rejects { ProfileJson.parseProfile(json.replace("\"version\": 1,", "\"version\": 1, \"versio\\u006e\": 2,")) }
        rejects { ProfileJson.parseProfile(json.replace("\"version\": 1,", "")) }
        rejects { ProfileJson.parseProfile(json.replace("\"verified\"", "1")) }
        rejects { ProfileJson.parseProfile(json.dropLast(20)) }
        rejects { ProfileJson.parseProfile(json.replace("\"jó\"", "\"" + "x".repeat(70_000) + "\"")) }
        rejects { ProfileJson.parseProfileFile("nem json") }
        // The same key in different objects, and a key-like text, are fine.
        ProfileJson.rejectDuplicateKeys("""[{"a":{"a":"\"a\": 1"}},{"a":["a","a"]}]""")
    }

    @Test fun `a format-1 export of the Windows app imports as untested`() {
        val json = """{"id":"regi-profil","name":"Régi","printerModel":"","frontOrder":"ascending","backOrder":"descending",
            "backRotationDegrees":0,"reinsertionInstructions":"Fordítsd meg."}"""
        val profile = ProfileJson.parseProfileFile("\uFEFF" + json)
        assertEquals("Ismeretlen nyomtató", profile.printers.single().model)
        assertEquals(ModelStatus.Untested, profile.bestStatus)
    }

    @Test fun `catalog rules and the bundled catalog`() {
        val good = catalog(3, sample("a"), sample("b")).copy(revoked = listOf(RevokedEntry("a", 1, "Rossz sorrend.")))
        val parsed = ProfileJson.parseCatalog(ProfileJson.serialize(good))
        assertEquals("Rossz sorrend.", parsed.findRevocation("a", 1)?.reason)
        assertNull(parsed.findRevocation("a", 2))
        rejects { ProfileValidator.validate(catalog(3, sample("a"), sample("a", 2))) }
        rejects { ProfileValidator.validate(good.copy(revoked = listOf(RevokedEntry("a", 0, "x")))) }
        rejects { ProfileValidator.validate(good.copy(formatVersion = 3)) }
        rejects { ProfileValidator.validate(good.copy(sequence = 0)) }
        assertTrue(ProfileJson.parseCatalog(File("src/main/assets/catalog.json").readText()).profiles.isNotEmpty())
    }
}

class ProfileLibraryTest {
    @Test fun `newer catalog wins and invalid files are skipped with a warning`() = withDirectory { directory ->
        val download = File(directory, "community-catalog.json")
        val library = ProfileLibrary(directory, ProfileJson.serialize(catalog(5, sample("bundled-only"))), "1.1.0")
        assertEquals(listOf(ProfileDocument.BuiltIn.id, "bundled-only"), library.community.map { it.id })
        fun reload(text: String) { download.writeText(text); library.load() }
        reload(ProfileJson.serialize(catalog(4, sample("older"))))
        assertTrue(library.catalogIsBundled)
        reload(ProfileJson.serialize(catalog(6, sample("newer"))))
        assertTrue(!library.catalogIsBundled && library.community.any { it.id == "newer" })
        reload("{ broken")
        assertTrue(library.catalogIsBundled && library.warnings.size == 1)
        File(directory, "Personal").mkdirs()
        File(directory, "Personal/rossz.json").writeText("{}")
        File(directory, "Personal/mas-nev.json").writeText(ProfileJson.serialize(sample("nem-egyezik")))
        library.load()
        assertTrue(library.personal.isEmpty() && library.warnings.size == 3)
    }

    @Test fun `personal profiles save, import with a free id and delete`() = withLibrary { library ->
        library.savePersonal(sample("sajat"))
        assertEquals("sajat-2", library.freePersonalId("sajat"))
        assertEquals("sajat-profil", library.freePersonalId("Nem Jó"))
        assertEquals("sajat-sajat", library.importPersonal(ProfileJson.serialize(sample("sajat"))).id)
        library.deletePersonal("sajat")
        assertEquals("sajat-sajat", library.personal.single().id)
        rejects { library.deletePersonal("../settings") }
    }

    @Test fun `search ignores accents and spacing and filters by status`() = withLibrary { library ->
        val list = listOf(sample("a", model = "Brother HL-L2350DW"), sample("b", status = ModelStatus.Untested, model = "Épson EcoTank L3150"))
        val all = ModelStatus.entries.toSet()
        assertEquals("b", ProfileLibrary.search(list, "epson", all).single().id)
        assertEquals("a", ProfileLibrary.search(list, "hl l2350", all).single().id)
        assertEquals("a", ProfileLibrary.search(list, "", setOf(ModelStatus.Verified)).single().id)
        assertEquals(listOf("a", "b"), ProfileLibrary.search(list.reversed(), "", all).map { it.id })
        assertTrue(library.isCompatible(sample("x")))
        assertFalse(library.isCompatible(sample("x").copy(minAppVersion = "1.10.0")))
    }

    @Test fun `active community profile is reported when updated or revoked`() = withDirectory { directory ->
        val active = ActiveProfile(ProfileKind.Community, "kozossegi", 1)
        val first = ProfileLibrary(directory, ProfileJson.serialize(catalog(1, sample("kozossegi", 2))), "1.1.0")
        first.writeActive(active)
        assertTrue("újabb változata" in first.activeNotice()!!)
        val revoking = catalog(2, sample("kozossegi", 2)).copy(revoked = listOf(RevokedEntry("kozossegi", 1, "Hibás.")))
        val second = ProfileLibrary(directory, ProfileJson.serialize(revoking), "1.1.0")
        assertTrue("visszavonták: Hibás." in second.activeNotice()!!)
        second.writeActive(active.copy(version = 2))
        assertNull(second.activeNotice())
        assertEquals(ProfileKind.BuiltIn, second.originOf(ProfileDocument.BuiltIn, false).kind)
    }

    @Test fun `only newer valid downloads replace the catalog`() = withLibrary { library ->
        val newer = ProfileJson.serialize(catalog(7, sample("letoltott")))
        assertEquals(7L, library.acceptDownload(newer)?.sequence)
        assertNull(library.acceptDownload(newer))
        rejects { library.acceptDownload(ProfileJson.serialize(catalog(6, sample("regebbi")))) }
        rejects { library.acceptDownload("{ \"formatVersion\": 2 }") }
        rejects { ByteArray(11).inputStream().readLimited(10) }
        assertEquals(7L, library.catalog?.sequence)
    }

    @Test fun `settings survive a round trip and a damaged file is not overwritten`() = withDirectory { directory ->
        val file = File(directory, "settings.json")
        val store = SettingsStore(file)
        assertEquals(AppSettings() to null, store.load())
        val settings = AppSettings(printerName = "Mock", profile = PrintProfile.Default.copy(backRotationDegrees = 180))
        store.save(settings)
        assertEquals(settings to null, store.load())
        file.writeText("{ rossz")
        assertNotNull(store.load().second)
        assertEquals("{ rossz", file.readText())
    }
}

class ProfileSubmissionTest {
    private val catalog = catalog(2, sample("eredeti", 3).let {
        it.copy(printers = it.printers + PrinterCompatibility("HP LaserJet 4350", ModelStatus.Verified, listOf(passed)))
    })
    private val personal = sample("eredeti-javitott").copy(basedOn = ProfileReference("eredeti", 3))
    private val report = SubmissionReport("@madarlevi", id = "uj-profil", name = "Új", model = "HP LaserJet 4250tn", otherModels = listOf("HP LaserJet 4200", "  "))
    private fun build(r: SubmissionReport, p: ProfileDocument = personal) = ProfileSubmission.build(p, r, catalog, "1.1.0")

    @Test fun `new profile, fix and failed test`() {
        val created = build(report)
        assertEquals("uj-profil" to 1, created.id to created.version)
        assertEquals(listOf("madarlevi"), created.authors)
        assertEquals(listOf(ModelStatus.Verified, ModelStatus.Untested), created.printers.map { it.status })
        val fix = build(report.copy(asFix = true))
        assertEquals("eredeti" to 4, fix.id to fix.version)
        // Other models must not keep a Verified status earned with other settings.
        assertEquals(ModelStatus.Untested, fix.printers.single { it.model == "HP LaserJet 4350" }.status)
        assertEquals(ModelStatus.Testing, build(report.copy(passed = false)).printers[0].status)
    }

    @Test fun `bad reports are rejected`() {
        rejects { build(report.copy(gitHubUser = "rossz név")) }
        rejects { build(report.copy(id = "eredeti")) }
        rejects { build(report.copy(model = " ")) }
        rejects { build(report.copy(pages = 0)) }
        rejects { build(report.copy(asFix = true), personal.copy(basedOn = null)) }
    }

    @Test fun `issue address carries the profile unless it is too long`() {
        val created = build(report)
        val url = ProfileSubmission.issueUrl(created)!!
        assertTrue(url.startsWith("https://github.com/madarlevi/duplexprint-profiles/issues/new?template=profile-submission.yml&title="))
        assertEquals(created, ProfileJson.parseProfile(URLDecoder.decode(url.substringAfter("&profile="), "UTF-8")))
        assertNull(ProfileSubmission.issueUrl(created.copy(description = "é".repeat(1000))))
    }
}
