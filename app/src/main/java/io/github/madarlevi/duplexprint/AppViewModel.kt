package io.github.madarlevi.duplexprint

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.madarlevi.duplexprint.core.ActiveProfile
import io.github.madarlevi.duplexprint.core.AppSettings
import io.github.madarlevi.duplexprint.core.CalibrationState
import io.github.madarlevi.duplexprint.core.CatalogDownloader
import io.github.madarlevi.duplexprint.core.DocumentFormat
import io.github.madarlevi.duplexprint.core.DocumentKind
import io.github.madarlevi.duplexprint.core.InvalidDataException
import io.github.madarlevi.duplexprint.core.JobRecord
import io.github.madarlevi.duplexprint.core.JobStep
import io.github.madarlevi.duplexprint.core.PrintProfile
import io.github.madarlevi.duplexprint.core.ProfileDocument
import io.github.madarlevi.duplexprint.core.ProfileJson
import io.github.madarlevi.duplexprint.core.ProfileKind
import io.github.madarlevi.duplexprint.core.ProfileSubmission
import io.github.madarlevi.duplexprint.core.SetupFlow
import io.github.madarlevi.duplexprint.core.SubmissionReport
import io.github.madarlevi.duplexprint.core.readLimited
import io.github.madarlevi.duplexprint.core.writeAtomic
import io.github.madarlevi.duplexprint.office.DocumentConverter
import io.github.madarlevi.duplexprint.print.Inbox
import io.github.madarlevi.duplexprint.print.PassPrinter
import io.github.madarlevi.duplexprint.print.PdfPasses
import io.github.madarlevi.duplexprint.print.PrinterTestSheet
import io.github.madarlevi.duplexprint.print.SentPass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface Screen {
    data object Main : Screen
    data object Setup : Screen
    data object Profiles : Screen
    data object Settings : Screen
    data object Preview : Screen
    data class Submit(val profile: ProfileDocument) : Screen
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DuplexPrintApp
    val library = app.library
    private val inbox = Inbox(app)
    private val passes by lazy { PdfPasses(app) }
    private val converter = DocumentConverter(app)

    private val jobDirectory = File(app.filesDir, "Job")
    private val jobFile = File(jobDirectory, "job.json")
    private val setupDirectory = File(app.cacheDir, "Setup")
    private val openingDirectory = File(app.cacheDir, "Opening")
    val previewFile = File(jobDirectory, SOURCE)

    private val backStack = mutableStateListOf<Screen>(Screen.Main)
    val screen get() = backStack.last()

    var settings by mutableStateOf(AppSettings()); private set
    var profileNotice by mutableStateOf<String?>(null); private set
    var job by mutableStateOf<JobRecord?>(null); private set
    var waiting by mutableStateOf<List<Inbox.Item>>(emptyList()); private set
    /** What is being done now; while set, every action is disabled. */
    var busy by mutableStateOf<String?>(null); private set
    /** Set while the work can be stopped by the user. */
    var canCancel by mutableStateOf(false); private set
    private var current: Job? = null
    var message by mutableStateOf<String?>(null)
    var passStatus by mutableStateOf<String?>(null); private set
    var setup by mutableStateOf<SetupFlow?>(null); private set
    /** Raised whenever the library changed, so that lists are read again. */
    var libraryRevision by mutableStateOf(0); private set
    private var watcher: Job? = null

    init {
        val (loaded, warning) = app.settingsStore.load()
        settings = loaded
        message = warning
        refreshNotice()
        restoreJob()
        refreshInbox()
    }

    // --- Navigation ---

    fun open(screen: Screen) {
        message = null
        backStack += screen
    }

    fun back() {
        if (busy != null || backStack.size == 1) return
        message = null
        if (backStack.removeAt(backStack.lastIndex) == Screen.Setup) {
            setup = null
            stopWatching()
            setupDirectory.deleteRecursively()
        }
    }

    // --- Documents ---

    /** The job survives the process: the user may be at the printer for minutes between the passes. */
    private fun restoreJob() {
        val record = try {
            if (jobFile.exists()) ProfileJson.decode<JobRecord>(jobFile.readText(), "feladat").also { it.profile.validate() } else null
        } catch (_: IOException) { null } catch (_: InvalidDataException) { null }
        if (record == null || record.step == JobStep.Done) jobDirectory.deleteRecursively() else job = record
    }

    private fun updateJob(record: JobRecord) {
        jobFile.writeAtomic(ProfileJson.json.encodeToString(record))
        job = record
    }

    fun refreshInbox() { waiting = inbox.items() }

    fun openDocument(uri: Uri) = work("A dokumentum megnyitása…") {
        // An address the system hands over again must not land in the middle of a preview.
        while (backStack.last() == Screen.Preview) backStack.removeAt(backStack.lastIndex)
        val item = try {
            canCancel = true
            receive(uri)
        } finally {
            canCancel = false
            withContext(NonCancellable + Dispatchers.IO) { openingDirectory.deleteRecursively() }
        }
        val name = item.name
        refreshInbox()
        if (job?.step == JobStep.Reload) message = "Előbb fejezd be a megkezdett nyomtatást. A(z) „$name” a beérkezett dokumentumok között vár."
        else load(item)
    }

    /** Copies the document, turns it into a PDF if it is something else, and puts it in the inbox. */
    private suspend fun receive(uri: Uri): Inbox.Item {
        val source = File(openingDirectory, "original")
        val (name, format) = withContext(Dispatchers.IO) {
            openingDirectory.deleteRecursively()
            openingDirectory.mkdirs()
            val name = displayName(uri)
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException("A dokumentum nem olvasható.")
            input.use { from -> source.outputStream().use { from.copyTo(it) } }
            val start = ByteArray(1024).let { start -> start.copyOf(source.inputStream().use { it.read(start) }.coerceAtLeast(0)) }
            name to (DocumentFormat.detect(name, app.contentResolver.getType(uri), start) ?: throw InvalidDataException(
                "Ezt a fájltípust nem tudom megnyitni. Mentsd PDF-be, vagy nyomtass a „DuplexPrint” nyomtatóra abból az alkalmazásból, amely megnyitja.",
            ))
        }
        if (format.kind != DocumentKind.Pdf) busy = "Átalakítás nyomtatható oldalakká…"
        val pdf = converter.toPdf(source, format, openingDirectory)
        return withContext(Dispatchers.IO) { pdf.inputStream().use { inbox.add(DocumentFormat.baseName(name), it) } }
    }

    fun cancel() { if (canCancel) current?.cancel() }

    fun openWaiting(item: Inbox.Item) = work("A dokumentum megnyitása…") { load(item) }

    fun openWaiting(fileName: String) {
        refreshInbox()
        if (job?.step != JobStep.Reload) waiting.firstOrNull { it.file.name == fileName }?.let(::openWaiting)
    }

    fun deleteWaiting(item: Inbox.Item) {
        item.file.delete()
        refreshInbox()
    }

    private suspend fun load(item: Inbox.Item) {
        try {
            val pages = withContext(Dispatchers.IO) { passes.inspect(item.file) }
            stopWatching()
            job = null
            withContext(Dispatchers.IO) {
                jobDirectory.deleteRecursively()
                jobDirectory.mkdirs()
                item.file.copyTo(File(jobDirectory, SOURCE))
            }
            updateJob(JobRecord(item.name, pages, settings.profile))
        } finally {
            // An unusable document is not kept either: it would fail again. The original is untouched.
            item.file.delete()
            refreshInbox()
        }
    }

    private fun displayName(uri: Uri): String =
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "dokumentum"

    fun closeJob() {
        stopWatching()
        jobDirectory.deleteRecursively()
        job = null
        message = null
    }

    // --- Printing ---

    fun printFronts(activity: Activity) {
        val current = job ?: return
        // Printing the fronts again after the first pass keeps the profile the job started with.
        val profile = if (current.step == JobStep.Fronts) settings.profile else current.profile
        work("A PDF előkészítése…") {
            withContext(Dispatchers.IO) { passes.prepare(File(jobDirectory, SOURCE), profile, File(jobDirectory, FRONTS), File(jobDirectory, BACKS)) }
            updateJob(current.copy(profile = profile))
            val sent = send(activity, "${current.documentName.removeSuffix(".pdf")} – 1. adag", File(jobDirectory, FRONTS)) ?: return@work
            updateJob(current.copy(profile = profile, printerId = sent.printerId, step = if (current.pageCount == 1) JobStep.Done else JobStep.Reload))
        }
    }

    fun printBacks(activity: Activity) {
        val current = job ?: return
        work("A második adag előkészítése…") {
            val sent = send(activity, "${current.documentName.removeSuffix(".pdf")} – 2. adag", File(jobDirectory, BACKS)) ?: return@work
            if (current.printerId != null && sent.printerId != null && current.printerId != sent.printerId)
                message = listOfNotNull(message, "A második adag másik nyomtatóra ment, mint az első. Ellenőrizd a lapokat.").joinToString("\n")
            updateJob(current.copy(step = JobStep.Done))
        }
    }

    private suspend fun send(activity: Activity, name: String, pdf: File): SentPass? {
        busy = "A nyomtatóablakra várok…"
        val sent = PassPrinter.print(activity, name, pdf)
        if (sent == null) {
            message = "Nem indult nyomtatás: a nyomtatóablakot bezártad."
            return null
        }
        sent.problems().takeIf { it.isNotEmpty() }?.let { message = it.joinToString("\n") }
        watch(sent)
        return sent
    }

    private fun watch(sent: SentPass) {
        stopWatching()
        watcher = viewModelScope.launch {
            while (true) {
                passStatus = sent.status()
                if (sent.isFinal) break
                delay(1500)
            }
        }
    }

    private fun stopWatching() {
        watcher?.cancel()
        passStatus = null
    }

    // --- Printer setup and Profile Assistant ---

    fun startSetup(source: ProfileDocument? = null) {
        val state = if (source == null) CalibrationState.from(settings.profile) else CalibrationState.forAssistant(source.toPrintProfile())
        setup = SetupFlow(state, source, settings.printerName)
        open(Screen.Setup)
    }

    fun setupPrinter(name: String) { setup = setup?.copy(printer = name.take(150)) }
    fun setupAskProblem() { setup = setup?.askProblem() }
    fun setupAnswer(update: (SetupFlow) -> SetupFlow) { message = null; setup = setup?.let(update) }

    fun setupFronts(activity: Activity) {
        val flow = setup ?: return
        work("A tesztlapok előkészítése…") {
            withContext(Dispatchers.IO) {
                setupDirectory.mkdirs()
                val sheet = File(setupDirectory, SOURCE)
                PrinterTestSheet.create(sheet)
                passes.prepare(sheet, flow.state.toProfile(flow.printer), File(setupDirectory, FRONTS), File(setupDirectory, BACKS))
            }
            send(activity, "teszt – előoldalak", File(setupDirectory, FRONTS)) ?: return@work
            setup = flow.frontsSent()
        }
    }

    fun setupBacks(activity: Activity) {
        val flow = setup ?: return
        work("A hátoldalak előkészítése…") {
            send(activity, "teszt – hátoldalak", File(setupDirectory, BACKS)) ?: return@work
            setup = flow.backsSent()
        }
    }

    fun setupSave() = attempt {
        val flow = setup ?: return@attempt
        val document = flow.document(library)
        library.savePersonal(document)
        use(document, isPersonal = true, printer = flow.printer.trim())
        back()
        message = "Mentve és alkalmazva: ${document.name}."
    }

    // --- Profiles and settings ---

    private fun use(document: ProfileDocument, isPersonal: Boolean, printer: String = settings.printerName) {
        save(settings.copy(printerName = printer, profile = document.toPrintProfile()), library.originOf(document, isPersonal))
    }

    private fun save(value: AppSettings, origin: ActiveProfile) {
        app.settingsStore.save(value)
        library.writeActive(origin)
        settings = value
        libraryChanged()
    }

    private fun libraryChanged() {
        libraryRevision++
        refreshNotice()
    }

    private fun refreshNotice() { profileNotice = library.activeNotice() }

    fun applyProfile(document: ProfileDocument, isPersonal: Boolean) = attempt {
        library.revocation(document)?.let { throw InvalidDataException("Ezt a profilt visszavonták: ${it.reason}") }
        if (!library.isCompatible(document)) throw InvalidDataException("Ehhez a profilhoz DuplexPrint ${document.minAppVersion} vagy újabb kell.")
        use(document, isPersonal)
        message = "Alkalmazva: ${document.name}. A következő nyomtatástól ezt használom."
    }

    fun saveSettings(profile: PrintProfile) = attempt {
        // Unless untouched, the edited profile is no longer the library profile it came from.
        if (profile != settings.profile) save(settings.copy(profile = profile), ActiveProfile(ProfileKind.Other))
        back()
    }

    fun saveCurrentAsPersonal() = attempt {
        val current = settings.profile
        val document = ProfileDocument.fromPrintProfile(current.copy(printerModel = current.printerModel.ifBlank { settings.printerName.take(150) }))
            .copy(id = library.freePersonalId(CalibrationState.slug(current.name)), minAppVersion = "1.1.0", description = "A beállításokban megadott profil.")
        library.savePersonal(document)
        libraryChanged()
        message = "Mentve saját profilként: ${document.name}."
    }

    fun importProfile(uri: Uri) = work("Importálás…") {
        val imported = withContext(Dispatchers.IO) {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException("A profilfájl nem olvasható.")
            library.importPersonal(input.use { it.readLimited(ProfileJson.MAX_PROFILE_BYTES) })
        }
        libraryChanged()
        message = "Importálva: ${imported.name}."
    }

    fun exportProfile(document: ProfileDocument, uri: Uri) = work("Exportálás…") {
        withContext(Dispatchers.IO) {
            val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("A fájl nem írható.")
            output.use { it.write(ProfileJson.serialize(document).toByteArray()) }
        }
        message = "Exportálva: ${document.name}."
    }

    fun deletePersonal(document: ProfileDocument) = attempt {
        library.deletePersonal(document.id)
        libraryChanged()
    }

    fun updateCatalog() = work("A közösségi adatbázis letöltése…") {
        message = try {
            val catalog = withContext(Dispatchers.IO) { library.acceptDownload(CatalogDownloader.download(library.appVersion)) }
            libraryChanged()
            if (catalog == null) "A profiladatbázis naprakész." else "Frissítve: ${catalog.sequence}. kiadás, ${catalog.profiles.size} profil."
        } catch (e: IOException) {
            // Includes "unable to resolve host" and broken UTF-8.
            "A profiladatbázis nem frissült: ${e.message} A meglévő profilok továbbra is használhatók."
        }
    }

    fun submit(activity: Activity, personal: ProfileDocument, report: SubmissionReport) = attempt {
        val document = ProfileSubmission.build(personal, report, library.catalog, library.appVersion)
        val url = ProfileSubmission.issueUrl(document)
        if (url == null) activity.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("DuplexPrint profil", ProfileJson.serialize(document)))
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url ?: ProfileSubmission.formUrl(document))))
        } catch (e: ActivityNotFoundException) {
            throw IOException("Nincs böngésző, amely megnyitná a GitHub-űrlapot.", e)
        }
        message = if (url != null) "Megnyílt a GitHub-űrlap. Jelentkezz be, nézd át, és koppints a „Submit new issue” gombra."
        else "A profil túl hosszú a címbe: a JSON a vágólapra került, illeszd be a GitHub-űrlap „Profil” mezőjébe."
    }

    // --- Errors ---

    private fun attempt(action: () -> Unit) {
        message = null
        try { action() } catch (e: IOException) { message = e.message } catch (e: InvalidDataException) { message = e.message }
    }

    /** One action at a time; everything that can go wrong with a document, a file or a printer ends up as a message. */
    private fun work(what: String, action: suspend () -> Unit) {
        if (busy != null) return
        busy = what
        message = null
        current = viewModelScope.launch {
            try {
                action()
            } catch (e: IOException) {
                message = e.message ?: "Ismeretlen fájlhiba."
            } catch (e: InvalidDataException) {
                message = e.message
            } catch (e: SecurityException) {
                message = "Nincs jogosultság a dokumentumhoz. Nyisd meg újra."
            } finally {
                busy = null
            }
        }
    }

    private companion object {
        const val SOURCE = "source.pdf"
        const val FRONTS = "fronts.pdf"
        const val BACKS = "backs.pdf"
    }
}
