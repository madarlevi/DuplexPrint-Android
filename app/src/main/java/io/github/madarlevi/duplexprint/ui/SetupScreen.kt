package io.github.madarlevi.duplexprint.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madarlevi.duplexprint.AppViewModel
import io.github.madarlevi.duplexprint.core.BackObservation
import io.github.madarlevi.duplexprint.core.SetupFlow
import io.github.madarlevi.duplexprint.core.SetupFlow.Stage

@Composable
fun SetupScreen(model: AppViewModel, activity: Activity) {
    val flow = model.setup ?: return
    val idle = model.busy == null
    val name = if (flow.isAssistant) "Profile Assistant" else "Nyomtató beállítása"
    Page(model, { SubHeader(model, if (flow.round > 1) "$name · ${flow.round}. teszt" else name) }, page = flow.stage, actions = {
        when (val stage = flow.stage) {
            Stage.Start -> PrimaryButton(if (flow.isAssistant) "Tovább a hibához" else "Tesztlapok nyomtatása", idle && flow.printer.isNotBlank()) {
                if (flow.isAssistant) model.setupAskProblem() else model.setupFronts(activity)
            }
            Stage.Reload -> PrimaryButton("Visszatettem · Hátoldalak nyomtatása", idle) { model.setupBacks(activity) }
            is Stage.Result -> PrimaryButton(stage.button, idle) { if (stage.succeeded) model.setupSave() else model.setupFronts(activity) }
            Stage.Question, Stage.Flip -> Unit
        }
    }) {
        Title(flow.title)
        when (val stage = flow.stage) {
            Stage.Start -> StartStage(model, flow)
            Stage.Reload -> {
                Text("Az előoldalak (1 és 3) elmentek a nyomtatóra. Várd meg, amíg mindkét lap kijön.", lineHeight = 23.sp)
                Panel(Modifier.padding(top = 16.dp), quiet = true) {
                    Label("ÍGY TEDD VISSZA")
                    Text(flow.state.instructions, fontSize = 16.sp, lineHeight = 24.sp)
                }
                Note("Ugyanazt a nyomtatót válaszd, mint az első adagnál." + (model.passStatus?.let { "\nElső adag: $it" } ?: ""), Modifier.padding(top = 12.dp))
            }
            Stage.Question -> QuestionStage(model, flow, idle)
            Stage.Flip -> {
                Text("A második adag előtt átfordítottad a köteget (mint egy könyv lapját), vagy úgy tetted vissza, ahogy kijött?", lineHeight = 23.sp)
                Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Átfordítottam", idle) { model.setupAnswer { it.answerFlip(true) } }
                    PrimaryButton("Nem fordítottam át", idle) { model.setupAnswer { it.answerFlip(false) } }
                }
            }
            is Stage.Result -> Panel(quiet = true) { Text(stage.text, lineHeight = 23.sp) }
        }
    }
}

@Composable
private fun StartStage(model: AppViewModel, flow: SetupFlow) {
    Text(
        flow.source?.let {
            "A(z) „${it.name}” profil nem működött jól. Elmondod, mi lett rossz, én módosítom a beállítást, aztán egy kétlapos teszttel " +
                "ellenőrizzük. Az eredeti profil változatlan marad: a javítás új, saját profilként mentődik."
        } ?: ("Két lapra kinyomtatok egy tesztet: először az előoldalakat, aztán, miután visszatetted a papírt, a hátoldalakat. A végén megkérdezem, " +
            "mi lett a lapokon, és ebből beállítom, hogyan kell a papírt visszatenni, és milyen sorrendben, milyen irányban küldjem a hátoldalakat."),
        lineHeight = 23.sp,
    )
    Spacer(Modifier.height(18.dp))
    Field("A nyomtató típusa", flow.printer, hint = "például HP LaserJet 4250tn", onChange = model::setupPrinter)
    Note("Ezen a néven jegyzem meg a beállítást. A nyomtatót magát a rendszer nyomtatóablakában választod ki.")
    if (!flow.isAssistant) Panel(Modifier.padding(top = 16.dp), quiet = true) {
        Text(
            "Tegyél legalább 2 üres A4-es lapot abba a tálcába, amelyikből később is nyomtatni fogsz. A teszt alatt végig ugyanazt a tálcát használd.",
            lineHeight = 22.sp,
        )
    }
}

private class Answer(val observation: BackObservation?, val sheet: String, val upsideDown: Boolean, val text: String)

private val answers = listOf(
    Answer(BackObservation.Correct, "2", false, "2-es, egyenesen"),
    Answer(BackObservation.UpsideDown, "2", true, "2-es, de fejjel lefelé"),
    Answer(BackObservation.WrongSheet, "4", false, "4-es, egyenesen"),
    Answer(BackObservation.WrongSheetUpsideDown, "4", true, "4-es, fejjel lefelé"),
    Answer(BackObservation.SameSide, "", false, "Üres: a 2-es is az elejére került"),
    Answer(null, "?", false, "Más történt (elakadt, hiányzik egy lap)"),
)

@Composable
private fun QuestionStage(model: AppViewModel, flow: SetupFlow, idle: Boolean) {
    Text(
        if (flow.askingProblem) "Vedd elő a rosszul sikerült nyomtatást. Fogd meg az első lapot úgy, hogy az 1. oldal álljon egyenesen, és fordítsd át " +
            "jobbról balra, mint egy könyv lapját. A képeken a 2-es a dokumentumod 2. oldala, a 4-es bármely más oldala. Melyik hasonlít a hátoldalára?"
        else "Várd meg, amíg mindkét lap kijön. Vedd kézbe azt a lapot, amelyiken a nagy 1-es van, úgy, hogy a nyíl felfelé mutasson. " +
            "Fordítsd át jobbról balra, mint egy könyv lapját. Melyik képhez hasonlít a hátoldala?",
        Modifier.padding(bottom = 18.dp), lineHeight = 23.sp,
    )
    val shown = if (flow.askingProblem) answers.drop(1) else answers
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (pair in shown.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
            for (answer in pair) Column(
                Modifier.weight(1f).fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline)
                    .clickable(idle, role = Role.Button) { model.setupAnswer { it.answer(answer.observation) } }
                    .padding(12.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
            ) {
                // The caption says the same; a screen reader need not read the drawing.
                Column(Modifier.clearAndSetSemantics {}) {
                    PaperSheet(answer.sheet, answer.upsideDown, if (answer.observation == null) Color(0xFFA43720) else Ink)
                }
                Text(answer.text, textAlign = TextAlign.Center)
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
