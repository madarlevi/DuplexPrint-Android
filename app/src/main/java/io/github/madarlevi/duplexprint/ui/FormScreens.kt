package io.github.madarlevi.duplexprint.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madarlevi.duplexprint.AppViewModel
import io.github.madarlevi.duplexprint.core.CalibrationState
import io.github.madarlevi.duplexprint.core.PageOrder
import io.github.madarlevi.duplexprint.core.ProfileDocument
import io.github.madarlevi.duplexprint.core.ProfileSubmission
import io.github.madarlevi.duplexprint.core.SubmissionReport

@Composable
private fun <T> Choice(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) = Column(Modifier.padding(bottom = 12.dp).selectableGroup()) {
    Label(label)
    for ((option, name) in options) Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(option == value, role = Role.RadioButton) { onChange(option) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(option == value, null)
        Text(name, Modifier.padding(start = 12.dp))
    }
}

@Composable
fun SettingsScreen(model: AppViewModel, activity: Activity) {
    var profile by remember { mutableStateOf(model.settings.profile) }
    Page(model, { SubHeader(model, "Beállítások") }, actions = { PrimaryButton("Mentés") { model.saveSettings(profile) } }) {
        Title("A használt profil")
        Note("A legtöbb nyomtatóhoz a nyomtató beállítása varázsló kitalálja ezeket.", Modifier.padding(bottom = 14.dp))
        Field("Profil neve", profile.name) { profile = profile.copy(name = it) }
        Field("Nyomtató típusa", profile.printerModel) { profile = profile.copy(printerModel = it) }
        Choice("ELŐOLDALAK SORRENDJE", profile.frontOrder, listOf(PageOrder.Ascending to "Növekvő (1, 3, 5…)", PageOrder.Descending to "Fordított (…5, 3, 1)")) {
            profile = profile.copy(frontOrder = it)
        }
        Choice("HÁTOLDALAK SORRENDJE", profile.backOrder, listOf(PageOrder.Ascending to "Növekvő (2, 4, 6…)", PageOrder.Descending to "Fordított (…6, 4, 2)")) {
            profile = profile.copy(backOrder = it)
        }
        Choice("HÁTOLDALAK FORGATÁSA", profile.backRotationDegrees, listOf(0 to "Nincs", 180 to "180°")) { profile = profile.copy(backRotationDegrees = it) }
        Field("Visszahelyezési útmutató", profile.reinsertionInstructions, lines = 4) { profile = profile.copy(reinsertionInstructions = it) }
        Spacer(Modifier.height(12.dp))
        VirtualPrinter(model, activity)
        Note(
            "A dokumentumokat a készüléken a LibreOffice motorja alakítja át (The Document Foundation, Mozilla Public License 2.0). " +
                "Forráskód: git.libreoffice.org/core. Licencek: github.com/madarlevi/DuplexPrint-Android",
            Modifier.padding(top = 24.dp),
        )
    }
}

@Composable
private fun VirtualPrinter(model: AppViewModel, activity: Activity) {
    var allowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (!it) model.message = "Az értesítések nincsenek engedélyezve. A beérkezett dokumentumok a kezdőképernyőn így is megjelennek."
    }
    Title("DuplexPrint nyomtató")
    Text(
        "Bármelyik alkalmazás nyomtatóablakában választhatod a „DuplexPrint” nyomtatót. Az ide küldött dokumentum a DuplexPrint kezdőképernyőjén " +
            "vár a két adagra. Ha nem látod a listában, kapcsold be a rendszer nyomtatási beállításaiban.",
        Modifier.padding(bottom = 14.dp), lineHeight = 22.sp,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Rendszer nyomtatási beállításai") {
            try { activity.startActivity(Intent(Settings.ACTION_PRINT_SETTINGS)) } catch (_: ActivityNotFoundException) {
                model.message = "Ezen a készüléken nem nyitható meg közvetlenül. Keresd a Beállításokban a „Nyomtatás” pontot."
            }
        }
        if (!allowed) SecondaryButton("Értesítés a beérkezett dokumentumokról") { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
}

@Composable
fun SubmitScreen(model: AppViewModel, activity: Activity, personal: ProfileDocument) {
    val original = remember { ProfileSubmission.originalOf(personal, model.library.catalog) }
    var report by remember {
        mutableStateOf(
            SubmissionReport(
                asFix = original != null, id = CalibrationState.slug(personal.printers.first().model), name = personal.name,
                description = personal.description, model = personal.printers.first().model,
            ),
        )
    }
    var pages by remember { mutableStateOf("4") }
    var others by remember { mutableStateOf("") }
    Page(model, { SubHeader(model, "Beküldés a közösségnek") }, actions = {
        PrimaryButton("Megnyitás a GitHubon") {
            // An empty or absurd page count is reported by the profile rules.
            model.submit(activity, personal, report.copy(pages = pages.toIntOrNull() ?: 0, otherModels = others.lines()))
        }
    }) {
        Text(
            "A profil a GitHubon, a DuplexPrint profilrepójában egy kitöltött űrlapként nyílik meg, és a saját GitHub-fiókoddal küldöd be. " +
                "Automatikus ellenőrzés után a karbantartó nézi át. Személyes adatot (gépnév, IP-cím, dokumentumnév) ne írj bele.",
            Modifier.padding(bottom = 18.dp), lineHeight = 22.sp,
        )
        Field("GitHub-felhasználónév", report.gitHubUser) { report = report.copy(gitHubUser = it) }
        if (original != null) Choice("BEKÜLDÉS MÓDJA", report.asFix, listOf(true to "A(z) „${original.name}” javításaként", false to "Új profilként")) {
            report = report.copy(asFix = it)
        }
        if (!report.asFix) Field("Azonosító (kisbetű, szám, kötőjel)", report.id) { report = report.copy(id = it) }
        Field("Profil neve", report.name) { report = report.copy(name = it) }
        Field("Leírás (nem kötelező)", report.description, lines = 2) { report = report.copy(description = it) }
        Title("A teszted")
        Field("Pontos nyomtatótípus", report.model) { report = report.copy(model = it) }
        Field("Tálca", report.tray) { report = report.copy(tray = it) }
        Field("Papír", report.paper) { report = report.copy(paper = it) }
        Field("Oldalszám", pages) { pages = it }
        Choice("EREDMÉNY", report.passed, listOf(true to "Sikerült: jó a párosítás és az irány", false to "Nem sikerült teljesen")) { report = report.copy(passed = it) }
        Field("Megjegyzés (nem kötelező)", report.notes, lines = 2) { report = report.copy(notes = it) }
        Field("További, nem tesztelt modellek (soronként egy)", others, lines = 2) { others = it }
    }
}
