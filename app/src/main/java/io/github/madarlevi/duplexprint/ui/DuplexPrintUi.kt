package io.github.madarlevi.duplexprint.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madarlevi.duplexprint.AppViewModel
import io.github.madarlevi.duplexprint.R
import io.github.madarlevi.duplexprint.Screen
import io.github.madarlevi.duplexprint.core.JobStep

@Composable
fun DuplexPrintUi(model: AppViewModel, activity: Activity) = DuplexPrintTheme {
    Surface(color = MaterialTheme.colorScheme.background) {
        val screen = model.screen
        BackHandler(enabled = screen != Screen.Main) { model.back() }
        when (screen) {
            Screen.Main -> MainScreen(model, activity)
            Screen.Setup -> SetupScreen(model, activity)
            Screen.Profiles -> ProfilesScreen(model)
            Screen.Settings -> SettingsScreen(model, activity)
            Screen.Preview -> PreviewScreen(model)
            is Screen.Submit -> SubmitScreen(model, activity, screen.profile)
        }
    }
}

/** Dark header, scrolling content and the actions fixed to the bottom. [page] resets the scroll position when it changes. */
@Composable
fun Page(
    model: AppViewModel, header: @Composable () -> Unit, page: Any? = Unit,
    actions: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxWidth().background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) { header() }
    Column(
        Modifier.weight(1f).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        key(page) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 640.dp).fillMaxWidth().padding(20.dp),
            ) {
                content()
            }
        }
        // Outside the scrolling part, so that it is seen wherever a long page stands.
        model.message?.let {
            Text(
                it, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp, 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error, lineHeight = 21.sp,
            )
        }
        val busy = model.busy
        if (busy != null) Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note(busy, Modifier.weight(1f).padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
                if (model.canCancel) TextButton(onClick = model::cancel) { Text("Mégse") }
            }
        }
        if (actions != null) Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(20.dp, 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { actions() }
    }
}

@Composable
fun SubHeader(model: AppViewModel, title: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    TextButton(onClick = model::back, enabled = model.busy == null) { Text("Vissza", color = Color.White) }
}

@Composable
fun MainHeader(step: JobStep?) = Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(35.dp, 40.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text("DuplexPrint", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text("Két oldal. Egy köteg.", color = HeaderMuted, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(16.dp))
    val current = when (step) { JobStep.Reload -> 1; JobStep.Done -> 2; else -> 0 }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Első adag", "Papírfordítás", "Második adag").forEachIndexed { index, name ->
            Column(Modifier.weight(1f)) {
                Spacer(Modifier.fillMaxWidth().height(3.dp).background(if (index <= current) Copper else Color(0xFF4B6061)))
                Text(
                    name, Modifier.padding(top = 6.dp), fontSize = 13.sp,
                    color = if (index == current) Color.White else HeaderMuted,
                    fontWeight = if (index == current) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
