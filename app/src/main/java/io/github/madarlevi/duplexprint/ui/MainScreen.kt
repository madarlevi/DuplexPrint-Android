package io.github.madarlevi.duplexprint.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madarlevi.duplexprint.AppViewModel
import io.github.madarlevi.duplexprint.Screen
import io.github.madarlevi.duplexprint.core.JobRecord
import io.github.madarlevi.duplexprint.core.JobStep
import io.github.madarlevi.duplexprint.core.PageOrder
import io.github.madarlevi.duplexprint.core.PagePlan
import io.github.madarlevi.duplexprint.core.PrintProfile
import io.github.madarlevi.duplexprint.core.ProfileDocument

private const val DIALOG_HINT = "Megnyílik a rendszer nyomtatóablaka. Válaszd a fizikai nyomtatót, 1 példányt, minden oldalt; a kétoldalas mód maradjon kikapcsolva."

@Composable
fun MainScreen(model: AppViewModel, activity: Activity) {
    val job = model.job
    val idle = model.busy == null
    var confirmClose by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::openDocument) }
    val pick = { picker.launch(arrayOf("*/*")) }

    Page(model, { MainHeader(job?.step) }, page = job?.step, actions = {
        when (job?.step) {
            null -> PrimaryButton("Dokumentum kiválasztása", idle, onClick = pick)
            JobStep.Fronts -> {
                PrimaryButton(if (job.pageCount == 1) "Nyomtatás" else "Első adag nyomtatása", idle) { model.printFronts(activity) }
                SecondaryButton("Előnézet", idle, Modifier.fillMaxWidth()) { model.open(Screen.Preview) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Másik dokumentum", idle, onClick = pick)
                    SecondaryButton("Mégse", idle, onClick = model::closeJob)
                }
            }
            JobStep.Reload -> {
                PrimaryButton("Visszatettem · Második adag", idle) { model.printBacks(activity) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Előnézet", idle) { model.open(Screen.Preview) }
                    SecondaryButton("Első adag újra", idle) { model.printFronts(activity) }
                    SecondaryButton("Megszakítás", idle) { confirmClose = true }
                }
            }
            JobStep.Done -> PrimaryButton("Kész", idle, onClick = model::closeJob)
        }
    }) {
        if (job == null) Start(model, idle) else JobPanel(model, job)
        val others = model.waiting
        if (others.isNotEmpty()) Panel(Modifier.padding(top = 16.dp)) {
            Label("BEÉRKEZETT DOKUMENTUMOK")
            for (item in others) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                TextButton({ model.deleteWaiting(item) }, enabled = idle) { Text("Törlés") }
                TextButton({ model.openWaiting(item) }, enabled = idle && job?.step != JobStep.Reload) { Text("Megnyitás") }
            }
        }
    }

    if (confirmClose) AlertDialog(
        onDismissRequest = { confirmClose = false },
        title = { Text("Megszakítod?") },
        text = { Text("A páratlan oldalak már elküldve. Ha megszakítod, a páros oldalak nem kerülnek a lapok hátoldalára.") },
        confirmButton = { TextButton({ confirmClose = false; model.closeJob() }) { Text("Megszakítom") } },
        dismissButton = { TextButton({ confirmClose = false }) { Text("Folytatom a nyomtatást") } },
    )
}

