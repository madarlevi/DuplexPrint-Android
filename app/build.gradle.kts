import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The LibreOffice engine, taken from the LibreOffice Viewer packages on F-Droid. It is large, so every processor
// type gets an APK of its own. To build for one of them only: -Pduplexprint.abis=x86_64
val officePackages = mapOf(
    "arm64-v8a" to OfficePackage(135, "e921bfb14170824572eb1e33643538803681226427948c245084f5e6356c3775"),
    "armeabi-v7a" to OfficePackage(134, "010ce43e7b6e9bcbe1e4fc6d3096d4d93f35f83338594800fae748d07cb3757e"),
    "x86_64" to OfficePackage(133, "4c1162398ce8d96ff9dad91165945892f7f57428f3a59a08085d9dd39c125469"),
)
val abis = providers.gradleProperty("duplexprint.abis").orNull?.split(',') ?: officePackages.keys.toList()

android {
    namespace = "io.github.madarlevi.duplexprint"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.madarlevi.duplexprint"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Follows the Windows app: community profiles compare their minAppVersion with it.
        versionCode = 10200
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Only the release workflow provides a key; every other release build stays unsigned.
    val releaseKeystore = System.getenv("DUPLEXPRINT_KEYSTORE_FILE")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("DUPLEXPRINT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DUPLEXPRINT_KEY_ALIAS")
                keyPassword = System.getenv("DUPLEXPRINT_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = false
        }
    }

    // Compressed in the APK: the engine takes 200 MB, and the APK is downloaded by hand.
    packaging { jniLibs { useLegacyPackaging = true } }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.pdfbox.android)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

androidComponents {
    onVariants { variant ->
        val task = tasks.register<OfficeEngineTask>("extract${variant.name.replaceFirstChar(Char::uppercase)}OfficeEngine") {
            packages = officePackages.filterKeys { it in abis }.map { (abi, it) -> "$abi ${it.versionCode} ${it.sha256}" }
            downloads = rootProject.layout.projectDirectory.dir(".gradle/libreoffice")
        }
        variant.sources.jniLibs!!.addGeneratedSourceDirectory(task, OfficeEngineTask::jniLibs)
        variant.sources.assets!!.addGeneratedSourceDirectory(task, OfficeEngineTask::assets)
    }
}

class OfficePackage(val versionCode: Int, val sha256: String)

/** Downloads the packages, unless they are there already, and takes the native libraries and their data out of them. */
@CacheableTask
abstract class OfficeEngineTask : DefaultTask() {
    @get:Input abstract val packages: ListProperty<String>
    @get:Internal abstract val downloads: DirectoryProperty
    @get:OutputDirectory abstract val jniLibs: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction
    fun extract() {
        for (output in listOf(jniLibs, assets)) output.get().asFile.run { deleteRecursively(); mkdirs() }
        packages.get().forEachIndexed { index, entry ->
            val (abi, versionCode, sha256) = entry.split(' ')
            ZipFile(download(versionCode, sha256)).use { zip ->
                for (file in zip.entries()) {
                    val target = when {
                        file.name.startsWith("lib/$abi/") -> jniLibs.file(file.name.removePrefix("lib/"))
                        // The same in every package.
                        index == 0 && file.name.startsWith("assets/") && !file.name.startsWith("assets/dexopt/") -> assets.file(file.name.removePrefix("assets/"))
                        else -> continue
                    }.get().asFile
                    target.parentFile.mkdirs()
                    zip.getInputStream(file).use { input -> target.outputStream().use(input::copyTo) }
                }
            }
        }
    }

    /** Every place has the same files, and the hash decides. A place that is slow or fails is left for the next one, which continues the file. */
    private fun download(versionCode: String, sha256: String): File {
        val file = downloads.file("$versionCode.apk").get().asFile
        if (file.exists() && hash(file) == sha256) return file
        file.parentFile.mkdirs()
        val partial = File.createTempFile(versionCode, ".part", file.parentFile)
        try {
            repeat(2) {
                for (place in places) {
                    try {
                        fetch("$place/org.documentfoundation.libreoffice_$versionCode.apk", partial)
                    } catch (e: IOException) {
                        logger.warn("LibreOffice $versionCode from $place: $e")
                        continue
                    }
                    if (hash(partial) == sha256) {
                        file.delete()
                        check(partial.renameTo(file)) { "Cannot write $file" }
                        return file
                    }
                    logger.warn("LibreOffice $versionCode from $place is not the expected file")
                    partial.writeBytes(ByteArray(0))
                }
            }
        } finally {
            partial.delete()
        }
        throw GradleException("The LibreOffice engine $versionCode cannot be downloaded")
    }

    private fun fetch(address: String, partial: File) {
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        if (partial.length() > 0) connection.setRequestProperty("Range", "bytes=${partial.length()}-")
        try {
            val input = connection.inputStream
            FileOutputStream(partial, connection.responseCode == 206).use { output ->
                val buffer = ByteArray(1 shl 16)
                var since = System.nanoTime()
                var received = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) return
                    output.write(buffer, 0, read)
                    received += read
                    // A server that only trickles would never run into the read timeout.
                    if (System.nanoTime() - since > 15_000_000_000) {
                        if (received < 4_000_000) throw IOException("too slow, ${partial.length()} bytes so far")
                        since = System.nanoTime()
                        received = 0
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        /** F-Droid, its mirrors, and the archive to which it moves older versions. */
        val places = listOf(
            "https://f-droid.org/repo", "https://mirror.cyberbits.eu/fdroid/repo", "https://ftp.gwdg.de/pub/android/fdroid/repo",
            "https://mirror.fcix.net/fdroid/repo", "https://f-droid.org/archive",
        )
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
