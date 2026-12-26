package io.github.madarlevi.duplexprint.core

import java.text.Normalizer
import java.time.LocalDate

/** What the user finds on the back of sheet 1 (page 1) after the second pass. */
enum class BackObservation { Correct, UpsideDown, WrongSheet, WrongSheetUpsideDown, SameSide }

/**
 * What a manual duplex test can find out: whether the stack must be turned over before reloading, and the
 * order and rotation in which the backs must be sent.
 *
 * [flipStack] is null when the state comes from a profile with its own reloading text (Profile Assistant):
 * that text is kept until a test shows it must change.
 */
data class CalibrationState(
    val flipStack: Boolean?,
    val backOrder: PageOrder,
    val backRotationDegrees: Int,
    val frontOrder: PageOrder = PageOrder.Ascending,
    val originalInstructions: String? = null,
) {
    val instructions: String
        get() = when (flipStack) {
            true -> FLIP_INSTRUCTIONS
            false -> KEEP_INSTRUCTIONS
            null -> originalInstructions ?: FLIP_INSTRUCTIONS
        }

    fun apply(observation: BackObservation): CalibrationState = when (observation) {
        BackObservation.Correct -> this
        BackObservation.UpsideDown -> copy(backRotationDegrees = turned)
        BackObservation.WrongSheet -> copy(backOrder = backOrder.reversed)
        BackObservation.WrongSheetUpsideDown -> copy(backOrder = backOrder.reversed, backRotationDegrees = turned)
        // Turning the stack over also reverses which sheet the printer takes first, so the
        // order is the best guess to change with it. The check round confirms both.
        BackObservation.SameSide -> copy(
            flipStack = !checkNotNull(flipStack) { "Előbb meg kell tudni, átfordította-e a felhasználó a köteget." },
            backOrder = backOrder.reversed,
        )
    }

    private val turned get() = (backRotationDegrees + 180) % 360

    /** What changed, in the words the wizard shows to the user. */
    fun describeChangesFrom(previous: CalibrationState): List<String> = buildList {
        if (flipStack != previous.flipStack && flipStack != null) add(
            if (flipStack) "A köteget visszatétel előtt fordítsd át, mint egy könyv lapját. Ezt mostantól a második adag előtt mindig kiírom."
            else "A köteget visszatétel előtt NE fordítsd át: a nyomtatott oldal maradjon felül. Ezt mostantól a második adag előtt mindig kiírom.",
        )
        if (backRotationDegrees != previous.backRotationDegrees) add(
            if (backRotationDegrees == 180) "A hátoldalakat mostantól 180°-kal elforgatva küldöm, így a papírt ugyanúgy teheted vissza, mint eddig."
            else "A hátoldalakat mostantól nem forgatom el; a papírt ugyanúgy teheted vissza, mint eddig.",
        )
        if (backOrder != previous.backOrder) add(
            if (backOrder == PageOrder.Descending) "A hátoldalakat mostantól fordított sorrendben küldöm (…6, 4, 2)."
            else "A hátoldalakat mostantól növekvő sorrendben küldöm (2, 4, 6…).",
        )
    }

    fun toProfile(printer: String, id: String = PROFILE_ID, name: String? = null): PrintProfile {
        val model = printer.trim().take(150)
        val suffix = " · tesztelt beállítás"
        return PrintProfile(
            id = id,
            name = (name ?: (model.take(150 - suffix.length) + suffix)).take(150),
            printerModel = model,
            frontOrder = frontOrder,
            backOrder = backOrder,
            backRotationDegrees = backRotationDegrees,
            reinsertionInstructions = instructions,
        ).also { it.validate() }
    }

    /** A personal format-2 profile from a passed test: that printer is Verified, with the test as evidence. */
    fun toDocument(
        printer: String, id: String, version: Int, name: String?, basedOn: ProfileReference?, description: String, appVersion: String,
    ): ProfileDocument {
        val profile = toProfile(printer, id, name)
        return ProfileDocument.fromPrintProfile(profile).copy(
            version = version,
            basedOn = basedOn,
            description = description,
            minAppVersion = "1.1.0",
            printers = listOf(
                PrinterCompatibility(
                    model = profile.printerModel.ifEmpty { "Ismeretlen nyomtató" },
                    status = ModelStatus.Verified,
                    tests = listOf(
                        ProfileTest(
                            date = LocalDate.now().toString(),
                            tester = "saját teszt",
                            appVersion = appVersion,
                            pages = 4,
                            result = TestResult.Pass,
                            notes = "DuplexPrint nyomtatóteszt Androidon: az 1. lap hátoldalán egyenesen állt a 2. oldal.",
                        ),
                    ),
                ),
            ),
        ).also(ProfileValidator::validate)
    }

    companion object {
        const val PROFILE_ID = "tesztelt-nyomtato"

        // Word for word the Windows app's texts: both apps recognise a tested profile by them.
        const val FLIP_INSTRUCTIONS =
            "Várd meg, amíg az első adag minden lapja kijön. Vedd ki a köteget, a lapok sorrendjén ne változtass. " +
                "Fordítsd át az egész köteget a hosszabbik éle mentén, mint egy könyv lapját, de ne forgasd el. " +
                "Így tedd vissza ugyanabba a tálcába, ahonnan a papír jött, majd indítsd a második adagot."
        const val KEEP_INSTRUCTIONS =
            "Várd meg, amíg az első adag minden lapja kijön. Vedd ki a köteget, a lapok sorrendjén ne változtass. " +
                "Ne fordítsd át és ne forgasd el: a nyomtatott oldal maradjon felül, és így tedd vissza ugyanabba a tálcába, " +
                "ahonnan a papír jött. Majd indítsd a második adagot."

        val Initial = CalibrationState(true, PageOrder.Ascending, 0)

        /** Continues from a profile this wizard saved earlier; any other profile starts afresh. */
        fun from(profile: PrintProfile) = recognise(profile) ?: Initial

        /** For the Profile Assistant: everything of the profile, including its own reloading text. */
        fun forAssistant(profile: PrintProfile) = recognise(profile) ?: CalibrationState(
            null, profile.backOrder, profile.backRotationDegrees, profile.frontOrder, profile.reinsertionInstructions,
        )

        private fun recognise(profile: PrintProfile): CalibrationState? {
            val flip = when (profile.reinsertionInstructions) {
                FLIP_INSTRUCTIONS -> true
                KEEP_INSTRUCTIONS -> false
                else -> return null
            }
            return CalibrationState(flip, profile.backOrder, profile.backRotationDegrees, profile.frontOrder)
        }

        /** A file-name-safe id: "HP LaserJet 4250 (Iroda)" -> "hp-laserjet-4250-iroda". */
        fun slug(text: String): String = withoutAccents(text).lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60).trim('-').ifEmpty { "nyomtato" }
    }
}

private val combiningMarks = Regex("\\p{Mn}+")
internal fun withoutAccents(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(combiningMarks, "")
