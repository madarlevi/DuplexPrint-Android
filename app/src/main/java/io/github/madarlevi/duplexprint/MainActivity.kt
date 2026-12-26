package io.github.madarlevi.duplexprint

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import io.github.madarlevi.duplexprint.ui.DuplexPrintUi

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        styleSystemBars()
        super.onCreate(savedInstanceState)
        setContent { DuplexPrintUi(model, this) }
        if (savedInstanceState == null) receive(intent)
    }

    // The activity is not recreated when the system switches between the light and the dark theme.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        styleSystemBars()
    }

    private fun styleSystemBars() = enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)) // the header is always dark

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refreshInbox()
    }

    private fun receive(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        // Only what another app shared through a provider; a file: address could point into our own storage.
        if (uri?.scheme == "content") model.openDocument(uri)
        else intent.getStringExtra(EXTRA_INBOX_FILE)?.let(model::openWaiting)
    }

    companion object { const val EXTRA_INBOX_FILE = "inboxFile" }
}
