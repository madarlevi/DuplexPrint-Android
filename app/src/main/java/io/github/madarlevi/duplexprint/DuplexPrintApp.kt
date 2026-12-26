package io.github.madarlevi.duplexprint

import android.app.Application
import android.content.Context
import io.github.madarlevi.duplexprint.core.ProfileLibrary
import io.github.madarlevi.duplexprint.core.SettingsStore
import java.io.File

class DuplexPrintApp : Application() {
    val settingsStore by lazy { SettingsStore(File(filesDir, "settings.json")) }
    val library by lazy { ProfileLibrary(File(filesDir, "Profiles"), bundledCatalog(this), BuildConfig.VERSION_NAME) }

    companion object {
        fun bundledCatalog(context: Context) = context.assets.open("catalog.json").use { it.readBytes().decodeToString() }
    }
}
