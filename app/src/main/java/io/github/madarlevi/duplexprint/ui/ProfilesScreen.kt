package io.github.madarlevi.duplexprint.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madarlevi.duplexprint.AppViewModel
import io.github.madarlevi.duplexprint.Screen
import io.github.madarlevi.duplexprint.core.ModelStatus
import io.github.madarlevi.duplexprint.core.ProfileDocument
import io.github.madarlevi.duplexprint.core.ProfileLibrary
import io.github.madarlevi.duplexprint.core.TestResult

private val statusNames = mapOf(
    ModelStatus.Verified to "Ellenőrzött", ModelStatus.Testing to "Tesztelés alatt", ModelStatus.Untested to "Nem tesztelt",
)

@Composable
fun ProfilesScreen(model: AppViewModel) {
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var statuses by remember { mutableStateOf(ModelStatus.entries.toSet()) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val idle = model.busy == null
    val library = model.library
    val revision = model.libraryRevision

    Page(model, { SubHeader(model, "Profilok") }) {
        SecondaryTabRow(tab, Modifier.padding(bottom = 16.dp), containerColor = MaterialTheme.colorScheme.background) {
            listOf("Közösségi", "Saját").forEachIndexed { index, name ->
                Tab(tab == index, { tab = index; expanded = null }, text = { Text(name) })
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (tab == 0) {
                Field("Keresés nyomtatómodellre", query, hint = "például 4250 vagy LaserJet") { query = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((status, name) in statusNames) FilterChip(
                        status in statuses, { statuses = if (status in statuses) statuses - status else statuses + status }, { Text(name) },
                    )
                }
                val found = remember(query, statuses, revision) { ProfileLibrary.search(library.community, query, statuses) }
                if (found.isEmpty()) Note("Nincs a szűrésnek megfelelő profil.")
                for (profile in found) ProfileCard(model, profile, expanded == profile.id, { expanded = if (expanded == profile.id) null else profile.id }) {
                    val usable = idle && library.revocation(profile) == null && library.isCompatible(profile)
                    SecondaryButton("Alkalmazás", usable) { model.applyProfile(profile, isPersonal = false) }
                    SecondaryButton("Nem működik jól…", usable) { model.startSetup(profile) }
                }
                val catalog = remember(revision) { library.catalog }
                Note(
                    if (catalog == null) "Még nincs közösségi adatbázis: csak a beépített profil látszik."
                    else "Adatbázis: ${catalog.sequence}. kiadás, ${catalog.profiles.size} profil" + if (library.catalogIsBundled) " (a programmal érkezett)" else " (letöltött)",
                )
                SecondaryButton("Adatbázis frissítése", idle, onClick = model::updateCatalog)
            } else PersonalProfiles(model, idle, revision, expanded) { expanded = it }
            for (warning in remember(revision) { library.warnings }) Text(warning, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PersonalProfiles(model: AppViewModel, idle: Boolean, revision: Int, expanded: String?, expand: (String?) -> Unit) {
    var exporting by remember { mutableStateOf<ProfileDocument?>(null) }
    var deleting by remember { mutableStateOf<ProfileDocument?>(null) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importProfile) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        exporting?.let { if (uri != null) model.exportProfile(it, uri) }
        exporting = null
    }
    val profiles = remember(revision) { model.library.personal.sortedBy { it.name.lowercase() } }
    if (profiles.isEmpty()) Note(
        "Még nincs saját profilod. A nyomtató beállítása, a Profile Assistant és a jelenlegi beállítás mentése készít ilyet; importálni is tudsz.",
    )
    for (profile in profiles) ProfileCard(model, profile, expanded == profile.id, { expand(if (expanded == profile.id) null else profile.id) }) {
        SecondaryButton("Alkalmazás", idle) { model.applyProfile(profile, isPersonal = true) }
        SecondaryButton("Beküldés a közösségnek…", idle) { model.open(Screen.Submit(profile)) }
        SecondaryButton("Exportálás…", idle) { exporting = profile; export.launch("${profile.id}.json") }
        SecondaryButton("Törlés", idle) { deleting = profile }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Jelenlegi beállítás mentése", idle, onClick = model::saveCurrentAsPersonal)
        // Many file providers do not know the JSON type.
        SecondaryButton("Importálás…", idle) { import.launch(arrayOf("*/*")) }
    }
    deleting?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Törlöd a profilt?") },
            text = { Text("„${profile.name}”\n\nA már alkalmazott beállítás megmarad.") },
            confirmButton = { TextButton({ deleting = null; model.deletePersonal(profile) }) { Text("Törlés") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Mégse") } },
        )
    }
}

@Composable
private fun ProfileCard(model: AppViewModel, profile: ProfileDocument, expanded: Boolean, toggle: () -> Unit, actions: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    val library = model.library
    val problem = when {
        library.revocation(profile) != null -> "Visszavonva"
        !library.isCompatible(profile) -> "Újabb program kell"
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = toggle)
            .semantics { stateDescription = if (expanded) "Részletek nyitva" else "Részletek zárva" }.padding(16.dp),
    ) {
        Text(profile.name, fontWeight = FontWeight.SemiBold)
        Note("${profile.models} · ${profile.version}. változat")
        Text(
            problem ?: statusNames.getValue(profile.bestStatus), Modifier.padding(top = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
            color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (expanded) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Text(describe(profile, library), lineHeight = 21.sp)
        FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { actions() }
    }
}

/** Everything about a profile, as plain text. */
private fun describe(p: ProfileDocument, library: ProfileLibrary) = buildString {
    library.revocation(p)?.let { append("⚠ Visszavonva: ${it.reason}\n\n") }
    if (!library.isCompatible(p)) append("⚠ Ehhez a profilhoz DuplexPrint ${p.minAppVersion} vagy újabb kell (most: ${library.appVersion}).\n\n")
    if (p.description.isNotEmpty()) append("${p.description}\n\n")
    append(orderSummary(p.settings.frontOrder, p.settings.backOrder, p.settings.backRotationDegrees))
    append("\n\nVisszahelyezés: ${p.settings.reinsertionInstructions}\n")
    for (printer in p.printers) {
        append("\n• ${printer.model}: ${statusNames.getValue(printer.status).lowercase()}")
        for (test in printer.tests) {
            append("\n   " + listOf(
                test.date, test.tester, "DuplexPrint ${test.appVersion}", "${test.pages} oldal",
                if (test.result == TestResult.Pass) "sikerült" else "nem sikerült", test.tray, test.paper,
            ).filter { it.isNotEmpty() }.joinToString(" · "))
            if (test.notes.isNotEmpty()) append("\n   ${test.notes}")
        }
    }
    append("\n\nAzonosító: ${p.id}")
    if (p.authors.isNotEmpty()) append(" · Szerző: ${p.authors.joinToString(", ")}")
    p.basedOn?.let { append("\nAlapja: ${it.id} (${it.version}. változat)") }
}
