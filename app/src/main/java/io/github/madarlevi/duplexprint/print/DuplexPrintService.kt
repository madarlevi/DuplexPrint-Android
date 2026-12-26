package io.github.madarlevi.duplexprint.print

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrintAttributes.MediaSize
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import androidx.core.app.NotificationCompat
import io.github.madarlevi.duplexprint.MainActivity
import io.github.madarlevi.duplexprint.R
import kotlin.concurrent.thread

/**
 * The "DuplexPrint" printer in every app's print dialog. A job sent to it is stored in the [Inbox]
 * and announced with a notification; the user then prints it in two passes from the app.
 */
class DuplexPrintService : PrintService() {
    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession = Session()

    private inner class Session : PrinterDiscoverySession() {
        private val id = generatePrinterId("duplexprint")

        // Our own passes must go to a real printer. Their dialog does not get this one, but Android offers
        // printers used before without discovery; there it is shown as unavailable and cannot be chosen.
        override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
            if (PassPrinter.dialogOpen) removePrinters(listOf(id)) else publish()
        }

        override fun onValidatePrinters(printerIds: List<PrinterId>) = publish()
        override fun onStartPrinterStateTracking(printerId: PrinterId) = publish()
        private fun publish() = addPrinters(listOf(describe(id, available = !PassPrinter.dialogOpen)))
        override fun onStopPrinterDiscovery() = Unit
        override fun onStopPrinterStateTracking(printerId: PrinterId) = Unit
        override fun onDestroy() = Unit
    }

    private fun describe(id: PrinterId, available: Boolean): PrinterInfo {
        val capabilities = PrinterCapabilitiesInfo.Builder(id)
            .addMediaSize(MediaSize.ISO_A4, true)
            .addMediaSize(MediaSize.ISO_A3, false)
            .addMediaSize(MediaSize.ISO_A5, false)
            .addMediaSize(MediaSize.NA_LETTER, false)
            .addMediaSize(MediaSize.NA_LEGAL, false)
            .addResolution(PrintAttributes.Resolution("600", "600 dpi", 600, 600), true)
            .setColorModes(PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_COLOR)
            .setDuplexModes(PrintAttributes.DUPLEX_MODE_NONE, PrintAttributes.DUPLEX_MODE_NONE)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
        return PrinterInfo.Builder(id, getString(R.string.app_name), if (available) PrinterInfo.STATUS_IDLE else PrinterInfo.STATUS_UNAVAILABLE)
            .setDescription(getString(R.string.printer_description))
            .setIconResourceId(R.mipmap.ic_launcher)
            .setCapabilities(capabilities)
            .build()
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val data = printJob.document.data
        // The dialog may already be closed when the job arrives, so our own jobs are known by their name.
        val own = printJob.document.info.name.startsWith(PassPrinter.JOB_PREFIX)
        if (own || data == null || !printJob.start()) {
            printJob.fail(getString(R.string.choose_physical_printer))
            return
        }
        val name = printJob.document.info.name
        val main = Handler(Looper.getMainLooper()) // print jobs may only be touched on the main thread
        thread(name = "print-receive") {
            val result = runCatching { ParcelFileDescriptor.AutoCloseInputStream(data).use { Inbox(this).add(name, it) } }
            main.post {
                result.onSuccess {
                    printJob.complete()
                    announce(it)
                }.onFailure { printJob.fail(it.message) }
            }
        }
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) { printJob.cancel() }

    private fun announce(item: Inbox.Item) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH),
        )
        val id = item.file.name.hashCode()
        val open = PendingIntent.getActivity(
            this, id, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_INBOX_FILE, item.file.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            id,
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.incoming_title))
                .setContentText(item.name)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object { const val CHANNEL = "incoming" }
}
