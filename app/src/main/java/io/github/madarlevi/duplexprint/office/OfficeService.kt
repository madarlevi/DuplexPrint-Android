package io.github.madarlevi.duplexprint.office

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import io.github.madarlevi.duplexprint.BuildConfig
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office
import java.io.File

/**
 * Runs the LibreOffice engine in a process of its own, for one document at a time: a document that crashes the
 * engine or eats up its memory cannot take the app with it, and the memory is given back right afterwards.
 */
class OfficeService : Service() {
    private val thread = HandlerThread("office", Process.THREAD_PRIORITY_DEFAULT)
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        thread.start()
        messenger = Messenger(Handler(thread.looper) { convert(it); true })
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // The engine cannot be shut down cleanly or started twice; also stops a conversion nobody waits for.
        Process.killProcess(Process.myPid())
    }

    private fun convert(message: Message) {
        val error = try {
            convert(File(message.data.getString(SOURCE)!!), File(message.data.getString(TARGET)!!))
        } catch (e: Exception) {
            e.toString()
        } catch (e: LinkageError) {
            e.toString()
        }
        if (error != null) Log.w("OfficeService", error)
        val reply = Message.obtain().apply { data = Bundle().apply { putString(ERROR, error) } }
        try { message.replyTo.send(reply) } catch (_: RemoteException) { } // the app is gone
    }

    private fun convert(source: File, target: File): String? {
        val home = prepareHome(this)
        LibreOfficeKit.putenv("SAL_LOG=-WARN-INFO")
        LibreOfficeKit.putenv("SAL_LOK_OPTIONS=compact_fonts")
        if (!LibreOfficeKit.initializeNative(home.path, cacheDir.path, packageResourcePath, assets)) return "initialization failed"
        val office = Office(LibreOfficeKit.getLibreOfficeKitHandle())
        val document = office.documentLoad(source.path) ?: return "load: ${office.error}"
        document.saveAs(target.path, "pdf", "")
        return if (target.length() > 0) null else "save: ${office.error}"
    }

    companion object {
        const val SOURCE = "source"
        const val TARGET = "target"
        const val ERROR = "error"

        /** The files the engine reads with plain file access; everything else stays in the APK. */
        private fun prepareHome(context: Context): File {
            val home = File(context.noBackupFilesDir, "office")
            val marker = File(home, "version")
            val version = "${BuildConfig.VERSION_CODE} ${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"
            if (marker.exists() && marker.readText() == version) return home
            home.deleteRecursively()
            copyAssets(context, "unpack", home)
            val fonts = File(home, "etc/fonts/fonts.conf")
            fonts.writeText(
                fonts.readText().replace(Regex("<cachedir>.*?</cachedir>"), "<cachedir>${context.cacheDir.path}/fontconfig</cachedir>")
                    .replace("<dir>/system/fonts</dir>", "<dir>/system/fonts</dir><dir>$home/user/fonts</dir>"),
            )
            File(home, "user/registrymodifications.xcu").writeText(REGISTRY)
            marker.writeText(version)
            return home
        }

        private fun copyAssets(context: Context, from: String, to: File) {
            val children = context.assets.list(from).orEmpty()
            if (children.isEmpty()) context.assets.open(from).use { input -> to.outputStream().use { input.copyTo(it) } }
            else {
                to.mkdirs()
                for (child in children) copyAssets(context, "$from/$child", File(to, child))
            }
        }

        /** No macros, and nothing is fetched from the addresses a document names. */
        private const val REGISTRY = """<?xml version="1.0" encoding="UTF-8"?>
<oor:items xmlns:oor="http://openoffice.org/2001/registry" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="MacroSecurityLevel" oor:op="fuse"><value>3</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="DisableMacrosExecution" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="BlockUntrustedRefererLinks" oor:op="fuse"><value>true</value></prop></item>
<item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="DisableActiveContent" oor:op="fuse"><value>true</value></prop></item>
</oor:items>
"""
    }
}