@Composable
private fun Start(model: AppViewModel, idle: Boolean) {
    Title("Nyomtass két oldalra.")
    Text(
        "Válassz egy PDF-et, Word-, Excel-, PowerPoint-fájlt, képet vagy más dokumentumot. Először a páratlan oldalakat nyomtatom ki, aztán megmutatom, hogyan tedd vissza a papírt a páros oldalakhoz.",
        lineHeight = 23.sp,
    )
    Spacer(Modifier.height(18.dp))
    Panel {
        Label("PROFIL")
        ProfileSummary(model.settings.profile)
        model.profileNotice?.let { Text("⚠ $it", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        if (model.settings.profile.id == ProfileDocument.BuiltIn.id)
            Note("Új nyomtatónál kezdd a nyomtató beállításával, vagy keress kész profilt a Profilok között.", Modifier.padding(top = 8.dp))
        FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Nyomtató beállítása", idle) { model.startSetup() }
            SecondaryButton("Profilok", idle) { model.open(Screen.Profiles) }
            SecondaryButton("Beállítások", idle) { model.open(Screen.Settings) }
        }
    }
    Note(
        "Más alkalmazásból is küldhetsz ide: oszd meg a dokumentumot a DuplexPrinttel, vagy nyomtass a „DuplexPrint” nyomtatóra.",
        Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun JobPanel(model: AppViewModel, job: JobRecord) {
    val single = job.pageCount == 1
    Title(
        when (job.step) {
            JobStep.Fronts -> if (single) "Az oldal készen áll." else "Az első adag készen áll."
            JobStep.Reload -> "Most jöhet a papírfordítás."
            JobStep.Done -> if (single) "Az oldal elküldve." else "Mindkét oldal elküldve."
        },
    )
    Panel {
        Label("DOKUMENTUM")
        Text(job.documentName, fontWeight = FontWeight.SemiBold)
        Note("${job.pageCount} oldal · ${(job.pageCount + 1) / 2} lap")
    }
    Spacer(Modifier.height(16.dp))
    // Until the fronts are sent, the profile can still change.
    val profile = if (job.step == JobStep.Fronts) model.settings.profile else job.profile
    val plan = remember(job.pageCount, profile) { PagePlan.create(job.pageCount, profile) }
    Panel(quiet = true) {
        when (job.step) {
            JobStep.Fronts -> {
                PassRow(sheetText(plan.fronts), if (single) "Egy oldal, nincs szükség fordításra." else "A páratlan oldalak mennek először. A második adag előtt lesz időd visszatenni a papírt.")
                Order("Első adag", plan.fronts)
                Note(DIALOG_HINT, Modifier.padding(top = 12.dp))
            }
            JobStep.Reload -> {
                Label("ÍGY TEDD VISSZA")
                PassRow(sheetText(plan.backs), job.profile.reinsertionInstructions)
                Order("Második adag", plan.backs)
                model.passStatus?.let { Text("Első adag: $it", Modifier.padding(top = 12.dp), fontWeight = FontWeight.SemiBold) }
                Note("Ugyanazt a nyomtatót válaszd, mint az első adagnál.", Modifier.padding(top = 12.dp))
            }
            JobStep.Done -> {
                PassRow("✓", if (single) "Az oldal a nyomtatónál van." else "A második adag is a nyomtatónál van.")
                model.passStatus?.let { Text(it, Modifier.padding(top = 12.dp), fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    if (job.step == JobStep.Fronts) Panel(Modifier.padding(top = 16.dp)) {
        Label("PROFIL")
        ProfileSummary(profile)
    }
}

private fun sheetText(pages: List<Int?>) = pages.take(2).joinToString(" / ") { it?.toString() ?: "–" }

@Composable
private fun PassRow(sheet: String, text: String) = Row {
    PaperSheet(sheet)
    Text(text, Modifier.padding(start = 16.dp), fontSize = 16.sp, lineHeight = 23.sp)
}

@Composable
private fun Order(name: String, pages: List<Int?>) = Text(
    "$name: " + pages.take(12).joinToString(", ") { it?.toString() ?: "üres" } + if (pages.size > 12) ", …" else "",
    Modifier.padding(top = 12.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
)

@Composable
private fun ProfileSummary(profile: PrintProfile) {
    Text(profile.name, fontWeight = FontWeight.SemiBold)
    Note(orderSummary(profile.frontOrder, profile.backOrder, profile.backRotationDegrees))
}

fun orderSummary(fronts: PageOrder, backs: PageOrder, rotation: Int) =
    "Előoldalak: " + (if (fronts == PageOrder.Ascending) "1, 3, 5…" else "…5, 3, 1") +
        " · Hátoldalak: " + (if (backs == PageOrder.Ascending) "2, 4, 6…" else "…6, 4, 2") +
        if (rotation == 180) " · 180°-kal elforgatva" else ""
